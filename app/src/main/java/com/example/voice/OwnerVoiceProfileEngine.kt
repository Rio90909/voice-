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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

data class VoiceCaptureOutcome(
    val success: Boolean,
    val featureVector: List<Float> = emptyList(),
    val estimatedPitchHz: Float = 0f,
    val voicedFrames: Int = 0,
    val errorMessage: String? = null
)

data class VoiceVerificationResult(
    val isOwner: Boolean,
    val similarityScore: Float, // 0f..1f
    val estimatedPitchHz: Float,
    val threshold: Float,
    val message: String
)

/**
 * On-device acoustic speaker voiceprint engine using Android AudioRecord (16 kHz PCM16 Mono).
 * Extracts a 16-dimensional acoustic signature:
 * - 12 Mel-spaced Goertzel log-energy bands (150 Hz - 3800 Hz)
 * - Autocorrelation pitch F0 estimate (normalized)
 * - Zero-crossing rate
 * - Spectral centroid
 * - Voiced RMS energy contour
 */
object OwnerVoiceProfileEngine {

    private const val SAMPLE_RATE = 16000
    private const val FRAME_SIZE = 512 // 32 ms frames
    private const val FEATURE_DIM = 16

    // 12 Mel-spaced center frequencies covering human speech formants
    private val melCenterFrequencies = doubleArrayOf(
        160.0, 260.0, 380.0, 520.0, 700.0, 920.0,
        1180.0, 1500.0, 1900.0, 2400.0, 3000.0, 3700.0
    )

    val enrollmentPrompts: List<String> = listOf(
        "VoicePilot, open my apps and read the screen aloud.",
        "Turn brightness up, lower the volume, and set a reminder.",
        "This is my voice. Only listen to my commands in English."
    )

    suspend fun captureVoiceprint(
        context: Context,
        durationMs: Long = 2600L,
        onAmplitude: (Float) -> Unit = {}
    ): VoiceCaptureOutcome = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext VoiceCaptureOutcome(
                success = false,
                errorMessage = "Microphone permission is required to record your voiceprint."
            )
        }

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            return@withContext VoiceCaptureOutcome(
                success = false,
                errorMessage = "Microphone audio configuration is unavailable on this device."
            )
        }

        val bufferSize = max(minBuf * 2, FRAME_SIZE * 4)
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
        } catch (e: SecurityException) {
            return@withContext VoiceCaptureOutcome(
                success = false,
                errorMessage = "Microphone permission denied."
            )
        } catch (e: IllegalArgumentException) {
            return@withContext VoiceCaptureOutcome(
                success = false,
                errorMessage = "Could not initialize microphone recorder."
            )
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return@withContext VoiceCaptureOutcome(
                success = false,
                errorMessage = "Microphone recorder failed to initialize."
            )
        }

        val frameBuffer = ShortArray(FRAME_SIZE)
        val accumulated = DoubleArray(FEATURE_DIM)
        var voicedFrameCount = 0
        var pitchSum = 0.0
        var pitchCount = 0

        try {
            recorder.startRecording()
            val endTime = System.currentTimeMillis() + durationMs

            while (isActive && System.currentTimeMillis() < endTime) {
                val read = recorder.read(frameBuffer, 0, FRAME_SIZE)
                if (read >= FRAME_SIZE) {
                    val rms = computeRms(frameBuffer, read)
                    val normalizedAmp = (rms / 6500.0).toFloat().coerceIn(0f, 1f)
                    onAmplitude(normalizedAmp)

                    // Energy-based voice activity detection (skip background silence)
                    if (rms > 240.0) {
                        val features = extractFrameFeatures(frameBuffer, read)
                        for (i in 0 until FEATURE_DIM) {
                            accumulated[i] += features.vector[i]
                        }
                        if (features.pitchHz in 75.0..360.0) {
                            pitchSum += features.pitchHz
                            pitchCount++
                        }
                        voicedFrameCount++
                    }
                }
            }
        } catch (e: Exception) {
            return@withContext VoiceCaptureOutcome(
                success = false,
                errorMessage = "Audio capture interrupted: ${e.localizedMessage ?: "unknown error"}"
            )
        } finally {
            try {
                recorder.stop()
            } catch (_: Exception) {
            }
            recorder.release()
            onAmplitude(0f)
        }

        if (voicedFrameCount < 6) {
            return@withContext VoiceCaptureOutcome(
                success = false,
                voicedFrames = voicedFrameCount,
                errorMessage = "No clear speech detected. Please speak clearly into the microphone."
            )
        }

        val meanVector = DoubleArray(FEATURE_DIM) { idx -> accumulated[idx] / voicedFrameCount }
        val normalized = l2Normalize(meanVector).map { it.toFloat() }
        val avgPitch = if (pitchCount > 0) (pitchSum / pitchCount).toFloat() else 0f

        VoiceCaptureOutcome(
            success = true,
            featureVector = normalized,
            estimatedPitchHz = avgPitch,
            voicedFrames = voicedFrameCount
        )
    }

    fun mergeEnrollmentVectors(
        existingVector: List<Float>,
        existingCount: Int,
        newVector: List<Float>
    ): List<Float> {
        if (existingVector.size != FEATURE_DIM || existingCount <= 0) {
            return newVector
        }
        val merged = DoubleArray(FEATURE_DIM) { idx ->
            (existingVector[idx] * existingCount + newVector[idx]) / (existingCount + 1.0)
        }
        return l2Normalize(merged).map { it.toFloat() }
    }

    fun verifyVoiceprint(
        ownerVector: List<Float>,
        candidateVector: List<Float>,
        estimatedPitchHz: Float,
        threshold: Float
    ): VoiceVerificationResult {
        if (ownerVector.size != FEATURE_DIM || candidateVector.size != FEATURE_DIM) {
            return VoiceVerificationResult(
                isOwner = false,
                similarityScore = 0f,
                estimatedPitchHz = estimatedPitchHz,
                threshold = threshold,
                message = "Owner voice profile is not enrolled yet."
            )
        }

        // Cosine similarity on normalized acoustic feature vectors
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in 0 until FEATURE_DIM) {
            val a = ownerVector[i].toDouble()
            val b = candidateVector[i].toDouble()
            dot += a * b
            normA += a * a
            normB += b * b
        }
        val cosine = if (normA > 0 && normB > 0) (dot / (sqrt(normA) * sqrt(normB))) else 0.0

        // Penalize large F0 pitch feature deviation (index 12 stores normalized pitch)
        val pitchDiff = abs(ownerVector[12] - candidateVector[12])
        val adjustedScore = (cosine - pitchDiff * 0.35).toFloat().coerceIn(0f, 1f)
        val matched = adjustedScore >= threshold
        val pct = (adjustedScore * 100).toInt()

        return VoiceVerificationResult(
            isOwner = matched,
            similarityScore = adjustedScore,
            estimatedPitchHz = estimatedPitchHz,
            threshold = threshold,
            message = if (matched) {
                "Owner verified ($pct% voice match)"
            } else {
                "Unrecognized voice ($pct% match — below ${(threshold * 100).toInt()}% lock)"
            }
        )
    }

    private data class FrameFeatures(val vector: DoubleArray, val pitchHz: Double)

    private fun extractFrameFeatures(samples: ShortArray, length: Int): FrameFeatures {
        val windowed = DoubleArray(length)
        var energySum = 0.0
        var zeroCrossings = 0

        for (i in 0 until length) {
            val norm = samples[i] / 32768.0
            val hann = 0.5 * (1.0 - cos(2.0 * PI * i / (length - 1)))
            windowed[i] = norm * hann
            energySum += norm * norm
            if (i > 0 && ((samples[i] >= 0 && samples[i - 1] < 0) || (samples[i] < 0 && samples[i - 1] >= 0))) {
                zeroCrossings++
            }
        }

        val vec = DoubleArray(FEATURE_DIM)
        var weightedFreqSum = 0.0
        var totalBandEnergy = 1e-9

        // 0..11: 12 Mel-spaced Goertzel log-band energies
        for (b in melCenterFrequencies.indices) {
            val freq = melCenterFrequencies[b]
            val power = goertzelPower(windowed, freq)
            vec[b] = ln(1.0 + power * 25.0)
            weightedFreqSum += freq * power
            totalBandEnergy += power
        }

        // 12: Autocorrelation pitch estimate in 75..360 Hz
        val pitchHz = estimatePitchHz(windowed)
        vec[12] = ((pitchHz - 75.0) / 285.0).coerceIn(0.0, 1.0) * 2.5

        // 13: Zero-crossing rate
        vec[13] = (zeroCrossings.toDouble() / length) * 4.0

        // 14: Spectral centroid (normalized)
        val centroid = weightedFreqSum / totalBandEnergy
        vec[14] = (centroid / 3800.0).coerceIn(0.0, 1.0) * 2.0

        // 15: Log RMS energy
        val rms = sqrt(energySum / length)
        vec[15] = ln(1.0 + rms * 10.0)

        return FrameFeatures(vec, pitchHz)
    }

    private fun goertzelPower(samples: DoubleArray, targetFreq: Double): Double {
        val omega = 2.0 * PI * targetFreq / SAMPLE_RATE
        val coeff = 2.0 * cos(omega)
        var sPrev = 0.0
        var sPrev2 = 0.0
        for (sample in samples) {
            val s = sample + coeff * sPrev - sPrev2
            sPrev2 = sPrev
            sPrev = s
        }
        return max(0.0, sPrev2.pow(2) + sPrev.pow(2) - coeff * sPrev * sPrev2)
    }

    private fun estimatePitchHz(samples: DoubleArray): Double {
        val minLag = SAMPLE_RATE / 360 // ~44
        val maxLag = minOf(samples.size / 2, SAMPLE_RATE / 75) // ~213
        var bestLag = -1
        var bestCorr = 0.0

        for (lag in minLag..maxLag) {
            var corr = 0.0
            var e1 = 0.0
            var e2 = 0.0
            for (i in 0 until samples.size - lag) {
                val a = samples[i]
                val b = samples[i + lag]
                corr += a * b
                e1 += a * a
                e2 += b * b
            }
            val norm = if (e1 > 1e-8 && e2 > 1e-8) corr / sqrt(e1 * e2) else 0.0
            if (norm > bestCorr) {
                bestCorr = norm
                bestLag = lag
            }
        }
        return if (bestLag > 0 && bestCorr > 0.30) SAMPLE_RATE.toDouble() / bestLag else 0.0
    }

    private fun computeRms(samples: ShortArray, length: Int): Double {
        var sum = 0.0
        for (i in 0 until length) {
            val v = samples[i].toDouble()
            sum += v * v
        }
        return sqrt(sum / length)
    }

    private fun l2Normalize(vec: DoubleArray): DoubleArray {
        var sumSq = 0.0
        for (v in vec) sumSq += v * v
        val norm = sqrt(sumSq)
        if (norm < 1e-9) return vec
        return DoubleArray(vec.size) { idx -> vec[idx] / norm }
    }
}
