package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.VoicePilotSettings
import com.example.ui.theme.ListeningCoral
import com.example.ui.theme.SignalMint
import com.example.voice.OwnerVoiceProfileEngine
import com.example.voice.VoiceVerificationResult

@Composable
fun VoiceLockScreen(
    settings: VoicePilotSettings,
    micGranted: Boolean,
    isEnrollingSample: Boolean,
    isVerifyingOwner: Boolean,
    amplitude: Float,
    enrollmentMessage: String?,
    lastVerification: VoiceVerificationResult?,
    onRequestMic: () -> Unit,
    onRecordEnrollmentSample: () -> Unit,
    onTestVerification: () -> Unit,
    onResetProfile: () -> Unit,
    onToggleOwnerLock: (Boolean) -> Unit,
    onSetThreshold: (Float) -> Unit,
    onToggleSpeakFeedback: (Boolean) -> Unit
) {
    val listState = rememberLazyListState()
    RegisterVoiceScrollable(listState)

    RegisterReadableText(
        key = "voice_lock_summary",
        order = 1,
        text = "Owner Voice Lock screen. Voiceprint enrollment is ${settings.ownerSampleCount} of 3 samples. " +
            "Owner-only listening lock is currently ${if (settings.ownerLockEnabled) "enabled" else "disabled"}."
    )

    RegisterVoiceTarget(
        id = "owner_record_sample",
        label = "Record Voice Sample",
        aliases = listOf("record sample", "enroll voice"),
        onClick = {
            if (micGranted) onRecordEnrollmentSample() else onRequestMic()
        }
    )
    RegisterVoiceTarget(
        id = "owner_test_voice",
        label = "Test My Voice",
        aliases = listOf("verify voice", "test voice"),
        onClick = {
            if (micGranted) onTestVerification() else onRequestMic()
        }
    )

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Header Status Card
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    width = 1.5.dp,
                    color = if (settings.ownerLockEnabled && settings.isOwnerEnrolled) {
                        SignalMint
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                )
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(18.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = if (settings.isOwnerEnrolled && settings.ownerLockEnabled) SignalMint else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text("Owner-Only Voice Lock", style = MaterialTheme.typography.titleLarge)
                                Text(
                                    text = "100% on-device acoustic voiceprint",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        StatusPillBadge(
                            text = if (settings.isOwnerEnrolled) "Enrolled 3/3" else "${settings.ownerSampleCount}/3 Samples",
                            isPositive = settings.isOwnerEnrolled
                        )
                    }

                    Text(
                        text = "VoicePilot analyzes your vocal pitch and 12 Mel frequency bands directly on your phone. When Owner Lock is ON, commands from other people's voices are ignored.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    AcousticWaveformBars(
                        amplitude = amplitude,
                        active = isEnrollingSample || isVerifyingOwner
                    )

                    if (!enrollmentMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = enrollmentMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp)
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Listen Only to Owner's Voice", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (settings.isOwnerEnrolled) {
                                    "Verifies your acoustic voiceprint before accepting voice commands."
                                } else {
                                    "Complete 3 voice samples below to activate."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.ownerLockEnabled,
                            enabled = settings.isOwnerEnrolled,
                            onCheckedChange = onToggleOwnerLock,
                            modifier = Modifier.testTag("owner_lock_master_switch")
                        )
                    }
                }
            }
        }

        // Enrollment Card
        item {
            val nextIdx = settings.ownerSampleCount.coerceIn(0, 2)
            val currentPrompt = OwnerVoiceProfileEngine.enrollmentPrompts[nextIdx]

            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(18.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Step-by-Step Voice Enrollment", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "${settings.ownerSampleCount} / 3",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    LinearProgressIndicator(
                        progress = { (settings.ownerSampleCount / 3f).coerceIn(0f, 1f) },
                        color = SignalMint,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                    )

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = if (settings.isOwnerEnrolled) "ENROLLMENT COMPLETE" else "READ ALOUD (PHRASE ${nextIdx + 1} OF 3)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "\"$currentPrompt\"",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                if (micGranted) onRecordEnrollmentSample() else onRequestMic()
                            },
                            enabled = !isEnrollingSample && !isVerifyingOwner,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("enroll_sample_button")
                        ) {
                            Icon(Icons.Default.Mic, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                when {
                                    !micGranted -> "Allow Mic First"
                                    isEnrollingSample -> "Recording (2.7s)…"
                                    settings.isOwnerEnrolled -> "Refine Sample"
                                    else -> "Record Sample ${nextIdx + 1}/3"
                                }
                            )
                        }

                        if (settings.ownerSampleCount > 0) {
                            OutlinedButton(
                                onClick = onResetProfile,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .height(50.dp)
                                    .testTag("reset_voice_profile_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "Reset owner voice profile")
                            }
                        }
                    }
                }
            }
        }

        // Live Verification Tester & Strictness
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(18.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Fingerprint,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Live Speaker Verification Test", style = MaterialTheme.typography.titleLarge)
                    }

                    Text(
                        text = "Test whether your voice passes the lock — or have someone else speak to confirm VoicePilot ignores them.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = {
                            if (micGranted) onTestVerification() else onRequestMic()
                        },
                        enabled = settings.isOwnerEnrolled && !isVerifyingOwner && !isEnrollingSample,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("test_owner_voice_button")
                    ) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isVerifyingOwner) "Analyzing Speaker…" else "Test My Voice Now")
                    }

                    if (lastVerification != null) {
                        val accent = if (lastVerification.isOwner) SignalMint else ListeningCoral
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.5.dp, accent)
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = if (lastVerification.isOwner) "OWNER VERIFIED" else "IGNORED — NOT OWNER",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = accent,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${(lastVerification.similarityScore * 100).toInt()}% match",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = accent
                                    )
                                }
                                if (lastVerification.estimatedPitchHz > 0f) {
                                    Text(
                                        text = "Detected vocal pitch: ${lastVerification.estimatedPitchHz.toInt()} Hz • Lock threshold: ${(lastVerification.threshold * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    // Strictness selector
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Match Strictness:",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilterChip(
                            selected = settings.ownerThreshold < 0.77f,
                            onClick = { onSetThreshold(0.72f) },
                            label = { Text("Standard (72%)") },
                            modifier = Modifier.testTag("threshold_standard_chip")
                        )
                        FilterChip(
                            selected = settings.ownerThreshold >= 0.77f,
                            onClick = { onSetThreshold(0.82f) },
                            label = { Text("Strict (82%)") },
                            modifier = Modifier.testTag("threshold_strict_chip")
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Spoken Confirmation Feedback", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Read short English confirmations aloud after voice actions.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.speakFeedbackEnabled,
                            onCheckedChange = onToggleSpeakFeedback,
                            modifier = Modifier.testTag("speak_feedback_switch")
                        )
                    }
                }
            }
        }
    }
}
