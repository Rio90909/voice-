package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.PinkRosePrimary
import com.example.ui.theme.PinkRosePrimaryLight
import com.example.ui.theme.SignalMint
import com.example.voice.CommandExecutionOutcome
import com.example.voice.InAppScreenRegistry
import com.example.voice.ScrollDirection
import com.example.voice.SpeechUiState
import com.example.voice.VoiceClickableTarget
import kotlinx.coroutines.launch
import kotlin.math.sin

@Composable
fun RegisterVoiceTarget(
    id: String,
    label: String,
    aliases: List<String> = emptyList(),
    onClick: () -> Unit
) {
    DisposableEffect(id, label, onClick) {
        InAppScreenRegistry.registerTarget(
            VoiceClickableTarget(id = id, label = label, aliases = aliases, onClick = onClick)
        )
        onDispose {
            InAppScreenRegistry.unregisterTarget(id)
        }
    }
}

@Composable
fun RegisterReadableText(
    key: String,
    order: Int,
    text: String
) {
    DisposableEffect(key, order, text) {
        InAppScreenRegistry.registerReadableText(key, order, text)
        onDispose {
            InAppScreenRegistry.unregisterReadableText(key)
        }
    }
}

@Composable
fun RegisterVoiceScrollable(listState: LazyListState) {
    val scope = rememberCoroutineScope()
    DisposableEffect(listState) {
        InAppScreenRegistry.setScrollHandler { direction ->
            scope.launch {
                val current = listState.firstVisibleItemIndex
                val total = listState.layoutInfo.totalItemsCount
                when (direction) {
                    ScrollDirection.DOWN -> {
                        val next = (current + 2).coerceAtMost((total - 1).coerceAtLeast(0))
                        listState.animateScrollToItem(next)
                    }
                    ScrollDirection.UP -> {
                        val prev = (current - 2).coerceAtLeast(0)
                        listState.animateScrollToItem(prev)
                    }
                    ScrollDirection.TOP -> {
                        listState.animateScrollToItem(0)
                    }
                }
            }
            true
        }
        onDispose {
            InAppScreenRegistry.setScrollHandler(null)
        }
    }
}

@Composable
fun VoicePulseOrbButton(
    isListening: Boolean,
    isVerifyingOwner: Boolean,
    amplitude: Float,
    size: Dp = 68.dp,
    tag: String = "floating_in_app_mic_button",
    onClick: () -> Unit
) {
    val active = isListening || isVerifyingOwner
    val infiniteTransition = rememberInfiniteTransition(label = "micPulse")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringPulse"
    )

    // v3 Pink Mic: pink gradient idle, brighter pink + pulse while listening.
    val gradientColors = if (active) {
        listOf(Color(0xFFFDE7F0), Color(0xFFF9A8D4), Color(0xFFF472B6), Color(0xFFEC4899))
    } else {
        listOf(Color(0xFFFBCFE8), Color(0xFFF472B6), Color(0xFFEC4899), Color(0xFFDB2777))
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size + 20.dp)
            .semantics {
                contentDescription = if (active) "Stop voice listening" else "Start voice listening"
            }
    ) {
        if (active) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val baseRadius = (size.toPx() / 2f)
                val ringRadius = baseRadius + (pulse * 12.dp.toPx()) + (amplitude * 8.dp.toPx())
                drawCircle(
                    color = PinkRosePrimaryLight.copy(alpha = (1f - pulse) * 0.45f),
                    radius = ringRadius
                )
            }
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(Brush.linearGradient(gradientColors))
                .clickable(onClick = onClick)
                .minimumInteractiveComponentSize()
                .testTag(tag)
        ) {
            Icon(
                imageVector = if (active) Icons.Default.GraphicEq else Icons.Default.Mic,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(size * 0.46f)
            )
        }
    }
}

@Composable
fun AcousticWaveformBars(
    amplitude: Float,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "waveAnim")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 6.283f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Restart),
        label = "wavePhase"
    )

    val activeColor = if (active) PinkRosePrimary else PinkRosePrimaryLight
    val idleColor = MaterialTheme.colorScheme.outline

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
    ) {
        val barCount = 24
        val gap = 5.dp.toPx()
        val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(3f)
        val centerY = size.height / 2f

        for (i in 0 until barCount) {
            val x = i * (barWidth + gap)
            val waveFactor = if (active) {
                val harmonic = (sin(phase + i * 0.55f) + 1f) * 0.5f
                (0.20f + (amplitude.coerceIn(0.15f, 1f) * 0.80f * harmonic))
            } else {
                0.14f
            }
            val barHeight = (size.height * waveFactor).coerceAtLeast(6.dp.toPx())
            drawRoundRect(
                color = if (active) activeColor else idleColor,
                topLeft = Offset(x, centerY - barHeight / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

@Composable
fun LiveVoiceFeedbackBanner(
    speechState: SpeechUiState,
    isVerifyingOwner: Boolean,
    isSpeaking: Boolean,
    ownerLockEnabled: Boolean,
    lastTranscript: String,
    lastOutcome: CommandExecutionOutcome?,
    onStopSpeaking: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visible = speechState.isListening ||
        isVerifyingOwner ||
        isSpeaking ||
        speechState.lastError != null ||
        lastOutcome != null

    AnimatedVisibility(visible = visible, modifier = modifier) {
        val borderColor by animateColorAsState(
            targetValue = when {
                isVerifyingOwner || speechState.isListening -> PinkRosePrimary
                isSpeaking -> SignalMint
                lastOutcome?.success == true -> SignalMint
                speechState.lastError != null || lastOutcome?.success == false -> Color(0xFFF59E0B)
                else -> MaterialTheme.colorScheme.outline
            },
            label = "bannerBorder"
        )

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.5.dp, borderColor),
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = when {
                        isVerifyingOwner -> Icons.Default.VerifiedUser
                        speechState.isListening -> Icons.Default.GraphicEq
                        else -> Icons.Default.Mic
                    },
                    contentDescription = null,
                    tint = borderColor,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    val headline = when {
                        isVerifyingOwner -> "Checking owner voiceprint…"
                        speechState.isListening -> "Listening (${speechState.activeLanguageLabel})"
                        isSpeaking -> "Reading Aloud"
                        speechState.lastError != null -> "Voice Input"
                        lastOutcome != null -> lastOutcome.title
                        else -> "VoicePilot Ready"
                    }
                    val detail = when {
                        isVerifyingOwner -> "Speak briefly so VoicePilot can confirm it is you."
                        speechState.isListening -> speechState.partialText.ifBlank {
                            "Say \"show grid\", \"open YouTube\", \"increase everything\", \"neeche jao\", or \"roshni barhao\""
                        }
                        speechState.lastError != null -> speechState.lastError
                        lastOutcome != null -> buildString {
                            if (lastTranscript.isNotBlank()) append("\"$lastTranscript\" → ")
                            append(lastOutcome.detail)
                        }
                        else -> ""
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = headline,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (ownerLockEnabled) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "OWNER LOCK",
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalMint,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    if (detail.isNotBlank()) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (isSpeaking) {
                    TextButton(
                        onClick = onStopSpeaking,
                        modifier = Modifier.testTag("banner_stop_reading_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = "Stop reading aloud",
                            tint = PinkRosePrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Stop", color = PinkRosePrimary)
                    }
                }
            }
        }
    }
}

@Composable
fun StatusPillBadge(
    text: String,
    isPositive: Boolean
) {
    val bg = if (isPositive) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.tertiaryContainer
    }
    val fg = if (isPositive) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}
