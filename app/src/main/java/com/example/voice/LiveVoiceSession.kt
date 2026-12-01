package com.example.voice

import android.content.Context
import com.example.data.VoicePilotPreferences
import com.example.firebase.GeminiVoice
import com.example.firebase.UserPersonaProfile
import com.example.firebase.VoicePilotAiBrain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LiveMessage(
    val role: String, // "user" | "ai" | "system"
    val text: String
)

/**
 * v3 Phase 2 fixes #25–28 — live voice loop: a continuous back-and-forth
 * conversation, not record-then-send once.
 *
 * How it works (free, on the existing pieces): the ONE shared recognizer
 * (#5) listens; every final transcript goes to the AI brain; the reply is
 * spoken in the Gemini AI voice (#15) with the phone voice as fallback, and
 * shown as a live transcript on screen as it arrives. Typing a message in
 * the same conversation works too (#28 text fallback).
 *
 * #26 Interrupt anytime: [interrupt] stops the AI voice AND the recognizer
 * at once, so the AI never keeps speaking over Rio.
 * #27 Auto-reconnect: on any error the session restarts listening by
 * itself with a short back-off (800 ms, then 1.6 s, then 3 s) instead of
 * dying; it keeps working in the background while the app is not on screen
 * because the floating overlay service keeps the process alive.
 *
 * Honest limit: this is a continuous loop over the on-device recognizer +
 * the AI brain — it is NOT the Gemini Live Bidi WebSocket protocol
 * (gemini-3.1-flash-live-preview). That protocol needs a live audio
 * WebSocket the app does not have yet; the loop here gives the same
 * back-and-forth feel with the free pieces already in the app.
 */
class LiveVoiceSession(
    private val context: Context,
    private val aiBrain: VoicePilotAiBrain,
    private val executor: VoiceCommandExecutor,
    private val preferences: VoicePilotPreferences,
    private val scope: CoroutineScope,
    private val personaProvider: () -> UserPersonaProfile = { UserPersonaProfile(userId = "") }
) {
    private val geminiVoice = GeminiVoice(context)
    private val speechController: SpeechRecognitionController = SharedSpeechRecognition.get(context)

    private val _messages = MutableStateFlow<List<LiveMessage>>(emptyList())
    val messages: StateFlow<List<LiveMessage>> = _messages.asStateFlow()

    private val _isLive = MutableStateFlow(false)
    val isLive: StateFlow<Boolean> = _isLive.asStateFlow()

    private val _isAiSpeaking = MutableStateFlow(false)
    val isAiSpeaking: StateFlow<Boolean> = _isAiSpeaking.asStateFlow()

    private var restartJob: Job? = null
    private var resumeJob: Job? = null
    private var consecutiveErrors = 0
    private var answerJob: Job? = null

    fun start() {
        if (_isLive.value) return
        _isLive.value = true
        consecutiveErrors = 0
        _messages.value = _messages.value + LiveMessage("system", "Live conversation on. Talk to me — tap the mic or say stop to interrupt.")
        SharedSpeechRecognition.foregroundTranscriptConsumer = { transcript ->
            onHeard(transcript)
        }
        SharedSpeechRecognition.foregroundSessionEndHandler = {
            onSessionEnded()
        }
        scope.launch {
            speechController.startListening(preferences.getSnapshot().speechLanguageTag)
        }
        // v3 Final v4.0 — when the keyboard finishes dictating, live talk
        // comes back on its own. One mic, one owner at a time.
        resumeJob?.cancel()
        resumeJob = scope.launch {
            SharedSpeechRecognition.keyboardDictating.collect { dictating ->
                if (!dictating && _isLive.value &&
                    !speechController.state.value.isListening && !_isAiSpeaking.value
                ) {
                    speechController.startListening(preferences.getSnapshot().speechLanguageTag)
                }
            }
        }
    }

    fun stop() {
        _isLive.value = false
        restartJob?.cancel()
        resumeJob?.cancel()
        answerJob?.cancel()
        interrupt()
        SharedSpeechRecognition.foregroundTranscriptConsumer = null
        SharedSpeechRecognition.foregroundSessionEndHandler = null
        speechController.stopListening()
    }

    /** Fix #26: stop the AI voice and the mic at once. */
    fun interrupt() {
        geminiVoice.stop()
        executor.stopSpeaking()
        _isAiSpeaking.value = false
        answerJob?.cancel()
        speechController.stopListening()
    }

    /** Fix #28: type instead of speaking, same conversation. */
    fun sendText(text: String) {
        if (!_isLive.value || text.isBlank()) return
        onHeard(text.trim())
    }

    private fun onHeard(transcript: String) {
        val clean = transcript.trim()
        if (clean.isBlank() || !_isLive.value) return
        consecutiveErrors = 0
        _messages.value = _messages.value + LiveMessage("user", clean)
        answerJob?.cancel()
        answerJob = scope.launch {
            val settings = preferences.getSnapshot()
            val history = _messages.value.filter { it.role != "system" }
                .map { it.role to it.text }
            val reply = withContext(Dispatchers.Default) {
                aiBrain.askChat(
                    history = history,
                    userMessage = clean,
                    persona = personaProvider(),
                    displayName = settings.userDisplayName,
                    offlineOnly = settings.offlineOnlyMode
                )
            }
            if (!_isLive.value) return@launch
            _messages.value = _messages.value + LiveMessage("ai", reply)
            if (settings.speakFeedbackEnabled) {
                _isAiSpeaking.value = true
                val spokeAi = if (settings.aiVoiceEnabled) {
                    geminiVoice.speak(reply)
                } else false
                if (!spokeAi) {
                    executor.speakAloud(reply)
                }
                _isAiSpeaking.value = false
            }
            // Listen again for the next turn — unless the keyboard is
            // dictating; live talk resumes by itself after that.
            if (_isLive.value && !speechController.state.value.isListening &&
                !SharedSpeechRecognition.keyboardDictating.value
            ) {
                delay(400L)
                speechController.startListening(settings.speechLanguageTag)
            }
        }
    }

    private fun onSessionEnded() {
        if (!_isLive.value) return
        // Fix #27: reconnect by ourselves with back-off, never die on error.
        consecutiveErrors++
        val backoff = when {
            consecutiveErrors <= 1 -> 800L
            consecutiveErrors <= 3 -> 1600L
            else -> 3000L
        }
        restartJob?.cancel()
        restartJob = scope.launch {
            delay(backoff)
            if (!_isLive.value) return@launch
            if (!speechController.state.value.isListening && !_isAiSpeaking.value &&
                !SharedSpeechRecognition.keyboardDictating.value
            ) {
                speechController.startListening(preferences.getSnapshot().speechLanguageTag)
            }
        }
    }
}
