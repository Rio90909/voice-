package com.example.firebase

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import android.util.Log
import com.example.security.KeystoreCryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val TAG = "GeminiVoice"

/**
 * v3 Phase 2 fix #15 — real AI voice for talk-back (Gemini text-to-speech,
 * voice "Kore", same voice as Angela in the Shaheer book).
 *
 * Free, no subscription: it uses Rio's own free Gemini direct key pasted
 * in-app (Safety & Keys, encrypted in the Keystore). If there is no key,
 * no internet, or Gemini says no, this returns false and the caller falls
 * back automatically to the phone's built-in Google voice — never an error
 * shown to Rio. Replies stay short, so the AI never keeps speaking.
 *
 * Audio is 16-bit PCM mono at 24 kHz, played with AudioTrack.
 */
class GeminiVoice(private val context: Context) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var currentTrack: AudioTrack? = null

    @Volatile
    var isSpeakingAiVoice: Boolean = false
        private set

    // v3 Final v4.0 — the Gemini voice must actually WORK. The old code
    // tried one single TTS model; if that model id is retired or rejects
    // the key, every reply fell back to the phone voice and Rio heard the
    // wrong voice. Now it tries the voice models one by one until one
    // answers, then plays that. Wrong model ids fail fast (404), so this
    // does not hang.
    private val TTS_MODELS = listOf(
        "gemini-2.5-flash-preview-tts",
        "gemini-2.5-pro-preview-tts",
        "gemini-3.5-flash-preview-tts"
    )

    suspend fun speak(text: String): Boolean = withContext(Dispatchers.IO) {
        val clean = text.trim()
        if (clean.isBlank()) return@withContext false
        val keys = KeystoreCryptoManager.loadProviderKeys(context, ByokProvider.GEMINI_DIRECT.id)
        if (keys.isEmpty()) return@withContext false
        for (key in keys) {
            for (model in TTS_MODELS) {
                val pcm = fetchPcm(key, clean, model)
                if (pcm != null) {
                    playPcm(pcm)
                    return@withContext true
                }
            }
            // Key rejected / rate-limited: try the next key (#21 rotation).
        }
        false
    }

    fun stop() {
        try {
            currentTrack?.stop()
            currentTrack?.release()
        } catch (_: Exception) {
        }
        currentTrack = null
        isSpeakingAiVoice = false
    }

    private suspend fun fetchPcm(apiKey: String, text: String, model: String): ByteArray? =
        withContext(Dispatchers.IO) {
            try {
                val bodyJson = JSONObject().apply {
                    put("contents", JSONArray().apply {
                        put(JSONObject().apply {
                            put("parts", JSONArray().apply {
                                put(JSONObject().put("text", "Say in a warm, clear voice: $text"))
                            })
                        })
                    })
                    put("generationConfig", JSONObject().apply {
                        put("responseModalities", JSONArray().apply { put("AUDIO") })
                        put("speechConfig", JSONObject().apply {
                            put("voiceConfig", JSONObject().apply {
                                put("prebuiltVoiceConfig", JSONObject().apply {
                                    put("voiceName", "Kore")
                                })
                            })
                        })
                    })
                }
                val request = Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                    .header("x-goog-api-key", apiKey)
                    .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        Log.w(TAG, "Gemini TTS model $model failed (HTTP ${resp.code})")
                        return@withContext null
                    }
                    val raw = resp.body?.string().orEmpty()
                    val data = JSONObject(raw)
                        .optJSONArray("candidates")?.optJSONObject(0)
                        ?.optJSONObject("content")?.optJSONArray("parts")
                        ?.optJSONObject(0)?.optJSONObject("inlineData")
                        ?.optString("data").orEmpty()
                    if (data.isBlank()) return@withContext null
                    Base64.decode(data, Base64.DEFAULT)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Gemini TTS failed", e)
                null
            }
        }

    private fun playPcm(pcm: ByteArray) {
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(pcm.size)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        currentTrack = track
        isSpeakingAiVoice = true
        track.write(pcm, 0, pcm.size)
        track.play()
        // Block this IO thread until the clip finishes, so stop() is the
        // only way to cut it short (fix #26 interrupt).
        val bytesPerMs = sampleRate * 2 / 1000
        val totalMs = if (bytesPerMs > 0) pcm.size / bytesPerMs else 0
        var waited = 0
        while (waited < totalMs && currentTrack === track) {
            try {
                Thread.sleep(50)
            } catch (_: InterruptedException) {
                break
            }
            waited += 50
        }
        try {
            track.stop()
            track.release()
        } catch (_: Exception) {
        }
        if (currentTrack === track) {
            currentTrack = null
            isSpeakingAiVoice = false
        }
    }
}
