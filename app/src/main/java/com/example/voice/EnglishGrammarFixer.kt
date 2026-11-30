package com.example.voice

data class GrammarFixResult(
    val original: String,
    val fixed: String,
    val appliedFixes: List<String>
)

/**
 * Deterministic, zero-latency English spoken-to-written grammar and punctuation fixer.
 * Cleans spoken English transcripts for the custom VoicePilot keyboard and messaging commands.
 */
object EnglishGrammarFixer {

    private val contractionMap = linkedMapOf(
        "im" to "I'm",
        "ive" to "I've",
        "id" to "I'd",
        "dont" to "don't",
        "cant" to "can't",
        "wont" to "won't",
        "didnt" to "didn't",
        "doesnt" to "doesn't",
        "isnt" to "isn't",
        "arent" to "aren't",
        "wasnt" to "wasn't",
        "werent" to "weren't",
        "havent" to "haven't",
        "hasnt" to "hasn't",
        "hadnt" to "hadn't",
        "wouldnt" to "wouldn't",
        "couldnt" to "couldn't",
        "shouldnt" to "shouldn't",
        "youre" to "you're",
        "youve" to "you've",
        "youll" to "you'll",
        "theyre" to "they're",
        "theyve" to "they've",
        "theyll" to "they'll",
        "weve" to "we've",
        "thats" to "that's",
        "whats" to "what's",
        "whos" to "who's",
        "wheres" to "where's",
        "heres" to "here's",
        "theres" to "there's",
        "lets" to "let's",
        "aint" to "isn't",
        "gonna" to "going to",
        "wanna" to "want to",
        "gotta" to "have to",
        "kinda" to "kind of",
        "sorta" to "sort of",
        "lemme" to "let me",
        "gimme" to "give me"
    )

    private val properNouns = setOf(
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "january", "february", "march", "april", "june", "july", "august",
        "september", "october", "november", "december",
        "english", "whatsapp", "facebook", "chrome", "google", "android", "youtube"
    )

    private val questionStarters = setOf(
        "who", "what", "where", "when", "why", "how",
        "can", "could", "would", "will", "shall", "should",
        "do", "does", "did", "is", "are", "was", "were", "have", "has"
    )

    private val vowelSounds = setOf('a', 'e', 'i', 'o', 'u')
    private val silentHWords = setOf("hour", "hours", "honest", "honor", "honour", "heir", "herb")
    private val consonantUWords = setOf("university", "user", "useful", "unit", "uniform", "unique", "european", "one", "once")

    fun fix(rawInput: String, addEndingPunctuation: Boolean = true): GrammarFixResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return GrammarFixResult(rawInput, "", emptyList())
        }

        val fixes = mutableListOf<String>()
        var text = trimmed.replace(Regex("\\s+"), " ")

        // 1. Replace spoken punctuation phrases
        val spokenPunctuation = listOf(
            Regex("\\b(question mark)\\b", RegexOption.IGNORE_CASE) to "?",
            Regex("\\b(exclamation mark|exclamation point)\\b", RegexOption.IGNORE_CASE) to "!",
            Regex("\\b(full stop|period)\\b", RegexOption.IGNORE_CASE) to ".",
            Regex("\\b(comma)\\b", RegexOption.IGNORE_CASE) to ",",
            Regex("\\b(semicolon)\\b", RegexOption.IGNORE_CASE) to ";",
            Regex("\\b(colon)\\b", RegexOption.IGNORE_CASE) to ":",
            Regex("\\b(new line|next line)\\b", RegexOption.IGNORE_CASE) to "\n"
        )
        for ((regex, replacement) in spokenPunctuation) {
            if (regex.containsMatchIn(text)) {
                text = regex.replace(text, replacement)
                fixes.add("Converted spoken punctuation")
            }
        }

        // 2. Remove immediate accidental spoken word repetitions ("the the" -> "the")
        val repeatRegex = Regex("\\b([a-zA-Z]+)\\s+\\1\\b", RegexOption.IGNORE_CASE)
        if (repeatRegex.containsMatchIn(text)) {
            text = repeatRegex.replace(text, "$1")
            fixes.add("Removed repeated word")
        }

        // 3. Common spoken grammar phrase repairs
        val grammarPhrases = listOf(
            Regex("\\b(should|could|would|must|might)\\s+of\\b", RegexOption.IGNORE_CASE) to "$1 have",
            Regex("\\b(he|she|it)\\s+don'?t\\b", RegexOption.IGNORE_CASE) to "$1 doesn't",
            Regex("\\b(they|we|you)\\s+was\\b", RegexOption.IGNORE_CASE) to "$1 were",
            Regex("\\bi\\s+(is|are)\\b", RegexOption.IGNORE_CASE) to "I am",
            Regex("\\bi\\s+has\\b", RegexOption.IGNORE_CASE) to "I have",
            Regex("\\bdoesn'?t\\s+has\\b", RegexOption.IGNORE_CASE) to "doesn't have",
            Regex("\\bdon'?t\\s+has\\b", RegexOption.IGNORE_CASE) to "don't have",
            Regex("\\bdidn'?t\\s+went\\b", RegexOption.IGNORE_CASE) to "didn't go",
            Regex("\\bdidn'?t\\s+saw\\b", RegexOption.IGNORE_CASE) to "didn't see",
            Regex("\\bdidn'?t\\s+knew\\b", RegexOption.IGNORE_CASE) to "didn't know",
            Regex("\\bmore\\s+better\\b", RegexOption.IGNORE_CASE) to "better",
            Regex("\\bmost\\s+best\\b", RegexOption.IGNORE_CASE) to "best",
            Regex("\\bthere\\s+is\\s+(many|several|two|three|four|five|lots)\\b", RegexOption.IGNORE_CASE) to "there are $1",
            Regex("\\balot\\b", RegexOption.IGNORE_CASE) to "a lot"
        )
        for ((regex, replacement) in grammarPhrases) {
            val replaced = regex.replace(text, replacement)
            if (replaced != text) {
                text = replaced
                fixes.add("Fixed subject-verb or phrase grammar")
            }
        }

        // 4. Contractions, standalone "I", and proper nouns
        val wordRegex = Regex("\\b[a-zA-Z']+\\b")
        text = wordRegex.replace(text) { match ->
            val word = match.value
            val lower = word.lowercase()
            when {
                lower == "i" -> {
                    if (word != "I") fixes.add("Capitalized 'I'")
                    "I"
                }
                lower.startsWith("i'") -> {
                    val cap = "I" + word.substring(1).lowercase()
                    if (cap != word) fixes.add("Capitalized contraction '$cap'")
                    cap
                }
                contractionMap.containsKey(lower) -> {
                    fixes.add("Fixed contraction/informal word")
                    contractionMap.getValue(lower)
                }
                properNouns.contains(lower) -> {
                    val proper = when (lower) {
                        "whatsapp" -> "WhatsApp"
                        "youtube" -> "YouTube"
                        else -> lower.replaceFirstChar { it.uppercase() }
                    }
                    if (proper != word) fixes.add("Capitalized '$proper'")
                    proper
                }
                else -> word
            }
        }

        // 5. Article agreement: "a" vs "an"
        val articleRegex = Regex("\\b(a|an)\\s+([a-zA-Z]+)\\b", RegexOption.IGNORE_CASE)
        text = articleRegex.replace(text) { match ->
            val article = match.groupValues[1]
            val nextWord = match.groupValues[2]
            val nextLower = nextWord.lowercase()
            val needsAn = (nextLower.firstOrNull() in vowelSounds && nextLower !in consonantUWords) ||
                nextLower in silentHWords
            val desired = if (needsAn) {
                if (article[0].isUpperCase()) "An" else "an"
            } else {
                if (article[0].isUpperCase()) "A" else "a"
            }
            if (!article.equals(desired, ignoreCase = true)) {
                fixes.add("Adjusted article '$article' → '$desired'")
            }
            "$desired $nextWord"
        }

        // 6. Clean spacing around punctuation
        text = text
            .replace(Regex("\\s+([.,!?;:])"), "$1")
            .replace(Regex("([.,!?;:])([^\\s\\n.,!?;:])"), "$1 $2")
            .replace(Regex(" +"), " ")
            .replace(Regex(" *\\n *"), "\n")
            .trim()

        // 7. Sentence-start capitalization
        val sb = StringBuilder(text.length)
        var capitalizeNext = true
        for (ch in text) {
            if (capitalizeNext && ch.isLetter()) {
                val up = ch.uppercaseChar()
                if (up != ch) fixes.add("Capitalized sentence start")
                sb.append(up)
                capitalizeNext = false
            } else {
                sb.append(ch)
                if (ch == '.' || ch == '!' || ch == '?' || ch == '\n') {
                    capitalizeNext = true
                }
            }
        }
        text = sb.toString()

        // 8. Smart terminal punctuation
        if (addEndingPunctuation && text.isNotEmpty() && text.last() !in setOf('.', '!', '?', ':', ';')) {
            val firstWord = Regex("^[a-zA-Z']+").find(text)?.value?.lowercase().orEmpty()
            val wordCount = text.split(Regex("\\s+")).size
            val ending = if (firstWord in questionStarters && wordCount >= 2) "?" else "."
            text += ending
            fixes.add("Added ending '$ending'")
        }

        return GrammarFixResult(
            original = rawInput,
            fixed = text,
            appliedFixes = fixes.distinct()
        )
    }
}
