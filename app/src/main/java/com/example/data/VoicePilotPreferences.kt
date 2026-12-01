package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.voicePilotDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "voicepilot_prefs"
)

data class ReminderItem(
    val id: String,
    val title: String,
    val timeLabel: String,
    val isDone: Boolean = false
)

data class QuickContact(
    val id: String,
    val name: String,
    val phoneNumber: String
)

data class VoicePilotSettings(
    val ownerVoiceVector: List<Float> = emptyList(),
    val ownerSampleCount: Int = 0,
    val ownerLockEnabled: Boolean = false,
    val ownerThreshold: Float = 0.72f,
    val ownerPassphrase: String = "",
    val grammarFixEnabled: Boolean = true,
    // v4.1 (#71): auto-capitalise after ". " is Rio's CHOICE — OFF by
    // default so the keyboard types small letters unless he turns it on.
    val autoCapitalizeEnabled: Boolean = false,
    val incognitoKeyboard: Boolean = false,
    val keyboardTheme: String = "pink_rose",
    val keyboardSentenceMode: String = "NATURAL",
    val keyboardHapticsEnabled: Boolean = true,
    val autoTranslateEnabled: Boolean = false,
    val speakFeedbackEnabled: Boolean = true,
    val alwaysListeningEnabled: Boolean = false,
    val drivingModeEnabled: Boolean = false,
    val offlineOnlyMode: Boolean = false,
    val speechLanguageTag: String = "en-US",
    val speechRate: Float = 1.0f,
    // v3 Phase 2 (#15/#18/#23/#29): AI voice, wake word, cloud/moon mode, translator.
    val aiVoiceEnabled: Boolean = true,
    val wakeWordEnabled: Boolean = false,
    val wakeWordPhrase: String = "hey voicepilot",
    val cloudMode: String = "auto",
    val userDisplayName: String = "Rio",
    val translateFrom: String = "ur-PK",
    val translateTo: String = "en-US",
    // v3 Phase 4 (#56): the Gemini model picked in the AI text section.
    val aiModel: String = "gemini-2.5-flash",
    // v3 Phase 4 (#39): AI Chat replies are TEXT ONLY by default — the AI
    // speaks only when Rio taps the speaker or says "speak it". Commands
    // still get one short spoken confirmation (speakFeedbackEnabled).
    val chatVoiceEnabled: Boolean = false,
    // v3 Phase 3 (#37): tiny floating mic ONLY for voice typing (Wispr Flow style).
    // Separate switch from the full floating orb; position is remembered.
    val voiceTypingMicEnabled: Boolean = false,
    val voiceTypingMicX: Int = -1,
    val voiceTypingMicY: Int = -1,
    // v3 Final v4.0: the voice access button is its OWN floating button,
    // separate from the voice-typing mic — its own place, movable alone.
    // It shows while Always-Listening is on; tap pauses/resumes it.
    val voiceAccessBtnX: Int = -1,
    val voiceAccessBtnY: Int = -1,
    val reminders: List<ReminderItem> = emptyList(),
    val quickContacts: List<QuickContact> = emptyList()
) {
    val isOwnerEnrolled: Boolean
        get() = ownerVoiceVector.size == 16 && ownerSampleCount >= 3
}

class VoicePilotPreferences(private val context: Context) {

    private object Keys {
        val OWNER_VECTOR = stringPreferencesKey("owner_voice_vector")
        val OWNER_SAMPLE_COUNT = intPreferencesKey("owner_sample_count")
        val OWNER_LOCK_ENABLED = booleanPreferencesKey("owner_lock_enabled")
        val OWNER_THRESHOLD = floatPreferencesKey("owner_threshold")
        val OWNER_PASSPHRASE = stringPreferencesKey("owner_passphrase")
        val GRAMMAR_FIX_ENABLED = booleanPreferencesKey("grammar_fix_enabled")
        val AUTO_CAPITALIZE = booleanPreferencesKey("auto_capitalize_enabled")
        val INCOGNITO_KEYBOARD = booleanPreferencesKey("incognito_keyboard")
        val KEYBOARD_THEME = stringPreferencesKey("keyboard_theme")
        val KEYBOARD_SENTENCE_MODE = stringPreferencesKey("keyboard_sentence_mode")
        val KEYBOARD_HAPTICS = booleanPreferencesKey("keyboard_haptics_enabled")
        val AUTO_TRANSLATE = booleanPreferencesKey("auto_translate_enabled")
        val SPEAK_FEEDBACK_ENABLED = booleanPreferencesKey("speak_feedback_enabled")
        val ALWAYS_LISTENING = booleanPreferencesKey("always_listening_enabled")
        val DRIVING_MODE = booleanPreferencesKey("driving_mode_enabled")
        val OFFLINE_ONLY_MODE = booleanPreferencesKey("offline_only_mode")
        val SPEECH_LANGUAGE_TAG = stringPreferencesKey("speech_language_tag")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val AI_VOICE_ENABLED = booleanPreferencesKey("ai_voice_enabled")
        val AI_MODEL = stringPreferencesKey("ai_model")
        val CHAT_VOICE_ENABLED = booleanPreferencesKey("chat_voice_enabled")
        val WAKE_WORD_ENABLED = booleanPreferencesKey("wake_word_enabled")
        val WAKE_WORD_PHRASE = stringPreferencesKey("wake_word_phrase")
        val CLOUD_MODE = stringPreferencesKey("cloud_mode")
        val USER_DISPLAY_NAME = stringPreferencesKey("user_display_name")
        val TRANSLATE_FROM = stringPreferencesKey("translate_from")
        val TRANSLATE_TO = stringPreferencesKey("translate_to")
        val VOICE_TYPING_MIC_ENABLED = booleanPreferencesKey("voice_typing_mic_enabled")
        val VOICE_TYPING_MIC_X = intPreferencesKey("voice_typing_mic_x")
        val VOICE_TYPING_MIC_Y = intPreferencesKey("voice_typing_mic_y")
        val VOICE_ACCESS_BTN_X = intPreferencesKey("voice_access_btn_x")
        val VOICE_ACCESS_BTN_Y = intPreferencesKey("voice_access_btn_y")
        val REMINDERS = stringPreferencesKey("reminders_serialized")
        val QUICK_CONTACTS = stringPreferencesKey("quick_contacts_serialized")
    }

    val settingsFlow: Flow<VoicePilotSettings> = context.voicePilotDataStore.data.map { prefs ->
        VoicePilotSettings(
            ownerVoiceVector = decodeFloats(prefs[Keys.OWNER_VECTOR].orEmpty()),
            ownerSampleCount = prefs[Keys.OWNER_SAMPLE_COUNT] ?: 0,
            ownerLockEnabled = prefs[Keys.OWNER_LOCK_ENABLED] ?: false,
            ownerThreshold = prefs[Keys.OWNER_THRESHOLD] ?: 0.72f,
            ownerPassphrase = prefs[Keys.OWNER_PASSPHRASE].orEmpty(),
            grammarFixEnabled = prefs[Keys.GRAMMAR_FIX_ENABLED] ?: true,
            autoCapitalizeEnabled = prefs[Keys.AUTO_CAPITALIZE] ?: false,
            incognitoKeyboard = prefs[Keys.INCOGNITO_KEYBOARD] ?: false,
            keyboardTheme = prefs[Keys.KEYBOARD_THEME] ?: "pink_rose",
            keyboardSentenceMode = prefs[Keys.KEYBOARD_SENTENCE_MODE] ?: "NATURAL",
            keyboardHapticsEnabled = prefs[Keys.KEYBOARD_HAPTICS] ?: true,
            autoTranslateEnabled = prefs[Keys.AUTO_TRANSLATE] ?: false,
            speakFeedbackEnabled = prefs[Keys.SPEAK_FEEDBACK_ENABLED] ?: true,
            alwaysListeningEnabled = prefs[Keys.ALWAYS_LISTENING] ?: false,
            drivingModeEnabled = prefs[Keys.DRIVING_MODE] ?: false,
            offlineOnlyMode = prefs[Keys.OFFLINE_ONLY_MODE] ?: false,
            speechLanguageTag = prefs[Keys.SPEECH_LANGUAGE_TAG] ?: "en-US",
            speechRate = prefs[Keys.SPEECH_RATE] ?: 1.0f,
            aiVoiceEnabled = prefs[Keys.AI_VOICE_ENABLED] ?: true,
            aiModel = prefs[Keys.AI_MODEL] ?: "gemini-2.5-flash",
            chatVoiceEnabled = prefs[Keys.CHAT_VOICE_ENABLED] ?: false,
            wakeWordEnabled = prefs[Keys.WAKE_WORD_ENABLED] ?: false,
            wakeWordPhrase = prefs[Keys.WAKE_WORD_PHRASE] ?: "hey voicepilot",
            cloudMode = prefs[Keys.CLOUD_MODE] ?: "auto",
            userDisplayName = prefs[Keys.USER_DISPLAY_NAME] ?: "Rio",
            translateFrom = prefs[Keys.TRANSLATE_FROM] ?: "ur-PK",
            translateTo = prefs[Keys.TRANSLATE_TO] ?: "en-US",
            voiceTypingMicEnabled = prefs[Keys.VOICE_TYPING_MIC_ENABLED] ?: false,
            voiceTypingMicX = prefs[Keys.VOICE_TYPING_MIC_X] ?: -1,
            voiceTypingMicY = prefs[Keys.VOICE_TYPING_MIC_Y] ?: -1,
            voiceAccessBtnX = prefs[Keys.VOICE_ACCESS_BTN_X] ?: -1,
            voiceAccessBtnY = prefs[Keys.VOICE_ACCESS_BTN_Y] ?: -1,
            reminders = decodeReminders(prefs[Keys.REMINDERS].orEmpty()),
            quickContacts = decodeContacts(prefs[Keys.QUICK_CONTACTS].orEmpty())
        )
    }

    suspend fun getSnapshot(): VoicePilotSettings = settingsFlow.first()

    suspend fun saveOwnerVoiceSample(averagedVector: List<Float>, sampleCount: Int) {
        context.voicePilotDataStore.edit { prefs ->
            prefs[Keys.OWNER_VECTOR] = averagedVector.joinToString(",")
            prefs[Keys.OWNER_SAMPLE_COUNT] = sampleCount
            if (sampleCount >= 3) {
                prefs[Keys.OWNER_LOCK_ENABLED] = true
            }
        }
    }

    suspend fun clearOwnerVoiceProfile() {
        context.voicePilotDataStore.edit { prefs ->
            prefs.remove(Keys.OWNER_VECTOR)
            prefs[Keys.OWNER_SAMPLE_COUNT] = 0
            prefs[Keys.OWNER_LOCK_ENABLED] = false
        }
    }

    suspend fun setOwnerLockEnabled(enabled: Boolean) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.OWNER_LOCK_ENABLED] = enabled }
    }

    suspend fun setOwnerThreshold(threshold: Float) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.OWNER_THRESHOLD] = threshold.coerceIn(0.60f, 0.90f) }
    }

    suspend fun setGrammarFixEnabled(enabled: Boolean) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.GRAMMAR_FIX_ENABLED] = enabled }
    }

    suspend fun setAutoCapitalizeEnabled(enabled: Boolean) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.AUTO_CAPITALIZE] = enabled }
    }

    suspend fun setIncognitoKeyboard(enabled: Boolean) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.INCOGNITO_KEYBOARD] = enabled }
    }

    suspend fun setKeyboardTheme(themeId: String) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.KEYBOARD_THEME] = themeId }
    }

    suspend fun setKeyboardSentenceMode(modeName: String) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.KEYBOARD_SENTENCE_MODE] = modeName }
    }

    suspend fun setKeyboardHapticsEnabled(enabled: Boolean) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.KEYBOARD_HAPTICS] = enabled }
    }

    suspend fun setSpeakFeedbackEnabled(enabled: Boolean) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.SPEAK_FEEDBACK_ENABLED] = enabled }
    }

    suspend fun setAlwaysListeningEnabled(enabled: Boolean) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.ALWAYS_LISTENING] = enabled }
    }

    suspend fun setDrivingModeEnabled(enabled: Boolean) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.DRIVING_MODE] = enabled }
    }

    suspend fun setOfflineOnlyMode(enabled: Boolean) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.OFFLINE_ONLY_MODE] = enabled }
    }

    suspend fun setSpeechLanguageTag(tag: String) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.SPEECH_LANGUAGE_TAG] = tag.ifBlank { "en-US" } }
    }

    suspend fun setAutoTranslateEnabled(enabled: Boolean) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.AUTO_TRANSLATE] = enabled }
    }

    // v3 fix #37 — floating mic-only voice typing switch + remembered position.
    suspend fun setVoiceTypingMicEnabled(enabled: Boolean) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.VOICE_TYPING_MIC_ENABLED] = enabled }
    }

    suspend fun setVoiceTypingMicPosition(x: Int, y: Int) {
        context.voicePilotDataStore.edit { prefs ->
            prefs[Keys.VOICE_TYPING_MIC_X] = x
            prefs[Keys.VOICE_TYPING_MIC_Y] = y
        }
    }

    // v3 Final v4.0 — the voice access button remembers its own place,
    // separate from the voice-typing mic's place.
    suspend fun setVoiceAccessBtnPosition(x: Int, y: Int) {
        context.voicePilotDataStore.edit { prefs ->
            prefs[Keys.VOICE_ACCESS_BTN_X] = x
            prefs[Keys.VOICE_ACCESS_BTN_Y] = y
        }
    }

    suspend fun setAiVoiceEnabled(enabled: Boolean) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.AI_VOICE_ENABLED] = enabled }
    }

    // v3 Phase 4 (#56): the model picked in the AI section.
    suspend fun setAiModel(model: String) {
        val clean = model.trim().ifBlank { "gemini-2.5-flash" }
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.AI_MODEL] = clean }
    }

    // v3 Phase 4 (#39): AI Chat speaks only when Rio asks it to.
    suspend fun setChatVoiceEnabled(enabled: Boolean) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.CHAT_VOICE_ENABLED] = enabled }
    }

    suspend fun setWakeWordEnabled(enabled: Boolean) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.WAKE_WORD_ENABLED] = enabled }
    }

    suspend fun setWakeWordPhrase(phrase: String) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.WAKE_WORD_PHRASE] = phrase.trim().lowercase().ifBlank { "hey voicepilot" } }
    }

    suspend fun setCloudMode(mode: String) {
        val clean = mode.lowercase().takeIf { it in setOf("auto", "cloud", "moon") } ?: "auto"
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.CLOUD_MODE] = clean }
    }

    suspend fun setUserDisplayName(name: String) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.USER_DISPLAY_NAME] = name.trim().take(40).ifBlank { "Rio" } }
    }

    suspend fun setTranslateLanguages(fromTag: String, toTag: String) {
        context.voicePilotDataStore.edit { prefs ->
            prefs[Keys.TRANSLATE_FROM] = fromTag
            prefs[Keys.TRANSLATE_TO] = toTag
        }
    }

    suspend fun setSpeechRate(rate: Float) {
        context.voicePilotDataStore.edit { prefs -> prefs[Keys.SPEECH_RATE] = rate.coerceIn(0.6f, 2.0f) }
    }

    suspend fun addReminder(title: String, timeLabel: String) {
        context.voicePilotDataStore.edit { prefs ->
            val current = decodeReminders(prefs[Keys.REMINDERS].orEmpty()).toMutableList()
            val item = ReminderItem(
                id = System.currentTimeMillis().toString(),
                title = sanitizeField(title),
                timeLabel = sanitizeField(timeLabel),
                isDone = false
            )
            current.add(0, item)
            prefs[Keys.REMINDERS] = encodeReminders(current.take(25))
        }
    }

    suspend fun toggleReminder(id: String) {
        context.voicePilotDataStore.edit { prefs ->
            val updated = decodeReminders(prefs[Keys.REMINDERS].orEmpty()).map { item ->
                if (item.id == id) item.copy(isDone = !item.isDone) else item
            }
            prefs[Keys.REMINDERS] = encodeReminders(updated)
        }
    }

    suspend fun deleteReminder(id: String) {
        context.voicePilotDataStore.edit { prefs ->
            val updated = decodeReminders(prefs[Keys.REMINDERS].orEmpty()).filterNot { it.id == id }
            prefs[Keys.REMINDERS] = encodeReminders(updated)
        }
    }

    suspend fun addQuickContact(name: String, phoneNumber: String) {
        val cleanName = sanitizeField(name).trim()
        val cleanPhone = phoneNumber.filter { it.isDigit() || it == '+' }
        if (cleanName.isBlank() || cleanPhone.isBlank()) return
        context.voicePilotDataStore.edit { prefs ->
            val current = decodeContacts(prefs[Keys.QUICK_CONTACTS].orEmpty())
                .filterNot { it.name.equals(cleanName, ignoreCase = true) }
                .toMutableList()
            current.add(0, QuickContact(System.currentTimeMillis().toString(), cleanName, cleanPhone))
            prefs[Keys.QUICK_CONTACTS] = encodeContacts(current.take(30))
        }
    }

    suspend fun deleteQuickContact(id: String) {
        context.voicePilotDataStore.edit { prefs ->
            val updated = decodeContacts(prefs[Keys.QUICK_CONTACTS].orEmpty()).filterNot { it.id == id }
            prefs[Keys.QUICK_CONTACTS] = encodeContacts(updated)
        }
    }

    private fun sanitizeField(value: String): String =
        value.replace("|", " ").replace("\n", " ").trim()

    private fun decodeFloats(raw: String): List<Float> {
        if (raw.isBlank()) return emptyList()
        return raw.split(",").mapNotNull { it.toFloatOrNull() }
    }

    private fun encodeReminders(items: List<ReminderItem>): String =
        items.joinToString("\n") { "${it.id}|${it.title}|${it.timeLabel}|${it.isDone}" }

    private fun decodeReminders(raw: String): List<ReminderItem> {
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence().mapNotNull { line ->
            val parts = line.split("|")
            if (parts.size >= 4) {
                ReminderItem(
                    id = parts[0],
                    title = parts[1],
                    timeLabel = parts[2],
                    isDone = parts[3].toBooleanStrictOrNull() ?: false
                )
            } else null
        }.toList()
    }

    private fun encodeContacts(items: List<QuickContact>): String =
        items.joinToString("\n") { "${it.id}|${it.name}|${it.phoneNumber}" }

    private fun decodeContacts(raw: String): List<QuickContact> {
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence().mapNotNull { line ->
            val parts = line.split("|")
            if (parts.size >= 3) {
                QuickContact(id = parts[0], name = parts[1], phoneNumber = parts[2])
            } else null
        }.toList()
    }
}
