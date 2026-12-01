package com.example.voice

import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import android.telecom.TelecomManager
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.KeyEvent
import com.example.accessibility.VoicePilotAccessibilityService
import com.example.firebase.GeminiVoice
import com.example.data.VoicePilotPreferences
import com.example.security.PendingConfirmation
import com.example.security.SafetyLevel
import com.example.security.SafetyRunner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URLEncoder
import java.util.Locale

data class CommandExecutionOutcome(
    val success: Boolean,
    val title: String,
    val detail: String,
    val spokenFeedback: String = detail,
    val pendingConfirmation: PendingConfirmation? = null,
    val needsAiFallback: Boolean = false
)

/**
 * Executes parsed multilingual Voice Access commands through SafetyRunner, AccessibilityService,
 * system brightness/volume controls, app launcher, and multi-speed TTS.
 * Enforces short, direct replies with NO long repeated suggestion lists.
 */
class VoiceCommandExecutor(
    private val context: Context,
    private val preferences: VoicePilotPreferences,
    private val onBrightnessChange: (Float) -> Unit = {},
    private val onNavigateTab: (String) -> Unit = {}
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val geminiVoice by lazy { GeminiVoice(context) }
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: String? = null
    private var activeBookUtteranceId: String? = null
    private var lastSpokenText: String = ""
    private var lastSpokenTimeMs: Long = 0L

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _spokenWordRange = MutableStateFlow<IntRange?>(null)
    val spokenWordRange: StateFlow<IntRange?> = _spokenWordRange.asStateFlow()

    private val _brightnessLevel = MutableStateFlow(readSystemBrightnessFraction())
    val brightnessLevel: StateFlow<Float> = _brightnessLevel.asStateFlow()

    private val _volumePercent = MutableStateFlow(readVolumePercent())
    val volumePercent: StateFlow<Int> = _volumePercent.asStateFlow()

    private val knownAppPackages = mapOf(
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "chrome" to listOf("com.android.chrome"),
        "facebook" to listOf("com.facebook.katana", "com.facebook.lite"),
        "messages" to listOf("com.google.android.apps.messaging", "com.android.mms", "com.samsung.android.messaging"),
        "youtube" to listOf("com.google.android.youtube"),
        "gmail" to listOf("com.google.android.gm"),
        "maps" to listOf("com.google.android.apps.maps"),
        "clock" to listOf("com.google.android.deskclock", "com.android.deskclock"),
        "calculator" to listOf("com.google.android.calculator", "com.android.calculator2"),
        "settings" to listOf("com.android.settings"),
        "instagram" to listOf("com.instagram.android"),
        "tiktok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        "telegram" to listOf("org.telegram.messenger"),
        "spotify" to listOf("com.spotify.music"),
        "photos" to listOf("com.google.android.apps.photos"),
        "gallery" to listOf("com.google.android.apps.photos", "com.sec.android.gallery3d", "com.android.gallery3d"),
        "camera" to listOf("com.google.android.GoogleCamera", "com.android.camera", "com.sec.android.app.camera"),
        "phone" to listOf("com.google.android.dialer", "com.android.dialer", "com.samsung.android.dialer"),
        "contacts" to listOf("com.google.android.contacts", "com.android.contacts"),
        "calendar" to listOf("com.google.android.calendar", "com.android.calendar"),
        "play store" to listOf("com.android.vending"),
        "files" to listOf("com.google.android.apps.nbu.files", "com.android.documentsui")
    )

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.US
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                        if (utteranceId == activeBookUtteranceId) {
                            _spokenWordRange.value = null
                            activeBookUtteranceId = null
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isSpeaking.value = false
                        _spokenWordRange.value = null
                    }

                    override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                        if (utteranceId == activeBookUtteranceId && start >= 0 && end > start) {
                            _spokenWordRange.value = start until end
                        }
                    }
                })
                ttsReady = true
                pendingSpeech?.let { text ->
                    pendingSpeech = null
                    speakInternal(text, trackBookRange = false)
                }
            }
        }
    }

    suspend fun execute(
        command: VoiceCommand,
        rawTranscript: String = "",
        safetyLevel: SafetyLevel = SafetyLevel.MEDIUM
    ): CommandExecutionOutcome {
        val settings = preferences.getSnapshot()
        tts?.setSpeechRate(settings.speechRate)

        val a11y = VoicePilotAccessibilityService.getInstance()
        val activePkg = VoicePilotAccessibilityService.activePackage.value

        // Shared SafetyRunner pre-check for all commands except StopReading / ConfirmAnswer
        if (command !is VoiceCommand.StopReading && command !is VoiceCommand.ConfirmAnswer) {
            val isMessaging = command is VoiceCommand.SendWhatsApp || command is VoiceCommand.ScheduleWhatsApp
            val isUnsaved = when (command) {
                is VoiceCommand.SendWhatsApp -> findSavedContact(settings, command.recipient) == null
                is VoiceCommand.ScheduleWhatsApp -> findSavedContact(settings, command.recipient) == null
                else -> false
            }
            val decision = SafetyRunner.evaluateCommand(
                rawCommand = rawTranscript.ifBlank { command.toString() },
                activePackage = activePkg,
                safetyLevel = safetyLevel,
                isMessagingAction = isMessaging,
                isUnsavedRecipient = isUnsaved
            )
            if (!decision.allowed && !decision.requiresConfirmation) {
                val blocked = CommandExecutionOutcome(
                    success = false,
                    title = "Blocked by Safety Guard",
                    detail = decision.reason,
                    spokenFeedback = decision.reason
                )
                maybeSpeakFeedback(settings.speakFeedbackEnabled, blocked.spokenFeedback)
                return blocked
            }
            if (decision.requiresConfirmation && !isMessaging) {
                val pending = PendingConfirmation(
                    id = "safe_${System.currentTimeMillis()}",
                    title = "Confirm Action",
                    readBackPrompt = "${decision.reason} Say Yes to continue, or stay silent to cancel.",
                    requiresMoneyGate = decision.risk == com.example.security.ActionRisk.MONEY_GATE,
                    onConfirm = { "Confirmed." }
                )
                val ask = CommandExecutionOutcome(
                    success = true,
                    title = "Confirmation Needed",
                    detail = pending.readBackPrompt,
                    spokenFeedback = pending.readBackPrompt,
                    pendingConfirmation = pending
                )
                maybeSpeakFeedback(settings.speakFeedbackEnabled, ask.spokenFeedback)
                return ask
            }
        }

        val outcome = when (command) {
            is VoiceCommand.ShowNumbers -> handleShowNumbers(a11y)
            is VoiceCommand.HideNumbers -> {
                a11y?.hideOverlays()
                CommandExecutionOutcome(true, "Numbers Hidden", "Cleared number badges.", "Numbers hidden.")
            }
            is VoiceCommand.ShowGrid -> handleShowGrid(a11y)
            is VoiceCommand.HideGrid -> {
                a11y?.hideOverlays()
                CommandExecutionOutcome(true, "Grid Hidden", "Cleared screen grid.", "Grid hidden.")
            }
            is VoiceCommand.ZoomGrid -> handleZoomGrid(a11y, command.cell)
            is VoiceCommand.ResetGrid -> handleShowGrid(a11y)
            is VoiceCommand.TapNumber -> handleTapNumber(a11y, command.number, longPress = false)
            is VoiceCommand.LongPressNumber -> handleTapNumber(a11y, command.number, longPress = true)
            is VoiceCommand.TapTarget -> handleTapTarget(a11y, command.label, longPress = false)
            is VoiceCommand.LongPressTarget -> handleTapTarget(a11y, command.label, longPress = true)
            is VoiceCommand.Scroll -> handleScroll(a11y, command.direction, command.steps)
            is VoiceCommand.SwipeHorizontal -> handleSwipeHorizontal(a11y, command.left)
            is VoiceCommand.GoBack -> {
                val ok = a11y?.goBackAction() ?: false
                // v3 Phase 4 fix #46 — routine navigation stays SILENT on
                // success (no "Going back."). Failures still speak.
                if (ok) CommandExecutionOutcome(true, "Went Back", "Pressed Back.", "")
                else CommandExecutionOutcome(false, "Accessibility Needed", "Turn on Accessibility to go back across apps.")
            }
            is VoiceCommand.GoHome -> {
                val ok = a11y?.goHomeAction() ?: false
                if (ok) CommandExecutionOutcome(true, "Home Screen", "Went to Home screen.", "")
                else CommandExecutionOutcome(false, "Accessibility Needed", "Turn on Accessibility to go home.")
            }
            is VoiceCommand.OpenRecents -> {
                val ok = a11y?.openRecentsAction() ?: false
                if (ok) CommandExecutionOutcome(true, "Recent Apps", "Opened Recent Apps.", "")
                else CommandExecutionOutcome(false, "Accessibility Needed", "Turn on Accessibility to open recent apps.")
            }
            is VoiceCommand.OpenNotifications -> {
                val ok = a11y?.openNotificationsAction() ?: false
                if (ok) CommandExecutionOutcome(true, "Notifications", "Opened notification shade.", "")
                else CommandExecutionOutcome(false, "Accessibility Needed", "Turn on Accessibility to open notifications.")
            }
            is VoiceCommand.OpenQuickSettings -> {
                val ok = a11y?.openQuickSettingsAction() ?: false
                if (ok) CommandExecutionOutcome(true, "Quick Settings", "Opened Quick Settings.", "")
                else CommandExecutionOutcome(false, "Accessibility Needed", "Turn on Accessibility to open quick settings.")
            }
            is VoiceCommand.TakeScreenshot -> {
                val ok = a11y?.takeScreenshotAction() ?: false
                if (ok) CommandExecutionOutcome(true, "Screenshot Taken", "Captured screenshot.", "")
                else CommandExecutionOutcome(false, "Accessibility Needed", "Turn on Accessibility to take screenshots.")
            }
            is VoiceCommand.GoForward -> handleScroll(a11y, ScrollDirection.DOWN)
            is VoiceCommand.CloseCurrent -> {
                val ok = a11y?.goHomeAction() ?: false
                if (ok) CommandExecutionOutcome(true, "Closed", "Returned to Home.", "")
                else CommandExecutionOutcome(false, "Accessibility Needed", "Turn on Accessibility to close apps.")
            }
            is VoiceCommand.CloseAllApps -> {
                val ok = a11y?.openRecentsAction() ?: false
                if (ok) CommandExecutionOutcome(true, "Close Apps", "Opened Recent Apps — say \"Clear all\" to close all.", "")
                else CommandExecutionOutcome(false, "Accessibility Needed", "Turn on Accessibility to close apps.")
            }
            is VoiceCommand.OpenPowerMenu -> {
                val ok = a11y?.openPowerMenuAction() ?: false
                if (ok) CommandExecutionOutcome(true, "Power Menu", "Opened power menu.", "")
                else CommandExecutionOutcome(false, "Accessibility Needed", "Turn on Accessibility to open power menu.")
            }
            is VoiceCommand.LockPhone -> {
                val ok = a11y?.lockPhoneAction() ?: false
                if (ok) CommandExecutionOutcome(true, "Phone Locked", "Locked the screen.", "")
                else CommandExecutionOutcome(false, "Accessibility Needed", "Turn on Accessibility to lock the phone.")
            }
            is VoiceCommand.OpenSystemSetting -> handleOpenSystemSetting(command.settingKey, command.label)
            is VoiceCommand.OpenApp -> handleOpenApp(a11y, command.appName)
            is VoiceCommand.Brightness -> handleBrightness(command.action, command.explicitPercent)
            is VoiceCommand.Volume -> handleVolume(command.action)
            is VoiceCommand.AdjustEverything -> handleAdjustEverything(command.increase, command.maxOrMin)
            is VoiceCommand.SetFlashlight -> handleFlashlight(command.on)
            is VoiceCommand.MediaControl -> handleMediaControl(command.action)
            is VoiceCommand.SetRingerMode -> handleRingerMode(command.mode)
            is VoiceCommand.TextEditAction -> handleTextEdit(a11y, command.kind)
            is VoiceCommand.SetSpeechLanguage -> {
                preferences.setSpeechLanguageTag(command.languageTag)
                CommandExecutionOutcome(
                    success = true,
                    title = "Language: ${command.displayLabel}",
                    detail = "Listening language set to ${command.displayLabel}.",
                    spokenFeedback = "Listening in ${command.displayLabel}."
                )
            }
            is VoiceCommand.ReadScreen -> handleReadScreen(a11y, command.bookOnly)
            is VoiceCommand.ExplainScreen -> handleExplainScreen(a11y)
            is VoiceCommand.StopReading -> handleStopReading()
            is VoiceCommand.AnswerCall -> handleAnswerCall()
            is VoiceCommand.EndCall -> handleEndCall()
            is VoiceCommand.TakePhoto -> handleTakePhoto()
            is VoiceCommand.OpenWebsite -> handleOpenWebsite(command.target)
            is VoiceCommand.TypeText -> handleTypeText(a11y, command.text)
            is VoiceCommand.StartAgentTask -> CommandExecutionOutcome(
                success = true,
                title = "Task Started",
                detail = "Working on: \"${command.instruction}\". I will tell you when it is done.",
                spokenFeedback = "Working on it. I will tell you when it is done.",
                needsAiFallback = false
            )
            is VoiceCommand.SendWhatsApp -> prepareWhatsAppConfirmation(settings, command.recipient, command.message)
            is VoiceCommand.SearchChrome -> handleSearchChrome(command.query)
            is VoiceCommand.SearchFacebook -> handleSearchFacebook(command.query)
            is VoiceCommand.SetReminder -> handleSetReminder(command)
            is VoiceCommand.SetTalkBack -> {
                preferences.setSpeakFeedbackEnabled(command.enabled)
                CommandExecutionOutcome(
                    success = true,
                    title = if (command.enabled) "Talk-Back ON" else "Talk-Back OFF",
                    detail = if (command.enabled) "VoicePilot will speak replies." else "Quiet mode on.",
                    spokenFeedback = if (command.enabled) "Talk back on." else ""
                )
            }
            is VoiceCommand.SetAlwaysListening -> {
                preferences.setAlwaysListeningEnabled(command.enabled)
                CommandExecutionOutcome(
                    success = true,
                    title = if (command.enabled) "Always Listening ON" else "Always Listening OFF",
                    detail = if (command.enabled) "Continuous hands-free mode enabled." else "Returned to tap-to-talk.",
                    spokenFeedback = if (command.enabled) "Always listening on." else "Stopped listening."
                )
            }
            is VoiceCommand.SetDrivingMode -> {
                preferences.setDrivingModeEnabled(command.enabled)
                CommandExecutionOutcome(
                    success = true,
                    title = if (command.enabled) "Driving Mode ON" else "Driving Mode OFF",
                    detail = if (command.enabled) "Short voice-only confirmations active." else "Driving mode off."
                )
            }
            is VoiceCommand.NavigateTab -> {
                onNavigateTab(command.tabKey)
                CommandExecutionOutcome(
                    success = true,
                    title = "Opened ${command.tabKey.replaceFirstChar { it.uppercase() }}",
                    detail = "Switched tab.",
                    spokenFeedback = ""
                )
            }
            is VoiceCommand.DirectMatchOrUnknown -> handleDirectFallback(a11y, command.rawText)
            // Higher-level stateful commands handled in ViewModel before executor fallback
            is VoiceCommand.GoToChapter,
            is VoiceCommand.ScheduleWhatsApp,
            is VoiceCommand.RememberFact,
            is VoiceCommand.RecallMemory,
            is VoiceCommand.ForgetFact,
            is VoiceCommand.RunScript,
            is VoiceCommand.ShiftTone,
            is VoiceCommand.RunDoctor,
            is VoiceCommand.WhySlowDiagnostics,
            is VoiceCommand.AskSource,
            is VoiceCommand.ConfirmAnswer,
            is VoiceCommand.FamilyCheckIn -> CommandExecutionOutcome(
                success = true,
                title = "Handled",
                detail = "Processed command."
            )
        }

        if (command !is VoiceCommand.ReadScreen &&
            command !is VoiceCommand.StopReading &&
            command !is VoiceCommand.SetTalkBack
        ) {
            maybeSpeakFeedback(settings.speakFeedbackEnabled, outcome.spokenFeedback)
        }

        return outcome
    }

    fun speakAloud(text: String, trackBookRange: Boolean = false) {
        val safe = SafetyRunner.redactSensitiveForSpeech(text).trim()
        if (safe.isBlank()) return
        val now = System.currentTimeMillis()
        // Never repeat the exact same short phrase back-to-back within 3 seconds
        if (!trackBookRange && safe.equals(lastSpokenText, ignoreCase = true) && (now - lastSpokenTimeMs) < 3000L) {
            return
        }
        lastSpokenText = safe
        lastSpokenTimeMs = now
        if (ttsReady) {
            speakInternal(safe, trackBookRange)
        } else {
            pendingSpeech = safe
        }
    }

    // v3 Phase 2 fix #15: speak a reply in the Gemini AI voice when it is
    // on and a key is saved; otherwise fall back to the phone voice.
    // Returns true when anything was spoken.
    suspend fun speakReply(text: String, force: Boolean = false): Boolean {
        val settings = preferences.getSnapshot()
        // v3 Phase 4 fix #39 — force=true is Rio asking to hear it (speaker
        // button / "speak it"), so it speaks even with talk-back off.
        if (!force && !settings.speakFeedbackEnabled || text.isBlank()) return false
        // v3 Phase 4 fix #39 — never say the exact same reply twice in a row
        // (the AI used to repeat itself). One copy is enough.
        // Gemini review fix — force=true is Rio asking to hear it again
        // (speaker button / "speak it"), so it must NOT be blocked here.
        val now = System.currentTimeMillis()
        if (!force && text.equals(lastSpokenText, ignoreCase = true) && (now - lastSpokenTimeMs) < 30_000L) return false
        if (settings.aiVoiceEnabled) {
            val spokeAi = runCatching { geminiVoice.speak(text) }.getOrDefault(false)
            if (spokeAi) {
                lastSpokenText = text
                lastSpokenTimeMs = now
                return true
            }
        }
        speakAloud(text)
        return true
    }

    // v3 Final v4.0 — "Test voice" button: speaks one line and says
    // which voice answered, so Rio can prove on his phone whether the
    // Gemini voice works or the phone voice had to step in.
    suspend fun testVoice(): String {
        val settings = preferences.getSnapshot()
        val testLine = "Hello, Rio, how are you?"
        if (settings.aiVoiceEnabled) {
            val spokeAi = runCatching { geminiVoice.speak(testLine) }.getOrDefault(false)
            if (spokeAi) return "Gemini voice is working — you just heard it."
        }
        speakAloud(testLine)
        return if (settings.aiVoiceEnabled) {
            "That was the phone voice — the Gemini voice did not answer. Check your Gemini key in Safety & Keys."
        } else {
            "That was the phone voice — the Gemini voice is switched off."
        }
    }

    fun stopSpeaking() {
        geminiVoice.stop()
        tts?.stop()
        _isSpeaking.value = false
        _spokenWordRange.value = null
        activeBookUtteranceId = null
    }

    fun refreshVolume() {
        _volumePercent.value = readVolumePercent()
        _brightnessLevel.value = readSystemBrightnessFraction()
    }

    fun shutdown() {
        geminiVoice.stop()
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    private fun maybeSpeakFeedback(enabled: Boolean, text: String) {
        if (enabled && text.isNotBlank()) {
            speakAloud(text, trackBookRange = false)
        }
    }

    private fun speakInternal(text: String, trackBookRange: Boolean) {
        _isSpeaking.value = true
        val id = if (trackBookRange) "vp_book_${System.currentTimeMillis()}" else "vp_${System.currentTimeMillis()}"
        activeBookUtteranceId = if (trackBookRange) id else null
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    private fun handleShowNumbers(a11y: VoicePilotAccessibilityService?): CommandExecutionOutcome {
        if (a11y == null) {
            return CommandExecutionOutcome(false, "Accessibility Off", "Turn on Accessibility to show numbers.")
        }
        val count = a11y.showNumbersOverlay()
        return if (count > 0) {
            CommandExecutionOutcome(true, "Showing $count Numbers", "Say any number to tap it.", "Showing $count numbers.")
        } else {
            CommandExecutionOutcome(false, "No Buttons Found", "No tappable buttons on this screen.")
        }
    }

    private fun handleShowGrid(a11y: VoicePilotAccessibilityService?): CommandExecutionOutcome {
        if (a11y == null) {
            return CommandExecutionOutcome(false, "Accessibility Off", "Turn on Accessibility to show grid.")
        }
        a11y.showGridOverlay()
        return CommandExecutionOutcome(true, "Grid Shown", "Say 1 to 9 to tap, or \"zoom 5\" for precision.", "Grid shown.")
    }

    private fun handleZoomGrid(a11y: VoicePilotAccessibilityService?, cell: Int): CommandExecutionOutcome {
        if (a11y == null) {
            return CommandExecutionOutcome(false, "Accessibility Off", "Turn on Accessibility to zoom the grid.")
        }
        val (ok, msg) = a11y.zoomGridCell(cell)
        return CommandExecutionOutcome(ok, if (ok) "Zoomed Grid #$cell" else "Grid Zoom", msg, msg)
    }

    private fun handleTapNumber(a11y: VoicePilotAccessibilityService?, number: Int, longPress: Boolean): CommandExecutionOutcome {
        if (a11y == null) {
            return CommandExecutionOutcome(false, "Accessibility Off", "Turn on Accessibility to tap by number.")
        }
        val (ok, msg) = a11y.tapNumberOrGrid(number, longPress = longPress)
        val title = if (ok) {
            if (longPress) "Long Pressed #$number" else "Tapped #$number"
        } else "Number Not Found"
        return CommandExecutionOutcome(ok, title, msg, msg)
    }

    private fun handleTapTarget(a11y: VoicePilotAccessibilityService?, label: String, longPress: Boolean): CommandExecutionOutcome {
        if (!longPress) {
            val tappedInApp = InAppScreenRegistry.findAndTap(label)
            if (tappedInApp != null) {
                return CommandExecutionOutcome(true, "Tapped \"${tappedInApp.label}\"", "Tapped ${tappedInApp.label}.", "Tapped ${tappedInApp.label}.")
            }
        }
        if (a11y != null) {
            val (ok, msg) = a11y.tapByWords(label, longPress = longPress)
            if (ok) {
                val verb = if (longPress) "Long Pressed" else "Tapped"
                return CommandExecutionOutcome(true, "$verb \"$label\"", msg, msg)
            }
        }
        if (!longPress) {
            val appResult = tryLaunchAppByName(label)
            if (appResult != null) return appResult
        }

        return CommandExecutionOutcome(
            success = false,
            title = "Not Found",
            detail = "Could not find \"$label\" on screen."
        )
    }

    private fun handleDirectFallback(a11y: VoicePilotAccessibilityService?, rawText: String): CommandExecutionOutcome {
        if (rawText.isBlank()) {
            return CommandExecutionOutcome(false, "Didn't Hear That", "Please speak again.")
        }
        val tappedInApp = InAppScreenRegistry.findAndTap(rawText)
        if (tappedInApp != null) {
            return CommandExecutionOutcome(true, "Tapped \"${tappedInApp.label}\"", "Tapped ${tappedInApp.label}.")
        }
        if (a11y != null) {
            val (ok, msg) = a11y.tapByWords(rawText)
            if (ok) return CommandExecutionOutcome(true, "Tapped", msg)
        }
        return CommandExecutionOutcome(
            success = false,
            title = "Thinking…",
            detail = rawText,
            spokenFeedback = "",
            needsAiFallback = true
        )
    }

    // v3 Phase 4 fix #54 — "double down" / "double up" scroll twice.
    // v3 Phase 4 fix #46 — a successful scroll stays SILENT (no "Went
    // down."). Only a failed scroll speaks, so Rio hears it when stuck.
    private fun handleScroll(a11y: VoicePilotAccessibilityService?, direction: ScrollDirection, steps: Int = 1): CommandExecutionOutcome {
        // v3 Phase 3 fix #35 audit: TOP used to do a single backward scroll
        // (scrollScreen(forward=false)) — it never reached the top. It now
        // repeats "up" until the screen stops moving. DOWN/UP go through
        // the rewritten scrollScreen (gesture first, verified movement).
        if (direction == ScrollDirection.TOP) {
            val inAppOk = InAppScreenRegistry.performScroll(direction)
            val ok = inAppOk || (a11y?.scrollToTop() ?: false)
            return if (ok) {
                CommandExecutionOutcome(true, "Went to top", "Went to top.", "")
            } else {
                CommandExecutionOutcome(false, "Cannot Scroll", "Nothing scrollable here.")
            }
        }
        var ok = false
        // Gemini review fix — stop at the first failed step instead of
        // running the rest anyway.
        for (step in 1..steps.coerceIn(1, 5)) {
            val stepOk = InAppScreenRegistry.performScroll(direction) ||
                (a11y?.scrollScreen(forward = direction == ScrollDirection.DOWN) ?: false)
            ok = ok || stepOk
            if (!stepOk) break
        }
        val label = when (direction) {
            ScrollDirection.DOWN -> "Went down"
            ScrollDirection.UP -> "Went up"
            ScrollDirection.TOP -> "Went to top"
        }
        return if (ok) {
            CommandExecutionOutcome(true, label, "$label.", "")
        } else {
            CommandExecutionOutcome(false, "Cannot Scroll", "Nothing scrollable here.")
        }
    }

    private fun handleSwipeHorizontal(a11y: VoicePilotAccessibilityService?, left: Boolean): CommandExecutionOutcome {
        val ok = a11y?.swipeHorizontal(swipeLeft = left) ?: false
        val dir = if (left) "left" else "right"
        return if (ok) {
            // v3 Phase 4 fix #46 — silent on success, like every swipe.
            CommandExecutionOutcome(true, "Swiped $dir", "Swiped $dir.", "")
        } else {
            CommandExecutionOutcome(false, "Accessibility Needed", "Turn on Accessibility to swipe across apps.")
        }
    }

    private fun handleOpenSystemSetting(settingKey: String, label: String): CommandExecutionOutcome {
        val action = when (settingKey) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Intent.ACTION_POWER_USAGE_SUMMARY
            "storage" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "airplane" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "keyboard" -> Settings.ACTION_INPUT_METHOD_SETTINGS
            "security" -> Settings.ACTION_SECURITY_SETTINGS
            "date" -> Settings.ACTION_DATE_SETTINGS
            "wireless" -> Settings.ACTION_WIRELESS_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        return try {
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
            } else {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            CommandExecutionOutcome(true, "Opened $label", "Opened $label.", "")
        } catch (_: Exception) {
            CommandExecutionOutcome(false, "Unavailable", "Could not open $label.")
        }
    }

    /**
     * Opens any installed app/game by name, and if no app matches, immediately opens
     * whatever matches that text written on the current screen!
     */
    private fun handleOpenApp(a11y: VoicePilotAccessibilityService?, appName: String): CommandExecutionOutcome {
        if (SafetyRunner.isBankingPackage(appName)) {
            return CommandExecutionOutcome(false, "Blocked", "Banking apps are protected.")
        }
        // 1. Try launching installed app
        tryLaunchAppByName(appName)?.let { return it }

        // 2. Try tapping matching text inside VoicePilot
        val tappedInApp = InAppScreenRegistry.findAndTap(appName)
        if (tappedInApp != null) {
            // v3 Phase 4 fix #46 — opening an app stays silent on success.
            return CommandExecutionOutcome(true, "Opened \"${tappedInApp.label}\"", "Opened ${tappedInApp.label}.", "")
        }

        // 3. Try opening ANYTHING written with those words on the current screen across any app!
        if (a11y != null) {
            val (ok, msg) = a11y.tapByWords(appName, longPress = false)
            if (ok) return CommandExecutionOutcome(true, "Opened \"$appName\"", msg, "")
        }

        return CommandExecutionOutcome(
            success = false,
            title = "Not Found",
            detail = "Not found: \"$appName\".",
            spokenFeedback = "Not found."
        )
    }

    /**
     * 4-step app-opening engine:
     * 1) Known aliases -> 2) Exact launcher label -> 3) Prefix/contains/token fuzzy match -> 4) Category Intent fallback
     */
    private fun tryLaunchAppByName(rawQuery: String): CommandExecutionOutcome? {
        val query = rawQuery.trim().lowercase()
        if (query.isBlank()) return null

        if (query == "settings" || query == "device settings" || query == "سیٹنگز") {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return CommandExecutionOutcome(true, "Opened Settings", "Opened Settings.", "")
        }

        val pm = context.packageManager

        // Step 1: Known aliases
        val knownCandidates = knownAppPackages.entries.firstOrNull { (key, _) ->
            query == key || query.contains(key)
        }?.value.orEmpty()
        for (pkg in knownCandidates) {
            val launch = pm.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }
                    .getOrDefault(rawQuery.replaceFirstChar { it.uppercase() })
                return CommandExecutionOutcome(true, "Opened $label", "Opened $label.", "")
            }
        }

        // Step 2 & 3: Query all installed launchable apps & games
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }

        val exact = resolveInfos.firstOrNull { it.loadLabel(pm).toString().equals(query, ignoreCase = true) }
        val startsWith = exact ?: resolveInfos.firstOrNull {
            it.loadLabel(pm).toString().lowercase().startsWith(query)
        }
        val queryTokens = query.split(Regex("\\s+")).filter { it.length >= 2 }
        val fuzzy = startsWith ?: resolveInfos.firstOrNull { info ->
            val lbl = info.loadLabel(pm).toString().lowercase()
            lbl.contains(query) || query.contains(lbl) ||
                (queryTokens.isNotEmpty() && queryTokens.all { tok -> lbl.contains(tok) })
        }
        if (fuzzy != null) {
            val pkg = fuzzy.activityInfo.packageName
            if (SafetyRunner.isBankingPackage(pkg)) {
                return CommandExecutionOutcome(false, "Blocked", "Banking apps are protected forever.")
            }
            val launch = pm.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                val label = fuzzy.loadLabel(pm).toString()
                return CommandExecutionOutcome(true, "Opened $label", "Opened $label.", "")
            }
        }

        // Step 4: Standard Android category intents
        val categoryIntent: Pair<String, Intent>? = when {
            query.contains("message") || query.contains("sms") ->
                "Messages" to Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)
            query.contains("browser") || query.contains("internet") ->
                "Browser" to Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
            query.contains("mail") || query.contains("email") ->
                "Email" to Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL)
            query.contains("music") ->
                "Music" to Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC)
            query.contains("calculator") ->
                "Calculator" to Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR)
            query.contains("calendar") ->
                "Calendar" to Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR)
            query.contains("contact") ->
                "Contacts" to Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CONTACTS)
            query.contains("map") ->
                "Maps" to Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MAPS)
            query.contains("gallery") || query.contains("photo") ->
                "Gallery" to Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY)
            else -> null
        }
        if (categoryIntent != null) {
            val (label, intent) = categoryIntent
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent.resolveActivity(pm) != null) {
                context.startActivity(intent)
                return CommandExecutionOutcome(true, "Opened $label", "Opened $label.", "")
            }
        }

        return null
    }

    private fun handleBrightness(action: LevelAction, explicitPercent: Int?): CommandExecutionOutcome {
        val current = _brightnessLevel.value
        val next = when {
            explicitPercent != null -> (explicitPercent / 100f).coerceIn(0.08f, 1.0f)
            action == LevelAction.MAX -> 1.0f
            action == LevelAction.MIN -> 0.10f
            action == LevelAction.DOWN -> (current - 0.18f).coerceAtLeast(0.08f)
            else -> (current + 0.18f).coerceAtMost(1.0f)
        }
        val wroteSystem = applyBrightnessFraction(next)
        val pct = (next * 100).toInt()
        val detail = if (wroteSystem) {
            "System brightness set to $pct%."
        } else {
            "Brightness set to $pct% (grant System Brightness in Setup for all apps)."
        }
        return CommandExecutionOutcome(true, "Brightness $pct%", detail, "Brightness $pct percent.")
    }

    private fun applyBrightnessFraction(fraction: Float): Boolean {
        val clamped = fraction.coerceIn(0.08f, 1.0f)
        _brightnessLevel.value = clamped
        onBrightnessChange(clamped)
        return try {
            if (Settings.System.canWrite(context)) {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
                val sysVal = (clamped * 255f).toInt().coerceIn(15, 255)
                Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, sysVal)
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun readSystemBrightnessFraction(): Float {
        return try {
            val raw = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 165)
            (raw / 255f).coerceIn(0.08f, 1.0f)
        } catch (_: Exception) {
            0.65f
        }
    }

    private fun handleVolume(action: LevelAction): CommandExecutionOutcome {
        val stream = AudioManager.STREAM_MUSIC
        when (action) {
            LevelAction.UP -> {
                audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, 0)
            }
            LevelAction.DOWN -> {
                audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, 0)
            }
            LevelAction.MAX -> audioManager.setStreamVolume(stream, audioManager.getStreamMaxVolume(stream), AudioManager.FLAG_SHOW_UI)
            LevelAction.MUTE -> audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            LevelAction.UNMUTE -> audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
            LevelAction.MIN -> audioManager.setStreamVolume(stream, 1, AudioManager.FLAG_SHOW_UI)
        }
        val pct = readVolumePercent()
        _volumePercent.value = pct
        return CommandExecutionOutcome(
            success = true,
            title = "Volume $pct%",
            detail = "Volume $pct%.",
            spokenFeedback = if (action == LevelAction.MUTE) "" else "Volume $pct percent."
        )
    }

    /**
     * Handles "increase everything" / "decrease everything" / "max everything" by adjusting
     * screen brightness, media volume, and ringtone volume together.
     */
    private fun handleAdjustEverything(increase: Boolean, maxOrMin: Boolean): CommandExecutionOutcome {
        val nextBrightness = when {
            increase && maxOrMin -> 1.0f
            !increase && maxOrMin -> 0.12f
            increase -> (_brightnessLevel.value + 0.22f).coerceAtMost(1.0f)
            else -> (_brightnessLevel.value - 0.22f).coerceAtLeast(0.10f)
        }
        applyBrightnessFraction(nextBrightness)

        val streams = listOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING)
        for (stream in streams) {
            runCatching {
                when {
                    increase && maxOrMin ->
                        audioManager.setStreamVolume(stream, audioManager.getStreamMaxVolume(stream), AudioManager.FLAG_SHOW_UI)
                    !increase && maxOrMin ->
                        audioManager.setStreamVolume(stream, 1, AudioManager.FLAG_SHOW_UI)
                    increase -> {
                        audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                        audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, 0)
                    }
                    else -> {
                        audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                        audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, 0)
                    }
                }
            }
        }
        val volPct = readVolumePercent()
        _volumePercent.value = volPct
        val brightPct = (nextBrightness * 100).toInt()
        val verb = when {
            increase && maxOrMin -> "Maxed Everything"
            !increase && maxOrMin -> "Minimized Everything"
            increase -> "Increased Everything"
            else -> "Decreased Everything"
        }
        val msg = "Brightness $brightPct%, Volume $volPct%."
        return CommandExecutionOutcome(true, verb, msg, "$verb. $msg")
    }

    private fun handleFlashlight(turnOn: Boolean): CommandExecutionOutcome {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (cameraId == null) {
                CommandExecutionOutcome(false, "No Flashlight", "No flashlight available on this device.")
            } else {
                cm.setTorchMode(cameraId, turnOn)
                val label = if (turnOn) "Flashlight ON" else "Flashlight OFF"
                CommandExecutionOutcome(true, label, "$label.", label)
            }
        } catch (_: Exception) {
            CommandExecutionOutcome(false, "Flashlight Busy", "Could not toggle flashlight right now.")
        }
    }

    private fun handleMediaControl(action: MediaAction): CommandExecutionOutcome {
        val keyCode = when (action) {
            MediaAction.PLAY_PAUSE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            MediaAction.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaAction.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            MediaAction.STOP -> KeyEvent.KEYCODE_MEDIA_STOP
        }
        return try {
            audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            val label = when (action) {
                MediaAction.PLAY_PAUSE -> "Toggled Play/Pause"
                MediaAction.NEXT -> "Next Track"
                MediaAction.PREVIOUS -> "Previous Track"
                MediaAction.STOP -> "Stopped Media"
            }
            CommandExecutionOutcome(true, label, "$label.", label)
        } catch (_: Exception) {
            CommandExecutionOutcome(false, "Media Unavailable", "No active media player found.")
        }
    }

    private fun handleRingerMode(mode: RingerTarget): CommandExecutionOutcome {
        return try {
            val target = when (mode) {
                RingerTarget.SILENT -> AudioManager.RINGER_MODE_SILENT
                RingerTarget.VIBRATE -> AudioManager.RINGER_MODE_VIBRATE
                RingerTarget.NORMAL -> AudioManager.RINGER_MODE_NORMAL
            }
            audioManager.ringerMode = target
            val label = when (mode) {
                RingerTarget.SILENT -> "Silent Mode"
                RingerTarget.VIBRATE -> "Vibrate Mode"
                RingerTarget.NORMAL -> "Normal Ring Mode"
            }
            CommandExecutionOutcome(true, label, "Switched to $label.", if (mode == RingerTarget.SILENT) "" else label)
        } catch (_: SecurityException) {
            CommandExecutionOutcome(false, "DND Permission Needed", "Android requires Do Not Disturb access for full Silent mode.")
        } catch (_: Exception) {
            CommandExecutionOutcome(false, "Ringer Unavailable", "Could not change ringer mode.")
        }
    }

    private fun handleTextEdit(a11y: VoicePilotAccessibilityService?, kind: String): CommandExecutionOutcome {
        if (a11y == null) {
            return CommandExecutionOutcome(false, "Accessibility Off", "Turn on Accessibility to edit text across apps.")
        }
        // v3 Phase 3 fix #34 — "send" has no text-box action; tap the on-screen
        // Send button by label instead (works in WhatsApp, Messages, Chrome…).
        if (kind == "send") {
            val (ok, msg) = a11y.tapByWords("send")
            return CommandExecutionOutcome(ok, if (ok) "Sent" else "Send Button Not Found", msg, msg)
        }
        val (ok, msg) = a11y.performFocusedTextEdit(kind)
        return CommandExecutionOutcome(ok, if (ok) "Text Updated" else "Edit Unavailable", msg, msg)
    }

    private fun handleReadScreen(a11y: VoicePilotAccessibilityService?, bookOnly: Boolean): CommandExecutionOutcome {
        val bookText = InAppScreenRegistry.getBookText()
        val textToRead = if (bookOnly && bookText.isNotBlank()) {
            bookText
        } else {
            val a11yText = a11y?.collectReadableScreenText().orEmpty()
            val inAppText = InAppScreenRegistry.getCurrentScreenText()
            when {
                a11yText.isNotBlank() && VoicePilotAccessibilityService.activePackage.value != context.packageName -> a11yText
                inAppText.isNotBlank() -> inAppText
                else -> bookText
            }
        }
        if (textToRead.isBlank()) {
            return CommandExecutionOutcome(false, "Nothing to Read", "No readable text found.")
        }
        speakAloud(textToRead, trackBookRange = bookOnly)
        return CommandExecutionOutcome(
            success = true,
            title = if (bookOnly) "Reading Audiobook" else "Reading Screen",
            detail = "Reading aloud. Say \"stop reading\" anytime.",
            spokenFeedback = ""
        )
    }

    private fun handleExplainScreen(a11y: VoicePilotAccessibilityService?): CommandExecutionOutcome {
        val buttons = a11y?.refreshScreenNodes().orEmpty()
        return if (buttons.isNotEmpty()) {
            val topLabels = buttons.take(6).joinToString(", ") { it.label }
            val summary = "I see ${buttons.size} buttons, including $topLabels."
            CommandExecutionOutcome(true, "Screen Summary", summary, summary)
        } else {
            val text = InAppScreenRegistry.getCurrentScreenText().take(180)
            val summary = text.ifBlank { "Turn on Accessibility to explain other apps." }
            CommandExecutionOutcome(true, "Screen Summary", summary, summary)
        }
    }

    private fun handleStopReading(): CommandExecutionOutcome {
        stopSpeaking()
        return CommandExecutionOutcome(true, "Stopped Reading", "Stopped.", "")
    }

    private fun prepareWhatsAppConfirmation(
        settings: com.example.data.VoicePilotSettings,
        recipient: String,
        message: String
    ): CommandExecutionOutcome {
        val contact = findSavedContact(settings, recipient)
        val scamNote = if (contact == null) {
            "This contact is not in your saved list."
        } else null
        val prompt = buildString {
            append("Send WhatsApp to ${contact?.name ?: recipient}: \"$message\". ")
            if (scamNote != null) append("$scamNote ")
            append("Say Yes to send, or stay silent to cancel.")
        }
        val pending = PendingConfirmation(
            id = "wa_${System.currentTimeMillis()}",
            title = "Read-Back Before Send",
            readBackPrompt = prompt,
            scamWarning = scamNote,
            onConfirm = {
                launchWhatsAppConfirmed(contact?.name ?: recipient, contact?.phoneNumber, message)
            }
        )
        return CommandExecutionOutcome(
            success = true,
            title = "Confirm WhatsApp",
            detail = prompt,
            spokenFeedback = prompt,
            pendingConfirmation = pending
        )
    }

    fun launchWhatsAppConfirmed(recipient: String, phone: String?, message: String): String {
        val encodedMsg = URLEncoder.encode(message, "UTF-8")
        return try {
            if (!phone.isNullOrBlank()) {
                val digits = phone.filter { it.isDigit() }
                val uri = Uri.parse("https://wa.me/$digits?text=$encodedMsg")
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else {
                val waSend = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, message)
                    setPackage("com.whatsapp")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (waSend.resolveActivity(context.packageManager) != null) {
                    context.startActivity(waSend)
                } else {
                    val webUri = Uri.parse("https://api.whatsapp.com/send?text=$encodedMsg")
                    context.startActivity(Intent(Intent.ACTION_VIEW, webUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            "Opened WhatsApp for $recipient."
        } catch (_: Exception) {
            "WhatsApp could not be opened."
        }
    }

    private fun findSavedContact(settings: com.example.data.VoicePilotSettings, recipient: String) =
        settings.quickContacts.firstOrNull {
            it.name.equals(recipient, ignoreCase = true) ||
                it.name.lowercase().contains(recipient.lowercase())
        }

    // v3 Phase 2 fix #19: answer / end a call by voice. Needs the
    // ANSWER_PHONE_CALLS permission; Android only lets the default dialer
    // or an app with that permission answer — if it is refused, Rio hears
    // why instead of silence.
    private fun handleAnswerCall(): CommandExecutionOutcome {
        return try {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            telecom.acceptRingingCall()
            CommandExecutionOutcome(true, "Call Answered", "Answered the call.", "Answered.")
        } catch (e: SecurityException) {
            CommandExecutionOutcome(false, "Call Permission Needed", "Allow Phone permission for VoicePilot to answer calls.")
        } catch (_: Exception) {
            CommandExecutionOutcome(false, "No Incoming Call", "There is no call ringing right now.")
        }
    }

    private fun handleEndCall(): CommandExecutionOutcome {
        return try {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            telecom.endCall()
            CommandExecutionOutcome(true, "Call Ended", "Ended the call.", "Call ended.")
        } catch (e: SecurityException) {
            CommandExecutionOutcome(false, "Call Permission Needed", "Allow Phone permission for VoicePilot to end calls.")
        } catch (_: Exception) {
            CommandExecutionOutcome(false, "No Active Call", "There is no call to end right now.")
        }
    }

    // v3 Phase 2 fix #19: take a photo by voice — open the camera and
    // the system shutter screen. Android does not let any app press the
    // shutter in another camera app, so Rio taps the shutter once there
    // (or says "tap" — VoicePilot taps the shutter button by its label).
    private fun handleTakePhoto(): CommandExecutionOutcome {
        return try {
            val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                CommandExecutionOutcome(true, "Camera Open", "Camera is open — say \"tap\" to take the photo.", "Camera open. Say tap to take the photo.")
            } else {
                CommandExecutionOutcome(false, "No Camera", "No camera app found on this phone.")
            }
        } catch (_: Exception) {
            CommandExecutionOutcome(false, "Camera Unavailable", "Could not open the camera.")
        }
    }

    // v3 Phase 2 fix #17: open a website by name, hands-free.
    private fun handleOpenWebsite(target: String): CommandExecutionOutcome {
        val clean = target.trim().lowercase()
        val url = when {
            clean.startsWith("http://") || clean.startsWith("https://") -> clean
            clean.contains(".") -> "https://$clean"
            else -> "https://www.google.com/search?q=${URLEncoder.encode(clean, "UTF-8")}"
        }
        return try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            CommandExecutionOutcome(true, "Opened Website", "Opened $clean.", "")
        } catch (_: Exception) {
            CommandExecutionOutcome(false, "Website Unavailable", "Could not open $clean.")
        }
    }

    private fun handleTypeText(a11y: VoicePilotAccessibilityService?, text: String): CommandExecutionOutcome {
        if (a11y == null) {
            return CommandExecutionOutcome(false, "Accessibility Off", "Turn on Accessibility to type in other apps.")
        }
        val (ok, msg) = a11y.typeIntoFocused(text)
        return CommandExecutionOutcome(ok, if (ok) "Typed" else "Could Not Type", msg, if (ok) "" else msg)
    }

    private fun handleSearchChrome(query: String): CommandExecutionOutcome {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val uri = Uri.parse("https://www.google.com/search?q=$encoded")
        val chromeIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage("com.android.chrome")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            if (chromeIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(chromeIntent)
            } else {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            CommandExecutionOutcome(true, "Chrome Search", "Searching Chrome for \"$query\".", "")
        } catch (_: Exception) {
            CommandExecutionOutcome(false, "Browser Unavailable", "Could not open Chrome.")
        }
    }

    private fun handleSearchFacebook(query: String): CommandExecutionOutcome {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val uri = Uri.parse("https://www.facebook.com/search/top/?q=$encoded")
        return try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            CommandExecutionOutcome(true, "Facebook Search", "Searching Facebook for \"$query\".", "")
        } catch (_: Exception) {
            CommandExecutionOutcome(false, "Facebook Unavailable", "Could not open Facebook.")
        }
    }

    private suspend fun handleSetReminder(cmd: VoiceCommand.SetReminder): CommandExecutionOutcome {
        preferences.addReminder(cmd.title, cmd.timeLabel)
        try {
            when {
                cmd.delayMinutes != null -> {
                    val timerIntent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                        putExtra(AlarmClock.EXTRA_LENGTH, cmd.delayMinutes * 60)
                        putExtra(AlarmClock.EXTRA_MESSAGE, cmd.title)
                        putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    if (timerIntent.resolveActivity(context.packageManager) != null) context.startActivity(timerIntent)
                }
                cmd.hour24 != null -> {
                    val alarmIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                        putExtra(AlarmClock.EXTRA_HOUR, cmd.hour24)
                        putExtra(AlarmClock.EXTRA_MINUTES, cmd.minute ?: 0)
                        putExtra(AlarmClock.EXTRA_MESSAGE, cmd.title)
                        putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    if (alarmIntent.resolveActivity(context.packageManager) != null) context.startActivity(alarmIntent)
                }
            }
        } catch (_: Exception) {
        }
        return CommandExecutionOutcome(true, "Reminder Saved", "\"${cmd.title}\" (${cmd.timeLabel}).", "Reminder saved: ${cmd.title}.")
    }

    private fun readVolumePercent(): Int {
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return ((current * 100f) / max).toInt().coerceIn(0, 100)
    }
}
