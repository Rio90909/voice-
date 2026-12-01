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
    SpeechLanguageOption("auto", "Any (Auto)"),
    SpeechLanguageOption("en-US", "English"),
    SpeechLanguageOption("ur-PK", "اردو Urdu"),
    SpeechLanguageOption("hi-IN", "हिन्दी Hindi"),
    SpeechLanguageOption("ar-SA", "العربية Arabic"),
    SpeechLanguageOption("es-ES", "Español"),
    SpeechLanguageOption("fr-FR", "Français")
)

data class SpeechUiState(
    val isListening: Boolean = false,
    val rmsNormalized: Float = 0f,
    val partialText: String = "",
    val activeLanguageLabel: String = "Any (Auto)",
    val lastError: String? = null
)

/**
 * Multi-language Android SpeechRecognizer controller supporting Auto/Any language detection
 * (English, Urdu, Hindi, Arabic, Spanish, French, and device default) for Voice Access control.
 */
class SpeechRecognitionController(
    private val context: Context,
    private val onFinalTranscript: (String) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null

    private val _state = MutableStateFlow(SpeechUiState())
    val state: StateFlow<SpeechUiState> = _state.asStateFlow()

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun startListening(languageTag: String = "auto") {
        if (!isAvailable()) {
            _state.value = _state.value.copy(
                isListening = false,
                lastError = "Speech recognition is not available on this device."
            )
            return
        }

        stopListening()

        val langLabel = SUPPORTED_SPEECH_LANGUAGES.firstOrNull { it.tag == languageTag }?.label ?: languageTag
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
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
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
                _state.value = SpeechUiState(
                    isListening = false,
                    rmsNormalized = 0f,
                    activeLanguageLabel = langLabel,
                    lastError = msg
                )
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
            if (languageTag == "auto" || languageTag.isBlank()) {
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
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
            }
        }

        _state.value = SpeechUiState(isListening = true, activeLanguageLabel = langLabel)
        sr.startListening(intent)
    }

    fun stopListening() {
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
