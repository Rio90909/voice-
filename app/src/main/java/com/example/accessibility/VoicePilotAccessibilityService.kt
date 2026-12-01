package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.security.SafetyRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ScreenButtonNode(
    val index: Int,
    val label: String,
    val bounds: Rect,
    val clickable: Boolean,
    val isPassword: Boolean
)

enum class OverlayGuideMode { NONE, NUMBERS, GRID }

/**
 * Full-phone Google Voice Access-style AccessibilityService:
 * - Exposes live screen as a list of named buttons
 * - Show Numbers (1..40) & Zoomable 3x3 Show Grid (1..9, supports "zoom 5" then "tap 3")
 * - Tap, long press, scroll up/down, swipe left/right, Home, Back, Recents, Notifications, Quick Settings, Screenshot, Lock
 * - Banking app auto-pause & password refusal at action layer
 * - Reads screen aloud with OTP/card redaction
 */
class VoicePilotAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        private var instance: VoicePilotAccessibilityService? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _activePackage = MutableStateFlow<String?>(null)
        val activePackage: StateFlow<String?> = _activePackage.asStateFlow()

        private val _bankingPaused = MutableStateFlow(false)
        val bankingPaused: StateFlow<Boolean> = _bankingPaused.asStateFlow()

        private val _guideMode = MutableStateFlow(OverlayGuideMode.NONE)
        val guideMode: StateFlow<OverlayGuideMode> = _guideMode.asStateFlow()

        private val _visibleButtons = MutableStateFlow<List<ScreenButtonNode>>(emptyList())
        val visibleButtons: StateFlow<List<ScreenButtonNode>> = _visibleButtons.asStateFlow()

        fun getInstance(): VoicePilotAccessibilityService? = instance
    }

    private var windowManager: WindowManager? = null
    private var guideOverlayView: GuideOverlayCanvasView? = null
    private var lastTreeFingerprint: Int = 0
    private var activeGridRegion: RectF? = null
    // v3 fix #2: screen reads run on a background thread, debounced, and only
    // rebuilt when the screen actually changed (fingerprint comparison). View
    // operations (add/remove/invalidate) always hop back to the main thread.
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var refreshDebounceJob: Job? = null
    private var lastWindowEventAtMs = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        _isConnected.value = true
        // v3 Phase 3 fix #32: the first screen read walks the whole node
        // tree — do it off the main thread, not in onServiceConnected.
        serviceScope.launch { refreshScreenNodes() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString()
        if (!pkg.isNullOrBlank()) {
            _activePackage.value = pkg
            val isBanking = SafetyRunner.isBankingPackage(pkg)
            _bankingPaused.value = isBanking
            if (isBanking) {
                hideOverlays()
                _visibleButtons.value = emptyList()
                return
            }
        }
        // v3 fix #2: most events (scrolls, text changes) do NOT need a screen
        // rebuild — that was the scroll-lag freeze. Only window/content changes
        // and taps rebuild, debounced, on a background thread.
        // v3 Phase 3 fix #36: while numbers/grid are showing, content-changed
        // events (which fire constantly while a page scrolls) must NOT rebuild
        // the button list or redraw the overlay — that rebuild-redraw loop is
        // what made the overlays stutter. Only a new window or a tap rebuilds.
        val guideOn = _guideMode.value != OverlayGuideMode.NONE
        when (event?.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val now = System.currentTimeMillis()
                if (now - lastWindowEventAtMs < 120L) return
                lastWindowEventAtMs = now
                scheduleRefresh()
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (guideOn) return
                val now = System.currentTimeMillis()
                if (now - lastWindowEventAtMs < 120L) return
                lastWindowEventAtMs = now
                scheduleRefresh()
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED -> scheduleRefresh()
            else -> return
        }
    }

    /** Debounces screen rebuilds: at most one refresh per ~250 ms, on a background thread. */
    private fun scheduleRefresh() {
        refreshDebounceJob?.cancel()
        refreshDebounceJob = serviceScope.launch {
            delay(250L)
            refreshScreenNodes()
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        super.onDestroy()
        refreshDebounceJob?.cancel()
        serviceScope.cancel()
        hideOverlays()
        instance = null
        _isConnected.value = false
    }

    fun refreshScreenNodes(): List<ScreenButtonNode> {
        val root = rootInActiveWindow ?: return emptyList()
        val pkg = root.packageName?.toString()
        if (SafetyRunner.isBankingPackage(pkg)) {
            _bankingPaused.value = true
            _visibleButtons.value = emptyList()
            hideOverlays()
            return emptyList()
        }
        _bankingPaused.value = false

        val collected = mutableListOf<ScreenButtonNode>()
        val fpBuilder = StringBuilder()
        traverseButtons(root, collected, fpBuilder)
        val fingerprint = fpBuilder.toString().hashCode()
        // v3 fix #2: if the screen did not change, skip publishing and skip the
        // overlay redraw — most events rebuild an identical list otherwise.
        if (fingerprint == lastTreeFingerprint && _visibleButtons.value.isNotEmpty()) {
            return _visibleButtons.value
        }
        lastTreeFingerprint = fingerprint
        _visibleButtons.value = collected

        if (_guideMode.value == OverlayGuideMode.NUMBERS) {
            // Overlay views live on the main thread; postInvalidate is thread-safe.
            guideOverlayView?.updateNumbers(collected)
        }
        return collected
    }

    fun collectReadableScreenText(): String {
        val root = rootInActiveWindow ?: return ""
        if (SafetyRunner.isBankingPackage(root.packageName?.toString())) {
            return "Paused. Banking app is protected."
        }
        val lines = LinkedHashSet<String>()
        traverseReadableText(root, lines)
        return SafetyRunner.redactSensitiveForSpeech(lines.joinToString(". "))
    }

    fun showNumbersOverlay(): Int {
        if (_bankingPaused.value) return 0
        activeGridRegion = null
        val buttons = refreshScreenNodes()
        _guideMode.value = OverlayGuideMode.NUMBERS
        attachOrUpdateOverlay(OverlayGuideMode.NUMBERS, buttons, null)
        return buttons.size
    }

    fun showGridOverlay() {
        if (_bankingPaused.value) return
        val metrics = resources.displayMetrics
        activeGridRegion = RectF(0f, 0f, metrics.widthPixels.toFloat(), metrics.heightPixels.toFloat())
        _guideMode.value = OverlayGuideMode.GRID
        attachOrUpdateOverlay(OverlayGuideMode.GRID, emptyList(), activeGridRegion)
    }

    /**
     * Voice Access zoomable grid: say "zoom 5" to divide grid square 5 into a tighter 1..9 sub-grid!
     */
    fun zoomGridCell(cellNumber: Int): Pair<Boolean, String> {
        if (_bankingPaused.value) return false to "Blocked. Banking app is protected."
        if (cellNumber !in 1..9) return false to "Say a grid number from 1 to 9."
        if (_guideMode.value != OverlayGuideMode.GRID) {
            showGridOverlay()
        }
        val region = activeGridRegion ?: RectF(
            0f, 0f, resources.displayMetrics.widthPixels.toFloat(), resources.displayMetrics.heightPixels.toFloat()
        )
        val col = (cellNumber - 1) % 3
        val row = (cellNumber - 1) / 3
        val cellW = region.width() / 3f
        val cellH = region.height() / 3f
        val next = RectF(
            region.left + cellW * col,
            region.top + cellH * row,
            region.left + cellW * (col + 1),
            region.top + cellH * (row + 1)
        )
        activeGridRegion = next
        attachOrUpdateOverlay(OverlayGuideMode.GRID, emptyList(), next)
        return true to "Zoomed into grid $cellNumber. Say 1 to 9 to tap."
    }

    fun hideOverlays() {
        // WindowManager view removal must run on the main thread; command
        // execution now runs on Dispatchers.Default (v3 fix #1).
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { hideOverlays() }
            return
        }
        _guideMode.value = OverlayGuideMode.NONE
        activeGridRegion = null
        guideOverlayView?.let { v -> runCatching { windowManager?.removeView(v) } }
        guideOverlayView = null
    }

    /**
     * Tap (or long press) a numbered button (Show Numbers) or numbered cell 1..9 (Show Grid / zoomed grid).
     */
    fun tapNumberOrGrid(number: Int, longPress: Boolean = false): Pair<Boolean, String> {
        if (_bankingPaused.value) return false to "Blocked. Banking app is protected."

        if (_guideMode.value == OverlayGuideMode.GRID && number in 1..9) {
            val region = activeGridRegion ?: RectF(
                0f, 0f, resources.displayMetrics.widthPixels.toFloat(), resources.displayMetrics.heightPixels.toFloat()
            )
            val col = (number - 1) % 3
            val row = (number - 1) / 3
            val cellW = region.width() / 3f
            val cellH = region.height() / 3f
            val cx = region.left + cellW * col + cellW / 2f
            val cy = region.top + cellH * row + cellH / 2f
            hideOverlays()
            val ok = dispatchTapAt(cx, cy, durationMs = if (longPress) 700L else 60L)
            val verb = if (longPress) "Long pressed" else "Tapped"
            return ok to if (ok) "$verb grid $number." else "Could not tap grid $number."
        }

        val target = _visibleButtons.value.firstOrNull { it.index == number }
            ?: return false to "Number $number not on screen."
        if (target.isPassword) return false to "Blocked. Password fields are protected."
        hideOverlays()
        val ok = dispatchTapAt(
            target.bounds.exactCenterX(),
            target.bounds.exactCenterY(),
            durationMs = if (longPress) 700L else 60L
        )
        val verb = if (longPress) "Long pressed" else "Tapped"
        return ok to if (ok) "$verb ${target.label}." else "Could not tap ${target.label}."
    }

    /**
     * Finds and opens ANYTHING written on the screen — clickable buttons, Settings rows,
     * chat titles, links, cards, or plain text labels — by exact, starts-with, contains, or word match.
     */
    fun tapByWords(spokenLabel: String, longPress: Boolean = false): Pair<Boolean, String> {
        val root = rootInActiveWindow ?: return false to "No active screen."
        if (SafetyRunner.isBankingPackage(root.packageName?.toString())) {
            return false to "Blocked. Banking app is protected."
        }

        val query = spokenLabel.trim().lowercase()
        if (query.isBlank()) return false to "Nothing to tap."

        // 1. First search ALL visible text/description nodes across the entire screen (not just clickable ones)
        val allTextNodes = mutableListOf<Pair<String, AccessibilityNodeInfo>>()
        collectAllTextNodes(root, allTextNodes)

        val queryTokens = query.split(Regex("\\s+")).filter { it.length >= 2 }
        val matchedPair = allTextNodes.firstOrNull { (txt, _) -> txt.equals(query, ignoreCase = true) }
            ?: allTextNodes.firstOrNull { (txt, _) -> txt.lowercase().startsWith(query) }
            ?: allTextNodes.firstOrNull { (txt, _) -> txt.lowercase().contains(query) || query.contains(txt.lowercase()) }
            ?: if (queryTokens.isNotEmpty()) {
                allTextNodes.firstOrNull { (txt, _) ->
                    val low = txt.lowercase()
                    queryTokens.all { tok -> low.contains(tok) }
                }
            } else null

        if (matchedPair != null) {
            val (label, node) = matchedPair
            if (node.isPassword) return false to "Blocked. Password fields are protected."
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            var clicked = false
            var cur: AccessibilityNodeInfo? = node
            while (cur != null && !clicked) {
                if (longPress && cur.isLongClickable) {
                    clicked = cur.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
                } else if (!longPress && cur.isClickable) {
                    clicked = cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
                cur = cur.parent
            }
            if (!clicked && bounds.width() > 4 && bounds.height() > 4) {
                clicked = dispatchTapAt(
                    bounds.exactCenterX(),
                    bounds.exactCenterY(),
                    durationMs = if (longPress) 700L else 60L
                )
            }
            val verb = if (longPress) "Held" else "Opened"
            return if (clicked) true to "$verb ${label.take(36)}." else false to "Could not open $spokenLabel."
        }

        // 2. Fallback to cached clickable button nodes
        val nodes = refreshScreenNodes()
        val match = nodes.firstOrNull { it.label.equals(query, ignoreCase = true) }
            ?: nodes.firstOrNull { it.label.lowercase().contains(query) || query.contains(it.label.lowercase()) }
            ?: return false to "Not on screen: $spokenLabel."

        if (match.isPassword) return false to "Blocked. Password fields are protected."
        val clicked = dispatchTapAt(
            match.bounds.exactCenterX(),
            match.bounds.exactCenterY(),
            durationMs = if (longPress) 700L else 60L
        )
        val verb = if (longPress) "Held" else "Opened"
        return if (clicked) true to "$verb ${match.label}." else false to "Could not open ${match.label}."
    }

    private fun collectAllTextNodes(
        node: AccessibilityNodeInfo,
        out: MutableList<Pair<String, AccessibilityNodeInfo>>
    ) {
        if (out.size >= 160 || !node.isVisibleToUser) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() > 4 && rect.height() > 4 && rect.bottom > 0) {
            val txt = node.text?.toString()?.trim().takeUnless { it.isNullOrBlank() }
                ?: node.contentDescription?.toString()?.trim().takeUnless { it.isNullOrBlank() }
            if (txt != null) {
                out.add(txt to node)
            }
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectAllTextNodes(it, out) }
        }
    }

    // v3 Phase 2 fix #17: type into the focused box (address bar, search
    // box, form) in Chrome or any app, by voice, no hands.
    fun typeIntoFocused(text: String): Pair<Boolean, String> {
        val root = rootInActiveWindow ?: return false to "No active screen."
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false to "Tap a text box first, then say type."
        val args = android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) true to "Typed \"$text\"." else false to "That box would not take text."
    }

    // v3 fix #37 — floating mic-only voice typing (Wispr Flow style): APPEND
    // spoken words to the focused box instead of replacing it. ACTION_SET_TEXT
    // always replaces the whole field, so dictation reads the current text
    // first and rewrites field = old text + spoken text. Same mechanism the
    // orb's "type" command already uses (typeIntoFocused above) — this one
    // just appends, so every dictated phrase lands after the last word.
    // Refuses password fields and banking apps, like performFocusedTextEdit.
    fun appendIntoFocused(text: String): Pair<Boolean, String> {
        val root = rootInActiveWindow ?: return false to "No active screen."
        if (SafetyRunner.isBankingPackage(root.packageName?.toString())) {
            return false to "Blocked. Banking app is protected."
        }
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return false to "Tap a text box first, then speak."
        if (focused.isPassword) return false to "Blocked on password fields."
        val spoken = text.trim()
        if (spoken.isEmpty()) return false to "Nothing heard."
        val current = focused.text?.toString().orEmpty()
        val combined = when {
            current.isEmpty() -> spoken
            current.endsWith(' ') || current.endsWith('\n') -> current + spoken
            else -> "$current $spoken"
        }
        val args = android.os.Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, combined)
        }
        val ok = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) true to "Typed." else false to "That box would not take text."
    }

    /**
     * v3 Phase 3 fix #35 — ROOT CAUSE of "go down does nothing":
     * the old code took the FIRST scrollable node in tree order and called
     * ACTION_SCROLL_FORWARD on it. In most apps that first node is NOT the
     * main feed — it is a horizontal carousel / tab strip, or Chrome's
     * WebView, which reports isScrollable and returns TRUE from the action
     * while the page visibly never moves. Because it returned true, the
     * swipe-gesture fallback never ran. "Go left" and "go back" worked
     * because they never touch node actions — they use dispatchGesture /
     * global actions directly.
     *
     * New order, every step verified by whether the visible text actually
     * changed: (1) a real swipe gesture first (what Voice Access does, and
     * what already works for left/right); (2) if the page did not move,
     * ACTION_SCROLL_FORWARD/BACKWARD on EVERY scrollable node, biggest
     * vertical scroller first; (3) a second swipe at a different x, in case
     * a centre carousel swallowed the first one. Runs on the caller's
     * background thread (executor runs on Dispatchers.Default), never Main.
     */
    fun scrollScreen(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        if (SafetyRunner.isBankingPackage(root.packageName?.toString())) return false

        val before = visibleTextFingerprint()
        if (swipeVertical(forward, xFraction = 0.5f) && screenMoved(before)) return true
        if (screenMoved(before)) return true

        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        for (node in findScrollableNodes(root)) {
            runCatching { node.performAction(action) }
            Thread.sleep(260L)
            if (screenMoved(before)) return true
        }

        if (swipeVertical(forward, xFraction = 0.25f) && screenMoved(before)) return true
        return screenMoved(before)
    }

    /** Scrolls to the top by repeating "up" until the screen stops moving. */
    fun scrollToTop(): Boolean {
        val root = rootInActiveWindow ?: return false
        if (SafetyRunner.isBankingPackage(root.packageName?.toString())) return false
        var movedAtLeastOnce = false
        repeat(8) {
            val before = visibleTextFingerprint()
            if (!scrollScreen(forward = false)) return movedAtLeastOnce
            if (!screenMoved(before)) return movedAtLeastOnce
            movedAtLeastOnce = true
        }
        return movedAtLeastOnce
    }

    private fun swipeVertical(forward: Boolean, xFraction: Float): Boolean {
        val metrics = resources.displayMetrics
        val cx = metrics.widthPixels * xFraction
        val startY = if (forward) metrics.heightPixels * 0.75f else metrics.heightPixels * 0.25f
        val endY = if (forward) metrics.heightPixels * 0.25f else metrics.heightPixels * 0.75f
        val path = Path().apply { moveTo(cx, startY); lineTo(cx, endY) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 380L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /** Hash of the first visible texts on screen — used to tell if a scroll moved anything. */
    private fun visibleTextFingerprint(): Int {
        val root = rootInActiveWindow ?: return 0
        val sb = StringBuilder()
        collectVisibleTexts(root, sb, 0)
        return sb.toString().hashCode()
    }

    private fun collectVisibleTexts(node: AccessibilityNodeInfo, sb: StringBuilder, depth: Int) {
        if (sb.length > 4000 || depth > 8 || !node.isVisibleToUser) return
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { sb.append(it).append('|') }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectVisibleTexts(it, sb, depth + 1) }
        }
    }

    private fun screenMoved(beforeFingerprint: Int): Boolean {
        Thread.sleep(320L)
        return visibleTextFingerprint() != beforeFingerprint
    }

    /** The next editable text box after `focused`, in screen order, if any. */
    private fun findNextEditableField(
        root: AccessibilityNodeInfo,
        focused: AccessibilityNodeInfo
    ): AccessibilityNodeInfo? {
        val fields = mutableListOf<AccessibilityNodeInfo>()
        collectEditableFields(root, fields)
        val focusedBounds = Rect()
        focused.getBoundsInScreen(focusedBounds)
        return fields.firstOrNull { node ->
            if (node == focused) return@firstOrNull false
            val r = Rect()
            node.getBoundsInScreen(r)
            r.top > focusedBounds.top || (r.top == focusedBounds.top && r.left > focusedBounds.left)
        }
    }

    private fun collectEditableFields(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        if (node.isEditable && node.isVisibleToUser && !node.isPassword) out.add(node)
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectEditableFields(it, out) }
        }
    }

    /** All scrollable nodes, biggest vertical scroller first (feeds/lists/WebView before carousels). */
    private fun findScrollableNodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val found = mutableListOf<AccessibilityNodeInfo>()
        collectScrollableNodes(root, found)
        return found.sortedWith(
            compareByDescending<AccessibilityNodeInfo> { node ->
                val r = Rect()
                node.getBoundsInScreen(r)
                r.width() * r.height()
            }.thenByDescending { node ->
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.height() >= r.width()) 1 else 0
            }
        )
    }

    private fun collectScrollableNodes(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        if (node.isScrollable) out.add(node)
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectScrollableNodes(it, out) }
        }
    }

    fun swipeHorizontal(swipeLeft: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        if (SafetyRunner.isBankingPackage(root.packageName?.toString())) return false
        val metrics = resources.displayMetrics
        val cy = metrics.heightPixels / 2f
        val startX = if (swipeLeft) metrics.widthPixels * 0.80f else metrics.widthPixels * 0.20f
        val endX = if (swipeLeft) metrics.widthPixels * 0.20f else metrics.widthPixels * 0.80f
        val path = Path().apply { moveTo(startX, cy); lineTo(endX, cy) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 260L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun goBackAction(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun goHomeAction(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun openRecentsAction(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun openNotificationsAction(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    fun openQuickSettingsAction(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)

    fun takeScreenshotAction(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        } else false
    }

    fun openPowerMenuAction(): Boolean = performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)

    fun lockPhoneAction(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } else false
    }

    fun performFocusedTextEdit(actionKind: String): Pair<Boolean, String> {
        val root = rootInActiveWindow ?: return false to "No active screen."
        if (SafetyRunner.isBankingPackage(root.packageName?.toString())) {
            return false to "Blocked. Banking app is protected."
        }
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return false to "Tap a text box first."
        if (focused.isPassword) return false to "Blocked on password fields."

        return when (actionKind) {
            // v3 Phase 3 fix #34 — voice editing in any app: delete the last
            // word / all text by rewriting the focused box, and jump to the
            // next editable box by voice.
            "delete_word" -> {
                val text = focused.text?.toString().orEmpty()
                val trimmed = text.trimEnd()
                if (trimmed.isEmpty()) return false to "Nothing to delete."
                val lastSpace = trimmed.lastIndexOfAny(charArrayOf(' ', '\n'))
                val kept = if (lastSpace >= 0) trimmed.substring(0, lastSpace) else ""
                val args = android.os.Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, kept)
                }
                val ok = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                ok to if (ok) "Deleted last word." else "Could not delete here."
            }
            // v3 Phase 4 fix #60 — delete ONE letter (like pressing
            // backspace once). "delete word" already existed; this is the
            // single-letter option Rio asked for.
            // Gemini review fix — never delete from a placeholder hint, and
            // never split an emoji in half: drop one whole code point.
            "delete_letter" -> {
                if (focused.isShowingHintText) return false to "Nothing to delete."
                val text = focused.text?.toString().orEmpty()
                if (text.isEmpty()) return false to "Nothing to delete."
                val cutAt = text.offsetByCodePoints(text.length, -1)
                val kept = text.substring(0, cutAt)
                val args = android.os.Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, kept)
                }
                val ok = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                ok to if (ok) "Deleted one letter." else "Could not delete here."
            }
            "delete_all" -> {
                val args = android.os.Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
                }
                val ok = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                ok to if (ok) "Cleared text." else "Could not clear here."
            }
            "next_field" -> {
                val next = findNextEditableField(root, focused)
                if (next == null) return false to "No next box on this screen."
                val ok = next.performAction(AccessibilityNodeInfo.ACTION_FOCUS) ||
                    next.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                ok to if (ok) "Moved to the next box." else "Could not move to the next box."
            }
            "select_all" -> {
                val len = focused.text?.length ?: 0
                val args = android.os.Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len)
                }
                val ok = focused.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args)
                ok to if (ok) "Selected all text." else "Could not select all."
            }
            "copy" -> {
                val ok = focused.performAction(AccessibilityNodeInfo.ACTION_COPY)
                ok to if (ok) "Copied text." else "Select text to copy first."
            }
            "paste" -> {
                val ok = focused.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                ok to if (ok) "Pasted clipboard." else "Could not paste here."
            }
            else -> false to "Unknown edit action."
        }
    }

    private fun dispatchTapAt(x: Float, y: Float, durationMs: Long = 60L): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun traverseButtons(node: AccessibilityNodeInfo, out: MutableList<ScreenButtonNode>, fp: StringBuilder) {
        if (out.size >= 40) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val rawLabel = node.text?.toString()?.trim().takeUnless { it.isNullOrBlank() }
            ?: node.contentDescription?.toString()?.trim().takeUnless { it.isNullOrBlank() }
            ?: if (node.isClickable) findFirstDescendantText(node) else null
            ?: if (node.isClickable && rect.width() > 32 && rect.height() > 32) {
                node.className?.toString()?.substringAfterLast('.') ?: "Button"
            } else null

        if (rawLabel != null) fp.append(rawLabel).append('|')

        if ((node.isClickable || node.isCheckable) && rawLabel != null && rect.width() > 24 && rect.height() > 24 && rect.top >= 0) {
            out.add(
                ScreenButtonNode(
                    index = out.size + 1,
                    label = if (node.isPassword) "[Password]" else rawLabel.take(48),
                    bounds = rect,
                    clickable = true,
                    isPassword = node.isPassword
                )
            )
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { traverseButtons(it, out, fp) }
        }
    }

    private fun findFirstDescendantText(node: AccessibilityNodeInfo, depth: Int = 0): String? {
        if (depth > 3) return null
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val txt = child.text?.toString()?.trim().takeUnless { it.isNullOrBlank() }
                ?: child.contentDescription?.toString()?.trim().takeUnless { it.isNullOrBlank() }
            if (txt != null) return txt
            findFirstDescendantText(child, depth + 1)?.let { return it }
        }
        return null
    }

    private fun traverseReadableText(node: AccessibilityNodeInfo, out: LinkedHashSet<String>) {
        if (out.size >= 60 || node.isPassword) return
        val txt = node.text?.toString()?.trim()
        if (!txt.isNullOrBlank()) out.add(txt)
        else node.contentDescription?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { traverseReadableText(it, out) }
        }
    }

    private fun findNodeByBounds(node: AccessibilityNodeInfo, target: Rect): AccessibilityNodeInfo? {
        val r = Rect()
        node.getBoundsInScreen(r)
        if (r == target) return node
        for (i in 0 until node.childCount) {
            val found = node.getChild(i)?.let { findNodeByBounds(it, target) }
            if (found != null) return found
        }
        return null
    }

    private fun attachOrUpdateOverlay(mode: OverlayGuideMode, buttons: List<ScreenButtonNode>, gridRegion: RectF?) {
        // WindowManager addView must run on the main thread; command execution
        // now runs on Dispatchers.Default (v3 fix #1).
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { attachOrUpdateOverlay(mode, buttons, gridRegion) }
            return
        }
        val wm = windowManager ?: return
        val existing = guideOverlayView
        if (existing != null) {
            existing.setMode(mode, buttons, gridRegion)
            return
        }
        val overlay = GuideOverlayCanvasView(this).apply { setMode(mode, buttons, gridRegion) }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        runCatching {
            wm.addView(overlay, params)
            guideOverlayView = overlay
        }
    }

    private class GuideOverlayCanvasView(context: Context) : View(context) {
        private var mode: OverlayGuideMode = OverlayGuideMode.NONE
        private var buttons: List<ScreenButtonNode> = emptyList()
        private var gridRegion: RectF? = null

        // v3 Phase 3 fix #36: draw the badges/grid ONCE into a cached bitmap
        // when the content changes, and just blit that bitmap in onDraw.
        // Before, every screen event triggered a full redraw (dozens of
        // round-rects + text draws per frame) — that is the stutter.
        private var cachedBitmap: Bitmap? = null
        private var cachedKey: Int = 0
        private var lastInvalidatedAtMs: Long = 0L

        private fun contentKey(): Int {
            var h = mode.hashCode()
            h = 31 * h + buttons.hashCode()
            h = 31 * h + (gridRegion?.hashCode() ?: 0)
            h = 31 * h + width
            h = 31 * h + height
            return h
        }

        private fun rebuildCacheIfNeeded() {
            val key = contentKey()
            if (key == cachedKey && cachedBitmap != null) return
            cachedKey = key
            cachedBitmap?.recycle()
            cachedBitmap = null
            if (mode == OverlayGuideMode.NONE || width <= 0 || height <= 0) return
            runCatching {
                val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                drawOverlay(Canvas(bmp))
                cachedBitmap = bmp
            }
        }

        /** Throttled redraw: at most one invalidate per ~150 ms, and never for identical content. */
        private fun requestOverlayRedraw() {
            val now = System.currentTimeMillis()
            if (now - lastInvalidatedAtMs < 150L) {
                postDelayed({ requestOverlayRedraw() }, 160L)
                return
            }
            lastInvalidatedAtMs = now
            cachedKey = 0
            postInvalidate()
        }

        private val scrimPaint = Paint().apply {
            color = Color.parseColor("#40070D1D")
            style = Paint.Style.FILL
        }
        private val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E6DB2777")
            style = Paint.Style.FILL
        }
        private val badgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F9A8D4")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        private val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 36f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        private val gridLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CC60A5FA")
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        private val gridNumber = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 64f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }

        fun setMode(newMode: OverlayGuideMode, newButtons: List<ScreenButtonNode>, region: RectF?) {
            if (mode == newMode && buttons == newButtons && gridRegion == region) return
            mode = newMode
            buttons = newButtons
            gridRegion = region
            requestOverlayRedraw()
        }

        fun updateNumbers(newButtons: List<ScreenButtonNode>) {
            // Identical button list = no redraw at all (the old code redrew
            // on every screen event even when nothing had changed).
            if (buttons == newButtons) return
            buttons = newButtons
            requestOverlayRedraw()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            rebuildCacheIfNeeded()
            cachedBitmap?.let { canvas.drawBitmap(it, 0f, 0f, null); return }
            drawOverlay(canvas)
        }

        private fun drawOverlay(canvas: Canvas) {
            when (mode) {
                OverlayGuideMode.NUMBERS -> {
                    for (btn in buttons) {
                        val cx = btn.bounds.left.toFloat().coerceIn(36f, width - 36f)
                        val cy = btn.bounds.top.toFloat().coerceIn(48f, height - 36f)
                        val rect = RectF(cx - 28f, cy - 28f, cx + 28f, cy + 28f)
                        canvas.drawRoundRect(rect, 14f, 14f, badgeBg)
                        canvas.drawRoundRect(rect, 14f, 14f, badgeBorder)
                        canvas.drawText(btn.index.toString(), cx, cy + 12f, badgeText)
                    }
                }
                OverlayGuideMode.GRID -> {
                    val region = gridRegion ?: RectF(0f, 0f, width.toFloat(), height.toFloat())
                    canvas.drawRect(region, scrimPaint)
                    canvas.drawRect(region, gridLine)
                    val cellW = region.width() / 3f
                    val cellH = region.height() / 3f
                    val pillRadius = minOf(cellW, cellH).coerceIn(44f, 96f) * 0.38f
                    gridNumber.textSize = (pillRadius * 1.25f).coerceIn(28f, 64f)

                    for (i in 1..2) {
                        canvas.drawLine(region.left + cellW * i, region.top, region.left + cellW * i, region.bottom, gridLine)
                        canvas.drawLine(region.left, region.top + cellH * i, region.right, region.top + cellH * i, gridLine)
                    }
                    for (row in 0..2) {
                        for (col in 0..2) {
                            val num = row * 3 + col + 1
                            val cx = region.left + cellW * col + cellW / 2f
                            val cy = region.top + cellH * row + cellH / 2f
                            val pill = RectF(cx - pillRadius, cy - pillRadius, cx + pillRadius, cy + pillRadius)
                            canvas.drawRoundRect(pill, pillRadius * 0.45f, pillRadius * 0.45f, badgeBg)
                            canvas.drawRoundRect(pill, pillRadius * 0.45f, pillRadius * 0.45f, badgeBorder)
                            canvas.drawText(num.toString(), cx, cy + gridNumber.textSize * 0.36f, gridNumber)
                        }
                    }
                }
                OverlayGuideMode.NONE -> Unit
            }
        }
    }
}
