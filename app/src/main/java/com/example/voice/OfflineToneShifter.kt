package com.example.voice

import java.util.Locale

enum class OfflineTone(val label: String) {
    PROFESSIONAL("Professional"),
    FRIENDLY("Friendly"),
    SHORT_DIRECT("Short & Direct"),
    POLITE("Polite")
}

/**
 * Pure on-device tone & sentence-mode shifter — works 100% offline with zero API calls.
 */
object OfflineToneShifter {

    fun shift(rawText: String, tone: OfflineTone): String {
        val base = EnglishGrammarFixer.fix(rawText, addEndingPunctuation = true, sentenceMode = SentenceMode.NATURAL).fixed
        if (base.isBlank()) return ""
        return shiftAlreadyFixed(base, tone)
    }

    fun shiftAlreadyFixed(base: String, tone: OfflineTone): String {
        if (base.isBlank()) return ""
        return when (tone) {
            OfflineTone.PROFESSIONAL -> {
                var t = base
                    .replace(Regex("\\bhey\\b", RegexOption.IGNORE_CASE), "Hello")
                    .replace(Regex("\\bhi\\b", RegexOption.IGNORE_CASE), "Hello")
                    .replace(Regex("\\bthanks\\b", RegexOption.IGNORE_CASE), "Thank you")
                    .replace(Regex("\\basap\\b", RegexOption.IGNORE_CASE), "at your earliest convenience")
                    .replace(Regex("\\bcan you\\b", RegexOption.IGNORE_CASE), "Could you please")
                    .replace(Regex("\\bi need\\b", RegexOption.IGNORE_CASE), "I would appreciate")
                    .replace(Regex("\\bsorry\\b", RegexOption.IGNORE_CASE), "I apologize")
                    .replace(Regex("\\bokay\\b", RegexOption.IGNORE_CASE), "Certainly")
                    .replace("!", ".")
                t = t.replaceFirstChar { it.uppercase() }
                t
            }
            OfflineTone.FRIENDLY -> {
                val clean = base.trimEnd('.')
                when {
                    clean.endsWith("?") -> clean
                    clean.startsWith("Hello", ignoreCase = true) || clean.startsWith("Hi", ignoreCase = true) || clean.startsWith("Hey", ignoreCase = true) -> "$clean!"
                    else -> "Hey! $clean"
                }
            }
            OfflineTone.SHORT_DIRECT -> {
                base
                    .replace(
                        Regex(
                            "\\b(just wanted to say that|i just wanted to|i was wondering if you could|could you please|basically|actually|kind of|sort of|to be honest|literally)\\b",
                            RegexOption.IGNORE_CASE
                        ),
                        ""
                    )
                    .replace(Regex("\\s+"), " ")
                    .replace(Regex("^[,\\s]+"), "")
                    .trim()
                    .replaceFirstChar { it.uppercase() }
            }
            OfflineTone.POLITE -> {
                val core = base.trimEnd('.', '!')
                when {
                    core.endsWith("?") -> {
                        if (core.contains("please", ignoreCase = true)) core
                        else "${core.trimEnd('?')}, please?"
                    }
                    core.contains("please", ignoreCase = true) || core.contains("thank", ignoreCase = true) ->
                        "$core. Thank you."
                    else -> "Please note: $core. Thank you kindly."
                }
            }
        }
    }
}

data class KeyboardSuggestion(
    val word: String,
    val confidence: Float
)

/**
 * FlorisBoard / AnySoftKeyboard-inspired offline English dictionary & bigram next-word predictor
 * with user dictionary learning (strictly bypassed in Incognito Mode).
 */
object OfflineKeyboardDictionary {

    private val commonWords = listOf(
        "the", "and", "you", "that", "have", "for", "not", "with", "this", "but",
        "from", "they", "will", "would", "there", "their", "what", "about", "which", "when",
        "make", "like", "time", "just", "know", "take", "people", "into", "year", "your",
        "good", "some", "could", "them", "other", "than", "then", "look", "only", "come",
        "over", "think", "also", "back", "after", "work", "first", "well", "even", "want",
        "because", "these", "give", "most", "please", "thank", "thanks", "hello", "morning",
        "afternoon", "evening", "tonight", "message", "whatsapp", "chrome", "reminder", "meeting",
        "tomorrow", "today", "minutes", "hours", "calling", "arriving", "home", "office", "family",
        "medicine", "chapter", "reading", "screen", "voice", "english", "great", "awesome",
        "sounds", "perfect", "ready", "sorry", "sure", "okay", "alright", "maybe", "later",
        "soon", "right", "around", "really", "actually", "check", "send", "call", "text",
        "email", "address", "number", "phone", "schedule", "appointment", "doctor", "dinner",
        "lunch", "breakfast", "coffee", "water", "help", "need", "love", "happy", "birthday"
    )

    private val bigrams = mapOf(
        "i" to listOf("am", "will", "have", "need", "want", "think", "called", "just"),
        "i'm" to listOf("on", "at", "going", "ready", "sorry", "here", "almost", "not"),
        "on" to listOf("my", "the", "time", "your", "it"),
        "my" to listOf("way", "phone", "home", "family", "schedule", "friend"),
        "thank" to listOf("you", "you!", "you so much"),
        "thanks" to listOf("for", "so", "a lot!", "again"),
        "good" to listOf("morning", "afternoon", "evening", "night", "luck", "idea"),
        "see" to listOf("you", "soon", "tomorrow", "you later"),
        "please" to listOf("call", "send", "check", "let", "help", "confirm"),
        "can" to listOf("you", "we", "i", "we talk"),
        "could" to listOf("you", "we", "i"),
        "how" to listOf("are", "is", "much", "long", "about"),
        "are" to listOf("you", "we", "they"),
        "sounds" to listOf("good", "great", "perfect", "awesome"),
        "let" to listOf("me", "us", "you"),
        "me" to listOf("know", "later", "a", "when"),
        "what" to listOf("time", "are", "is", "do", "about"),
        "where" to listOf("are", "is", "do", "should"),
        "be" to listOf("there", "right", "back", "ready", "careful")
    )

    private val userDictionary = LinkedHashSet<String>()

    fun learnWord(word: String, incognitoMode: Boolean) {
        if (incognitoMode) return
        val clean = word.trim().lowercase(Locale.US).filter { it.isLetter() || it == '\'' }
        if (clean.length in 2..28) {
            userDictionary.add(clean)
        }
    }

    fun suggest(prefix: String, previousWord: String): List<KeyboardSuggestion> {
        val cleanPrefix = prefix.trim().lowercase(Locale.US)
        val cleanPrev = previousWord.trim().lowercase(Locale.US)
        val results = mutableListOf<KeyboardSuggestion>()

        if (cleanPrefix.isEmpty()) {
            val nextWords = bigrams[cleanPrev] ?: listOf("I", "Please", "Thank", "Hello", "Sounds", "On", "Yes", "Okay")
            nextWords.take(8).forEachIndexed { idx, w ->
                results.add(KeyboardSuggestion(w, (0.95f - idx * 0.05f).coerceAtLeast(0.55f)))
            }
            return results
        }

        // 1. User dictionary matches first (highest confidence)
        userDictionary.filter { it.startsWith(cleanPrefix) }.take(3).forEach { w ->
            results.add(KeyboardSuggestion(w, 0.96f))
        }

        // 2. Common word prefix matches
        commonWords.filter { it.startsWith(cleanPrefix) && results.none { r -> r.word.equals(it, true) } }
            .take(8 - results.size)
            .forEachIndexed { idx, w ->
                results.add(KeyboardSuggestion(w, (0.91f - idx * 0.05f).coerceAtLeast(0.55f)))
            }

        return results.take(8)
    }
}
