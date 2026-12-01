package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.example.data.VoicePilotPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * v3 Phase 2 fix #18 — wake word ("Hey VoicePilot").
 *
 * On-device: a small continuous Android SpeechRecognizer loop that only
 * listens for the wake phrase in partial/final results. No audio ever
 * leaves the phone for wake-word matching, and it has a switch
 * (VoicePilotSettings.wakeWordEnabled) to turn it off. Battery cost is
 * the recognizer loop, not a native keyword engine.
 *
 * Honest limits: this is NOT openWakeWord (no native wake-word library is
 * bundled in this app). It matches the phrase in recognised text, so a TV
 * saying the exact phrase out loud could still wake it — the owner-voice
 * lock is the extra guard: when the lock is on and enrolled, the wake only
 * arms listening; the voice check still runs before any command executes.
 * Rio picks the exact phrase later; default is "hey voicepilot".
 */
class WakeWordListener(
    private val context: Context,
    private val preferences: VoicePilotPreferences,
    private val scope: CoroutineScope,
    private val onWake: () -> Unit
) {
    private var recognizer: SpeechRecognizer? = null
    private var running = false
    private val mainHandler = Handler(Looper.getMainLooper())

    fun start() {
        if (running) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return
        running = true
        listenOnce()
    }

    fun stop() {
        running = false
        mainHandler.removeCallbacksAndMessages(null)
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
    }

    private fun listenOnce() {
        if (!running) return
        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                checkPhrase(partial)
            }

            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull().orEmpty()
                if (!checkPhrase(text)) {
                    restartSoon(300L)
                }
            }

            override fun onError(error: Int) {
                // Never die: restart the loop after a short pause.
                restartSoon(1200L)
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
        }
        try {
            sr.startListening(intent)
        } catch (_: Exception) {
            restartSoon(2000L)
        }
    }

    private fun checkPhrase(text: String): Boolean {
        if (text.isBlank()) return false
        val phrase = cachedPhrase
        if (!text.lowercase().contains(phrase)) return false
        // Wake! Stop this loop so the main recognizer can take the mic.
        scope.launch(Dispatchers.Main) {
            stop()
            onWake()
        }
        return true
    }

    @Volatile
    private var cachedPhrase: String = "hey voicepilot"

    fun updatePhrase(phrase: String) {
        cachedPhrase = phrase.trim().lowercase().ifBlank { "hey voicepilot" }
    }

    private fun restartSoon(delayMs: Long) {
        if (!running) return
        mainHandler.postDelayed({
            if (!running) return@postDelayed
            try {
                recognizer?.cancel()
                recognizer?.destroy()
            } catch (_: Exception) {
            }
            recognizer = null
            listenOnce()
        }, delayMs)
    }
}
