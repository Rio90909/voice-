package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

data class SpeechLanguageOption(
    val tag: String,
    val label: String
)

val SUPPORTED_SPEECH_LANGUAGES = listOf(
    SpeechLanguageOption("en-US", "English"),
    SpeechLanguageOption("ur-PK", "اردو Urdu"),
    SpeechLanguageOption("auto", "Any (Auto)"),
    SpeechLanguageOption("hi-IN", "हिन्दी Hindi"),
    SpeechLanguageOption("ar-SA", "العربية Arabic"),
    SpeechLanguageOption("es-ES", "Español"),
    SpeechLanguageOption("fr-FR", "Français")
)

data class SpeechUiState(
    val isListening: Boolean = false,
    val rmsNormalized: Float = 0f,
    val partialText: String = "",
    val activeLanguageLabel: String = "English",
    val lastError: String? = null
)

/**
 * Multi-language Android SpeechRecognizer controller.
 * v3: English (en-US) is the default language, Urdu (ur-PK) second — "Any (Auto)" is only
 * an explicit choice, never the default (fix #6). One shared instance serves the whole app
 * through SharedSpeechRecognition, so the floating orb and the app never fight for one mic
 * (fix #5). Mic-level (RMS) updates are throttled so the UI does not recompose on every
 * mic tick (fix #3). A single "no match" auto-retries once before reporting (fix #5).
 * Callers that want 24/7 listening set [onSessionEnded] and restart from there.
 */
class SpeechRecognitionController(
    private val context: Context,
    var onFinalTranscript: (String) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null

    /** Called after every session ends — after a result (null) or after an error (message). */
    var onSessionEnded: ((String?) -> Unit)? = null

    private var currentLanguageTag = "en-US"
    private var userStopped = false
    private var noMatchRetried = false
    private var lastRmsEmitMs = 0L
    private var lastRmsValue = -1f

    private val _state = MutableStateFlow(SpeechUiState())
    val state: StateFlow<SpeechUiState> = _state.asStateFlow()

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun startListening(languageTag: String = "en-US") {
        // v3 Final v4.0 — never grab the mic while the keyboard is
        // dictating with its own recognizer. One mic, one owner at a time.
        if (SharedSpeechRecognition.keyboardDictating.value) return
        if (!isAvailable()) {
            _state.value = _state.value.copy(
                isListening = false,
                lastError = "Speech recognition is not available on this device."
            )
            return
        }

        stopListening()
        currentLanguageTag = languageTag.ifBlank { "en-US" }
        userStopped = false
        noMatchRetried = false
        lastRmsEmitMs = 0L
        lastRmsValue = -1f

        val langLabel = SUPPORTED_SPEECH_LANGUAGES.firstOrNull { it.tag == currentLanguageTag }?.label ?: currentLanguageTag
        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _state.value = SpeechUiState(isListening = true, activeLanguageLabel = langLabel)
            }

            override fun onBeginningOfSpeech() {
                _state.value = _state.value.copy(isListening = true, lastError = null, activeLanguageLabel = langLabel)
            }

            override fun onRmsChanged(rmsdB: Float) {
                // v3 fix #3: throttle mic-level updates to ~5/second and only on a real
                // change, so the home screen does not recompose on every mic tick.
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastRmsEmitMs < 200L && kotlin.math.abs(normalized - lastRmsValue) < 0.03f) return
                lastRmsEmitMs = now
                lastRmsValue = normalized
                _state.value = _state.value.copy(rmsNormalized = normalized)
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                _state.value = _state.value.copy(isListening = false, rmsNormalized = 0f)
            }

            override fun onError(error: Int) {
                val msg = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "Offline or weak network"
                    SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that. Speak again."
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech heard. Tap mic to retry."
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Mic busy, try again."
                    else -> "Couldn't hear speech (code $error)"
                }
                // v3 fix #5: on "no match", try once more by ourselves before telling
                // Rio "didn't catch that" — one unclear word must not kill listening.
                if (error == SpeechRecognizer.ERROR_NO_MATCH && !noMatchRetried && !userStopped) {
                    noMatchRetried = true
                    _state.value = _state.value.copy(isListening = true, rmsNormalized = 0f, lastError = null)
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        if (!userStopped) startListening(currentLanguageTag)
                    }, 600L)
                    return
                }
                _state.value = SpeechUiState(
                    isListening = false,
                    rmsNormalized = 0f,
                    activeLanguageLabel = langLabel,
                    lastError = msg
                )
                onSessionEnded?.invoke(msg)
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val transcript = matches?.firstOrNull().orEmpty().trim()
                _state.value = SpeechUiState(
                    isListening = false,
                    rmsNormalized = 0f,
                    partialText = transcript,
                    activeLanguageLabel = langLabel
                )
                if (transcript.isNotBlank()) {
                    onFinalTranscript(transcript)
                }
                onSessionEnded?.invoke(null)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (partial.isNotBlank()) {
                    _state.value = _state.value.copy(partialText = partial)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            if (currentLanguageTag == "auto" || currentLanguageTag.isBlank()) {
                // Multi-language / Auto-detect: never force en-US only!
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,
                        arrayListOf("en-US", "ur-PK", "hi-IN", "ar-SA", "es-ES", "fr-FR")
                    )
                }
            } else {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, currentLanguageTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, currentLanguageTag)
            }
        }

        _state.value = SpeechUiState(isListening = true, activeLanguageLabel = langLabel)
        sr.startListening(intent)
    }

    fun stopListening() {
        userStopped = true
        try {
            recognizer?.stopListening()
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
        _state.value = _state.value.copy(isListening = false, rmsNormalized = 0f)
    }

    fun destroy() {
        stopListening()
    }
}
