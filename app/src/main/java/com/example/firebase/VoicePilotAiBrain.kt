package com.example.firebase

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.util.Log
import com.example.security.KeystoreCryptoManager
import com.example.voice.EnglishGrammarFixer
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import android.graphics.BitmapFactory
import android.util.Base64
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val TAG = "VoicePilotAiBrain"

// v3 Phase 4 fix #42 — talk like Muse in a text chat: natural, warm, short.
// Never like a robot, never like a raw prompt. This goes into every AI
// prompt so the AI talks the same way in chat, in voice, and in the app.
// v3 Final v4.0 — talk like a normal person texting a friend. Rio's
// own words: "I want AI like hello how are you" — simple, warm, human.
// The old prompt let the model answer with scores and JSON ("confidence":
// 1.0), which is exactly what he does NOT want. So: never give scores,
// ratings, marks, percentages, or numbers like 0.1 or 10/10. Never say
// "subjective", never analyze feelings, never say "as an AI". No lists,
// no headings, no bullet points unless he asks for them. Short, plain.
private const val NATURAL_TALK = "Talk like a normal person texting a friend — simple, warm, human, like saying 'Hello, how are you?' Never sound like a robot or a raw instruction. Never give scores, ratings, marks, percentages, or numbers like 0.1 or 10/10. Never say 'subjective' or 'as an AI'. Never write lists or bullet points unless he asks. Keep replies short unless he asks for more. Never repeat yourself or his words back."

// v3 Phase 4 fix #56 — models the user can pick in the AI text section.
// The Direct key works with all of these; the picker in the app shows them.
val GEMINI_DIRECT_MODELS = listOf(
    "gemini-2.5-flash",
    "gemini-2.5-flash-lite",
    "gemini-2.0-flash",
    "gemini-2.5-pro",
    // v3 Final v4.0 — Rio asked for Gemini 3.5 Flash by name.
    "gemini-3.5-flash"
)

enum class ByokProvider(
    val id: String,
    val displayName: String,
    val testEndpoint: String,
    val chatEndpoint: String,
    val defaultModel: String
) {
    GEMINI_AI_LOGIC(
        id = "firebase_gemini",
        displayName = "Gemini (Firebase AI Logic — Built-In)",
        testEndpoint = "",
        chatEndpoint = "",
        defaultModel = "gemini-3.8-flash"
    ),
    /**
     * v3 fix #10 — Gemini direct key (BYOK). Rio pastes his own FREE Gemini API
     * key in the app (Safety & Keys); it is encrypted in the Android Keystore
     * and NEVER in code. Gemini's own REST API uses the `x-goog-api-key`
     * header, NOT Bearer auth, so it has its own call + test path below.
     * First in the BYOK fallback order — a direct key is the most reliable
     * free route when Firebase AI Logic / App Check is unhappy.
     */
    GEMINI_DIRECT(
        id = "gemini_direct",
        displayName = "Gemini (Direct Key — Free)",
        testEndpoint = "https://generativelanguage.googleapis.com/v1beta/models",
        chatEndpoint = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
        defaultModel = "gemini-2.5-flash"
    ),
    OPENAI(
        id = "openai",
        displayName = "OpenAI (GPT)",
        testEndpoint = "https://api.openai.com/v1/models",
        chatEndpoint = "https://api.openai.com/v1/chat/completions",
        defaultModel = "gpt-4o-mini"
    ),
    OPENROUTER(
        id = "openrouter",
        displayName = "OpenRouter",
        testEndpoint = "https://openrouter.ai/api/v1/models",
        chatEndpoint = "https://openrouter.ai/api/v1/chat/completions",
        defaultModel = "google/gemini-2.0-flash-001"
    ),
    GROQ(
        id = "groq",
        displayName = "Groq",
        testEndpoint = "https://api.groq.com/openai/v1/models",
        chatEndpoint = "https://api.groq.com/openai/v1/chat/completions",
        defaultModel = "llama-3.1-8b-instant"
    ),
    HUGGINGFACE(
        id = "huggingface",
        displayName = "Hugging Face",
        testEndpoint = "https://huggingface.co/api/whoami-v2",
        chatEndpoint = "https://router.huggingface.co/v1/chat/completions",
        defaultModel = "meta-llama/Llama-3.2-3B-Instruct"
    )
}

data class AiBrainDecision(
    val reply: String,
    val modelUsed: String,
    val confidence: Double,
    val suggestedAction: String,
    val target: String,
    val offlineFallback: Boolean = false,
    val thermalCooldown: Boolean = false,
    val sourceNote: String = ""
)

data class ProviderTestResult(
    val success: Boolean,
    val message: String,
    val latencyMs: Long
)

/**
 * Multi-tier AI Brain powered by Firebase AI Logic (no raw Gemini API key in APK),
 * with automatic model selection (gemini-3.5-flash-lite vs gemini-3.8-flash),
 * thermal cool-down switching, encrypted BYOK failover, and spoken offline fallback.
 */
class VoicePilotAiBrain(private val context: Context) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    // v3 Phase 4 fix #56 — the model picked in the AI section (set by the
    // ViewModel from saved settings). Default is the fast free one.
    var directModel: String = ByokProvider.GEMINI_DIRECT.defaultModel

    private fun directChatUrl(model: String): String =
        "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"

    private val decisionSchema = Schema.obj(
        properties = mapOf(
            "reply" to Schema.string(description = "Short spoken answer capped at 40 words, in plain human words. Never a score or rating. Never list long suggestions."),
            "confidence" to Schema.double(description = "Confidence score from 0.0 to 1.0"),
            "suggestedAction" to Schema.enumeration(
                values = listOf("answer", "tap", "open_app", "search_chrome", "search_facebook", "send_whatsapp", "remember", "clarify"),
                description = "Next action category"
            ),
            "target" to Schema.string(description = "Target button/app/query if applicable, else empty string"),
            "sourceNote" to Schema.string(description = "Brief source or reasoning note if asked where info came from")
        ),
        optionalProperties = listOf("target", "sourceNote")
    )

    private val fastModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = decisionSchema
            }
        )
    }

    private val smartModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = decisionSchema
            }
        )
    }

    private val polishModel by lazy {
        Firebase.ai.generativeModel(modelName = "gemini-3.5-flash-lite")
    }

    fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun isPhoneWarm(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            return pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
        }
        return false
    }

    /**
     * Routes easy tasks or hot devices to gemini-3.5-flash-lite, complex reasoning to gemini-3.8-flash,
     * falls back to BYOK if configured, and gracefully switches to spoken offline mode when offline.
     */
    suspend fun askAssistant(
        userSpeech: String,
        persona: UserPersonaProfile,
        memories: List<VoiceMemoryItem>,
        screenButtons: List<String>,
        offlineOnly: Boolean = false,
        displayName: String = "Rio"
    ): AiBrainDecision {
        if (offlineOnly || !isOnline()) {
            return AiBrainDecision(
                reply = "You are offline. Switching to on-device mode.",
                modelUsed = "On-Device Offline Brain",
                confidence = 0.85,
                suggestedAction = "answer",
                target = "",
                offlineFallback = true
            )
        }

        val warm = isPhoneWarm()
        val isComplex = userSpeech.length > 75 ||
            userSpeech.contains("summarize", ignoreCase = true) ||
            userSpeech.contains("explain", ignoreCase = true) ||
            userSpeech.contains("why", ignoreCase = true) ||
            userSpeech.contains("compare", ignoreCase = true) ||
            userSpeech.contains("plan", ignoreCase = true)

        val memoryBlock = memories.filter { it.status == "active" }.take(8).joinToString("; ") { it.fact }
        val buttonsBlock = screenButtons.take(15).joinToString(", ")

        // v3 Phase 4 fix #38 + Gemini review fix — the saved Direct Gemini
        // key goes FIRST, before Firebase AI Logic (App Check can block
        // Firebase). BUT it must answer in the same JSON shape Firebase
        // returns (reply + confidence + suggestedAction + target), with the
        // same memory and screen buttons in the prompt — otherwise an
        // AI-routed command like "tap Send" would come back as a plain
        // chat reply with no action. If the key is missing, the JSON is
        // bad, or the call fails, we fall through to Firebase as before.
        val directJson = tryDirectKeyJson(
            systemPrompt = buildString {
                append("$NATURAL_TALK\n${profilePromptBlock(persona, displayName)}\n")
                append("You are VoicePilot, a hands-free Android voice assistant.\n")
                if (memoryBlock.isNotBlank()) append("MEMORY: $memoryBlock\n")
                if (buttonsBlock.isNotBlank()) append("SCREEN BUTTONS: $buttonsBlock\n")
                append("Reply ONLY with JSON, nothing else: {\"reply\": \"short answer under 20 words\", \"confidence\": 0.9, \"suggestedAction\": \"answer\", \"target\": \"\"}. ")
                append("suggestedAction must be one of: answer, tap, open_app, search_chrome, search_facebook, send_whatsapp, remember, clarify. ")
                append("Never repeat yourself, never repeat the user's words, never list example commands. Support English and Urdu.")
            },
            userText = userSpeech
        )
        if (directJson != null) {
            val rawReply = directJson.optString("reply", "").trim()
            if (rawReply.isNotBlank()) {
                return AiBrainDecision(
                    reply = rawReply,
                    modelUsed = "Gemini Direct (Your Key)",
                    confidence = directJson.optDouble("confidence", 0.85).coerceIn(0.0, 1.0),
                    suggestedAction = directJson.optString("suggestedAction", "answer"),
                    target = directJson.optString("target", ""),
                    offlineFallback = false,
                    sourceNote = "Answered by your own Gemini key."
                )
            }
        }

        val useSmart = isComplex && !warm
        val selectedModelName = if (useSmart) "Gemini 3.8 Flash" else "Gemini 3.5 Flash-Lite"
        val model = if (useSmart) smartModel else fastModel

        val prompt = buildString {
            append("You are VoicePilot, a hands-free Android voice assistant.\n")
            append("SOUL: ${persona.soulText}\n")
            append("USER: ${persona.userBioText}\n")
            append("CHARACTER: ${persona.voiceCharacter}\n")
            if (memoryBlock.isNotBlank()) append("MEMORY: $memoryBlock\n")
            if (buttonsBlock.isNotBlank()) append("SCREEN BUTTONS: $buttonsBlock\n")
            append("RULES: $NATURAL_TALK Reply once in under 20 words. Direct and clear. NEVER repeat yourself, NEVER repeat the user's words, and NEVER list example commands. Support English and Urdu.\n")
            append("USER SAID: $userSpeech")
        }

        try {
            val response = withTimeout(45_000L) {
                model.generateContent(prompt)
            }
            val jsonText = response.text ?: throw IllegalStateException("Empty Gemini response")
            val json = JSONObject(jsonText)
            val rawReply = json.optString("reply", "Done.").trim()
            val conf = json.optDouble("confidence", 0.82).coerceIn(0.0, 1.0)
            val action = json.optString("suggestedAction", "answer")
            val target = json.optString("target", "")
            val sourceNote = json.optString("sourceNote", "")

            val finalReply = if (warm) {
                "Phone is warm, using lighter model. $rawReply"
            } else {
                rawReply
            }

            return AiBrainDecision(
                reply = finalReply,
                modelUsed = selectedModelName,
                confidence = conf,
                suggestedAction = action,
                target = target,
                offlineFallback = false,
                thermalCooldown = warm,
                sourceNote = sourceNote
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Gemini AI request timed out", e)
            return tryByokOrOfflineFallback(userSpeech, "Gemini timed out.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI Logic request failed, attempting failover", e)
            return tryByokOrOfflineFallback(userSpeech, e.localizedMessage ?: "AI unavailable")
        }
    }

    // v3 Phase 2 fix #29: profile context in the prompt, so answers fit Rio:
    // his name, his languages, DMD hands-free need, short spoken replies.
    fun profilePromptBlock(persona: UserPersonaProfile, displayName: String): String = buildString {
        append("The user is $displayName. He has Duchenne muscular dystrophy and cannot ")
        append("move his hands well, so everything must work hands-free by voice. ")
        append("He speaks English and Urdu (Roman Urdu too). Keep every reply short, ")
        append("plain, and spoken aloud — under 35 words unless he asks for more. ")
        append("Never list long options. Never repeat yourself. ")
        append("Talk naturally, like Muse in a text chat — warm and human, never robotic. ")
        append("Learn how he talks from his messages and answer in a way that fits him. ")
        append("His own words about himself: ${persona.userBioText}. ")
        append("Assistant character: ${persona.voiceCharacter}.")
    }

    // v3 Phase 2 fix #22: AI chat with history — the brain answers with the
    // last few turns in context, so follow-ups ("and what about tomorrow?")
    // still make sense. Falls back to BYOK keys, then the offline brain.
    // v3 Final v4.0 — the AI must NEVER show Rio raw JSON. The Firebase
    // models answer in the decision-schema JSON shape, so strip it down to
    // the plain "reply" words. If it is not JSON, it passes through as-is.
    // This is what Rio saw on screen ("confidence": 1.0) and called the
    // "one zero point one" answer — the greeting was hiding inside the JSON.
    private fun cleanChatReply(text: String): String {
        val clean = text.trim()
            .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        if (!clean.startsWith("{")) return clean
        val json = runCatching { JSONObject(clean) }.getOrNull() ?: return clean
        return json.optString("reply", "").trim().ifBlank { clean }
    }

    suspend fun askChat(
        history: List<Pair<String, String>>,
        userMessage: String,
        persona: UserPersonaProfile,
        displayName: String,
        offlineOnly: Boolean = false
    ): String {
        if (offlineOnly || !isOnline()) {
            return offlineChatReply(userMessage)
        }
        // v3 Phase 4 fix #38 — Direct key first here too, so chat answers
        // come from his own key even when Firebase AI Logic is blocked.
        val directReply = tryDirectKey(
            systemPrompt = "$NATURAL_TALK\n${profilePromptBlock(persona, displayName)}\nLearn how $displayName talks from the history — his words, his style — and answer in a way that fits him. Fix his grammar gently when you repeat his words back.",
            userText = history.takeLast(10).joinToString("\n") { (who, text) ->
                "${if (who == "user") "USER" else "ASSISTANT"}: $text"
            } + "\nUSER: $userMessage"
        )
        if (directReply != null) return cleanChatReply(directReply)
        val prompt = buildString {
            append(profilePromptBlock(persona, displayName)).append("\n")
            append("You are VoicePilot, a friendly AI assistant chatting with $displayName.\n")
            history.takeLast(10).forEach { (who, text) ->
                append(if (who == "user") "USER: " else "ASSISTANT: ").append(text).append("\n")
            }
            append("USER: ").append(userMessage)
        }
        return try {
            val response = withTimeout(45_000L) { fastModel.generateContent(prompt) }
            cleanChatReply(response.text?.trim().orEmpty())
                .ifBlank { offlineChatReply(userMessage) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Chat via Firebase AI failed, trying BYOK", e)
            cleanChatReply(tryByokOrOfflineFallback(userMessage, e.localizedMessage ?: "AI unavailable").reply)
        }
    }

    private fun offlineChatReply(userMessage: String): String {
        val lower = userMessage.lowercase()
        return when {
            lower.contains("hello") || lower.contains("hi") || lower.contains("salam") ->
                "Hello Rio, I am here — on-device mode, no internet right now."
            lower.contains("time") -> "I cannot check the time offline, but I am listening."
            lower.contains("who are you") -> "I am VoicePilot, your hands-free voice assistant, running on your phone."
            else -> "I am offline right now, so I can only answer simply: I heard you say \"$userMessage\". Try again when you are online for a full answer."
        }
    }

    // v3 Phase 2 fix #23: translator — speak/type in one language, get the
    // other, spoken aloud. Runs on the AI brain; offline it uses a small
    // built-in Urdu/English phrase map for common words.
    suspend fun translateText(text: String, fromTag: String, toTag: String): String {
        if (text.isBlank()) return ""
        if (!isOnline()) return offlineTranslate(text, fromTag, toTag)
        val fromName = languageName(fromTag)
        val toName = languageName(toTag)
        // v3 Phase 4 fix #38 — translate tries the Direct key first too
        // (it used to be Firebase-only, so it died with App Check).
        translateViaGeminiDirect(text, fromName, toName)?.let { return it }
        return try {
            val response = withTimeout(30_000L) {
                polishModel.generateContent(
                    "Translate this text from $fromName to $toName. Return ONLY the translation, nothing else:\n$text"
                )
            }
            response.text?.trim()?.takeIf { it.isNotBlank() } ?: offlineTranslate(text, fromTag, toTag)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Translate failed, offline fallback", e)
            offlineTranslate(text, fromTag, toTag)
        }
    }

    fun languageName(tag: String): String = when (tag) {
        "en-US" -> "English"
        "ur-PK" -> "Urdu"
        "hi-IN" -> "Hindi"
        "ar-SA" -> "Arabic"
        else -> "English"
    }

    private fun offlineTranslate(text: String, fromTag: String, toTag: String): String {
        if (fromTag == toTag) return text
        val urduToEnglish = mapOf(
            "salam" to "hello", "shukriya" to "thank you", "meharbani" to "please",
            "kaisa hai" to "how are you", "theek hai" to "okay", "acha" to "good",
            "neeche jao" to "go down", "upar jao" to "go up", "band kar do" to "close it",
            "kholo" to "open", "ghar" to "home", "pani" to "water", "khaana" to "food"
        )
        val englishToUrdu = urduToEnglish.entries.associate { (k, v) -> v to k }
        val map = if (fromTag == "ur-PK") urduToEnglish else englishToUrdu
        val lower = text.trim().lowercase()
        return map[lower] ?: map.entries.firstOrNull { (k, _) -> lower.contains(k) }
            ?.let { text.replace(it.key, it.value, ignoreCase = true) }
            ?: "Offline: I only know a few common words without internet. Say a short common phrase."
    }

    // v3 Phase 2 fix #29: offline fallback must be automatic — the caller
    // already falls back, this just names the mode for the UI pill.
    fun currentMode(offlineOnly: Boolean, cloudMode: String): String = when {
        offlineOnly || cloudMode == "moon" -> "Moon mode"
        cloudMode == "cloud" -> "Cloud mode"
        !isOnline() -> "Moon mode"
        else -> "Cloud mode"
    }

    /**
     * BiBi-Keyboard style AI dictation polish with instant offline grammar fallback.
     */
    suspend fun polishDictation(rawSpeech: String, tone: String = "clean"): Pair<String, String> {
        if (!isOnline() || rawSpeech.isBlank()) {
            val fixed = EnglishGrammarFixer.fix(rawSpeech).fixed
            return fixed to "Offline Grammar Fix"
        }
        // v3 Phase 4 fix #38 + #59 — polish tries the Direct key first, so
        // real-time grammar fixing works even when Firebase is blocked.
        polishViaGeminiDirect(rawSpeech, tone)?.let { return it to "Gemini Direct (Your Key)" }
        return try {
            val response = withTimeout(30_000L) {
                polishModel.generateContent(
                    "Fix English grammar, punctuation, and clarity in a $tone tone. Return ONLY the polished text, nothing else:\n$rawSpeech"
                )
            }
            val polished = response.text?.trim().orEmpty()
            if (polished.isNotBlank()) polished to "Gemini 3.5 Flash-Lite"
            else EnglishGrammarFixer.fix(rawSpeech).fixed to "Offline Grammar Fix"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Polish failed, using offline grammar fixer", e)
            EnglishGrammarFixer.fix(rawSpeech).fixed to "Offline Grammar Fix"
        }
    }

    /**
     * Voice note / document summary + action tasks + reply draft.
     */
    suspend fun summarizeTranscript(transcript: String): String {
        if (transcript.isBlank()) return "Nothing to summarize."
        if (!isOnline()) {
            val firstSentence = transcript.split(Regex("[.!?]")).firstOrNull()?.trim().orEmpty()
            return "Offline summary: $firstSentence."
        }
        return try {
            val response = withTimeout(45_000L) {
                fastModel.generateContent(
                    "Summarize this note in 1 short sentence, list 1-2 action items if any, and suggest a 1-sentence reply. Keep total under 40 words. Text:\n$transcript"
                )
            }
            val json = JSONObject(response.text ?: "{}")
            json.optString("reply").ifBlank { "Summary ready." }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Summarize failed", e)
            "Summary failed while offline."
        }
    }

    /**
     * Eccles Agent "Test connection" for Firebase AI Logic or any user-supplied BYOK provider.
     * Strictly uses hardcoded HTTPS allowlisted provider endpoints (SSRF-safe).
     */
    suspend fun testProviderConnection(provider: ByokProvider): ProviderTestResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        if (!isOnline()) {
            return@withContext ProviderTestResult(false, "No internet connection. Offline brain ready.", 0L)
        }
        if (provider == ByokProvider.GEMINI_AI_LOGIC) {
            return@withContext try {
                val res = withTimeout(30_000L) {
                    polishModel.generateContent("Reply with only the word OK.")
                }
                val ms = System.currentTimeMillis() - start
                if (!res.text.isNullOrBlank()) {
                    ProviderTestResult(true, "Firebase AI Logic (Gemini) connected (${ms} ms).", ms)
                } else {
                    ProviderTestResult(false, "Gemini returned an empty reply.", ms)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val ms = System.currentTimeMillis() - start
                Log.e(TAG, "Firebase AI Logic test failed", e)
                ProviderTestResult(false, e.localizedMessage ?: "Firebase AI Logic error", ms)
            }
        }

        val apiKeys = KeystoreCryptoManager.loadProviderKeys(context, provider.id)
        if (apiKeys.isEmpty()) {
            return@withContext ProviderTestResult(false, "No encrypted key saved for ${provider.displayName}.", 0L)
        }
        val apiKey = apiKeys.first()

        // v3 fix #10 + Phase 4 fix #38: Gemini's own API authenticates with
        // the x-goog-api-key header, not Bearer. And the test must prove a
        // real generateContent answer works — the old list-models GET passed
        // even when chat itself was broken. So we send one tiny real question.
        if (provider == ByokProvider.GEMINI_DIRECT) {
            return@withContext try {
                val bodyJson = JSONObject().apply {
                    put(
                        "contents",
                        JSONArray().apply {
                            put(
                                JSONObject().apply {
                                    put(
                                        "parts",
                                        JSONArray().apply {
                                            put(JSONObject().put("text", "Reply with only the word OK."))
                                        }
                                    )
                                }
                            )
                        }
                    )
                    put(
                        "generationConfig",
                        // Gemini review fix — 10 tokens is too small for a
                        // thinking model to answer at all, and the test only
                        // checked HTTP success, so it could pass with an
                        // empty reply. 50 tokens + a real text check.
                        JSONObject().apply { put("maxOutputTokens", 50) }
                    )
                }
                val req = Request.Builder()
                    .url(directChatUrl(directModel))
                    .header("x-goog-api-key", apiKey)
                    .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    val ms = System.currentTimeMillis() - start
                    if (!resp.isSuccessful) {
                        ProviderTestResult(false, "${provider.displayName} rejected the chat call (HTTP ${resp.code}).", ms)
                    } else {
                        val text = runCatching {
                            JSONObject(resp.body?.string().orEmpty())
                                .optJSONArray("candidates")?.optJSONObject(0)
                                ?.optJSONObject("content")?.optJSONArray("parts")
                                ?.optJSONObject(0)?.optString("text").orEmpty().trim()
                        }.getOrDefault("")
                        if (text.isNotBlank()) {
                            ProviderTestResult(true, "${provider.displayName} connected — it answers (${ms} ms).", ms)
                        } else {
                            ProviderTestResult(false, "${provider.displayName} connected but gave an empty reply.", ms)
                        }
                    }
                }
            } catch (e: Exception) {
                val ms = System.currentTimeMillis() - start
                ProviderTestResult(false, "Connection failed: ${e.localizedMessage ?: "network error"}", ms)
            }
        }

        return@withContext try {
            val req = Request.Builder()
                .url(provider.testEndpoint)
                .header("Authorization", "Bearer $apiKey")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val ms = System.currentTimeMillis() - start
                if (resp.isSuccessful) {
                    ProviderTestResult(true, "${provider.displayName} connected (${ms} ms).", ms)
                } else {
                    ProviderTestResult(false, "${provider.displayName} rejected key (HTTP ${resp.code}).", ms)
                }
            }
        } catch (e: Exception) {
            val ms = System.currentTimeMillis() - start
            ProviderTestResult(false, "Connection failed: ${e.localizedMessage ?: "network error"}", ms)
        }
    }

    // v3 Phase 2 fix #21: rotate through ALL saved keys per provider
    // (up to 10 each). A key that is rejected / rate-limited is skipped and
    // the next key is tried, then the next provider, then the offline brain.
    private suspend fun tryByokOrOfflineFallback(userSpeech: String, reason: String): AiBrainDecision {
        val byokOrder = listOf(ByokProvider.GEMINI_DIRECT, ByokProvider.GROQ, ByokProvider.OPENROUTER, ByokProvider.OPENAI, ByokProvider.HUGGINGFACE)
        for (provider in byokOrder) {
            for (key in KeystoreCryptoManager.loadProviderKeys(context, provider.id)) {
                val reply = if (provider == ByokProvider.GEMINI_DIRECT) {
                    callGeminiDirectByok(key, userSpeech)
                } else {
                    callOpenAiCompatibleByok(provider, key, userSpeech)
                }
                if (!reply.isNullOrBlank()) {
                    return AiBrainDecision(
                        reply = reply,
                        modelUsed = "${provider.displayName} (BYOK Failover)",
                        confidence = 0.80,
                        suggestedAction = "answer",
                        target = "",
                        offlineFallback = false
                    )
                }
            }
        }
        return AiBrainDecision(
            // v3 Phase 4 fix #38 — never show "AI voice unavailable" as an
            // answer. One clear line saying why, in plain words.
            reply = "I could not reach the AI right now ($reason). Check your internet or your key, and try again.",
            modelUsed = "On-Device Offline Fallback",
            confidence = 0.70,
            suggestedAction = "answer",
            target = "",
            offlineFallback = true
        )
    }

    // v3 Phase 4 fix #38 — one shared Direct-key text call. Returns the reply
    // or null so the caller can fall through to Firebase / other keys.
    private suspend fun tryDirectKey(systemPrompt: String, userText: String): String? {
        val keys = KeystoreCryptoManager.loadProviderKeys(context, ByokProvider.GEMINI_DIRECT.id)
        for (key in keys) {
            val reply = callGeminiDirectByok(key, userText, directModel, systemPrompt)
            if (!reply.isNullOrBlank()) return reply
        }
        return null
    }

    // Gemini review fix — Direct-key call that expects a JSON answer
    // (same shape as the Firebase decision schema). Returns the parsed
    // JSON, or null so the caller falls through to Firebase.
    private suspend fun tryDirectKeyJson(systemPrompt: String, userText: String): JSONObject? {
        val keys = KeystoreCryptoManager.loadProviderKeys(context, ByokProvider.GEMINI_DIRECT.id)
        for (key in keys) {
            val reply = callGeminiDirectByok(key, userText, directModel, systemPrompt, maxTokens = 160)
            if (reply.isNullOrBlank()) continue
            val clean = reply.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val json = runCatching { JSONObject(clean) }.getOrNull() ?: continue
            if (json.optString("reply", "").isNotBlank()) return json
        }
        return null
    }

    private suspend fun translateViaGeminiDirect(text: String, fromName: String, toName: String): String? {
        val keys = KeystoreCryptoManager.loadProviderKeys(context, ByokProvider.GEMINI_DIRECT.id)
        for (key in keys) {
            val reply = callGeminiDirectByok(
                key,
                text,
                directModel,
                "Translate this text from $fromName to $toName. Return ONLY the translation, nothing else."
            )
            if (!reply.isNullOrBlank()) return reply
        }
        return null
    }

    private suspend fun polishViaGeminiDirect(rawSpeech: String, tone: String): String? {
        val keys = KeystoreCryptoManager.loadProviderKeys(context, ByokProvider.GEMINI_DIRECT.id)
        for (key in keys) {
            val reply = callGeminiDirectByok(
                key,
                rawSpeech,
                directModel,
                "Fix English grammar, punctuation, and clarity in a $tone tone. Keep Rio's own words and style. Return ONLY the polished text, nothing else."
            )
            if (!reply.isNullOrBlank()) return reply
        }
        return null
    }

    // v3 Phase 4 fix #50 — Gemini reads a picture: what is inside it, in
    // plain words, and talks about it clearly. Direct key only (Firebase
    // vision takes the same App Check path that can block it). The image
    // arrives as base64 JPEG/PNG from the AI section's picture picker.
    suspend fun askAboutImage(base64Image: String, mimeType: String, question: String): String {
        if (!isOnline()) return "I need internet to look at this picture."
        val q = question.ifBlank { "What is in this picture? Describe it clearly in short plain words." }
        val keys = KeystoreCryptoManager.loadProviderKeys(context, ByokProvider.GEMINI_DIRECT.id)
        // v3 Final v4.0 — if the saved key is gone (a new install can lose
        // the Keystore keys), pictures still work through Firebase AI
        // Logic — App Check enforcement is off, so it answers. The old
        // code stopped dead here with "add your key first" even though the
        // built-in service could have looked at the picture.
        if (keys.isEmpty()) {
            Log.w(TAG, "No Direct Gemini key found for pictures; using Firebase vision")
            return firebaseVisionReply(base64Image, q)
        }
        for (key in keys) {
            val reply = withContext(Dispatchers.IO) {
                try {
                    val bodyJson = JSONObject().apply {
                        put(
                            "contents",
                            JSONArray().apply {
                                put(
                                    JSONObject().apply {
                                        put(
                                            "parts",
                                            JSONArray().apply {
                                                put(JSONObject().put("text", "$NATURAL_TALK\n$q"))
                                                put(
                                                    JSONObject().apply {
                                                        put(
                                                            "inlineData",
                                                            JSONObject().apply {
                                                                put("mimeType", mimeType)
                                                                put("data", base64Image)
                                                            }
                                                        )
                                                    }
                                                )
                                            }
                                        )
                                    }
                                )
                            }
                        )
                        put(
                            "generationConfig",
                            // Gemini review fix — 300 tokens is too small for
                            // Gemini 2.5 thinking models: reasoning tokens
                            // eat the budget and the picture answer comes
                            // back empty or cut off. 1024 leaves room.
                            JSONObject().apply { put("maxOutputTokens", 1024) }
                        )
                    }
                    val request = Request.Builder()
                        .url(directChatUrl(directModel))
                        .header("x-goog-api-key", key)
                        .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                        .build()
                    httpClient.newCall(request).execute().use { resp ->
                        if (!resp.isSuccessful) return@withContext null
                        val raw = resp.body?.string().orEmpty()
                        JSONObject(raw)
                            .optJSONArray("candidates")
                            ?.optJSONObject(0)
                            ?.optJSONObject("content")
                            ?.optJSONArray("parts")
                            ?.optJSONObject(0)
                            ?.optString("text")
                            ?.trim()
                            ?.takeIf { it.isNotBlank() }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Gemini vision call failed", e)
                    null
                }
            }
            if (!reply.isNullOrBlank()) return cleanChatReply(reply)
        }
        // The Direct key did not answer — try the built-in service before
        // giving up, so a picture question is never a dead end.
        return firebaseVisionReply(base64Image, q)
    }

    // v3 Final v4.0 — look at a picture through Firebase AI Logic (the
    // built-in service, no key needed). Plain words back, never JSON.
    private suspend fun firebaseVisionReply(base64Image: String, question: String): String {
        return try {
            val bytes = Base64.decode(base64Image, Base64.DEFAULT)
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: return "I could not read that picture."
            val response = withTimeout(45_000L) {
                polishModel.generateContent(content {
                    image(bitmap)
                    text("$NATURAL_TALK\n$question")
                })
            }
            cleanChatReply(response.text?.trim().orEmpty())
                .ifBlank { "I could not read that picture right now." }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase vision failed", e)
            "I could not read that picture right now. Try again when you are online."
        }
    }

    /**
     * v3 fix #10 — Gemini direct REST call (BYOK). Uses the `x-goog-api-key`
     * header and the Gemini generateContent format (contents/parts), NOT the
     * OpenAI-compatible chat format. Key comes from the encrypted Keystore
     * only — never from code. Returns the reply text, or null on any failure
     * so the caller can try the next provider, then the offline brain.
     */
    private suspend fun callGeminiDirectByok(
        apiKey: String,
        userSpeech: String,
        model: String = directModel,
        systemPrompt: String = NATURAL_TALK,
        maxTokens: Int = 90
    ): String? =
        withContext(Dispatchers.IO) {
            try {
                val bodyJson = JSONObject().apply {
                    put(
                        "contents",
                        JSONArray().apply {
                            put(
                                JSONObject().apply {
                                    put(
                                        "parts",
                                        JSONArray().apply {
                                            put(JSONObject().put("text", "$systemPrompt\n\n$userSpeech"))
                                        }
                                    )
                                }
                            )
                        }
                    )
                    put(
                        "generationConfig",
                        JSONObject().apply { put("maxOutputTokens", maxTokens) }
                    )
                }
                val request = Request.Builder()
                    .url(directChatUrl(model))
                    .header("x-goog-api-key", apiKey)
                    .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val raw = resp.body?.string().orEmpty()
                    JSONObject(raw)
                        .optJSONArray("candidates")
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
                        ?.optJSONObject(0)
                        ?.optString("text")
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Gemini direct BYOK call failed", e)
                null
            }
        }

    private suspend fun callOpenAiCompatibleByok(
        provider: ByokProvider,
        apiKey: String,
        userSpeech: String
    ): String? = withContext(Dispatchers.IO) {
        try {
            val bodyJson = JSONObject().apply {
                put("model", provider.defaultModel)
                put("max_tokens", 90)
                put(
                    "messages",
                    JSONArray().apply {
                        put(JSONObject().put("role", "system").put("content", "Reply in under 35 words. Direct and clear."))
                        put(JSONObject().put("role", "user").put("content", userSpeech))
                    }
                )
            }
            val request = Request.Builder()
                .url(provider.chatEndpoint)
                .header("Authorization", "Bearer $apiKey")
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val raw = resp.body?.string().orEmpty()
                val choices = JSONObject(raw).optJSONArray("choices") ?: return@withContext null
                if (choices.length() == 0) return@withContext null
                choices.getJSONObject(0).optJSONObject("message")?.optString("content")?.trim()
            }
        } catch (e: Exception) {
            Log.e(TAG, "BYOK call to ${provider.id} failed", e)
            null
        }
    }
}
