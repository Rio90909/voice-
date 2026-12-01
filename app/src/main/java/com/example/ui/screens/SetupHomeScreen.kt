package com.example.ui.screens

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.VoicePilotSettings
import com.example.ui.OrbFaceState
import com.example.ui.PermissionSnapshot
import com.example.ui.theme.PinkRoseBackground
import com.example.ui.theme.PinkRoseBorder
import com.example.ui.theme.PinkRosePrimary
import com.example.ui.theme.PinkRosePrimaryDark
import com.example.ui.theme.PinkRosePrimaryLight
import com.example.ui.theme.PinkRoseSuccess
import com.example.ui.theme.PinkRoseSurface
import com.example.ui.theme.PinkRoseSurfaceMuted
import com.example.ui.theme.PinkRoseText
import com.example.ui.theme.PinkRoseTextMuted
import com.example.ui.theme.PinkRoseWarning
import kotlinx.coroutines.launch

/**
 * v3 home screen — FINAL design approved by Rio 2026-12-01
 * (see voicepilot-v3-designs/interface-final-spec.md).
 *
 * Top to bottom: app bar (Pink Ring logo + VoicePilot + Cloud/Moon pill) →
 * status line → big pink mic + "Tap to speak" → heard line → 3 switches →
 * "All set" green line OR only the unfinished setup steps → wide Doctor
 * button → ALL SECTIONS (12 tiles, 2 columns).
 *
 * MUST stay scrollable (LazyColumn): the 12 sections do not fit on one
 * screen. Smooth, no lag — fixes #1–3 apply (no heavy work on this screen,
 * no per-frame recomposition).
 */
@Composable
fun SetupHomeScreen(
    permissions: PermissionSnapshot,
    settings: VoicePilotSettings,
    orbFace: OrbFaceState,
    lastModelUsed: String,
    doctorReport: String?,
    isFloatingRunning: Boolean,
    isListening: Boolean,
    isVerifyingOwner: Boolean,
    highlightedTargetId: String?,
    lastTranscript: String = "",
    onStartVoiceCommand: () -> Unit,
    onRunDoctor: () -> Unit,
    onRequestMic: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenKeyboardSettings: () -> Unit,
    onShowKeyboardPicker: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenWriteSettings: () -> Unit,
    onToggleFloatingOverlay: (Boolean) -> Unit,
    onToggleVoiceTypingMic: (Boolean) -> Unit,
    onToggleAlwaysListening: (Boolean) -> Unit,
    onToggleTalkBack: (Boolean) -> Unit,
    onToggleOfflineOnly: (Boolean) -> Unit,
    onOpenVoiceHub: () -> Unit,
    onOpenVoiceLock: () -> Unit,
    onOpenKeyboard: () -> Unit = {},
    onOpenMemory: () -> Unit = {},
    onOpenAiChat: () -> Unit = {},
    onOpenTranslator: () -> Unit = {},
    onOpenTasks: () -> Unit = {}
) {
    val listState = rememberLazyListState()
    RegisterVoiceScrollable(listState)
    val scope = rememberCoroutineScope()
    // v3 fix #10: "What VoicePilot Cannot Do" moved out of the crowded main
    // area — it lives collapsed at the bottom of the home screen until the
    // Help page exists (Phase 2), one tap to read it.
    var showLimits by remember { mutableStateOf(false) }

    RegisterReadableText(
        key = "setup_summary",
        order = 1,
        text = "VoicePilot Home. ${permissions.completedCount} of ${permissions.totalCount} permissions ready. " +
            "Accessibility is ${if (permissions.accessibilityEnabled) "enabled" else "off"}. " +
            "Always listening is ${if (settings.alwaysListeningEnabled) "on" else "off"}. " +
            "Talk-back is ${if (settings.speakFeedbackEnabled) "on" else "quiet"}."
    )

    // Only the steps that are NOT done yet — finished steps never show.
    val unfinishedSteps = remember(permissions, settings) {
        buildList {
            if (!permissions.accessibilityEnabled) add(
                SetupStep(
                    id = "setup_accessibility",
                    icon = Icons.Filled.AccessibilityNew,
                    title = "Turn on Accessibility",
                    subtitle = "VoicePilot needs it to tap and scroll in other apps.",
                    buttonText = "Open settings",
                    tag = "perm_accessibility_button",
                    onClick = onOpenAccessibilitySettings
                )
            )
            if (!permissions.micGranted) add(
                SetupStep(
                    id = "setup_allow_mic",
                    icon = Icons.Filled.Mic,
                    title = "Allow microphone",
                    subtitle = "VoicePilot listens through your microphone.",
                    buttonText = "Allow mic",
                    tag = "perm_mic_button",
                    onClick = onRequestMic
                )
            )
            if (!permissions.keyboardEnabled) add(
                SetupStep(
                    id = "setup_enable_keyboard",
                    icon = Icons.Filled.Keyboard,
                    title = "Enable VoicePilot keyboard",
                    subtitle = "The pink voice keyboard with numbers on the keys.",
                    buttonText = "Keyboard settings",
                    tag = "perm_enable_keyboard_button",
                    onClick = onOpenKeyboardSettings
                )
            )
            if (!permissions.overlayGranted) add(
                SetupStep(
                    id = "setup_allow_overlay",
                    icon = Icons.Filled.Layers,
                    title = "Allow display over other apps",
                    subtitle = "So the pink mic can float over any app.",
                    buttonText = "Allow overlay",
                    tag = "perm_overlay_button",
                    onClick = onOpenOverlaySettings
                )
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !permissions.notificationsGranted) add(
                SetupStep(
                    id = "setup_allow_notif",
                    icon = Icons.Filled.NotificationsActive,
                    title = "Allow notifications",
                    subtitle = "For reminders and agent task results.",
                    buttonText = "Allow",
                    tag = "perm_notif_button",
                    onClick = onRequestNotifications
                )
            )
            if (!permissions.canWriteSystemSettings) add(
                SetupStep(
                    id = "setup_write_settings",
                    icon = Icons.Filled.BrightnessHigh,
                    title = "Allow system brightness (optional)",
                    subtitle = "So “brightness up” works in every app.",
                    buttonText = "Allow",
                    tag = "perm_write_settings_button",
                    onClick = onOpenWriteSettings
                )
            )
            if (!settings.isOwnerEnrolled) add(
                SetupStep(
                    id = "setup_voice_lock",
                    icon = Icons.Filled.Security,
                    title = "Enroll your voice (3 samples)",
                    subtitle = "Only your voice triggers VoicePilot — the TV is ignored.",
                    buttonText = "Enroll my voice",
                    tag = "setup_voice_lock_button",
                    onClick = onOpenVoiceLock
                )
            )
        }
    }

    val statusText = when {
        isVerifyingOwner -> "Checking your voice…"
        !permissions.micGranted -> "Microphone needed — allow it below to start talking"
        !permissions.accessibilityEnabled -> "Turn on Accessibility to control other apps by voice"
        isListening -> "Listening…"
        orbFace == OrbFaceState.THINKING -> "Thinking…"
        orbFace == OrbFaceState.OFFLINE -> "Moon mode — working on your phone, no internet"
        // v3 Final v4.0 — honest status: when Always-Listening is off,
        // the app is NOT listening, so do not say it is.
        !settings.alwaysListeningEnabled -> "Ready — tap the mic to talk"
        else -> "Ready — listening for you"
    }
    val statusReady = permissions.micGranted && permissions.accessibilityEnabled

    val sections = remember {
        listOf(
            HomeSection("Voice", "Talk to your phone", Icons.Filled.RecordVoiceOver, onOpenVoiceHub),
            HomeSection("AI Chat", "Ask Gemini, it remembers you", Icons.Filled.Chat, onOpenAiChat),
            HomeSection("Keyboard", "Pink voice keyboard", Icons.Filled.Keyboard, onOpenKeyboard),
            HomeSection("Translator", "Urdu ↔ English, spoken aloud", Icons.Filled.Translate, onOpenTranslator),
            HomeSection("WhatsApp & Calls", "Send & schedule by voice", Icons.Filled.Call, onOpenVoiceHub),
            HomeSection("Search", "Search any app by voice", Icons.Filled.Search, onOpenVoiceHub),
            HomeSection("Memory", "What VoicePilot remembers", Icons.Filled.Psychology, onOpenMemory),
            HomeSection("Routines", "Good morning & more", Icons.Filled.Schedule, onOpenTasks),
            HomeSection("Read Aloud", "Books & screen, read aloud", Icons.Filled.MenuBook, onOpenKeyboard),
            HomeSection("Safety & Keys", "Voice lock & API keys", Icons.Filled.Shield, onOpenVoiceLock),
            HomeSection("Setup", "Permissions & checks", Icons.Filled.Settings, {
                scope.launch { listState.animateScrollToItem(CHECKLIST_INDEX) }
            }),
            HomeSection("Help", "Doctor check & tips", Icons.Filled.Help, {
                onRunDoctor()
                scope.launch { listState.animateScrollToItem(DOCTOR_INDEX) }
            })
        )
    }

    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(PinkRoseBackground)
            .padding(horizontal = 16.dp)
    ) {
        // 0 — App bar: Pink Ring logo + VoicePilot + Cloud/Moon pill (tap = switch mode)
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_voicepilot_logo),
                    contentDescription = "VoicePilot logo",
                    tint = Color.Unspecified,
                    modifier = Modifier.size(30.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "VoicePilot",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = PinkRoseText
                )
                Spacer(modifier = Modifier.weight(1f))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = PinkRoseSurfaceMuted,
                    modifier = Modifier.clickable {
                        onToggleOfflineOnly(!settings.offlineOnlyMode)
                    }
                ) {
                    Text(
                        text = if (settings.offlineOnlyMode) "Moon mode" else "Cloud mode",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = PinkRosePrimaryDark,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }

        // 1 — Status line: green dot + what is happening / what is left
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(
                            if (statusReady) PinkRoseSuccess else PinkRoseWarning,
                            CircleShape
                        )
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PinkRoseText
                )
            }
        }

        // 2 — Big pink mic + Tap to speak
        item {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(148.dp)
                        .background(PinkRoseSurfaceMuted, CircleShape)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(120.dp)
                            .background(
                                brush = Brush.radialGradient(
                                    listOf(
                                        Color(0xFFFBCFE8),
                                        Color(0xFFF472B6),
                                        Color(0xFFEC4899),
                                        Color(0xFFDB2777)
                                    )
                                ),
                                shape = CircleShape
                            )
                            .clickable(onClick = onStartVoiceCommand)
                            .testTag("home_big_mic")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Mic,
                            contentDescription = "Tap to speak",
                            tint = Color.White,
                            modifier = Modifier.size(56.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = when {
                        isVerifyingOwner -> "Checking your voice…"
                        isListening -> "Listening… tap to stop"
                        else -> "Tap to speak"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = PinkRoseText
                )
            }
        }

        // 3 — Heard line (italic): live transcript, or "Say something…"
        item {
            Text(
                text = lastTranscript.ifBlank { "Say something…" },
                style = MaterialTheme.typography.bodyMedium,
                fontStyle = FontStyle.Italic,
                color = PinkRoseTextMuted,
                textAlign = TextAlign.Center,
                maxLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // 4 — Four switches: Floating Mic, Voice Typing Mic, Always-Listening, Talk-Back
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = PinkRoseSurface),
                border = BorderStroke(1.dp, PinkRoseBorder)
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    QuickToggleRow(
                        title = "Floating Mic",
                        subtitle = "The one button — floats over any app. Tap to talk, long-press to pause listening.",
                        checked = isFloatingRunning,
                        tag = "floating_overlay_switch",
                        onCheckedChange = { on ->
                            if (on && !permissions.overlayGranted) onOpenOverlaySettings()
                            else onToggleFloatingOverlay(on)
                        }
                    )
                    HorizontalDivider(color = PinkRoseBorder.copy(alpha = 0.6f))
                    // v3 fix #37 — tiny floating mic ONLY for voice typing
                    // (Wispr Flow style): tap, speak, it types in any app,
                    // with whatever keyboard Rio is already using.
                    QuickToggleRow(
                        title = "Voice Typing Mic",
                        subtitle = "Typing mode: what you say is typed into the app you are in.",
                        checked = settings.voiceTypingMicEnabled,
                        tag = "voice_typing_mic_switch",
                        onCheckedChange = { on ->
                            if (on && !permissions.overlayGranted) onOpenOverlaySettings()
                            else onToggleVoiceTypingMic(on)
                        }
                    )
                    HorizontalDivider(color = PinkRoseBorder.copy(alpha = 0.6f))
                    QuickToggleRow(
                        title = "Always-Listening",
                        subtitle = "Keeps listening until you stop it.",
                        checked = settings.alwaysListeningEnabled,
                        tag = "always_listening_switch",
                        onCheckedChange = onToggleAlwaysListening
                    )
                    HorizontalDivider(color = PinkRoseBorder.copy(alpha = 0.6f))
                    QuickToggleRow(
                        title = "Talk-Back",
                        subtitle = if (settings.speakFeedbackEnabled) "Speaks short replies aloud." else "Quiet mode: listens and acts silently.",
                        checked = settings.speakFeedbackEnabled,
                        tag = "setup_talkback_switch",
                        onCheckedChange = onToggleTalkBack
                    )
                }
            }
        }

        // 5 — CHECKLIST_INDEX: green "All set" line, or only the unfinished steps
        item {
            if (unfinishedSteps.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = PinkRoseSuccess,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "All set — everything is ready",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = PinkRoseSuccess
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Finish setup (${unfinishedSteps.size} left)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = PinkRoseText
                    )
                    unfinishedSteps.forEach { step ->
                        SetupStepRow(
                            step = step,
                            isHighlighted = highlightedTargetId == step.id
                        )
                    }
                }
            }
        }

        // 6 — DOCTOR_INDEX: wide Doctor button + report when present
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onRunDoctor,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PinkRosePrimary,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("doctor_button")
                ) {
                    Text(
                        text = "Doctor — check everything",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (!doctorReport.isNullOrBlank()) {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = PinkRoseSurface),
                        border = BorderStroke(1.dp, PinkRoseBorder)
                    ) {
                        Text(
                            text = doctorReport,
                            style = MaterialTheme.typography.bodyMedium,
                            color = PinkRoseText,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }
        }

        // 7 — ALL SECTIONS header
        item {
            Text(
                text = "ALL SECTIONS",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = PinkRoseTextMuted,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        // 8..13 — 12 section tiles, 2 per row
        items(sections.chunked(2)) { row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                row.forEach { section ->
                    SectionTile(
                        section = section,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }

        // "What VoicePilot Cannot Do" — collapsed by default (fix #10).
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                TextButton(
                    onClick = { showLimits = !showLimits },
                    modifier = Modifier.testTag("home_limits_toggle")
                ) {
                    Text(
                        text = if (showLimits) "Hide what VoicePilot cannot do" else "What VoicePilot cannot do",
                        color = PinkRoseTextMuted,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (showLimits) {
                    Text(
                        text = "• Cannot tap buttons inside Unity, Unreal, or Flutter games that hide UI labels from Android Accessibility (you can still open them by name).\n" +
                            "• Banking apps and password fields are permanently blocked for your protection.\n" +
                            "• Scheduled WhatsApp messages require your phone to be unlocked and confirmed before sending.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = PinkRoseTextMuted,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }

        // Bottom breathing room so the last tiles clear the mic button
        item { Spacer(modifier = Modifier.height(96.dp)) }
    }
}

private const val CHECKLIST_INDEX = 5
private const val DOCTOR_INDEX = 6

private data class SetupStep(
    val id: String,
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val buttonText: String,
    val tag: String,
    val onClick: () -> Unit
)

private data class HomeSection(
    val name: String,
    val line: String,
    val icon: ImageVector,
    val onClick: () -> Unit
)

@Composable
private fun QuickToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = PinkRoseText)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = PinkRoseTextMuted
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = PinkRosePrimary,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = PinkRoseBorder
            ),
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun SetupStepRow(step: SetupStep, isHighlighted: Boolean) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PinkRoseSurface),
        border = BorderStroke(
            width = if (isHighlighted) 2.dp else 1.dp,
            color = if (isHighlighted) PinkRosePrimary else PinkRoseBorder
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = PinkRoseSurfaceMuted,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = step.icon,
                        contentDescription = null,
                        tint = PinkRosePrimary
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(step.title, style = MaterialTheme.typography.titleMedium, color = PinkRoseText)
                Text(step.subtitle, style = MaterialTheme.typography.bodyMedium, color = PinkRoseTextMuted)
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = step.onClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PinkRosePrimary,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag(step.tag)
            ) {
                Text(step.buttonText, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SectionTile(section: HomeSection, modifier: Modifier = Modifier) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = PinkRoseSurface),
        border = BorderStroke(1.dp, PinkRoseBorder),
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = section.onClick)
            .testTag("section_${section.name}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Icon(
                imageVector = section.icon,
                contentDescription = null,
                tint = PinkRosePrimary,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = section.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = PinkRoseText
            )
            Text(
                text = section.line,
                style = MaterialTheme.typography.bodySmall,
                color = PinkRoseTextMuted,
                maxLines = 2
            )
        }
    }
}
