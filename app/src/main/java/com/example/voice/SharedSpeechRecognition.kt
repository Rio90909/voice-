package com.example.voice

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * v3 fix #5 — ONE shared [SpeechRecognitionController] for the whole app.
 *
 * v2 had two listeners fighting for one mic (the floating orb service owned one and the
 * app ViewModel owned another), so Android answered one of them with
 * ERROR_RECOGNIZER_BUSY and Rio heard "Didn't catch that". Now every caller goes through
 * this single controller.
 *
 * Transcripts and session-end events are routed to the "foreground" consumer (the app,
 * when it is open) or the "background" consumer (the floating overlay service) — never
 * to both, so a command is never executed twice.
 *
 * [isAppForeground] is set by MainActivity (onResume / onPause). The overlay service also
 * uses it for fix #9: hide the floating orb while the VoicePilot app itself is open.
 */
object SharedSpeechRecognition {

    @Volatile
    private var controller: SpeechRecognitionController? = null

    /** True while the VoicePilot app is the foreground app. Set by MainActivity. */
    private val _isAppForeground = MutableStateFlow(false)
    val isAppForeground: StateFlow<Boolean> = _isAppForeground.asStateFlow()

    fun setAppForeground(foreground: Boolean) {
        _isAppForeground.value = foreground
    }

    /** Receives final transcripts while the app is in the foreground (ViewModel). */
    var foregroundTranscriptConsumer: ((String) -> Unit)? = null

    /** Receives final transcripts while the app is in the background (overlay service). */
    var backgroundTranscriptConsumer: ((String) -> Unit)? = null

    /** Called after every listening session ends while the app is in the foreground. */
    var foregroundSessionEndHandler: ((String?) -> Unit)? = null

    /** Called after every listening session ends while the app is in the background. */
    var backgroundSessionEndHandler: ((String?) -> Unit)? = null

    fun get(context: Context): SpeechRecognitionController {
        return controller ?: synchronized(this) {
            controller ?: SpeechRecognitionController(context.applicationContext) { transcript ->
                routeTranscript(transcript)
            }.also {
                it.onSessionEnded = { error -> routeSessionEnded(error) }
                controller = it
            }
        }
    }

    private fun routeTranscript(transcript: String) {
        if (_isAppForeground.value) {
            foregroundTranscriptConsumer?.invoke(transcript)
                ?: backgroundTranscriptConsumer?.invoke(transcript)
        } else {
            backgroundTranscriptConsumer?.invoke(transcript)
                ?: foregroundTranscriptConsumer?.invoke(transcript)
        }
    }

    private fun routeSessionEnded(error: String?) {
        if (_isAppForeground.value) {
            foregroundSessionEndHandler?.invoke(error)
                ?: backgroundSessionEndHandler?.invoke(error)
        } else {
            backgroundSessionEndHandler?.invoke(error)
                ?: foregroundSessionEndHandler?.invoke(error)
        }
    }

    /** Only called when the whole app process is going away. Never call per-screen. */
    fun destroy() {
        controller?.destroy()
        controller = null
        foregroundTranscriptConsumer = null
        backgroundTranscriptConsumer = null
        foregroundSessionEndHandler = null
        backgroundSessionEndHandler = null
    }
}
