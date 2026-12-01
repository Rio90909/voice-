package com.example.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.sqrt

enum class HumGesture { NONE, LOW_HUM_SCROLL_DOWN, HIGH_HUM_SCROLL_UP }

/**
 * On-device Hum-to-Scroll detector (no words needed).
 * Detects sustained low-ZCR vocal humming (~1.4s capture):
 * - Lower steady pitch (< 185 Hz) -> Go Down / Scroll Down
 * - Higher steady pitch (>= 185 Hz) -> Go Up / Scroll Up
 */
object HumDetectorEngine {

    private const val SAMPLE_RATE = 16000
    private const val FRAME_SIZE = 512

    suspend fun detectHum(
        context: Context,
        durationMs: Long = 1600L,
        onAmplitude: (Float) -> Unit = {}
    ): Pair<HumGesture, Float> = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext HumGesture.NONE to 0f
        }

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return@withContext HumGesture.NONE to 0f

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                max(minBuf * 2, FRAME_SIZE * 4)
            )
        } catch (_: Exception) {
            return@withContext HumGesture.NONE to 0f
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return@withContext HumGesture.NONE to 0f
        }

        val buf = ShortArray(FRAME_SIZE)
        var humFrames = 0
        var pitchSum = 0.0

        try {
            recorder.startRecording()
            val end = System.currentTimeMillis() + durationMs
            while (isActive && System.currentTimeMillis() < end) {
                val read = recorder.read(buf, 0, FRAME_SIZE)
                if (read >= FRAME_SIZE) {
                    var energy = 0.0
                    var zcr = 0
                    for (i in 0 until read) {
                        val s = buf[i].toDouble()
                        energy += s * s
                        if (i > 0 && ((buf[i] >= 0 && buf[i - 1] < 0) || (buf[i] < 0 && buf[i - 1] >= 0))) {
                            zcr++
                        }
                    }
                    val rms = sqrt(energy / read)
                    onAmplitude((rms / 5500.0).toFloat().coerceIn(0f, 1f))
                    val zcrRate = zcr.toDouble() / read

                    // Humming has strong steady energy and LOW zero-crossing rate (< 0.08)
                    if (rms > 220.0 && zcrRate < 0.085) {
                        val pitch = estimatePitch(buf, read)
                        if (pitch in 85.0..340.0) {
                            humFrames++
                            pitchSum += pitch
                        }
                    }
                }
            }
        } finally {
            try { recorder.stop() } catch (_: Exception) {}
            recorder.release()
            onAmplitude(0f)
        }

        if (humFrames < 8) return@withContext HumGesture.NONE to 0f
        val avgPitch = (pitchSum / humFrames).toFloat()
        val gesture = if (avgPitch < 185f) HumGesture.LOW_HUM_SCROLL_DOWN else HumGesture.HIGH_HUM_SCROLL_UP
        gesture to avgPitch
    }

    private fun estimatePitch(samples: ShortArray, len: Int): Double {
        val minLag = SAMPLE_RATE / 340
        val maxLag = minOf(len / 2, SAMPLE_RATE / 85)
        var bestLag = -1
        var bestCorr = 0.0
        for (lag in minLag..maxLag) {
            var c = 0.0
            var e1 = 0.0
            var e2 = 0.0
            for (i in 0 until len - lag) {
                val a = samples[i].toDouble()
                val b = samples[i + lag].toDouble()
                c += a * b
                e1 += a * a
                e2 += b * b
            }
            val n = if (e1 > 1.0 && e2 > 1.0) c / sqrt(e1 * e2) else 0.0
            if (n > bestCorr) {
                bestCorr = n
                bestLag = lag
            }
        }
        return if (bestLag > 0 && bestCorr > 0.35) SAMPLE_RATE.toDouble() / bestLag else 0.0
    }
}
