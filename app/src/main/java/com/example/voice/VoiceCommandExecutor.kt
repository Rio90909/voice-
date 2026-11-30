package com.example.voice

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings
import android.speech.tts.TextToSpeech
import com.example.data.VoicePilotPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URLEncoder
import java.util.Locale

data class CommandExecutionOutcome(
    val success: Boolean,
    val title: String,
    val detail: String,
    val spokenFeedback: String = detail
)

/**
 * Executes parsed English voice commands using real Android system APIs and zero-permission Intents.
 */
class VoiceCommandExecutor(
    private val context: Context,
    private val preferences: VoicePilotPreferences,
    private val onBrightnessChange: (Float) -> Unit = {},
    private val onNavigateTab: (String) -> Unit = {}
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: String? = null

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _brightnessLevel = MutableStateFlow(0.65f)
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
        "settings" to listOf("com.android.settings")
    )

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.US
                ttsReady = true
                pendingSpeech?.let { text ->
                    pendingSpeech = null
                    speakInternal(text)
                }
            }
        }
    }

    suspend fun execute(command: VoiceCommand): CommandExecutionOutcome {
        val settings = preferences.getSnapshot()
        tts?.setSpeechRate(settings.speechRate)

        val outcome = when (command) {
            is VoiceCommand.TapTarget -> handleTapTarget(command.label)
            is VoiceCommand.Scroll -> handleScroll(command.direction)
            is VoiceCommand.OpenApp -> handleOpenApp(command.appName)
            is VoiceCommand.Brightness -> handleBrightness(command.action, command.explicitPercent)
            is VoiceCommand.Volume -> handleVolume(command.action)
            is VoiceCommand.ReadScreen -> handleReadScreen(command.bookOnly)
            is VoiceCommand.StopReading -> handleStopReading()
            is VoiceCommand.SendWhatsApp -> handleWhatsApp(command.recipient, command.message)
            is VoiceCommand.SearchChrome -> handleSearchChrome(command.query)
            is VoiceCommand.SearchFacebook -> handleSearchFacebook(command.query)
            is VoiceCommand.SetReminder -> handleSetReminder(command)
            is VoiceCommand.NavigateTab -> {
                onNavigateTab(command.tabKey)
                CommandExecutionOutcome(
                    success = true,
                    title = "Switched Screen",
                    detail = "Opened ${command.tabKey.replaceFirstChar { it.uppercase() }} screen."
                )
            }
            is VoiceCommand.DirectMatchOrUnknown -> handleDirectFallback(command.rawText)
        }

        if (settings.speakFeedbackEnabled &&
            command !is VoiceCommand.ReadScreen &&
            command !is VoiceCommand.StopReading &&
            outcome.spokenFeedback.isNotBlank()
        ) {
            speakAloud(outcome.spokenFeedback)
        }

        return outcome
    }

    fun speakAloud(text: String) {
        if (text.isBlank()) return
        if (ttsReady) {
            speakInternal(text)
        } else {
            pendingSpeech = text
        }
    }

    fun stopSpeaking() {
        tts?.stop()
        _isSpeaking.value = false
    }

    fun refreshVolume() {
        _volumePercent.value = readVolumePercent()
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    private fun speakInternal(text: String) {
        _isSpeaking.value = true
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vp_${System.currentTimeMillis()}")
    }

    private fun handleTapTarget(label: String): CommandExecutionOutcome {
        val tapped = InAppScreenRegistry.findAndTap(label)
        if (tapped != null) {
            return CommandExecutionOutcome(
                success = true,
                title = "Tapped \"${tapped.label}\"",
                detail = "Activated on-screen button \"${tapped.label}\".",
                spokenFeedback = "Tapped ${tapped.label}"
            )
        }

        // If user says "tap Messages" or "tap Chrome", also check if it matches an app launcher!
        val appResult = tryLaunchAppByName(label)
        if (appResult != null) {
            return appResult
        }

        return CommandExecutionOutcome(
            success = false,
            title = "Button Not Found",
            detail = "Could not find \"$label\" on this screen. Try saying a visible button label or \"open $label\"."
        )
    }

    private fun handleDirectFallback(rawText: String): CommandExecutionOutcome {
        if (rawText.isBlank()) {
            return CommandExecutionOutcome(false, "Didn't Catch That", "Please speak a command in English.")
        }
        val tapped = InAppScreenRegistry.findAndTap(rawText)
        if (tapped != null) {
            return CommandExecutionOutcome(
                success = true,
                title = "Tapped \"${tapped.label}\"",
                detail = "Matched button \"${tapped.label}\".",
                spokenFeedback = "Tapped ${tapped.label}"
            )
        }
        return CommandExecutionOutcome(
            success = false,
            title = "Unknown Command",
            detail = "Heard \"$rawText\". Try \"open Chrome\", \"brightness up\", \"volume up\", \"read screen\", or \"tap <button>\"."
        )
    }

    private fun handleScroll(direction: ScrollDirection): CommandExecutionOutcome {
        val scrolled = InAppScreenRegistry.performScroll(direction)
        val label = when (direction) {
            ScrollDirection.DOWN -> "Scrolled down"
            ScrollDirection.UP -> "Scrolled up"
            ScrollDirection.TOP -> "Scrolled to top"
        }
        return if (scrolled) {
            CommandExecutionOutcome(true, label, "$label on the current screen.")
        } else {
            CommandExecutionOutcome(false, "Scroll Unavailable", "Open a scrollable screen in VoicePilot to scroll by voice.")
        }
    }

    private fun handleOpenApp(appName: String): CommandExecutionOutcome {
        return tryLaunchAppByName(appName) ?: CommandExecutionOutcome(
            success = false,
            title = "App Not Found",
            detail = "Could not find an installed app or game named \"$appName\"."
        )
    }

    private fun tryLaunchAppByName(rawQuery: String): CommandExecutionOutcome? {
        val query = rawQuery.trim().lowercase()
        if (query.isBlank()) return null

        // Special-case system Settings
        if (query == "settings" || query == "device settings") {
            val intent = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return CommandExecutionOutcome(true, "Opened Settings", "Launched Android Settings.")
        }

        // 1. Check known aliases first
        val pm = context.packageManager
        val knownCandidates = knownAppPackages.entries.firstOrNull { (key, _) ->
            query == key || query.contains(key)
        }?.value.orEmpty()

        for (pkg in knownCandidates) {
            val launchIntent = pm.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                val appLabel = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                } catch (_: Exception) {
                    rawQuery.replaceFirstChar { it.uppercase() }
                }
                return CommandExecutionOutcome(
                    success = true,
                    title = "Opened $appLabel",
                    detail = "Launched $appLabel by voice.",
                    spokenFeedback = "Opening $appLabel"
                )
            }
        }

        // 2. Query launchable apps via targeted launcher <queries> intent filter
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }

        val matched = resolveInfos.firstOrNull { info ->
            info.loadLabel(pm).toString().equals(query, ignoreCase = true)
        } ?: resolveInfos.firstOrNull { info ->
            val label = info.loadLabel(pm).toString().lowercase()
            label.contains(query) || query.contains(label)
        }

        if (matched != null) {
            val pkg = matched.activityInfo.packageName
            val launchIntent = pm.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                val label = matched.loadLabel(pm).toString()
                return CommandExecutionOutcome(
                    success = true,
                    title = "Opened $label",
                    detail = "Launched $label by voice.",
                    spokenFeedback = "Opening $label"
                )
            }
        }

        // 3. Fallback for Messages via standard SMS intent
        if (query.contains("message") || query.contains("sms")) {
            val smsIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_APP_MESSAGING)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (smsIntent.resolveActivity(pm) != null) {
                context.startActivity(smsIntent)
                return CommandExecutionOutcome(true, "Opened Messages", "Launched your messaging app.")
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
        _brightnessLevel.value = next
        onBrightnessChange(next)
        val pct = (next * 100).toInt()
        return CommandExecutionOutcome(
            success = true,
            title = "Brightness $pct%",
            detail = "Set screen brightness to $pct%.",
            spokenFeedback = "Brightness set to $pct percent"
        )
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
            LevelAction.MAX -> {
                val maxVol = audioManager.getStreamMaxVolume(stream)
                audioManager.setStreamVolume(stream, maxVol, AudioManager.FLAG_SHOW_UI)
            }
            LevelAction.MUTE -> {
                audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            }
            LevelAction.UNMUTE -> {
                audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
            }
            LevelAction.MIN -> {
                audioManager.setStreamVolume(stream, 1, AudioManager.FLAG_SHOW_UI)
            }
        }
        val pct = readVolumePercent()
        _volumePercent.value = pct
        return CommandExecutionOutcome(
            success = true,
            title = "Volume $pct%",
            detail = "Adjusted media volume to $pct%.",
            spokenFeedback = if (action == LevelAction.MUTE) "" else "Volume $pct percent"
        )
    }

    private fun handleReadScreen(bookOnly: Boolean): CommandExecutionOutcome {
        val bookText = InAppScreenRegistry.getBookText()
        val textToRead = if (bookOnly && bookText.isNotBlank()) {
            bookText
        } else {
            val screenText = InAppScreenRegistry.getCurrentScreenText()
            if (screenText.isNotBlank()) screenText else bookText
        }

        if (textToRead.isBlank()) {
            return CommandExecutionOutcome(
                success = false,
                title = "Nothing to Read",
                detail = "Open the Reader or Voice Hub screen so VoicePilot can read the text aloud."
            )
        }

        speakAloud(textToRead)
        return CommandExecutionOutcome(
            success = true,
            title = if (bookOnly) "Reading Book Aloud" else "Reading Screen Aloud",
            detail = "Reading ${textToRead.split(Regex("\\s+")).size} words in English. Say \"stop reading\" anytime.",
            spokenFeedback = ""
        )
    }

    private fun handleStopReading(): CommandExecutionOutcome {
        stopSpeaking()
        return CommandExecutionOutcome(
            success = true,
            title = "Stopped Reading",
            detail = "Speech playback stopped.",
            spokenFeedback = ""
        )
    }

    private suspend fun handleWhatsApp(recipient: String, message: String): CommandExecutionOutcome {
        val settings = preferences.getSnapshot()
        val matchedContact = settings.quickContacts.firstOrNull {
            it.name.equals(recipient, ignoreCase = true) ||
                it.name.lowercase().contains(recipient.lowercase())
        }
        val encodedMsg = URLEncoder.encode(message, "UTF-8")

        return try {
            if (matchedContact != null) {
                val digits = matchedContact.phoneNumber.filter { it.isDigit() }
                val uri = Uri.parse("https://wa.me/$digits?text=$encodedMsg")
                val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                CommandExecutionOutcome(
                    success = true,
                    title = "WhatsApp to ${matchedContact.name}",
                    detail = "Opened WhatsApp chat with ${matchedContact.name}: \"$message\"",
                    spokenFeedback = "Opening WhatsApp message to ${matchedContact.name}"
                )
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
                CommandExecutionOutcome(
                    success = true,
                    title = "WhatsApp Draft Ready",
                    detail = "Prepared WhatsApp message for $recipient: \"$message\". Add $recipient in Quick Contacts for 1-step direct chat.",
                    spokenFeedback = "Opened WhatsApp with your message for $recipient"
                )
            }
        } catch (e: Exception) {
            CommandExecutionOutcome(
                success = false,
                title = "WhatsApp Unavailable",
                detail = "Could not open WhatsApp: ${e.localizedMessage ?: "app not installed"}."
            )
        }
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
            CommandExecutionOutcome(
                success = true,
                title = "Chrome Search",
                detail = "Searching Chrome for \"$query\".",
                spokenFeedback = "Searching Chrome for $query"
            )
        } catch (e: Exception) {
            CommandExecutionOutcome(false, "Browser Unavailable", "Could not open Chrome search.")
        }
    }

    private fun handleSearchFacebook(query: String): CommandExecutionOutcome {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val uri = Uri.parse("https://www.facebook.com/search/top/?q=$encoded")
        return try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            CommandExecutionOutcome(
                success = true,
                title = "Facebook Search",
                detail = "Searching Facebook for \"$query\".",
                spokenFeedback = "Searching Facebook for $query"
            )
        } catch (e: Exception) {
            CommandExecutionOutcome(false, "Facebook Unavailable", "Could not open Facebook search.")
        }
    }

    private suspend fun handleSetReminder(cmd: VoiceCommand.SetReminder): CommandExecutionOutcome {
        preferences.addReminder(cmd.title, cmd.timeLabel)

        // Also trigger Android system Clock alarm/timer if a time or delay was spoken
        try {
            when {
                cmd.delayMinutes != null -> {
                    val timerIntent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                        putExtra(AlarmClock.EXTRA_LENGTH, cmd.delayMinutes * 60)
                        putExtra(AlarmClock.EXTRA_MESSAGE, cmd.title)
                        putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    if (timerIntent.resolveActivity(context.packageManager) != null) {
                        context.startActivity(timerIntent)
                    }
                }
                cmd.hour24 != null -> {
                    val alarmIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                        putExtra(AlarmClock.EXTRA_HOUR, cmd.hour24)
                        putExtra(AlarmClock.EXTRA_MINUTES, cmd.minute ?: 0)
                        putExtra(AlarmClock.EXTRA_MESSAGE, cmd.title)
                        putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    if (alarmIntent.resolveActivity(context.packageManager) != null) {
                        context.startActivity(alarmIntent)
                    }
                }
            }
        } catch (_: Exception) {
            // Reminder is already persisted safely in VoicePilot
        }

        return CommandExecutionOutcome(
            success = true,
            title = "Reminder Saved",
            detail = "\"${cmd.title}\" (${cmd.timeLabel}).",
            spokenFeedback = "Reminder saved: ${cmd.title}, ${cmd.timeLabel}"
        )
    }

    private fun readVolumePercent(): Int {
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return ((current * 100f) / max).toInt().coerceIn(0, 100)
    }
}
