package com.example.voice

enum class ScrollDirection { UP, DOWN, TOP }

enum class LevelAction { UP, DOWN, MAX, MIN, MUTE, UNMUTE }

sealed class VoiceCommand {
    data class TapTarget(val label: String) : VoiceCommand()
    data class Scroll(val direction: ScrollDirection) : VoiceCommand()
    data class OpenApp(val appName: String) : VoiceCommand()
    data class Brightness(val action: LevelAction, val explicitPercent: Int? = null) : VoiceCommand()
    data class Volume(val action: LevelAction) : VoiceCommand()
    data class ReadScreen(val bookOnly: Boolean = false) : VoiceCommand()
    data object StopReading : VoiceCommand()
    data class SendWhatsApp(val recipient: String, val message: String) : VoiceCommand()
    data class SearchChrome(val query: String) : VoiceCommand()
    data class SearchFacebook(val query: String) : VoiceCommand()
    data class SetReminder(
        val title: String,
        val timeLabel: String,
        val hour24: Int? = null,
        val minute: Int? = null,
        val delayMinutes: Int? = null
    ) : VoiceCommand()
    data class NavigateTab(val tabKey: String) : VoiceCommand()
    data class DirectMatchOrUnknown(val rawText: String) : VoiceCommand()
}

/**
 * English-only voice command parser covering navigation, tap-by-voice, scrolling,
 * app launching, brightness/volume, reading screen/books aloud, WhatsApp, Chrome/Facebook search, and reminders.
 */
object VoiceCommandParser {

    fun parse(rawTranscript: String): VoiceCommand {
        val cleaned = rawTranscript.trim()
        if (cleaned.isEmpty()) return VoiceCommand.DirectMatchOrUnknown("")

        val lower = cleaned.lowercase()
            .replace(Regex("^(hey\\s+voicepilot|voicepilot|ok\\s+voicepilot|please)[,\\s]+"), "")
            .trim()

        // 1. Stop reading
        if (Regex("^(stop\\s+(reading|speaking|talking)|be\\s+quiet|shut\\s+up|quiet|pause\\s+reading)\\b").containsMatchIn(lower)) {
            return VoiceCommand.StopReading
        }

        // 2. Read screen / read book aloud
        if (Regex("\\b(read\\s+(the\\s+)?(book|story|chapter|page\\s+of\\s+book))\\b").containsMatchIn(lower)) {
            return VoiceCommand.ReadScreen(bookOnly = true)
        }
        if (Regex("\\b(read\\s+(the\\s+)?(screen|text|page|this|aloud)|read\\s+out\\s+loud|speak\\s+screen)\\b").containsMatchIn(lower)) {
            return VoiceCommand.ReadScreen(bookOnly = false)
        }

        // 3. Brightness controls
        if (lower.contains("brightness") || lower.contains("brighter") || lower.contains("dimmer") || lower.contains("dim the screen")) {
            val pctMatch = Regex("(\\d{1,3})\\s*%?").find(lower)
            val pct = pctMatch?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(5, 100)
            return when {
                pct != null -> VoiceCommand.Brightness(LevelAction.UP, explicitPercent = pct)
                lower.contains("max") || lower.contains("full") || lower.contains("highest") ->
                    VoiceCommand.Brightness(LevelAction.MAX)
                lower.contains("min") || lower.contains("lowest") ->
                    VoiceCommand.Brightness(LevelAction.MIN)
                lower.contains("down") || lower.contains("lower") || lower.contains("dim") || lower.contains("less") || lower.contains("decrease") ->
                    VoiceCommand.Brightness(LevelAction.DOWN)
                else -> VoiceCommand.Brightness(LevelAction.UP)
            }
        }

        // 4. Volume controls
        if (lower.contains("volume") || lower.contains("louder") || lower.contains("quieter") ||
            lower == "mute" || lower == "unmute" || lower.contains("mute sound") || lower.contains("unmute sound")
        ) {
            return when {
                lower.contains("unmute") -> VoiceCommand.Volume(LevelAction.UNMUTE)
                lower.contains("mute") || lower.contains("silent") -> VoiceCommand.Volume(LevelAction.MUTE)
                lower.contains("max") || lower.contains("full") -> VoiceCommand.Volume(LevelAction.MAX)
                lower.contains("down") || lower.contains("lower") || lower.contains("quieter") || lower.contains("decrease") || lower.contains("less") ->
                    VoiceCommand.Volume(LevelAction.DOWN)
                else -> VoiceCommand.Volume(LevelAction.UP)
            }
        }

        // 5. WhatsApp message by person name
        // Examples:
        // "send a WhatsApp message to John saying I am on my way"
        // "send WhatsApp to Mom hello how are you"
        // "WhatsApp Sarah see you at 5"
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
                val rawMessage = m.groupValues[2].trim()
                val fixedMsg = EnglishGrammarFixer.fix(rawMessage).fixed
                return VoiceCommand.SendWhatsApp(recipient = recipient, message = fixedMsg)
            }
        }

        // 6. Search Facebook
        val fbPatterns = listOf(
            Regex("search\\s+facebook\\s+(?:for\\s+)?(.+)", RegexOption.IGNORE_CASE),
            Regex("(?:find|look\\s+up|search)\\s+(.+?)\\s+on\\s+facebook", RegexOption.IGNORE_CASE)
        )
        for (pattern in fbPatterns) {
            val m = pattern.find(cleaned)
            if (m != null) {
                return VoiceCommand.SearchFacebook(m.groupValues[1].trim())
            }
        }

        // 7. Search Chrome / Web
        val chromePatterns = listOf(
            Regex("search\\s+(?:chrome|google|the\\s+web|web|browser|internet)\\s+(?:for\\s+)?(.+)", RegexOption.IGNORE_CASE),
            Regex("(?:find|look\\s+up|search)\\s+(.+?)\\s+(?:on|in)\\s+(?:chrome|google)", RegexOption.IGNORE_CASE),
            Regex("^(?:google|search\\s+for|search)\\s+(.+)", RegexOption.IGNORE_CASE)
        )
        for (pattern in chromePatterns) {
            val m = pattern.find(cleaned)
            if (m != null) {
                return VoiceCommand.SearchChrome(m.groupValues[1].trim())
            }
        }

        // 8. Set reminder / alarm
        val reminderRegex = Regex("^(?:set\\s+(?:a\\s+)?reminder(?:\\s+to|\\s+for)?|remind\\s+me\\s+to|set\\s+(?:an\\s+)?alarm(?:\\s+for)?)\\s+(.+)", RegexOption.IGNORE_CASE)
        val reminderMatch = reminderRegex.find(lower)
        if (reminderMatch != null) {
            return parseReminderDetails(reminderMatch.groupValues[1].trim())
        }

        // 9. Scrolling
        if (Regex("\\b(scroll\\s+to\\s+top|go\\s+to\\s+top|back\\s+to\\s+top)\\b").containsMatchIn(lower)) {
            return VoiceCommand.Scroll(ScrollDirection.TOP)
        }
        if (Regex("\\b(scroll\\s+up|page\\s+up|swipe\\s+up|move\\s+up)\\b").containsMatchIn(lower)) {
            return VoiceCommand.Scroll(ScrollDirection.UP)
        }
        if (Regex("\\b(scroll\\s+down|page\\s+down|swipe\\s+down|move\\s+down)\\b").containsMatchIn(lower)) {
            return VoiceCommand.Scroll(ScrollDirection.DOWN)
        }

        // 10. Internal tab navigation shortcuts
        when {
            lower in setOf("go home", "open setup", "open permissions", "permissions screen", "home screen") ->
                return VoiceCommand.NavigateTab("setup")
            lower in setOf("open voice hub", "voice hub", "commands", "open commands") ->
                return VoiceCommand.NavigateTab("hub")
            lower in setOf("open keyboard", "open reader", "open book reader", "book reader", "keyboard screen") ->
                return VoiceCommand.NavigateTab("keyboard")
            lower in setOf("open voice lock", "voice lock", "owner voice", "voice profile") ->
                return VoiceCommand.NavigateTab("owner")
        }

        // 11. Tap by label ("tap Messages", "click Chrome", "press Brightness Up")
        val tapMatch = Regex("^(?:tap|click|press|select|hit|touch)\\s+(?:on\\s+)?(.+)", RegexOption.IGNORE_CASE).find(lower)
        if (tapMatch != null) {
            val target = tapMatch.groupValues[1].trim()
            return VoiceCommand.TapTarget(target)
        }

        // 12. Open any app or game by name ("open Messages", "launch Chrome", "play Chess")
        val openMatch = Regex("^(?:open|launch|start|run|play)\\s+(.+)", RegexOption.IGNORE_CASE).find(lower)
        if (openMatch != null) {
            val target = openMatch.groupValues[1].trim()
            return VoiceCommand.OpenApp(target)
        }

        return VoiceCommand.DirectMatchOrUnknown(cleaned)
    }

    private fun parseReminderDetails(body: String): VoiceCommand.SetReminder {
        // Check "in X minutes"
        val inMinutesMatch = Regex("\\bin\\s+(\\d{1,3})\\s+minute(?:s)?\\b", RegexOption.IGNORE_CASE).find(body)
        if (inMinutesMatch != null) {
            val mins = inMinutesMatch.groupValues[1].toIntOrNull() ?: 5
            val title = body.replace(inMinutesMatch.value, "").trim().ifBlank { "Voice reminder" }
            val fixedTitle = EnglishGrammarFixer.fix(title, addEndingPunctuation = false).fixed
            return VoiceCommand.SetReminder(
                title = fixedTitle,
                timeLabel = "In $mins min",
                delayMinutes = mins
            )
        }

        // Check "at HH[:MM] [am/pm]"
        val atTimeMatch = Regex("\\bat\\s+(\\d{1,2})(?::|\\s+)?(\\d{2})?\\s*(am|pm|a\\.m\\.|p\\.m\\.)?\\b", RegexOption.IGNORE_CASE).find(body)
        if (atTimeMatch != null) {
            var hour = atTimeMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 23) ?: 9
            val minute = atTimeMatch.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
            val amPm = atTimeMatch.groupValues[3].lowercase().replace(".", "")
            if (amPm == "pm" && hour in 1..11) hour += 12
            if (amPm == "am" && hour == 12) hour = 0

            val title = body.replace(atTimeMatch.value, "").trim().ifBlank { "Voice reminder" }
            val fixedTitle = EnglishGrammarFixer.fix(title, addEndingPunctuation = false).fixed
            val displayHour = when {
                hour == 0 -> 12
                hour > 12 -> hour - 12
                else -> hour
            }
            val suffix = if (hour >= 12) "PM" else "AM"
            val minStr = minute.toString().padStart(2, '0')
            return VoiceCommand.SetReminder(
                title = fixedTitle,
                timeLabel = "$displayHour:$minStr $suffix",
                hour24 = hour,
                minute = minute
            )
        }

        val fixedTitle = EnglishGrammarFixer.fix(body, addEndingPunctuation = false).fixed
        return VoiceCommand.SetReminder(
            title = fixedTitle.ifBlank { "Voice reminder" },
            timeLabel = "Saved reminder"
        )
    }
}
