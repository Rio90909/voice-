package com.example.voice

enum class ScrollDirection { UP, DOWN, TOP }

enum class LevelAction { UP, DOWN, MAX, MIN, MUTE, UNMUTE }

enum class MediaAction { PLAY_PAUSE, NEXT, PREVIOUS, STOP }

enum class RingerTarget { SILENT, VIBRATE, NORMAL }

sealed class VoiceCommand {
    data class TapTarget(val label: String) : VoiceCommand()
    data class LongPressTarget(val label: String) : VoiceCommand()
    data class TapNumber(val number: Int) : VoiceCommand()
    data class LongPressNumber(val number: Int) : VoiceCommand()
    data object ShowNumbers : VoiceCommand()
    data object HideNumbers : VoiceCommand()
    data object ShowGrid : VoiceCommand()
    data object HideGrid : VoiceCommand()
    data class ZoomGrid(val cell: Int) : VoiceCommand()
    data object ResetGrid : VoiceCommand()
    data class Scroll(val direction: ScrollDirection, val steps: Int = 1) : VoiceCommand()
    data class SwipeHorizontal(val left: Boolean) : VoiceCommand()
    data object GoBack : VoiceCommand()
    data object GoHome : VoiceCommand()
    data object OpenRecents : VoiceCommand()
    data object OpenNotifications : VoiceCommand()
    data object OpenQuickSettings : VoiceCommand()
    data object TakeScreenshot : VoiceCommand()
    data object GoForward : VoiceCommand()
    data object CloseCurrent : VoiceCommand()
    data object CloseAllApps : VoiceCommand()
    data object OpenPowerMenu : VoiceCommand()
    data object LockPhone : VoiceCommand()
    data class OpenSystemSetting(val settingKey: String, val label: String) : VoiceCommand()
    data class OpenApp(val appName: String) : VoiceCommand()
    data class Brightness(val action: LevelAction, val explicitPercent: Int? = null) : VoiceCommand()
    data class Volume(val action: LevelAction) : VoiceCommand()
    data class AdjustEverything(val increase: Boolean, val maxOrMin: Boolean = false) : VoiceCommand()
    data class SetFlashlight(val on: Boolean) : VoiceCommand()
    data class MediaControl(val action: MediaAction) : VoiceCommand()
    data class SetRingerMode(val mode: RingerTarget) : VoiceCommand()
    data class TextEditAction(val kind: String) : VoiceCommand()
    data class SetSpeechLanguage(val languageTag: String, val displayLabel: String) : VoiceCommand()
    data class ReadScreen(val bookOnly: Boolean = false) : VoiceCommand()
    data object ExplainScreen : VoiceCommand()
    data object StopReading : VoiceCommand()
    data class GoToChapter(val chapterNumber: Int) : VoiceCommand()
    data class SendWhatsApp(val recipient: String, val message: String) : VoiceCommand()
    data class ScheduleWhatsApp(val recipient: String, val message: String, val delayMinutes: Int) : VoiceCommand()
    data class SearchChrome(val query: String) : VoiceCommand()
    data class SearchFacebook(val query: String) : VoiceCommand()
    data class SetReminder(
        val title: String,
        val timeLabel: String,
        val hour24: Int? = null,
        val minute: Int? = null,
        val delayMinutes: Int? = null
    ) : VoiceCommand()
    data class RememberFact(val fact: String) : VoiceCommand()
    data object RecallMemory : VoiceCommand()
    data class ForgetFact(val query: String) : VoiceCommand()
    data class RunScript(val scriptName: String) : VoiceCommand()
    data class ShiftTone(val tone: OfflineTone) : VoiceCommand()
    data object RunDoctor : VoiceCommand()
    data object WhySlowDiagnostics : VoiceCommand()
    data object AskSource : VoiceCommand()
    data class ConfirmAnswer(val confirmed: Boolean) : VoiceCommand()
    data class SetTalkBack(val enabled: Boolean) : VoiceCommand()
    data class SetAlwaysListening(val enabled: Boolean) : VoiceCommand()
    data class SetDrivingMode(val enabled: Boolean) : VoiceCommand()
    data object FamilyCheckIn : VoiceCommand()
    data class NavigateTab(val tabKey: String) : VoiceCommand()
    // v3 Phase 2 (#19/#24/#17): answer/end calls, take a photo, open a
    // website by name, type into the focused box, start an agent task.
    data object AnswerCall : VoiceCommand()
    data object EndCall : VoiceCommand()
    data object TakePhoto : VoiceCommand()
    data class OpenWebsite(val target: String) : VoiceCommand()
    data class TypeText(val text: String) : VoiceCommand()
    data class StartAgentTask(val instruction: String) : VoiceCommand()
    data class DirectMatchOrUnknown(val rawText: String) : VoiceCommand()
}

/**
 * Multilingual Voice Access command parser (English, Roman Urdu, Urdu script, and general commands).
 * Supports Show Numbers, Zoomable Show Grid, Global Phone Controls, Brightness/Volume/"Increase Everything",
 * Open Any App, WhatsApp, Chrome/Facebook search, Memory, Scripts, and Confirmation Yes/No.
 */
object VoiceCommandParser {

    private val spokenNumbers = mapOf(
        "one" to 1, "ek" to 1, "aik" to 1, "ایک" to 1, "۱" to 1,
        "two" to 2, "do" to 2, "دو" to 2, "۲" to 2,
        "three" to 3, "teen" to 3, "تین" to 3, "۳" to 3,
        "four" to 4, "char" to 4, "chaar" to 4, "چار" to 4, "۴" to 4,
        "five" to 5, "panch" to 5, "paanch" to 5, "پانچ" to 5, "۵" to 5,
        "six" to 6, "che" to 6, "chhe" to 6, "چھ" to 6, "۶" to 6,
        "seven" to 7, "saat" to 7, "sat" to 7, "سات" to 7, "۷" to 7,
        "eight" to 8, "aath" to 8, "ath" to 8, "آٹھ" to 8, "۸" to 8,
        "nine" to 9, "nau" to 9, "نو" to 9, "۹" to 9,
        "ten" to 10, "das" to 10, "دس" to 10
    )

    fun parse(rawTranscript: String): VoiceCommand {
        val cleaned = rawTranscript.trim()
        if (cleaned.isEmpty()) return VoiceCommand.DirectMatchOrUnknown("")

        val lower = cleaned.lowercase()
            .replace(Regex("^(hey\\s+voicepilot|voicepilot|ok\\s+voicepilot|please)[,\\s]+"), "")
            .trim()

        // 1. Confirmation answers (Silence-means-No / Read-back before send / Money gate)
        if (lower in setOf("yes", "send it", "confirm", "haan", "han", "ji", "ہاں", "جی", "ok send", "go ahead", "do it")) {
            return VoiceCommand.ConfirmAnswer(true)
        }
        if (lower in setOf("no", "cancel", "nahi", "nahin", "نہیں", "dont send", "don't send", "abort", "stop that")) {
            return VoiceCommand.ConfirmAnswer(false)
        }

        // 2. Language switching by voice ("switch to Urdu", "any language", "English mode")
        parseLanguageSwitch(lower)?.let { return it }

        // 3. Exact Urdu + English navigation & global Voice Access actions
        when {
            lower.contains("neeche jao") || lower.contains("niche jao") || lower.contains("neche jao") ||
                lower.contains("نیچے جاؤ") || lower.contains("نیچے") && lower.contains("سکرول") ->
                return VoiceCommand.Scroll(ScrollDirection.DOWN)
            lower.contains("upar jao") || lower.contains("oopar jao") ||
                lower.contains("اوپر جاؤ") || lower.contains("اوپر") && lower.contains("سکرول") ->
                return VoiceCommand.Scroll(ScrollDirection.UP)
            lower.contains("aage jao") || lower.contains("age jao") || lower.contains("آگے جاؤ") ->
                return VoiceCommand.GoForward
            lower.contains("peeche jao") || lower.contains("piche jao") || lower.contains("پیچھے جاؤ") ->
                return VoiceCommand.GoBack
            lower.contains("ghar jao") || lower.contains("home screen") || lower == "go home" || lower == "home" || lower == "ہوم" ->
                return VoiceCommand.GoHome
            lower.contains("recent apps") || lower == "recents" || lower == "overview" || lower.contains("حالیہ ایپس") ->
                return VoiceCommand.OpenRecents
            lower.contains("open notifications") || lower.contains("show notifications") ||
                lower.contains("notifications dikhao") || lower == "notifications" || lower.contains("نوٹیفکیشن") ->
                return VoiceCommand.OpenNotifications
            lower.contains("quick settings") || lower.contains("control center") ->
                return VoiceCommand.OpenQuickSettings
            lower.contains("take screenshot") || lower.contains("screenshot lo") ||
                lower == "screenshot" || lower.contains("اسکرین شاٹ") ->
                return VoiceCommand.TakeScreenshot
            // Flashlight / Torch (English + Urdu) — check before generic "band karo"
            lower.contains("flashlight on") || lower.contains("turn on flashlight") || lower.contains("torch on") ||
                lower.contains("turn on torch") || lower.contains("torch jalao") || lower.contains("light on") ->
                return VoiceCommand.SetFlashlight(on = true)
            lower.contains("flashlight off") || lower.contains("turn off flashlight") || lower.contains("torch off") ||
                lower.contains("turn off torch") || lower.contains("torch band") || lower.contains("flashlight band") ||
                lower.contains("light off") ->
                return VoiceCommand.SetFlashlight(on = false)
            lower in setOf("close all", "close all apps", "close everything", "sab band kar do", "sab band karo") ->
                return VoiceCommand.CloseAllApps
            lower in setOf("power menu", "restart menu", "shutdown menu") ->
                return VoiceCommand.OpenPowerMenu
            lower.contains("band kar do") || lower.contains("band kardo") || lower.contains("band karo") ||
                lower.contains("بند کر دو") || lower in setOf("close", "exit", "exit app") ->
                return VoiceCommand.CloseCurrent
            lower.contains("phone ko lock kar do") || lower.contains("phone lock kar do") ||
                lower.contains("lock the phone") || lower.contains("lock phone") || lower.contains("فون کو لاک کر دو") ->
                return VoiceCommand.LockPhone
            lower in setOf("swipe left", "scroll left", "go left", "bayen", "بائیں", "left", "wrong") ->
                return VoiceCommand.SwipeHorizontal(left = true)
            lower in setOf("swipe right", "scroll right", "go right", "dayen", "دائیں", "right") ->
                return VoiceCommand.SwipeHorizontal(left = false)
            // Media Playback (English + Urdu)
            lower in setOf("play music", "pause music", "resume music", "play pause", "pause", "resume") ->
                return VoiceCommand.MediaControl(MediaAction.PLAY_PAUSE)
            lower in setOf("next song", "next track", "skip song", "skip track", "agla gana") ->
                return VoiceCommand.MediaControl(MediaAction.NEXT)
            lower in setOf("previous song", "previous track", "last song", "pichla gana") ->
                return VoiceCommand.MediaControl(MediaAction.PREVIOUS)
            lower in setOf("stop music", "stop media") ->
                return VoiceCommand.MediaControl(MediaAction.STOP)
            // Ringer Mode (English + Urdu)
            lower.contains("silent mode") || lower.contains("phone silent") || lower == "put on silent" ->
                return VoiceCommand.SetRingerMode(RingerTarget.SILENT)
            lower.contains("vibrate mode") || lower.contains("phone vibrate") || lower == "vibrate on" ->
                return VoiceCommand.SetRingerMode(RingerTarget.VIBRATE)
            lower.contains("normal mode") || lower.contains("ring mode") || lower.contains("ringer normal") ->
                return VoiceCommand.SetRingerMode(RingerTarget.NORMAL)
            // Global voice text editing across apps
            lower in setOf("select all", "select all text") ->
                return VoiceCommand.TextEditAction("select_all")
            lower in setOf("copy", "copy text", "copy that") ->
                return VoiceCommand.TextEditAction("copy")
            lower in setOf("paste", "paste text", "paste here") ->
                return VoiceCommand.TextEditAction("paste")
            // v3 Phase 3 fix #34 — voice editing in ANY app, not just the
            // keyboard: delete / correct / next field / send, by voice.
            lower in setOf("delete word", "delete last word", "erase last word", "delete that word") ->
                return VoiceCommand.TextEditAction("delete_word")
            // v3 Phase 4 fix #60 — delete ONE letter at a time.
            lower in setOf("delete letter", "delete one letter", "delete last letter", "erase last letter", "backspace") ->
                return VoiceCommand.TextEditAction("delete_letter")
            lower in setOf("correct last word", "fix last word", "correct that", "fix that") ->
                return VoiceCommand.TextEditAction("delete_word")
            lower in setOf("delete all", "clear all", "delete everything", "clear everything") ->
                return VoiceCommand.TextEditAction("delete_all")
            lower in setOf("next field", "next box", "go to next field") ->
                return VoiceCommand.TextEditAction("next_field")
            lower in setOf("send message", "press send", "tap send") ->
                return VoiceCommand.TextEditAction("send")
        }

        // 4. Voice Access Show Numbers & Zoomable Show Grid (English + Urdu)
        if (lower in setOf("show numbers", "numbers", "show number", "number overlay", "numbers dikhao", "number dikhao", "نمبر دکھاؤ")) {
            return VoiceCommand.ShowNumbers
        }
        if (lower in setOf("hide numbers", "clear numbers", "close numbers", "numbers hatao", "نمبر ہٹاؤ")) {
            return VoiceCommand.HideNumbers
        }
        if (lower in setOf("show grid", "grid", "open grid", "grid dikhao", "show the grid", "گرڈ دکھاؤ")) {
            return VoiceCommand.ShowGrid
        }
        if (lower in setOf("hide grid", "clear grid", "close grid", "grid hatao", "گرڈ ہٹاؤ")) {
            return VoiceCommand.HideGrid
        }
        if (lower in setOf("reset grid", "full grid", "zoom out grid", "zoom out")) {
            return VoiceCommand.ResetGrid
        }

        // Zoom into a 3x3 grid cell ("zoom 5", "zoom grid 5", "zoom paanch")
        val zoomMatch = Regex("^(?:zoom|subdivide|focus)(?:\\s+(?:in|on|grid|square|cell))?\\s+(\\S+)$").find(lower)
        if (zoomMatch != null) {
            val num = parseSpokenNumber(zoomMatch.groupValues[1])
            if (num != null && num in 1..9) {
                return VoiceCommand.ZoomGrid(num)
            }
        }

        // Long press by number or label ("long press 3", "hold 5", "long press Chrome")
        val longPressMatch = Regex("^(?:long\\s+press|long\\s+tap|press\\s+and\\s+hold|hold)\\s+(?:on\\s+|number\\s+)?(.+)$").find(lower)
        if (longPressMatch != null) {
            val target = longPressMatch.groupValues[1].trim()
            val num = parseSpokenNumber(target)
            return if (num != null && num in 1..40) {
                VoiceCommand.LongPressNumber(num)
            } else {
                VoiceCommand.LongPressTarget(target)
            }
        }

        // Tap by digit or spoken English/Urdu number ("7", "tap 5", "click three", "paanch")
        val numTapMatch = Regex("^(?:tap|click|press|number|grid|cell)?\\s*(\\S+)$").find(lower)
        if (numTapMatch != null) {
            val token = numTapMatch.groupValues[1].trim()
            val num = parseSpokenNumber(token)
            if (num != null && num in 1..40) {
                return VoiceCommand.TapNumber(num)
            }
        }

        // 5. Go down / Go up / Go back / Go forward / Close it
        when {
            // v3 Phase 4 fix #54 — Rio's short words: "down" goes down,
            // "up" goes up, "double down" goes down more, "double up" goes
            // up more, and "double" alone means up. "wrong" (opposite of
            // right) means left — see the swipe sets above.
            lower in setOf("double down", "down down", "scroll down twice") ->
                return VoiceCommand.Scroll(ScrollDirection.DOWN, steps = 2)
            lower in setOf("double up", "up up", "scroll up twice") ->
                return VoiceCommand.Scroll(ScrollDirection.UP, steps = 2)
            lower == "double" ->
                return VoiceCommand.Scroll(ScrollDirection.UP, steps = 1)
            lower in setOf("go down", "scroll down", "page down", "move down", "swipe down",
                "go down please", "scroll down please", "scroll down a little", "go down a bit",
                "down", "neeche scroll karo", "neeche scroll") ->
                return VoiceCommand.Scroll(ScrollDirection.DOWN)
            lower in setOf("go up", "scroll up", "page up", "move up", "swipe up",
                "go up please", "scroll up please", "scroll up a little", "go up a bit",
                "up", "upar scroll karo", "upar scroll") ->
                return VoiceCommand.Scroll(ScrollDirection.UP)
            lower in setOf("scroll to top", "go to top", "top", "sab se upar") ->
                return VoiceCommand.Scroll(ScrollDirection.TOP)
            lower in setOf("go back", "back", "wapas", "واپس") ->
                return VoiceCommand.GoBack
            lower in setOf("go forward", "forward", "next") ->
                return VoiceCommand.GoForward
            lower in setOf("close it", "close app", "dismiss") ->
                return VoiceCommand.CloseCurrent
        }

        // 6. "Increase everything" / "Decrease everything" / "Max everything" (Brightness + All Volumes together)
        if (lower.contains("everything") || lower.contains("sab barhao") || lower.contains("sab zyada") ||
            lower.contains("sab kam") || lower.contains("سب بڑھاؤ") || lower.contains("سب کم")
        ) {
            val isMax = lower.contains("max") || lower.contains("full") || lower.contains("highest")
            val isMin = lower.contains("min") || lower.contains("lowest")
            val isDown = isMin || lower.contains("decrease") || lower.contains("lower") ||
                lower.contains("down") || lower.contains("kam") || lower.contains("کم")
            val isUp = isMax || lower.contains("increase") || lower.contains("raise") ||
                lower.contains("up") || lower.contains("barhao") || lower.contains("zyada") ||
                lower.contains("بڑھاؤ") || lower.contains("زیادہ")
            if (isDown) return VoiceCommand.AdjustEverything(increase = false, maxOrMin = isMin)
            if (isUp) return VoiceCommand.AdjustEverything(increase = true, maxOrMin = isMax)
        }

        // 7. Audiobook chapters ("go to chapter 3")
        val chapterMatch = Regex("\\b(?:go\\s+to\\s+|open\\s+|read\\s+)?chapter\\s+(\\d{1,3}|one|two|three|four|five)\\b").find(lower)
        if (chapterMatch != null) {
            val num = parseSpokenNumber(chapterMatch.groupValues[1]) ?: 1
            return VoiceCommand.GoToChapter(num)
        }

        // 8. Stop reading / Explain screen / Read screen or book
        if (Regex("^(stop\\s+(reading|speaking|talking)|be\\s+quiet|quiet|pause\\s+reading|chup\\s+ho\\s+jao|خاموش)\\b").containsMatchIn(lower)) {
            return VoiceCommand.StopReading
        }
        if (lower.contains("what is on my screen") || lower.contains("explain the screen") ||
            lower.contains("describe the screen") || lower.contains("screen par kya hai")
        ) {
            return VoiceCommand.ExplainScreen
        }
        if (Regex("\\b(read\\s+(the\\s+)?(book|story|chapter|audiobook)|kitab\\s+parho)\\b").containsMatchIn(lower)) {
            return VoiceCommand.ReadScreen(bookOnly = true)
        }
        if (Regex("\\b(read\\s+(the\\s+)?(screen|text|page|this|aloud)|read\\s+out\\s+loud|speak\\s+screen|screen\\s+parho)\\b").containsMatchIn(lower)) {
            return VoiceCommand.ReadScreen(bookOnly = false)
        }

        // 9. Doctor audit / Why slow / Source check / Family check-in
        if (lower in setOf("doctor", "run doctor", "audit", "health check", "system check")) {
            return VoiceCommand.RunDoctor
        }
        if (lower.contains("why is voicepilot slow") || lower.contains("why are you slow") || lower.contains("diagnostics")) {
            return VoiceCommand.WhySlowDiagnostics
        }
        if (lower.contains("where did you get that") || lower.contains("what is your source") || lower.contains("sources")) {
            return VoiceCommand.AskSource
        }
        if (lower.contains("family check in") || lower.contains("check in") || lower.contains("family room")) {
            return VoiceCommand.FamilyCheckIn
        }

        // 10. Mode toggles (Talk-back optional, Always-listening, Driving mode)
        if (lower.contains("talk back off") || lower.contains("stay quiet") || lower.contains("quiet mode on")) {
            return VoiceCommand.SetTalkBack(false)
        }
        if (lower.contains("talk back on") || lower.contains("speak back") || lower.contains("quiet mode off")) {
            return VoiceCommand.SetTalkBack(true)
        }
        if (lower.contains("always listening on") || lower.contains("start always listening") || lower.contains("keep listening")) {
            return VoiceCommand.SetAlwaysListening(true)
        }
        if (lower.contains("always listening off") || lower.contains("stop always listening") || lower.contains("stop listening")) {
            return VoiceCommand.SetAlwaysListening(false)
        }
        if (lower.contains("driving mode on") || lower.contains("start driving mode")) {
            return VoiceCommand.SetDrivingMode(true)
        }
        if (lower.contains("driving mode off") || lower.contains("stop driving mode")) {
            return VoiceCommand.SetDrivingMode(false)
        }

        // 11. Offline tone shifting ("make this sound professional")
        if (lower.contains("make this sound") || lower.contains("make it sound") || lower.contains("change tone")) {
            return when {
                lower.contains("friendly") || lower.contains("casual") -> VoiceCommand.ShiftTone(OfflineTone.FRIENDLY)
                lower.contains("short") || lower.contains("direct") -> VoiceCommand.ShiftTone(OfflineTone.SHORT_DIRECT)
                lower.contains("polite") -> VoiceCommand.ShiftTone(OfflineTone.POLITE)
                else -> VoiceCommand.ShiftTone(OfflineTone.PROFESSIONAL)
            }
        }

        // 12. Memory control by voice
        if (lower.contains("what do you remember") || lower.contains("my memory") || lower.contains("list memory")) {
            return VoiceCommand.RecallMemory
        }
        val rememberMatch = Regex("^remember\\s+(?:that\\s+)?(.+)", RegexOption.IGNORE_CASE).find(cleaned)
        if (rememberMatch != null) {
            return VoiceCommand.RememberFact(rememberMatch.groupValues[1].trim())
        }
        val forgetMatch = Regex("^forget\\s+(?:that\\s+|about\\s+)?(.+)", RegexOption.IGNORE_CASE).find(cleaned)
        if (forgetMatch != null) {
            return VoiceCommand.ForgetFact(forgetMatch.groupValues[1].trim())
        }

        // 13. Do-it-once script replay
        val scriptMatch = Regex("^(?:run|replay|play)\\s+script\\s+(.+)", RegexOption.IGNORE_CASE).find(cleaned)
        if (scriptMatch != null) {
            return VoiceCommand.RunScript(scriptMatch.groupValues[1].trim())
        }

        // 14. Brightness & Volume (English + Roman Urdu + Urdu script)
        if (lower.contains("brightness") || lower.contains("brighter") || lower.contains("dimmer") ||
            lower.contains("roshni") || lower.contains("روشنی") || lower.contains("screen light")
        ) {
            val pct = Regex("(\\d{1,3})\\s*%?").find(lower)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(5, 100)
            return when {
                pct != null -> VoiceCommand.Brightness(LevelAction.UP, explicitPercent = pct)
                lower.contains("max") || lower.contains("full") || lower.contains("پوری") ->
                    VoiceCommand.Brightness(LevelAction.MAX)
                lower.contains("min") || lower.contains("lowest") ->
                    VoiceCommand.Brightness(LevelAction.MIN)
                lower.contains("down") || lower.contains("lower") || lower.contains("dim") ||
                    lower.contains("decrease") || lower.contains("kam") || lower.contains("halki") || lower.contains("کم") ->
                    VoiceCommand.Brightness(LevelAction.DOWN)
                else -> VoiceCommand.Brightness(LevelAction.UP)
            }
        }
        if (lower.contains("volume") || lower.contains("louder") || lower.contains("quieter") ||
            lower == "mute" || lower == "unmute" ||
            lower.contains("awaz") || lower.contains("aawaz") || lower.contains("آواز") ||
            (lower.contains("sound") && (lower.contains("up") || lower.contains("down") || lower.contains("increase") || lower.contains("decrease") || lower.contains("max")))
        ) {
            return when {
                lower.contains("unmute") || lower.contains("awaz kholo") -> VoiceCommand.Volume(LevelAction.UNMUTE)
                lower.contains("mute") || lower.contains("silent") || lower.contains("awaz band") || lower.contains("آواز بند") ->
                    VoiceCommand.Volume(LevelAction.MUTE)
                lower.contains("max") || lower.contains("full") || lower.contains("پوری") ->
                    VoiceCommand.Volume(LevelAction.MAX)
                lower.contains("down") || lower.contains("lower") || lower.contains("quieter") ||
                    lower.contains("decrease") || lower.contains("kam") || lower.contains("آہستہ") || lower.contains("کم") ->
                    VoiceCommand.Volume(LevelAction.DOWN)
                else -> VoiceCommand.Volume(LevelAction.UP)
            }
        }

        // 15. Scheduled WhatsApp
        val schedWa = Regex(
            "schedule\\s+(?:a\\s+)?whatsapp\\s+(?:message\\s+)?to\\s+([a-zA-Z][a-zA-Z\\s]{0,24}?)\\s+in\\s+(\\d{1,3})\\s+minute(?:s)?\\s+(?:saying\\s+)?(.+)",
            RegexOption.IGNORE_CASE
        ).find(cleaned)
        if (schedWa != null) {
            val recipient = schedWa.groupValues[1].trim()
            val mins = schedWa.groupValues[2].toIntOrNull()?.coerceIn(1, 1440) ?: 5
            val msg = EnglishGrammarFixer.fix(schedWa.groupValues[3].trim()).fixed
            return VoiceCommand.ScheduleWhatsApp(recipient, msg, mins)
        }

        // 16. WhatsApp message
        val waPatterns = listOf(
            Regex("(?:send\\s+(?:a\\s+)?)?whatsapp\\s+(?:message\\s+)?to\\s+([a-zA-Z][a-zA-Z\\s]{0,24}?)\\s+(?:saying|that|message|:)\\s+(.+)", RegexOption.IGNORE_CASE),
            Regex("(?:send\\s+(?:a\\s+)?)?message\\s+to\\s+([a-zA-Z][a-zA-Z\\s]{0,24}?)\\s+on\\s+whatsapp\\s+(?:saying\\s+)?(.+)", RegexOption.IGNORE_CASE),
            Regex("whatsapp\\s+to\\s+([a-zA-Z]+)\\s+(.+)", RegexOption.IGNORE_CASE),
            Regex("whatsapp\\s+([a-zA-Z]+)\\s+(?:saying\\s+)?(.+)", RegexOption.IGNORE_CASE)
        )
        for (pattern in waPatterns) {
            val m = pattern.find(cleaned)
            if (m != null) {
                val recipient = m.groupValues[1].trim()
                val fixedMsg = EnglishGrammarFixer.fix(m.groupValues[2].trim()).fixed
                return VoiceCommand.SendWhatsApp(recipient, fixedMsg)
            }
        }

        // 17. Search Facebook & Search Chrome
        val fbPatterns = listOf(
            Regex("search\\s+facebook\\s+(?:for\\s+)?(.+)", RegexOption.IGNORE_CASE),
            Regex("(?:find|look\\s+up|search)\\s+(.+?)\\s+on\\s+facebook", RegexOption.IGNORE_CASE)
        )
        for (p in fbPatterns) {
            p.find(cleaned)?.let { return VoiceCommand.SearchFacebook(it.groupValues[1].trim()) }
        }

        val chromePatterns = listOf(
            Regex("search\\s+(?:chrome|google|the\\s+web|web|browser|internet)\\s+(?:for\\s+)?(.+)", RegexOption.IGNORE_CASE),
            Regex("(?:find|look\\s+up|search)\\s+(.+?)\\s+(?:on|in)\\s+(?:chrome|google)", RegexOption.IGNORE_CASE),
            Regex("^(?:google|search\\s+for|search)\\s+(.+)", RegexOption.IGNORE_CASE)
        )
        for (p in chromePatterns) {
            p.find(cleaned)?.let { return VoiceCommand.SearchChrome(it.groupValues[1].trim()) }
        }

        // 18. Set reminder
        val remMatch = Regex("^(?:set\\s+(?:a\\s+)?reminder(?:\\s+to|\\s+for)?|remind\\s+me\\s+to|set\\s+(?:an\\s+)?alarm(?:\\s+for)?)\\s+(.+)", RegexOption.IGNORE_CASE).find(lower)
        if (remMatch != null) {
            return parseReminderDetails(remMatch.groupValues[1].trim())
        }

        // 18b. v3 Phase 2: calls, photo, website, typing, agent tasks.
        if (lower.contains("answer") && (lower.contains("call") || lower.contains("phone"))) {
            return VoiceCommand.AnswerCall
        }
        if ((lower.contains("end call") || lower.contains("hang up") || lower.contains("cut the call") || lower.contains("call khatam"))) {
            return VoiceCommand.EndCall
        }
        if (lower.contains("take a photo") || lower.contains("take photo") || lower.contains("take a picture") || lower.contains("photo lo") || lower.contains("tasveer lo")) {
            return VoiceCommand.TakePhoto
        }
        val websiteMatch = Regex("^(?:open|go to|go to the)\\s+(?:website\\s+)?([a-z0-9-]+(?:\\.[a-z]{2,})+)(?:\\s.*)?$", RegexOption.IGNORE_CASE).find(cleaned)
        if (websiteMatch != null) {
            return VoiceCommand.OpenWebsite(websiteMatch.groupValues[1].trim())
        }
        val typeMatch = Regex("^type\\s+(?:in\\s+(?:the\\s+)?(?:search\\s+box|box|field)\\s+)?(.+)$", RegexOption.IGNORE_CASE).find(cleaned)
        if (typeMatch != null && typeMatch.groupValues[1].trim().length >= 2) {
            return VoiceCommand.TypeText(typeMatch.groupValues[1].trim())
        }
        val agentMatch = Regex("^(?:find me|find|search all|search)\\s+(.+?)\\s+(?:on|in)\\s+facebook\\s+groups?$", RegexOption.IGNORE_CASE).find(cleaned)
            ?: Regex("^find me\\s+(.+)$", RegexOption.IGNORE_CASE).find(cleaned)
        if (agentMatch != null) {
            return VoiceCommand.StartAgentTask(agentMatch.groupValues[1].trim())
        }

        // 19. Internal tab shortcuts
        when (lower) {
            "open setup", "open home" -> return VoiceCommand.NavigateTab("setup")
            "open voice hub", "voice hub", "open control" -> return VoiceCommand.NavigateTab("hub")
            "open keyboard", "open reader", "open audiobook" -> return VoiceCommand.NavigateTab("keyboard")
            "open memory", "open vault", "open scripts" -> return VoiceCommand.NavigateTab("memory")
            "open voice lock", "open safety" -> return VoiceCommand.NavigateTab("owner")
        }

        // 20. Direct Android System Settings deep links ("open wifi", "open bluetooth", "open settings", etc.)
        parseSystemSetting(lower)?.let { return it }

        // 21. Tap by label / Open any app OR anything written on screen (English + Roman Urdu + Urdu script)
        val tapMatch = Regex("^(?:tap|click|press|select|hit|touch|dabao)\\s+(?:on\\s+)?(?:the\\s+(?:button|thing)\\s+that\\s+says\\s+)?(.+)", RegexOption.IGNORE_CASE).find(lower)
        if (tapMatch != null) {
            return VoiceCommand.TapTarget(tapMatch.groupValues[1].trim())
        }

        val urduOpenSuffix = Regex("^(.+?)\\s+(?:kholo|khol\\s+do|open\\s+karo|open\\s+kardo|chalao|کھولو|اوپن\\s+کرو)$").find(lower)
        if (urduOpenSuffix != null) {
            val targetApp = urduOpenSuffix.groupValues[1].trim()
            if (targetApp.isNotBlank()) {
                parseSystemSetting("open $targetApp")?.let { return it }
                return VoiceCommand.OpenApp(targetApp)
            }
        }

        val urduOpenPrefix = Regex("^(?:kholo|کھولو)\\s+(.+)$").find(lower)
        if (urduOpenPrefix != null) {
            val targetApp = urduOpenPrefix.groupValues[1].trim()
            if (targetApp.isNotBlank()) {
                parseSystemSetting("open $targetApp")?.let { return it }
                return VoiceCommand.OpenApp(targetApp)
            }
        }

        val openMatch = Regex("^(?:open|launch|start|run|play)\\s+(.+)", RegexOption.IGNORE_CASE).find(lower)
        if (openMatch != null) {
            val target = openMatch.groupValues[1].trim()
            parseSystemSetting("open $target")?.let { return it }
            return VoiceCommand.OpenApp(target)
        }

        return VoiceCommand.DirectMatchOrUnknown(cleaned)
    }

    private fun parseSystemSetting(lower: String): VoiceCommand.OpenSystemSetting? {
        val cleaned = lower.removePrefix("open ").removePrefix("show ").removePrefix("go to ").trim()
        return when (cleaned) {
            "settings", "setting", "phone settings", "device settings", "system settings", "سیٹنگز" ->
                VoiceCommand.OpenSystemSetting("main", "Settings")
            "wifi", "wi-fi", "wifi settings", "wi-fi settings", "internet settings" ->
                VoiceCommand.OpenSystemSetting("wifi", "Wi-Fi Settings")
            "bluetooth", "bluetooth settings" ->
                VoiceCommand.OpenSystemSetting("bluetooth", "Bluetooth Settings")
            "display", "display settings", "screen settings", "brightness settings" ->
                VoiceCommand.OpenSystemSetting("display", "Display Settings")
            "sound", "sound settings", "volume settings", "audio settings" ->
                VoiceCommand.OpenSystemSetting("sound", "Sound Settings")
            "battery", "battery settings" ->
                VoiceCommand.OpenSystemSetting("battery", "Battery Settings")
            "storage", "storage settings", "memory settings" ->
                VoiceCommand.OpenSystemSetting("storage", "Storage Settings")
            "apps", "app settings", "manage apps", "applications" ->
                VoiceCommand.OpenSystemSetting("apps", "App Settings")
            "location", "location settings", "gps", "gps settings" ->
                VoiceCommand.OpenSystemSetting("location", "Location Settings")
            "airplane mode", "airplane mode settings", "flight mode" ->
                VoiceCommand.OpenSystemSetting("airplane", "Airplane Mode")
            "accessibility", "accessibility settings" ->
                VoiceCommand.OpenSystemSetting("accessibility", "Accessibility Settings")
            "keyboard settings", "input settings", "language settings" ->
                VoiceCommand.OpenSystemSetting("keyboard", "Keyboard Settings")
            "security", "security settings", "privacy settings" ->
                VoiceCommand.OpenSystemSetting("security", "Security Settings")
            "date and time", "date settings", "time settings" ->
                VoiceCommand.OpenSystemSetting("date", "Date & Time")
            "hotspot", "mobile network", "network settings", "wireless settings" ->
                VoiceCommand.OpenSystemSetting("wireless", "Network Settings")
            else -> null
        }
    }

    private fun parseLanguageSwitch(lower: String): VoiceCommand.SetSpeechLanguage? {
        val asksSwitch = lower.contains("switch to") || lower.contains("listen in") ||
            lower.contains("language") || lower.endsWith("mode") || lower.contains("zaban")
        if (!asksSwitch) return null
        return when {
            lower.contains("urdu") || lower.contains("اردو") ->
                VoiceCommand.SetSpeechLanguage("ur-PK", "اردو Urdu")
            lower.contains("english") || lower.contains("انگریزی") ->
                VoiceCommand.SetSpeechLanguage("en-US", "English")
            lower.contains("hindi") || lower.contains("हिन्दी") ->
                VoiceCommand.SetSpeechLanguage("hi-IN", "हिन्दी Hindi")
            lower.contains("arabic") || lower.contains("عربی") || lower.contains("العربية") ->
                VoiceCommand.SetSpeechLanguage("ar-SA", "العربية Arabic")
            lower.contains("spanish") || lower.contains("español") ->
                VoiceCommand.SetSpeechLanguage("es-ES", "Español")
            lower.contains("french") || lower.contains("français") ->
                VoiceCommand.SetSpeechLanguage("fr-FR", "Français")
            lower.contains("any") || lower.contains("auto") || lower.contains("all") ->
                VoiceCommand.SetSpeechLanguage("auto", "Any (Auto)")
            else -> null
        }
    }

    private fun parseSpokenNumber(token: String): Int? {
        val clean = token.trim().lowercase().trimEnd('.', ',', '!', '?')
        return clean.toIntOrNull() ?: spokenNumbers[clean]
    }

    private fun parseReminderDetails(body: String): VoiceCommand.SetReminder {
        val inMins = Regex("\\bin\\s+(\\d{1,3})\\s+minute(?:s)?\\b", RegexOption.IGNORE_CASE).find(body)
        if (inMins != null) {
            val mins = inMins.groupValues[1].toIntOrNull() ?: 5
            val title = EnglishGrammarFixer.fix(body.replace(inMins.value, "").trim().ifBlank { "Voice reminder" }, false).fixed
            return VoiceCommand.SetReminder(title, "In $mins min", delayMinutes = mins)
        }
        val atTime = Regex("\\bat\\s+(\\d{1,2})(?::|\\s+)?(\\d{2})?\\s*(am|pm|a\\.m\\.|p\\.m\\.)?\\b", RegexOption.IGNORE_CASE).find(body)
        if (atTime != null) {
            var hour = atTime.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: 9
            val minute = atTime.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
            val amPm = atTime.groupValues[3].lowercase().replace(".", "")
            if (amPm == "pm" && hour in 1..11) hour += 12
            if (amPm == "am" && hour == 12) hour = 0
            val title = EnglishGrammarFixer.fix(body.replace(atTime.value, "").trim().ifBlank { "Voice reminder" }, false).fixed
            val dHour = when { hour == 0 -> 12; hour > 12 -> hour - 12; else -> hour }
            val suf = if (hour >= 12) "PM" else "AM"
            return VoiceCommand.SetReminder(title, "$dHour:${minute.toString().padStart(2, '0')} $suf", hour24 = hour, minute = minute)
        }
        val title = EnglishGrammarFixer.fix(body, false).fixed
        return VoiceCommand.SetReminder(title.ifBlank { "Voice reminder" }, "Saved")
    }
}
