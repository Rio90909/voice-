package com.example.ui.screens

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.VoicePilotSettings
import com.example.ui.OrbFaceState
import com.example.ui.PermissionSnapshot
import com.example.ui.theme.ElectricCobaltBright
import com.example.ui.theme.SignalMint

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
    onToggleAlwaysListening: (Boolean) -> Unit,
    onToggleTalkBack: (Boolean) -> Unit,
    onToggleOfflineOnly: (Boolean) -> Unit,
    onOpenVoiceHub: () -> Unit,
    onOpenVoiceLock: () -> Unit
) {
    val listState = rememberLazyListState()
    RegisterVoiceScrollable(listState)

    RegisterReadableText(
        key = "setup_summary",
        order = 1,
        text = "VoicePilot Setup. ${permissions.completedCount} of ${permissions.totalCount} permissions ready. " +
            "Accessibility is ${if (permissions.accessibilityEnabled) "enabled" else "off"}. " +
            "Always listening is ${if (settings.alwaysListeningEnabled) "on" else "off"}. " +
            "Talk-back is ${if (settings.speakFeedbackEnabled) "on" else "quiet"}."
    )

    RegisterVoiceTarget("setup_allow_mic", "Allow Microphone", listOf("microphone"), onRequestMic)
    RegisterVoiceTarget("setup_accessibility", "Open Accessibility", listOf("accessibility", "enable accessibility"), onOpenAccessibilitySettings)
    RegisterVoiceTarget("setup_enable_keyboard", "Enable Keyboard", listOf("keyboard settings"), onOpenKeyboardSettings)
    RegisterVoiceTarget("setup_select_keyboard", "Select Keyboard", listOf("switch keyboard"), onShowKeyboardPicker)
    RegisterVoiceTarget("setup_allow_overlay", "Allow Overlay", listOf("display over other apps"), onOpenOverlaySettings)
    RegisterVoiceTarget("setup_floating_toggle", "Floating Orb", listOf("floating button"), { onToggleFloatingOverlay(!isFloatingRunning) })
    RegisterVoiceTarget("setup_voice_hub", "Control", listOf("voice hub"), onOpenVoiceHub)

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 1. Hero Banner Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(216.dp)
                    .clip(RoundedCornerShape(26.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_voice_hero_1796023656978),
                    contentDescription = "VoicePilot acoustic soundwave header",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xF2070D1D), Color(0xCC070D1D), Color(0x45070D1D))
                            )
                        )
                )
                Column(
                    verticalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(18.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0x3310B981),
                            border = BorderStroke(1.dp, SignalMint)
                        ) {
                            Text(
                                text = "${permissions.completedCount}/${permissions.totalCount} READY • ${orbFace.label.uppercase()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFA7F3D0),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0x333B82F6),
                            border = BorderStroke(1.dp, ElectricCobaltBright)
                        ) {
                            Text(
                                text = "ANY LANG • EN + URDU",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFDBEAFE),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Column {
                        Text(
                            text = stringResource(R.string.hero_title),
                            style = MaterialTheme.typography.displaySmall,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Brain: $lastModelUsed",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF93C5FD)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onStartVoiceCommand,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ElectricCobaltBright,
                                    contentColor = Color(0xFF04122B)
                                ),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("hero_speak_button")
                            ) {
                                Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isListening || isVerifyingOwner) "Listening…" else stringResource(R.string.tap_to_speak),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            OutlinedButton(
                                onClick = onRunDoctor,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, Color(0x88FFFFFF)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("hero_doctor_button")
                            ) {
                                Icon(Icons.Default.HealthAndSafety, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Doctor")
                            }
                        }
                    }
                }
            }
        }

        // Doctor Audit Result Banner
        if (!doctorReport.isNullOrBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(1.dp, SignalMint)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Text(
                            text = "DOCTOR SELF-AUDIT",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = doctorReport,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
        }

        // 2. Quick Voice Modes Card (Floating Orb, 24/7 Always-Listening, Optional Talk-Back, Offline Mode)
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text("Hands-Free Voice Modes", style = MaterialTheme.typography.titleLarge)

                    QuickToggleRow(
                        title = "Floating Mic Orb Over Every App",
                        subtitle = if (isFloatingRunning) "Active above all apps." else "Drag or tap orb anytime.",
                        checked = isFloatingRunning,
                        tag = "floating_overlay_switch",
                        onCheckedChange = { on ->
                            if (on && !permissions.overlayGranted) onOpenOverlaySettings() else onToggleFloatingOverlay(on)
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    QuickToggleRow(
                        title = "24/7 Always-Listening Mode",
                        subtitle = "Keeps listening continuously until stopped (tap-to-talk when off).",
                        checked = settings.alwaysListeningEnabled,
                        tag = "always_listening_switch",
                        onCheckedChange = onToggleAlwaysListening
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    QuickToggleRow(
                        title = "Talk-Back Voice Replies",
                        subtitle = if (settings.speakFeedbackEnabled) "Speaks short replies aloud." else "Quiet mode: listens and acts silently.",
                        checked = settings.speakFeedbackEnabled,
                        tag = "setup_talkback_switch",
                        onCheckedChange = onToggleTalkBack
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    QuickToggleRow(
                        title = "Offline-Only Brain",
                        subtitle = "Run 100% on-device without calling cloud Gemini AI.",
                        checked = settings.offlineOnlyMode,
                        tag = "offline_only_switch",
                        onCheckedChange = onToggleOfflineOnly
                    )
                }
            }
        }

        // 3. Permissions Checklist Section Header
        item {
            Column(modifier = Modifier.padding(top = 4.dp)) {
                Text(stringResource(R.string.perm_section_title), style = MaterialTheme.typography.headlineSmall)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    stringResource(R.string.perm_section_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Step 1: Accessibility Voice Control
        item {
            PermissionStepCard(
                stepNumber = "1",
                icon = Icons.Default.AccessibilityNew,
                title = stringResource(R.string.perm_accessibility_title),
                description = stringResource(R.string.perm_accessibility_desc),
                isGranted = permissions.accessibilityEnabled,
                statusLabel = if (permissions.accessibilityEnabled) stringResource(R.string.status_enabled) else stringResource(R.string.status_needed),
                isHighlighted = highlightedTargetId == "setup_accessibility",
                primaryButtonText = if (permissions.accessibilityEnabled) "Accessibility Active" else stringResource(R.string.btn_open_accessibility),
                primaryButtonTag = "perm_accessibility_button",
                onPrimaryClick = onOpenAccessibilitySettings
            )
        }

        // Step 2: Microphone
        item {
            PermissionStepCard(
                stepNumber = "2",
                icon = Icons.Default.Mic,
                title = stringResource(R.string.perm_mic_title),
                description = stringResource(R.string.perm_mic_desc),
                isGranted = permissions.micGranted,
                statusLabel = if (permissions.micGranted) stringResource(R.string.status_enabled) else stringResource(R.string.status_needed),
                isHighlighted = highlightedTargetId == "setup_allow_mic",
                primaryButtonText = if (permissions.micGranted) "Microphone Ready" else stringResource(R.string.btn_enable_mic),
                primaryButtonTag = "perm_mic_button",
                onPrimaryClick = onRequestMic
            )
        }

        // Step 3: VoicePilot Keyboard
        item {
            val kbStatus = when {
                permissions.keyboardSelected -> "Selected"
                permissions.keyboardEnabled -> "Enabled"
                else -> stringResource(R.string.status_needed)
            }
            PermissionStepCard(
                stepNumber = "3",
                icon = Icons.Default.Keyboard,
                title = stringResource(R.string.perm_keyboard_title),
                description = stringResource(R.string.perm_keyboard_desc),
                isGranted = permissions.keyboardEnabled,
                statusLabel = kbStatus,
                isHighlighted = highlightedTargetId == "setup_enable_keyboard" || highlightedTargetId == "setup_select_keyboard",
                primaryButtonText = stringResource(R.string.btn_open_keyboard_settings),
                primaryButtonTag = "perm_enable_keyboard_button",
                onPrimaryClick = onOpenKeyboardSettings,
                secondaryButtonText = stringResource(R.string.btn_switch_keyboard),
                secondaryButtonTag = "perm_select_keyboard_button",
                onSecondaryClick = onShowKeyboardPicker
            )
        }

        // Step 4: Display Over Other Apps
        item {
            PermissionStepCard(
                stepNumber = "4",
                icon = Icons.Default.Layers,
                title = stringResource(R.string.perm_overlay_title),
                description = stringResource(R.string.perm_overlay_desc),
                isGranted = permissions.overlayGranted,
                statusLabel = if (permissions.overlayGranted) stringResource(R.string.status_enabled) else stringResource(R.string.status_needed),
                isHighlighted = highlightedTargetId == "setup_allow_overlay",
                primaryButtonText = if (permissions.overlayGranted) {
                    if (isFloatingRunning) stringResource(R.string.btn_stop_floating) else stringResource(R.string.btn_start_floating)
                } else stringResource(R.string.btn_allow_overlay),
                primaryButtonTag = "perm_overlay_button",
                onPrimaryClick = {
                    if (permissions.overlayGranted) onToggleFloatingOverlay(!isFloatingRunning) else onOpenOverlaySettings()
                }
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            item {
                PermissionStepCard(
                    stepNumber = "5",
                    icon = Icons.Default.NotificationsActive,
                    title = stringResource(R.string.perm_notif_title),
                    description = stringResource(R.string.perm_notif_desc),
                    isGranted = permissions.notificationsGranted,
                    statusLabel = if (permissions.notificationsGranted) stringResource(R.string.status_enabled) else stringResource(R.string.status_needed),
                    isHighlighted = false,
                    primaryButtonText = if (permissions.notificationsGranted) "Notifications Active" else stringResource(R.string.btn_allow_notif),
                    primaryButtonTag = "perm_notif_button",
                    onPrimaryClick = onRequestNotifications
                )
            }
        }

        // System-Wide Brightness Permission (Voice Access brightness across every app)
        item {
            PermissionStepCard(
                stepNumber = "★",
                icon = Icons.Default.BrightnessHigh,
                title = "System-Wide Brightness Control",
                description = if (permissions.canWriteSystemSettings) {
                    "Granted — voice commands like \"brightness up\", \"roshni barhao\", and \"increase everything\" control system brightness across all apps."
                } else {
                    "Allow Modify System Settings so voice commands can raise or lower screen brightness across every app."
                },
                isGranted = permissions.canWriteSystemSettings,
                statusLabel = if (permissions.canWriteSystemSettings) stringResource(R.string.status_enabled) else "Optional",
                isHighlighted = false,
                primaryButtonText = if (permissions.canWriteSystemSettings) "System Brightness Active" else "Allow System Brightness",
                primaryButtonTag = "perm_write_settings_button",
                onPrimaryClick = onOpenWriteSettings
            )
        }

        // Owner Voice Lock shortcut
        item {
            PermissionStepCard(
                stepNumber = "★",
                icon = Icons.Default.Security,
                title = "Owner-Only Voice Lock",
                description = if (settings.isOwnerEnrolled) {
                    "Enrolled (3/3). Lock is ${if (settings.ownerLockEnabled) "ON" else "paused"} — ignores TV and background voices."
                } else {
                    "Enroll 3 short phrases so only your voice triggers VoicePilot."
                },
                isGranted = settings.isOwnerEnrolled && settings.ownerLockEnabled,
                statusLabel = if (settings.isOwnerEnrolled && settings.ownerLockEnabled) "Protected" else "Enroll Voice",
                isHighlighted = false,
                primaryButtonText = if (settings.isOwnerEnrolled) "Manage Voice Lock" else "Enroll My Voice",
                primaryButtonTag = "setup_voice_lock_button",
                onPrimaryClick = onOpenVoiceLock
            )
        }

        // Honest "What VoicePilot Cannot Do" card
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("What VoicePilot Cannot Do", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "• Cannot tap buttons inside Unity, Unreal, or Flutter games that hide UI labels from Android Accessibility (you can still open them by name).\n" +
                            "• Banking apps and password fields are permanently blocked for your protection.\n" +
                            "• Scheduled WhatsApp messages require your phone to be unlocked and confirmed before sending.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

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
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun PermissionStepCard(
    stepNumber: String,
    icon: ImageVector,
    title: String,
    description: String,
    isGranted: Boolean,
    statusLabel: String,
    isHighlighted: Boolean,
    primaryButtonText: String,
    primaryButtonTag: String,
    onPrimaryClick: () -> Unit,
    secondaryButtonText: String? = null,
    secondaryButtonTag: String? = null,
    onSecondaryClick: (() -> Unit)? = null
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (isHighlighted) 2.5.dp else 1.dp,
            color = if (isHighlighted) ElectricCobaltBright else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isGranted) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isGranted) Icons.Default.CheckCircle else icon,
                            contentDescription = null,
                            tint = if (isGranted) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("STEP $stepNumber", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Text(title, style = MaterialTheme.typography.titleMedium)
                }
                StatusPillBadge(text = statusLabel, isPositive = isGranted)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onPrimaryClick,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.height(48.dp).testTag(primaryButtonTag)
                ) { Text(primaryButtonText) }
                if (secondaryButtonText != null && onSecondaryClick != null && secondaryButtonTag != null) {
                    OutlinedButton(
                        onClick = onSecondaryClick,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.height(48.dp).testTag(secondaryButtonTag)
                    ) { Text(secondaryButtonText) }
                }
            }
        }
    }
}
