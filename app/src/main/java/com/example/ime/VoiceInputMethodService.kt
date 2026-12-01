package com.example.ime

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.example.voice.SharedSpeechRecognition
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.accessibility.VoicePilotAccessibilityService
import com.example.data.VoicePilotPreferences
import com.example.firebase.VoicePilotAiBrain
import com.example.voice.EnglishGrammarFixer
import com.example.voice.GrammarFixResult
import com.example.voice.OfflineKeyboardDictionary
import com.example.voice.SentenceMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

private enum class KeyboardPanelMode { QWERTY, SYMBOLS_1, SYMBOLS_2, VOICE_STUDIO, EMOJI, CLIPBOARD }
private enum class ShiftState { OFF, ONCE, CAPS_LOCK }

/**
 * VoicePilot Pro All-in-One English Keyboard (InputMethodService):
 * - Strictly English (en-US) voice typing with 100% offline grammar repair & Sentence Modes
 * - v3 Pink Rose QWERTY: numbers ON the letter keys (Q=1..P=0, long-press = number),
 *   pink 54dp Voice button right of the space bar, long-press SEND shrinks the
 *   keyboard + shows the options menu (Auto Translate, Grammar Fix, Perfect
 *   English, GIF, Settings, Clipboard, Voice). No separate number row.
 * - Spacebar cursor trackpad (drag finger on spacebar to move cursor)
 * - Swipe-left or long-press Backspace to delete whole words
 * - v3 Phase 4 fix #58: NO Voice Access buttons on the keyboard any more
 *   (no Grid, no Numbers pills) — the keyboard stays smooth and focused on
 *   typing + grammar. Grid/Numbers still work by VOICE ("show grid").
 * - Offline 8-word suggestion strip, Emoji Picker, Clipboard History, Incognito Mode, 3 Premium Themes
 */
class VoiceInputMethodService : InputMethodService() {

    private val imeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var grammarFixEnabled = true
    private var autoCapitalizeEnabled = false
    private var incognitoMode = false
    private var hapticsEnabled = true
    private var isPasswordField = false
    // v4.1 (#71): start in SMALL letters — Rio chooses capitals with the
    // shift key or the Aa pill; the keyboard never forces big letters.
    private var shiftState = ShiftState.OFF
    private var lastShiftTapMs = 0L

    private var panelMode = KeyboardPanelMode.QWERTY
    private var themeStyle = KeyboardThemeStyle.COBALT_GLASS
    private var sentenceMode = SentenceMode.NATURAL
    private var autoTranslateEnabled = false

    // v3 long-press SEND: keyboard shrinks to one side + options menu appears.
    private var isKeyboardShrunk = false
    private var showSendOptions = false
    private var shrinkHandleView: TextView? = null
    private var sendOptionsView: View? = null

    private var lastCommittedFixed: String? = null
    private var lastCommittedRaw: String? = null
    private var liveVoicePreview: String = ""

    private var rootView: LinearLayout? = null
    private var toolbarContainer: LinearLayout? = null
    private var statusText: TextView? = null
    private var suggestionsContainer: LinearLayout? = null
    private var panelContainer: FrameLayout? = null
    private var voiceMicButton: ImageButton? = null
    private var voicePreviewView: TextView? = null

    private var clipboardListener: ClipboardManager.OnPrimaryClipChangedListener? = null
    private var backspaceRepeatRunnable: Runnable? = null

    // v3 Phase 3 fix #32: suggestion strip is only rebuilt when the word
    // being typed actually changed; mic-scale updates are throttled.
    private var lastSuggestionPrefix: String? = null
    private var lastSuggestionPrevWord: String? = null
    private var lastMicScaleMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        registerClipboardObserver()
    }

    override fun onCreateInputView(): View {
        val view = layoutInflater.inflate(R.layout.view_voice_keyboard, null) as LinearLayout
        rootView = view
        toolbarContainer = view.findViewById(R.id.kb_toolbar_container)
        statusText = view.findViewById(R.id.kb_status_text)
        suggestionsContainer = view.findViewById(R.id.kb_suggestions_container)
        panelContainer = view.findViewById(R.id.kb_panel_container)

        // v3 long-press SEND: wrap the keyboard in a horizontal row so it can
        // shrink to one side, with a › handle on the other side to expand back.
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        shrinkHandleView = TextView(this).apply {
            text = "›"
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#DB2777"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener { triggerHaptic(); expandKeyboard() }
            visibility = View.GONE
        }
        wrapper.addView(shrinkHandleView)
        wrapper.addView(view)

        syncPreferencesAndRender()
        return wrapper
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val variation = (info?.inputType ?: 0) and InputType.TYPE_MASK_VARIATION
        isPasswordField = variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD

        if (isPasswordField) {
            stopVoiceInput()
            if (panelMode == KeyboardPanelMode.VOICE_STUDIO) panelMode = KeyboardPanelMode.QWERTY
            statusText?.text = "Password field — voice locked"
            suggestionsContainer?.removeAllViews()
        } else {
            updateAutoCapitalizeState()
        }
        syncPreferencesAndRender()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        stopVoiceInput()
        stopBackspaceRepeat()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopVoiceInput()
        stopBackspaceRepeat()
        unregisterClipboardObserver()
        imeScope.cancel()
    }

    private fun syncPreferencesAndRender() {
        imeScope.launch {
            val prefs = VoicePilotPreferences(applicationContext).getSnapshot()
            grammarFixEnabled = prefs.grammarFixEnabled
            autoCapitalizeEnabled = prefs.autoCapitalizeEnabled
            incognitoMode = prefs.incognitoKeyboard
            themeStyle = KeyboardThemeStyle.fromId(prefs.keyboardTheme)
            sentenceMode = SentenceMode.fromId(prefs.keyboardSentenceMode)
            hapticsEnabled = prefs.keyboardHapticsEnabled
            autoTranslateEnabled = prefs.autoTranslateEnabled
            renderAll()
        }
    }

    private fun renderAll() {
        val root = rootView ?: return
        // v3 Pink Rose background is a vertical gradient (#f6c9cf → #f3bcc7);
        // other themes use their flat background colour.
        if (themeStyle == KeyboardThemeStyle.PINK_ROSE) {
            root.background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#F6C9CF"), Color.parseColor("#F3BCC7"))
            )
        } else {
            root.setBackgroundColor(themeStyle.bgColor)
        }
        statusText?.setTextColor(themeStyle.mutedTextColor)
        if (!isPasswordField && !isListening) {
            statusText?.text = "EN • ${sentenceMode.shortLabel}"
        }
        renderToolbar()
        renderActivePanel()
        refreshSuggestions()
        applyShrinkState()
        renderSendOptionsRow()
    }

    /** v3 long-press SEND: narrow the keyboard to one side + show the › handle. */
    private fun applyShrinkState() {
        val view = rootView ?: return
        val screenW = resources.displayMetrics.widthPixels
        view.layoutParams = LinearLayout.LayoutParams(
            if (isKeyboardShrunk) (screenW * 0.78).toInt()
            else LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        shrinkHandleView?.visibility = if (isKeyboardShrunk) View.VISIBLE else View.GONE
        view.requestLayout()
    }

    /** v3 long-press SEND: expand back to full width and hide the options menu. */
    private fun expandKeyboard() {
        isKeyboardShrunk = false
        showSendOptions = false
        renderAll()
    }

    /** v3 long-press SEND: the options menu appears ONLY here — never on the keyboard itself. */
    private fun onSendLongPress() {
        isKeyboardShrunk = true
        showSendOptions = true
        renderAll()
    }

    private fun renderSendOptionsRow() {
        val root = rootView ?: return
        sendOptionsView?.let { root.removeView(it) }
        sendOptionsView = null
        if (!showSendOptions) return
        val density = resources.displayMetrics.density
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                KeyboardUiFactory.dp(density, 4f),
                KeyboardUiFactory.dp(density, 2f),
                KeyboardUiFactory.dp(density, 4f),
                KeyboardUiFactory.dp(density, 6f)
            )
        }
        val scroll = android.widget.HorizontalScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            isHorizontalScrollBarEnabled = false
        }
        val pills = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun addPill(label: String, active: Boolean = false, onClick: () -> Unit) {
            pills.addView(
                KeyboardUiFactory.createToolbarPill(
                    context = this,
                    theme = themeStyle,
                    density = density,
                    label = label,
                    active = active
                ) { triggerHaptic(); onClick() }
            )
        }
        addPill("✕ Close") { expandKeyboard() }
        addPill(if (autoTranslateEnabled) "Auto Translate: ON" else "Auto Translate: OFF", active = autoTranslateEnabled) {
            autoTranslateEnabled = !autoTranslateEnabled
            statusText?.text = if (autoTranslateEnabled) "Auto Translate ON" else "Auto Translate OFF"
            imeScope.launch { VoicePilotPreferences(applicationContext).setAutoTranslateEnabled(autoTranslateEnabled) }
            renderSendOptionsRow()
        }
        addPill(if (grammarFixEnabled) "Auto Grammar Fix: ON" else "Auto Grammar Fix: OFF", active = grammarFixEnabled) {
            grammarFixEnabled = !grammarFixEnabled
            statusText?.text = if (grammarFixEnabled) "Offline Grammar Fix ON" else "Grammar Fix OFF"
            imeScope.launch { VoicePilotPreferences(applicationContext).setGrammarFixEnabled(grammarFixEnabled) }
            renderSendOptionsRow()
        }
        addPill("Perfect English", active = sentenceMode == SentenceMode.PROFESSIONAL) {
            sentenceMode = SentenceMode.PROFESSIONAL
            statusText?.text = "Perfect English mode"
            imeScope.launch { VoicePilotPreferences(applicationContext).setKeyboardSentenceMode(sentenceMode.id) }
            renderToolbar()
            renderSendOptionsRow()
        }
        addPill("GIF") {
            showSendOptions = false
            isKeyboardShrunk = false
            panelMode = KeyboardPanelMode.EMOJI
            renderAll()
        }
        addPill("Settings") {
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
        addPill("Clipboard") {
            showSendOptions = false
            isKeyboardShrunk = false
            panelMode = KeyboardPanelMode.CLIPBOARD
            renderAll()
        }
        addPill("Voice") {
            showSendOptions = false
            isKeyboardShrunk = false
            panelMode = KeyboardPanelMode.VOICE_STUDIO
            renderAll()
            startEnglishVoiceInput()
        }
        scroll.addView(pills)
        row.addView(scroll)
        // The options row sits above the keyboard panel, below the suggestion strip.
        root.addView(row, 2)
        sendOptionsView = row
    }

    private fun renderToolbar() {
        val bar = toolbarContainer ?: return
        val density = resources.displayMetrics.density
        bar.removeAllViews()

        // 1. Hero English Voice Toggle
        bar.addView(
            KeyboardUiFactory.createToolbarPill(
                context = this,
                theme = themeStyle,
                density = density,
                label = if (isListening) "● Stop Mic" else "🎤 Voice EN",
                active = isListening || panelMode == KeyboardPanelMode.VOICE_STUDIO,
                activeColor = if (isListening) themeStyle.listeningBgColor else themeStyle.accentBgColor
            ) {
                triggerHaptic()
                if (isPasswordField) {
                    statusText?.text = "Voice disabled on password fields"
                } else if (panelMode == KeyboardPanelMode.VOICE_STUDIO && isListening) {
                    stopVoiceInput()
                } else {
                    panelMode = KeyboardPanelMode.VOICE_STUDIO
                    renderAll()
                    startEnglishVoiceInput()
                }
            }
        )

        // 2. Offline Sentence Mode Switcher (Natural / Pro / Friendly / Short / Polite)
        bar.addView(
            KeyboardUiFactory.createToolbarPill(
                context = this,
                theme = themeStyle,
                density = density,
                label = "✨ ${sentenceMode.shortLabel}",
                active = sentenceMode != SentenceMode.NATURAL,
                activeColor = themeStyle.mintAccentColor,
                textColorOverride = if (sentenceMode != SentenceMode.NATURAL) Color.parseColor("#042016") else themeStyle.mintAccentColor
            ) {
                triggerHaptic()
                sentenceMode = sentenceMode.next()
                statusText?.text = "Offline mode: ${sentenceMode.displayName}"
                imeScope.launch { VoicePilotPreferences(applicationContext).setKeyboardSentenceMode(sentenceMode.id) }
                renderToolbar()
            }
        )

        // 3. Offline Grammar AutoFix toggle
        bar.addView(
            KeyboardUiFactory.createToolbarPill(
                context = this,
                theme = themeStyle,
                density = density,
                label = if (grammarFixEnabled) "Fix ON" else "Fix OFF",
                textColorOverride = if (grammarFixEnabled) themeStyle.mintAccentColor else themeStyle.mutedTextColor
            ) {
                triggerHaptic()
                grammarFixEnabled = !grammarFixEnabled
                statusText?.text = if (grammarFixEnabled) "Offline Grammar Fix ON" else "Grammar Fix OFF"
                imeScope.launch { VoicePilotPreferences(applicationContext).setGrammarFixEnabled(grammarFixEnabled) }
                renderToolbar()
            }
        )

        // v4.1 (#71): the capital/small choice, right on the keyboard.
        // "aa" = small letters (default). Tap for "Aa" = capital after
        // ". " / "? " / "! " / new line, like a normal keyboard.
        // The shift key always works too: tap once = one capital,
        // double-tap = CAPS LOCK, tap again = small letters.
        bar.addView(
            KeyboardUiFactory.createToolbarPill(
                context = this,
                theme = themeStyle,
                density = density,
                label = if (autoCapitalizeEnabled) "Aa ON" else "aa OFF",
                textColorOverride = if (autoCapitalizeEnabled) themeStyle.mintAccentColor else themeStyle.mutedTextColor
            ) {
                triggerHaptic()
                autoCapitalizeEnabled = !autoCapitalizeEnabled
                statusText?.text = if (autoCapitalizeEnabled) "Auto Capital ON" else "Small letters — Auto Capital OFF"
                imeScope.launch { VoicePilotPreferences(applicationContext).setAutoCapitalizeEnabled(autoCapitalizeEnabled) }
                if (!autoCapitalizeEnabled && shiftState == ShiftState.ONCE) {
                    shiftState = ShiftState.OFF
                }
                renderToolbar()
                refreshShiftLabels()
            }
        )

        // v3 Final v4.0 — visible delete-one-word button on the QWERTY
        // keyboard, like the voice keyboard has ("⌫ Word"). Before, the
        // only way was a hidden swipe-left on backspace, so Rio could not
        // find it. One tap deletes the last word.
        bar.addView(
            KeyboardUiFactory.createToolbarPill(
                context = this,
                theme = themeStyle,
                density = density,
                label = "⌫ Word",
                textColorOverride = themeStyle.accentTextColor
            ) {
                triggerHaptic()
                deleteLastWord()
                statusText?.text = "Deleted last word"
            }
        )

        // 4. Undo last AutoFix (visible when available)
        if (lastCommittedFixed != null) {
            bar.addView(
                KeyboardUiFactory.createToolbarPill(
                    context = this,
                    theme = themeStyle,
                    density = density,
                    label = "↩ Undo",
                    textColorOverride = themeStyle.accentTextColor
                ) {
                    triggerHaptic()
                    revertLastGrammarFix()
                }
            )
        }

        // 5. Clipboard History drawer
        bar.addView(
            KeyboardUiFactory.createToolbarPill(
                context = this,
                theme = themeStyle,
                density = density,
                label = "📋 Clip",
                active = panelMode == KeyboardPanelMode.CLIPBOARD
            ) {
                triggerHaptic()
                captureCurrentSystemClip()
                panelMode = if (panelMode == KeyboardPanelMode.CLIPBOARD) KeyboardPanelMode.QWERTY else KeyboardPanelMode.CLIPBOARD
                renderAll()
            }
        )

        // 6. Emoji Picker drawer
        bar.addView(
            KeyboardUiFactory.createToolbarPill(
                context = this,
                theme = themeStyle,
                density = density,
                label = "😊",
                active = panelMode == KeyboardPanelMode.EMOJI
            ) {
                triggerHaptic()
                panelMode = if (panelMode == KeyboardPanelMode.EMOJI) KeyboardPanelMode.QWERTY else KeyboardPanelMode.EMOJI
                renderAll()
            }
        )

        // 7. Incognito Mode
        bar.addView(
            KeyboardUiFactory.createToolbarPill(
                context = this,
                theme = themeStyle,
                density = density,
                label = if (incognitoMode) "🕵 ON" else "🕵 Priv",
                textColorOverride = if (incognitoMode) Color.parseColor("#FBBF24") else themeStyle.mutedTextColor
            ) {
                triggerHaptic()
                incognitoMode = !incognitoMode
                statusText?.text = if (incognitoMode) "Incognito ON (no learning)" else "Incognito OFF"
                imeScope.launch { VoicePilotPreferences(applicationContext).setIncognitoKeyboard(incognitoMode) }
                renderToolbar()
            }
        )

        // 10. Theme Cycle (Cobalt Glass / AMOLED / Daylight)
        bar.addView(
            KeyboardUiFactory.createToolbarPill(
                context = this,
                theme = themeStyle,
                density = density,
                label = "🎨 ${themeStyle.displayName.substringBefore(' ')}"
            ) {
                triggerHaptic()
                themeStyle = themeStyle.next()
                statusText?.text = "Theme: ${themeStyle.displayName}"
                imeScope.launch { VoicePilotPreferences(applicationContext).setKeyboardTheme(themeStyle.id) }
                renderAll()
            }
        )
    }

    private fun renderActivePanel() {
        val container = panelContainer ?: return
        val density = resources.displayMetrics.density
        container.removeAllViews()
        voiceMicButton = null
        voicePreviewView = null

        val child: View = when (panelMode) {
            KeyboardPanelMode.QWERTY -> buildQwertyPanel(density)
            KeyboardPanelMode.SYMBOLS_1 -> buildSymbolsPanel(density, pageTwo = false)
            KeyboardPanelMode.SYMBOLS_2 -> buildSymbolsPanel(density, pageTwo = true)
            KeyboardPanelMode.VOICE_STUDIO -> buildVoiceStudioPanel(density)
            KeyboardPanelMode.EMOJI -> KeyboardUiFactory.buildEmojiDrawer(
                context = this,
                theme = themeStyle,
                density = density,
                onPickEmoji = { emoji -> triggerHaptic(); commitRaw(emoji) },
                onBackToText = { panelMode = KeyboardPanelMode.QWERTY; renderAll() }
            )
            KeyboardPanelMode.CLIPBOARD -> KeyboardUiFactory.buildClipboardDrawer(
                context = this,
                theme = themeStyle,
                density = density,
                items = KeyboardClipboardStore.items(),
                onPasteItem = { clip ->
                    triggerHaptic()
                    commitRaw(clip)
                    statusText?.text = "Pasted"
                    panelMode = KeyboardPanelMode.QWERTY
                    renderAll()
                },
                onClearHistory = {
                    KeyboardClipboardStore.clear()
                    renderActivePanel()
                },
                onBackToText = { panelMode = KeyboardPanelMode.QWERTY; renderAll() }
            )
        }
        container.addView(child)
    }

    private fun buildQwertyPanel(density: Float): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // v3 FINAL keyboard: NO separate number row. The numbers live ON the
        // letter keys (Q=1 … P=0, deep pink, top-right corner); long-press a
        // letter key to type its number.
        val numberCorners = mapOf(
            "q" to "1", "w" to "2", "e" to "3", "r" to "4", "t" to "5",
            "y" to "6", "u" to "7", "i" to "8", "o" to "9", "p" to "0"
        )
        val isUpper = shiftState != ShiftState.OFF
        // Row 1: Q..P (with corner numbers)
        root.addView(
            buildCharRow(
                KeyboardLayouts.qwertyRow1, density, heightDp = 48f, textSizeSp = 18f, uppercase = isUpper,
                cornerLabels = numberCorners,
                onLongPressChar = { number -> triggerHaptic(); commitRaw(number) }
            )
        )

        // Row 2: A..L (centered with subtle side inset)
        val row2 = buildCharRow(KeyboardLayouts.qwertyRow2, density, heightDp = 48f, textSizeSp = 18f, uppercase = isUpper)
        val row2Pad = KeyboardUiFactory.dp(density, 14f)
        row2.setPadding(row2Pad, 0, row2Pad, 0)
        root.addView(row2)

        // Row 3: Shift + Z..M + Backspace
        val row3 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = KeyboardUiFactory.dp(density, 5f) }
        }
        val shiftLabel = when (shiftState) {
            ShiftState.OFF -> "⇧"
            ShiftState.ONCE -> "⬆"
            ShiftState.CAPS_LOCK -> "⇪"
        }
        row3.addView(
            KeyboardUiFactory.createKeyButton(
                context = this,
                theme = themeStyle,
                density = density,
                label = shiftLabel,
                weight = 1.45f,
                heightDp = 48f,
                isSpecial = shiftState == ShiftState.OFF,
                isAccent = shiftState != ShiftState.OFF,
                textSizeSp = 17f
            ) {
                triggerHaptic()
                val now = System.currentTimeMillis()
                shiftState = when {
                    shiftState == ShiftState.ONCE && (now - lastShiftTapMs) < 350L -> ShiftState.CAPS_LOCK
                    shiftState == ShiftState.OFF -> ShiftState.ONCE
                    else -> ShiftState.OFF
                }
                lastShiftTapMs = now
                refreshShiftLabels()
            }
        )
        for (ch in KeyboardLayouts.qwertyRow3) {
            val out = if (isUpper) ch.uppercase() else ch
            row3.addView(
                KeyboardUiFactory.createKeyButton(this, themeStyle, density, out, weight = 1f, heightDp = 48f) {
                    // v4.1 (#71): case at tap time, not build time.
                    typeCharacter(if (shiftState != ShiftState.OFF) ch.uppercase() else ch)
                }
            )
        }
        row3.addView(createSmartBackspaceKey(density, weight = 1.45f))
        root.addView(row3)

        // Row 4: ?123 | , | 🎤 | Spacebar Cursor Trackpad | . | Enter/Send
        root.addView(buildBottomControlRow(density, leftModeLabel = "?123") {
            panelMode = KeyboardPanelMode.SYMBOLS_1
            renderAll()
        })
        return root
    }

    private fun buildSymbolsPanel(density: Float, pageTwo: Boolean): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val rows = if (pageTwo) KeyboardLayouts.symbolsPage2 else KeyboardLayouts.symbolsPage1
        root.addView(buildCharRow(rows[0], density, heightDp = 42f, textSizeSp = 16.5f, uppercase = false))
        root.addView(buildCharRow(rows[1], density, heightDp = 44f, textSizeSp = 17f, uppercase = false))

        val row3 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = KeyboardUiFactory.dp(density, 5f) }
        }
        row3.addView(
            KeyboardUiFactory.createKeyButton(
                this, themeStyle, density,
                label = if (pageTwo) "123" else "=\\<",
                weight = 1.4f, heightDp = 44f, isSpecial = true, textSizeSp = 13f
            ) {
                triggerHaptic()
                panelMode = if (pageTwo) KeyboardPanelMode.SYMBOLS_1 else KeyboardPanelMode.SYMBOLS_2
                renderActivePanel()
            }
        )
        for (sym in rows[2]) {
            row3.addView(
                KeyboardUiFactory.createKeyButton(this, themeStyle, density, sym, weight = 1f, heightDp = 44f) {
                    triggerHaptic()
                    commitRaw(sym)
                }
            )
        }
        row3.addView(createSmartBackspaceKey(density, weight = 1.4f))
        root.addView(row3)

        root.addView(buildBottomControlRow(density, leftModeLabel = "ABC") {
            panelMode = KeyboardPanelMode.QWERTY
            renderAll()
        })
        return root
    }

    private fun buildVoiceStudioPanel(density: Float): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(KeyboardUiFactory.dp(density, 8f), KeyboardUiFactory.dp(density, 4f), KeyboardUiFactory.dp(density, 8f), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // Live preview line
        val preview = TextView(this).apply {
            text = liveVoicePreview.ifBlank {
                if (isListening) "Listening in English… speak naturally" else "Tap the mic and speak in English (${sentenceMode.displayName} • Offline Grammar ON)"
            }
            setTextColor(if (isListening) themeStyle.accentTextColor else themeStyle.mutedTextColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(KeyboardUiFactory.dp(density, 8f), KeyboardUiFactory.dp(density, 4f), KeyboardUiFactory.dp(density, 8f), KeyboardUiFactory.dp(density, 10f))
        }
        voicePreviewView = preview
        root.addView(preview)

        // Hero Mic row
        val centerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = KeyboardUiFactory.dp(density, 10f) }
        }

        centerRow.addView(
            KeyboardUiFactory.createKeyButton(this, themeStyle, density, "⌫ Word", weight = 1f, heightDp = 48f, isSpecial = true, textSizeSp = 13f) {
                triggerHaptic(); deleteLastWord()
            }
        )

        val micBtn = ImageButton(this).apply {
            setImageResource(R.drawable.ic_mic_white)
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            val p = KeyboardUiFactory.dp(density, 18f)
            setPadding(p, p, p, p)
            background = themeStyle.roundedDrawable(
                fillColor = if (isListening) themeStyle.listeningBgColor else themeStyle.accentBgColor,
                radiusDp = 42f,
                density = density
            )
            contentDescription = getString(R.string.tap_to_speak)
            layoutParams = LinearLayout.LayoutParams(
                KeyboardUiFactory.dp(density, 78f),
                KeyboardUiFactory.dp(density, 78f)
            ).apply {
                marginStart = KeyboardUiFactory.dp(density, 12f)
                marginEnd = KeyboardUiFactory.dp(density, 12f)
            }
            setOnClickListener {
                triggerHaptic()
                if (isListening) stopVoiceInput() else startEnglishVoiceInput()
            }
        }
        voiceMicButton = micBtn
        centerRow.addView(micBtn)

        centerRow.addView(
            KeyboardUiFactory.createKeyButton(this, themeStyle, density, "Clear", weight = 1f, heightDp = 48f, isSpecial = true, textSizeSp = 13f) {
                triggerHaptic()
                currentInputConnection?.deleteSurroundingText(200, 0)
                statusText?.text = "Cleared"
                refreshSuggestions()
            }
        )
        root.addView(centerRow)

        // Voice quick edits row
        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = KeyboardUiFactory.dp(density, 6f) }
        }
        quickRow.addView(KeyboardUiFactory.createKeyButton(this, themeStyle, density, "⌨ Text", weight = 1.2f, heightDp = 44f, isSpecial = true, textSizeSp = 13f) {
            triggerHaptic(); stopVoiceInput(); panelMode = KeyboardPanelMode.QWERTY; renderAll()
        })
        quickRow.addView(KeyboardUiFactory.createKeyButton(this, themeStyle, density, "New Line", weight = 1.1f, heightDp = 44f, isSpecial = true, textSizeSp = 12f) {
            triggerHaptic(); commitRaw("\n")
        })
        quickRow.addView(KeyboardUiFactory.createKeyButton(this, themeStyle, density, "Del Sent", weight = 1.1f, heightDp = 44f, isSpecial = true, textSizeSp = 12f) {
            triggerHaptic(); deleteLastSentence()
        })
        quickRow.addView(KeyboardUiFactory.createKeyButton(this, themeStyle, density, resolveEnterLabel(), weight = 1.2f, heightDp = 44f, isAccent = true, textSizeSp = 13f) {
            triggerHaptic(); handleEnterAction()
        })
        root.addView(quickRow)
        return root
    }

    private fun buildCharRow(
        chars: List<String>,
        density: Float,
        heightDp: Float,
        textSizeSp: Float,
        uppercase: Boolean,
        cornerLabels: Map<String, String>? = null,
        onLongPressChar: ((String) -> Unit)? = null
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = KeyboardUiFactory.dp(density, 5f) }
        for (raw in chars) {
            val ch = if (uppercase) raw.uppercase() else raw
            if (cornerLabels != null) {
                val corner = cornerLabels[raw]
                addView(
                    KeyboardUiFactory.createLetterKeyButton(
                        context = this@VoiceInputMethodService,
                        theme = themeStyle,
                        density = density,
                        label = ch,
                        cornerLabel = corner,
                        weight = 1f,
                        heightDp = heightDp,
                        textSizeSp = textSizeSp,
                        // v4.1 (#71): case is decided AT TAP TIME from the
                        // live shift state — the old code froze the case when
                        // the row was built, so keys looked small but typed big.
                        onClick = { typeCharacter(if (shiftState != ShiftState.OFF) raw.uppercase() else raw) },
                        onLongPress = if (corner != null && onLongPressChar != null) {
                            { onLongPressChar(corner) }
                        } else null
                    )
                )
            } else {
                addView(
                    KeyboardUiFactory.createKeyButton(
                        context = this@VoiceInputMethodService,
                        theme = themeStyle,
                        density = density,
                        label = ch,
                        weight = 1f,
                        heightDp = heightDp,
                        textSizeSp = textSizeSp
                    ) { typeCharacter(if (shiftState != ShiftState.OFF) raw.uppercase() else raw) }
                )
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildBottomControlRow(
        density: Float,
        leftModeLabel: String,
        onLeftModeClick: () -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // ?123 / ABC
        row.addView(
            KeyboardUiFactory.createKeyButton(this, themeStyle, density, leftModeLabel, weight = 1.25f, heightDp = 48f, isSpecial = true, textSizeSp = 13f) {
                triggerHaptic(); onLeftModeClick()
            }
        )

        // Comma / Next Keyboard on long press
        val commaBtn = KeyboardUiFactory.createKeyButton(this, themeStyle, density, ",", weight = 0.85f, heightDp = 48f, isSpecial = true, textSizeSp = 18f) {
            triggerHaptic(); commitRaw(", ")
        }
        commaBtn.setOnLongClickListener { triggerHaptic(); switchKeyboard(); true }
        row.addView(commaBtn)

        // Spacebar with Cursor Trackpad (drag left/right to move cursor!)
        val spaceBtn = KeyboardUiFactory.createKeyButton(
            this, themeStyle, density, "English  ◀ • ▶", weight = 3.2f, heightDp = 48f, textSizeSp = 12.5f
        ) {}
        spaceBtn.setTextColor(themeStyle.mutedTextColor)
        var lastX = 0f
        var draggedCursor = false
        val stepPx = KeyboardUiFactory.dp(density, 18f).coerceAtLeast(16)
        spaceBtn.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = event.x
                    draggedCursor = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - lastX
                    if (abs(dx) >= stepPx) {
                        val steps = (dx / stepPx).toInt()
                        if (steps != 0) {
                            moveCursor(steps)
                            lastX = event.x
                            draggedCursor = true
                            triggerHaptic()
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!draggedCursor) {
                        triggerHaptic()
                        handleSpacePressed()
                    }
                    true
                }
                else -> false
            }
        }
        row.addView(spaceBtn)

        // v3 FINAL: pink Voice button RIGHT of the space bar (54dp round,
        // pink gradient, white mic + sparkles + "Voice"). The period key is
        // gone from this row (it lives on the symbols panel) — the row is
        // exactly: 123, comma, space, Voice, send.
        row.addView(createPinkVoiceButton(density))

        // Enter / Send / Search — LONG-PRESS shrinks the keyboard to one side
        // and shows the options menu (Auto Translate, Grammar Fix, Perfect
        // English, GIF, Settings, Clipboard, Voice).
        val sendBtn = KeyboardUiFactory.createKeyButton(this, themeStyle, density, resolveEnterLabel(), weight = 1.45f, heightDp = 48f, isAccent = true, textSizeSp = 13f) {
            triggerHaptic(); handleEnterAction()
        }
        sendBtn.setOnLongClickListener { triggerHaptic(); onSendLongPress(); true }
        row.addView(sendBtn)
        return row
    }

    /**
     * v3 FINAL pink voice button (54dp round): pink gradient, white mic,
     * two tiny sparkles, "Voice" under the mic. Sits RIGHT of the space bar.
     * Brighter gradient while listening.
     */
    private fun createPinkVoiceButton(density: Float): View {
        val sizePx = KeyboardUiFactory.dp(density, 54f)
        val gradient = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (isListening) {
                intArrayOf(
                    Color.parseColor("#FDE7F0"),
                    Color.parseColor("#F9A8D4"),
                    Color.parseColor("#F472B6"),
                    Color.parseColor("#EC4899")
                )
            } else {
                intArrayOf(
                    Color.parseColor("#FBCFE8"),
                    Color.parseColor("#F472B6"),
                    Color.parseColor("#EC4899"),
                    Color.parseColor("#DB2777")
                )
            }
        ).apply { shape = GradientDrawable.OVAL }
        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                marginStart = KeyboardUiFactory.dp(density, 2.5f)
                marginEnd = KeyboardUiFactory.dp(density, 2.5f)
            }
            background = gradient
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.tap_to_speak)
            setOnClickListener {
                triggerHaptic()
                if (!isPasswordField) {
                    panelMode = KeyboardPanelMode.VOICE_STUDIO
                    renderAll()
                    startEnglishVoiceInput()
                } else {
                    statusText?.text = "Voice locked on password fields"
                }
            }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        content.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_mic_white)
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(
                KeyboardUiFactory.dp(density, 18f),
                KeyboardUiFactory.dp(density, 18f)
            )
        })
        content.addView(TextView(this).apply {
            text = "Voice"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        frame.addView(content)
        frame.addView(TextView(this).apply {
            text = "✦"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 8f)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                topMargin = KeyboardUiFactory.dp(density, 5f)
                leftMargin = KeyboardUiFactory.dp(density, 6f)
            }
        })
        frame.addView(TextView(this).apply {
            text = "✦"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 7f)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                topMargin = KeyboardUiFactory.dp(density, 8f)
                rightMargin = KeyboardUiFactory.dp(density, 6f)
            }
        })
        return frame
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createSmartBackspaceKey(density: Float, weight: Float): Button {
        val btn = KeyboardUiFactory.createKeyButton(
            this, themeStyle, density, "⌫", weight = weight, heightDp = 48f, isSpecial = true, textSizeSp = 17f
        ) {}
        btn.setTextColor(Color.parseColor("#FCA5A5"))
        var downX = 0f
        var swipedWordDelete = false
        val swipeThreshold = KeyboardUiFactory.dp(density, 38f)

        btn.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    swipedWordDelete = false
                    triggerHaptic()
                    currentInputConnection?.deleteSurroundingText(1, 0)
                    refreshSuggestions()
                    startBackspaceRepeat()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!swipedWordDelete && (downX - event.x) > swipeThreshold) {
                        swipedWordDelete = true
                        stopBackspaceRepeat()
                        triggerHaptic()
                        deleteLastWord()
                        statusText?.text = "Deleted word"
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    stopBackspaceRepeat()
                    updateAutoCapitalizeState()
                    true
                }
                else -> false
            }
        }
        return btn
    }

    private fun startBackspaceRepeat() {
        stopBackspaceRepeat()
        val r = object : Runnable {
            override fun run() {
                currentInputConnection?.deleteSurroundingText(1, 0)
                refreshSuggestions()
                mainHandler.postDelayed(this, 65L)
            }
        }
        backspaceRepeatRunnable = r
        mainHandler.postDelayed(r, 420L)
    }

    private fun stopBackspaceRepeat() {
        backspaceRepeatRunnable?.let { mainHandler.removeCallbacks(it) }
        backspaceRepeatRunnable = null
    }

    private fun moveCursor(delta: Int) {
        val ic = currentInputConnection ?: return
        val keyCode = if (delta > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        repeat(abs(delta).coerceAtMost(8)) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }

    /**
     * v3 Phase 3 fix #32 — the old code rebuilt the ENTIRE keyboard panel
     * (30+ buttons recreated) on every first letter after a sentence start,
     * and again whenever auto-capitalise flipped the shift state. That full
     * rebuild on every tap is the keyboard lag. Now the existing keys are
     * updated in place: single-letter keys just change case, nothing is
     * recreated, no layout pass over a new tree.
     */
    private fun refreshShiftLabels() {
        if (panelMode != KeyboardPanelMode.QWERTY) return
        val isUpper = shiftState != ShiftState.OFF
        val container = panelContainer ?: return
        fun walk(view: View) {
            if (view is Button) {
                val t = view.text?.toString().orEmpty()
                when {
                    t.length == 1 && t[0].isLetter() -> {
                        val wanted = if (isUpper) t.uppercase() else t.lowercase()
                        if (t != wanted) view.text = wanted
                    }
                    t in setOf("⇧", "⬆", "⇪") -> {
                        val wanted = when (shiftState) {
                            ShiftState.OFF -> "⇧"
                            ShiftState.ONCE -> "⬆"
                            ShiftState.CAPS_LOCK -> "⇪"
                        }
                        if (t != wanted) view.text = wanted
                    }
                }
            } else if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) walk(view.getChildAt(i))
            }
        }
        walk(container)
    }

    private fun typeCharacter(ch: String) {
        triggerHaptic()
        currentInputConnection?.commitText(ch, 1)
        if (shiftState == ShiftState.ONCE) {
            shiftState = ShiftState.OFF
            refreshShiftLabels()
        }
        refreshSuggestions()
    }

    private fun handleSpacePressed() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(40, 0)?.toString().orEmpty()
        // Smart offline autocorrect on completed word when grammarFixEnabled & not password
        if (grammarFixEnabled && !isPasswordField && before.isNotEmpty() && !before.last().isWhitespace()) {
            val lastToken = before.substringAfterLast(' ').substringAfterLast('\n')
            if (lastToken.isNotBlank() && lastToken.all { it.isLetter() || it == '\'' }) {
                val fixedWord = EnglishGrammarFixer.fix(lastToken, addEndingPunctuation = false, sentenceMode = SentenceMode.NATURAL).fixed
                val preservedCase = if (lastToken.first().isLowerCase() && fixedWord != "I" && !fixedWord.startsWith("I'")) {
                    fixedWord.replaceFirstChar { it.lowercase() }
                } else fixedWord
                if (preservedCase != lastToken) {
                    ic.deleteSurroundingText(lastToken.length, 0)
                    ic.commitText("$preservedCase ", 1)
                    OfflineKeyboardDictionary.learnWord(preservedCase, incognitoMode)
                    refreshSuggestions()
                    return
                } else {
                    OfflineKeyboardDictionary.learnWord(lastToken, incognitoMode)
                }
            }
        }
        ic.commitText(" ", 1)
        updateAutoCapitalizeState()
        refreshSuggestions()
    }

    private fun updateAutoCapitalizeState() {
        // v4.1 (#71): auto-capitalise only when Rio turned it on (Aa pill).
        if (shiftState == ShiftState.CAPS_LOCK || isPasswordField || !autoCapitalizeEnabled) return
        val before = currentInputConnection?.getTextBeforeCursor(3, 0)?.toString().orEmpty()
        val shouldCap = before.isEmpty() || before.endsWith(". ") || before.endsWith("? ") ||
            before.endsWith("! ") || before.endsWith("\n")
        val next = if (shouldCap) ShiftState.ONCE else ShiftState.OFF
        if (next != shiftState && panelMode == KeyboardPanelMode.QWERTY) {
            shiftState = next
            refreshShiftLabels()
        }
    }

    /**
     * Strictly English (en-US) voice typing with instant 100% offline grammar + Sentence Mode rules.
     */
    private fun startEnglishVoiceInput() {
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            statusText?.text = getString(R.string.kb_need_mic)
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            statusText?.text = "Speech recognition unavailable"
            return
        }
        stopVoiceInput()

        // v3 Final v4.0 — mic arbitration: stop the shared voice-access
        // listener and claim the mic FIRST, so the two never fight.
        // The overlay and live talk stay quiet until dictation stops.
        SharedSpeechRecognition.get(this).stopListening()
        SharedSpeechRecognition.setKeyboardDictating(true)

        val sr = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListening = true
                liveVoicePreview = "Listening in English…"
                statusText?.text = "Listening (EN)…"
                updateVoiceUi()
            }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) {
                // v3 Phase 3 fix #32: mic-level ticks arrive many times a
                // second — throttle the mic scale to ~7/second (transform only).
                val now = System.currentTimeMillis()
                if (now - lastMicScaleMs < 140L) return
                lastMicScaleMs = now
                val scale = (1f + ((rmsdB + 2f) / 34f).coerceIn(0f, 0.16f))
                voiceMicButton?.scaleX = scale
                voiceMicButton?.scaleY = scale
            }
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() {
                isListening = false
                updateVoiceUi()
            }
            override fun onError(error: Int) {
                isListening = false
                liveVoicePreview = "Didn't catch that. Tap mic to speak again."
                statusText?.text = "Tap mic to retry"
                updateVoiceUi()
            }
            override fun onResults(results: Bundle?) {
                isListening = false
                val raw = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                if (raw.isNotEmpty()) commitDictatedEnglish(raw)
                updateVoiceUi()
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (partial.isNotBlank()) {
                    liveVoicePreview = partial
                    voicePreviewView?.text = partial
                    statusText?.text = partial
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        // Strictly English (en-US) for keyboard voice dictation as requested
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "en-US")
            putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        isListening = true
        updateVoiceUi()
        sr.startListening(intent)
    }

    private fun stopVoiceInput() {
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
        isListening = false
        // v3 Final v4.0 — give the mic back: voice access resumes by itself.
        SharedSpeechRecognition.setKeyboardDictating(false)
        updateVoiceUi()
    }

    private fun updateVoiceUi() {
        val density = resources.displayMetrics.density
        voiceMicButton?.background = themeStyle.roundedDrawable(
            fillColor = if (isListening) themeStyle.listeningBgColor else themeStyle.accentBgColor,
            radiusDp = 42f,
            density = density
        )
        voiceMicButton?.scaleX = 1f
        voiceMicButton?.scaleY = 1f
        voicePreviewView?.text = liveVoicePreview.ifBlank {
            if (isListening) "Listening in English…" else "Tap mic to speak in English (${sentenceMode.displayName})"
        }
        renderToolbar()
    }

    // v3 Phase 3 fix #34 — voice commands while dictating, so Rio never has
    // to touch the keyboard mid-sentence. Said out loud, they edit the text
    // instead of being typed as words. "Correct last word" deletes the word
    // and starts listening again so he can re-say it straight away.
    private fun commitDictatedEnglish(rawSpoken: String) {
        val lower = rawSpoken.lowercase().trim()
        when (lower) {
            "delete last word", "erase last word", "delete word", "delete that word" -> {
                deleteLastWord(); statusText?.text = "Deleted last word"; liveVoicePreview = "Deleted last word."; return
            }
            "delete last sentence", "erase last sentence" -> {
                deleteLastSentence(); statusText?.text = "Deleted sentence"; liveVoicePreview = "Deleted last sentence."; return
            }
            "delete letter", "delete last letter", "backspace" -> {
                currentInputConnection?.deleteSurroundingText(1, 0)
                statusText?.text = "Deleted a letter"; liveVoicePreview = "Deleted a letter."; refreshSuggestions(); return
            }
            "correct last word", "fix last word", "correct that", "fix that" -> {
                deleteLastWord()
                statusText?.text = "Say the word again"
                liveVoicePreview = "Say the word again."
                startEnglishVoiceInput()
                return
            }
            "undo", "undo fix" -> {
                revertLastGrammarFix(); return
            }
            "clear all", "delete all", "delete everything", "clear everything" -> {
                currentInputConnection?.deleteSurroundingText(250, 0)
                statusText?.text = "Cleared text"
                liveVoicePreview = "Cleared text."
                refreshSuggestions()
                return
            }
            "new line", "next line" -> {
                commitRaw("\n"); liveVoicePreview = "Inserted new line."; return
            }
            "next field", "next box", "go to next field", "next" -> {
                nextField(); liveVoicePreview = "Moved to the next box."; return
            }
            "stop dictation", "stop listening", "stop voice", "enough", "stop typing" -> {
                stopVoiceInput()
                statusText?.text = "Voice off"
                liveVoicePreview = "Voice off. Tap the mic to speak again."
                return
            }
            "full stop", "period" -> { commitRaw(". "); liveVoicePreview = "."; return }
            "comma" -> { commitRaw(", "); liveVoicePreview = ","; return }
            "question mark" -> { commitRaw("? "); liveVoicePreview = "?"; return }
            "exclamation mark", "exclamation" -> { commitRaw("! "); liveVoicePreview = "!"; return }
            "send", "send it", "press enter" -> {
                handleEnterAction(); liveVoicePreview = "Sent."; return
            }
        }

        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        val needsLeadingSpace = before.isNotEmpty() && !before.last().isWhitespace()

        val result = if (grammarFixEnabled) {
            EnglishGrammarFixer.fix(rawSpoken, addEndingPunctuation = true, sentenceMode = sentenceMode)
        } else {
            GrammarFixResult(rawSpoken, rawSpoken, emptyList())
        }

        if (!incognitoMode && !isPasswordField) {
            result.fixed.split(Regex("\\s+")).forEach { token ->
                OfflineKeyboardDictionary.learnWord(token, incognitoMode = false)
            }
        }

        val prefix = if (needsLeadingSpace) " " else ""
        val committed = prefix + result.fixed
        ic.commitText(committed, 1)

        // v3 Phase 2: Auto Translate actually translates now. When the
        // long-press send menu switch is ON, the dictated text is sent
        // through the AI brain (Urdu -> English by default, or the pair
        // chosen in the Translator section) and the typed text is swapped
        // for the translation. Offline it falls back to the on-device
        // phrase map in the brain.
        if (autoTranslateEnabled) {
            imeScope.launch {
                val snap = VoicePilotPreferences(applicationContext).getSnapshot()
                val translated = runCatching {
                    VoicePilotAiBrain(applicationContext).translateText(
                        result.fixed, snap.translateFrom, snap.translateTo
                    )
                }.getOrNull().orEmpty()
                if (translated.isNotBlank() && !translated.equals(result.fixed, ignoreCase = true) &&
                    !translated.startsWith("Offline:")
                ) {
                    currentInputConnection?.deleteSurroundingText(committed.length, 0)
                    currentInputConnection?.commitText(prefix + translated, 1)
                    liveVoicePreview = translated
                    statusText?.text = "Translated"
                    renderToolbar()
                    refreshSuggestions()
                }
            }
        }

        liveVoicePreview = result.fixed
        // v3 Phase 3 fix #33 — dictated text fades in smoothly (~150 ms,
        // opacity only) instead of appearing instantly flat. The text in the
        // other app's box cannot be animated by a keyboard, so the fade
        // lives on VoicePilot's own dictation preview line.
        animateDictatedPreview(result.fixed)
        if (!incognitoMode && grammarFixEnabled && result.fixed != rawSpoken) {
            lastCommittedFixed = committed
            lastCommittedRaw = prefix + rawSpoken
            statusText?.text = "Fixed (${sentenceMode.shortLabel})"
        } else {
            lastCommittedFixed = null
            lastCommittedRaw = null
            statusText?.text = if (incognitoMode) "Typed (Incognito)" else "Typed (EN)"
        }
        renderToolbar()
        refreshSuggestions()
    }

    /** v3 Phase 3 fix #34 — "next field": move to the next text box by voice. */
    private fun animateDictatedPreview(text: String) {
        val v = voicePreviewView ?: return
        v.alpha = 0f
        v.text = text
        v.animate().cancel()
        v.animate().alpha(1f).setDuration(150L).start()
    }

    private fun nextField() {
        val ic = currentInputConnection ?: return
        val actionId = currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)
            ?: EditorInfo.IME_ACTION_NONE
        if (actionId == EditorInfo.IME_ACTION_NEXT) {
            ic.performEditorAction(EditorInfo.IME_ACTION_NEXT)
            return
        }
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB))
        refreshSuggestions()
    }

    private fun deleteLastWord() {
        val before = currentInputConnection?.getTextBeforeCursor(50, 0)?.toString().orEmpty()
        val trimmed = before.trimEnd()
        val lastSpace = trimmed.lastIndexOfAny(charArrayOf(' ', '\n'))
        val countToDelete = if (lastSpace >= 0) before.length - lastSpace else before.length
        if (countToDelete > 0) {
            currentInputConnection?.deleteSurroundingText(countToDelete, 0)
        }
        refreshSuggestions()
    }

    private fun deleteLastSentence() {
        val before = currentInputConnection?.getTextBeforeCursor(160, 0)?.toString().orEmpty()
        val trimmed = before.trimEnd()
        if (trimmed.isEmpty()) return
        val searchBody = trimmed.dropLast(1)
        val idx = searchBody.lastIndexOfAny(charArrayOf('.', '!', '?', '\n'))
        val countToDelete = if (idx >= 0) before.length - (idx + 1) else before.length
        if (countToDelete > 0) {
            currentInputConnection?.deleteSurroundingText(countToDelete, 0)
        }
        refreshSuggestions()
    }

    private fun revertLastGrammarFix() {
        val fixed = lastCommittedFixed ?: return
        val raw = lastCommittedRaw ?: return
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(fixed.length, 0)?.toString().orEmpty()
        if (before == fixed) {
            ic.deleteSurroundingText(fixed.length, 0)
            ic.commitText(raw, 1)
            statusText?.text = "Reverted"
            liveVoicePreview = raw
        }
        lastCommittedFixed = null
        lastCommittedRaw = null
        renderToolbar()
        refreshSuggestions()
    }

    private fun commitRaw(text: String) {
        currentInputConnection?.commitText(text, 1)
        refreshSuggestions()
    }

    private fun refreshSuggestions() {
        val container = suggestionsContainer ?: return
        container.removeAllViews()
        if (isPasswordField) return

        val before = currentInputConnection?.getTextBeforeCursor(48, 0)?.toString().orEmpty()
        val endsWithSpace = before.isEmpty() || before.last().isWhitespace()
        val tokens = before.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val prefix = if (endsWithSpace) "" else tokens.lastOrNull().orEmpty()
        val prevWord = if (endsWithSpace) tokens.lastOrNull().orEmpty() else tokens.dropLast(1).lastOrNull().orEmpty()

        // v3 Phase 3 fix #32: the strip was rebuilt (8 new Buttons +
        // dictionary lookup) on EVERY keystroke. If the word being typed
        // did not change, there is nothing new to show — skip the rebuild.
        if (prefix == lastSuggestionPrefix && prevWord == lastSuggestionPrevWord) return
        lastSuggestionPrefix = prefix
        lastSuggestionPrevWord = prevWord

        val suggestions = OfflineKeyboardDictionary.suggest(prefix, prevWord)
        val density = resources.displayMetrics.density
        for (item in suggestions.take(8)) {
            val chip = Button(this).apply {
                text = item.word
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(themeStyle.keyTextColor)
                background = themeStyle.roundedDrawable(themeStyle.specialKeyBgColor, 8f, density, themeStyle.keyBorderColor)
                setPadding(KeyboardUiFactory.dp(density, 10f), 0, KeyboardUiFactory.dp(density, 10f), 0)
                minWidth = 0
                minimumWidth = 0
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    KeyboardUiFactory.dp(density, 28f)
                ).apply { marginEnd = KeyboardUiFactory.dp(density, 5f) }
                setOnClickListener {
                    triggerHaptic()
                    val ic = currentInputConnection ?: return@setOnClickListener
                    if (prefix.isNotEmpty()) ic.deleteSurroundingText(prefix.length, 0)
                    ic.commitText("${item.word} ", 1)
                    OfflineKeyboardDictionary.learnWord(item.word, incognitoMode)
                    refreshSuggestions()
                }
            }
            container.addView(chip)
        }
    }

    private fun resolveEnterLabel(): String {
        val actionId = currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        return when (actionId) {
            EditorInfo.IME_ACTION_SEND -> "Send"
            EditorInfo.IME_ACTION_SEARCH -> "Search"
            EditorInfo.IME_ACTION_GO -> "Go"
            EditorInfo.IME_ACTION_NEXT -> "Next"
            EditorInfo.IME_ACTION_DONE -> "Done"
            else -> "⏎"
        }
    }

    private fun handleEnterAction() {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo
        val actionId = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        if (actionId != EditorInfo.IME_ACTION_NONE && actionId != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(actionId)
        } else {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
    }

    private fun switchKeyboard() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (!switchToNextInputMethod(false)) {
                (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            }
        } else {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
    }

    private fun triggerHaptic() {
        if (hapticsEnabled) {
            rootView?.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    private fun registerClipboardObserver() {
        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val listener = ClipboardManager.OnPrimaryClipChangedListener { captureCurrentSystemClip() }
        clipboardListener = listener
        runCatching { cb.addPrimaryClipChangedListener(listener) }
        captureCurrentSystemClip()
    }

    private fun unregisterClipboardObserver() {
        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboardListener?.let { runCatching { cb.removePrimaryClipChangedListener(it) } }
        clipboardListener = null
    }

    private fun captureCurrentSystemClip() {
        if (incognitoMode || isPasswordField) return
        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val text = runCatching { cb.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty() }.getOrDefault("")
        if (text.isNotBlank()) KeyboardClipboardStore.record(text, incognitoMode = false)
    }
}
