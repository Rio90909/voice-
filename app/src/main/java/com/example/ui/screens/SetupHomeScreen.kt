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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import com.example.ui.PermissionSnapshot
import com.example.ui.theme.ElectricCobaltBright
import com.example.ui.theme.SignalMint

@Composable
fun SetupHomeScreen(
    permissions: PermissionSnapshot,
    settings: VoicePilotSettings,
    isFloatingRunning: Boolean,
    isListening: Boolean,
    isVerifyingOwner: Boolean,
    highlightedTargetId: String?,
    onStartVoiceCommand: () -> Unit,
    onRequestMic: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenKeyboardSettings: () -> Unit,
    onShowKeyboardPicker: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onToggleFloatingOverlay: (Boolean) -> Unit,
    onOpenVoiceHub: () -> Unit,
    onOpenVoiceLock: () -> Unit
) {
    val listState = rememberLazyListState()
    RegisterVoiceScrollable(listState)

    RegisterReadableText(
        key = "setup_summary",
        order = 1,
        text = "VoicePilot Setup Screen. ${permissions.completedCount} of ${permissions.totalCount} permissions are ready. " +
            "Microphone is ${if (permissions.micGranted) "enabled" else "off"}. " +
            "VoicePilot Keyboard is ${if (permissions.keyboardEnabled) "enabled" else "off"}. " +
            "Display Over Other Apps is ${if (permissions.overlayGranted) "enabled" else "off"}. " +
            "Say tap Voice Hub to open your voice controls."
    )

    RegisterVoiceTarget(
        id = "setup_allow_mic",
        label = "Allow Microphone",
        aliases = listOf("microphone", "enable microphone"),
        onClick = onRequestMic
    )
    RegisterVoiceTarget(
        id = "setup_enable_keyboard",
        label = "Enable Keyboard",
        aliases = listOf("keyboard settings", "voice keyboard"),
        onClick = onOpenKeyboardSettings
    )
    RegisterVoiceTarget(
        id = "setup_select_keyboard",
        label = "Select Keyboard",
        aliases = listOf("switch keyboard", "pick keyboard"),
        onClick = onShowKeyboardPicker
    )
    RegisterVoiceTarget(
        id = "setup_allow_overlay",
        label = "Allow Overlay",
        aliases = listOf("display over other apps", "floating button permission"),
        onClick = onOpenOverlaySettings
    )
    RegisterVoiceTarget(
        id = "setup_floating_toggle",
        label = "Floating Button",
        aliases = listOf("start floating button", "stop floating button", "toggle floating button"),
        onClick = { onToggleFloatingOverlay(!isFloatingRunning) }
    )
    RegisterVoiceTarget(
        id = "setup_voice_hub",
        label = "Voice Hub",
        aliases = listOf("open hub", "commands"),
        onClick = onOpenVoiceHub
    )

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 1. Hero Banner Card with generated acoustic art
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(206.dp)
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
                                colors = listOf(
                                    Color(0xF0070D1D),
                                    Color(0xC8070D1D),
                                    Color(0x40070D1D)
                                )
                            )
                        )
                )
                Column(
                    verticalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp)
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
                                text = "${permissions.completedCount}/${permissions.totalCount} PERMISSIONS READY",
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
                                text = "ENGLISH ONLY • FREE",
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
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.hero_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFCBD5E1)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                onClick = onOpenVoiceHub,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, Color(0x88FFFFFF)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("hero_open_hub_button")
                            ) {
                                Text("Voice Hub")
                            }
                        }
                    }
                }
            }
        }

        // 2. Floating Button Live Control Card
        item {
            val isHighlighted = highlightedTargetId == "setup_floating_toggle"
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    width = if (isHighlighted) 2.5.dp else 1.dp,
                    color = if (isHighlighted) ElectricCobaltBright else MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isFloatingRunning) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Layers,
                                contentDescription = null,
                                tint = if (isFloatingRunning) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Floating Mic Over Every App",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (isFloatingRunning) {
                                "Active — drag or tap the blue orb over any app to speak."
                            } else if (permissions.overlayGranted) {
                                "Permission granted. Flip the switch to launch the floating mic."
                            } else {
                                "Turn on Display Over Other Apps below first."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = isFloatingRunning,
                        onCheckedChange = { checked ->
                            if (checked && !permissions.overlayGranted) {
                                onOpenOverlaySettings()
                            } else {
                                onToggleFloatingOverlay(checked)
                            }
                        },
                        modifier = Modifier.testTag("floating_overlay_switch")
                    )
                }
            }
        }

        // 3. Permissions Checklist Section Header
        item {
            Column(modifier = Modifier.padding(top = 4.dp)) {
                Text(
                    text = stringResource(R.string.perm_section_title),
                    style = MaterialTheme.typography.headlineSmall
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.perm_section_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Permission 1: Microphone
        item {
            PermissionStepCard(
                stepNumber = "1",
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

        // Permission 2: VoicePilot Keyboard (IME)
        item {
            val kbStatus = when {
                permissions.keyboardSelected -> "Selected"
                permissions.keyboardEnabled -> "Enabled (Tap Select)"
                else -> stringResource(R.string.status_needed)
            }
            PermissionStepCard(
                stepNumber = "2",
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

        // Permission 3: Display Over Other Apps (Floating Button)
        item {
            PermissionStepCard(
                stepNumber = "3",
                icon = Icons.Default.Layers,
                title = stringResource(R.string.perm_overlay_title),
                description = stringResource(R.string.perm_overlay_desc),
                isGranted = permissions.overlayGranted,
                statusLabel = if (permissions.overlayGranted) stringResource(R.string.status_enabled) else stringResource(R.string.status_needed),
                isHighlighted = highlightedTargetId == "setup_allow_overlay",
                primaryButtonText = if (permissions.overlayGranted) {
                    if (isFloatingRunning) stringResource(R.string.btn_stop_floating) else stringResource(R.string.btn_start_floating)
                } else {
                    stringResource(R.string.btn_allow_overlay)
                },
                primaryButtonTag = "perm_overlay_button",
                onPrimaryClick = {
                    if (permissions.overlayGranted) {
                        onToggleFloatingOverlay(!isFloatingRunning)
                    } else {
                        onOpenOverlaySettings()
                    }
                }
            )
        }

        // Permission 4: Notifications (Android 13+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            item {
                PermissionStepCard(
                    stepNumber = "4",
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

        // Card 5: Owner Voice Lock Status
        item {
            PermissionStepCard(
                stepNumber = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) "5" else "4",
                icon = Icons.Default.Security,
                title = "Owner-Only Voice Lock",
                description = if (settings.isOwnerEnrolled) {
                    "Your voiceprint is enrolled (${settings.ownerSampleCount}/3). Lock is ${if (settings.ownerLockEnabled) "ON" else "paused"}."
                } else {
                    "Enroll 3 short English phrases so VoicePilot responds only to your voice."
                },
                isGranted = settings.isOwnerEnrolled && settings.ownerLockEnabled,
                statusLabel = if (settings.isOwnerEnrolled && settings.ownerLockEnabled) "Protected" else "Enroll Voice",
                isHighlighted = false,
                primaryButtonText = if (settings.isOwnerEnrolled) "Manage Voice Lock" else "Enroll My Voice",
                primaryButtonTag = "setup_voice_lock_button",
                onPrimaryClick = onOpenVoiceLock
            )
        }

        // Card 6: Compliant In-App Tap-by-Voice & Standard Intents Info
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.padding(16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.RecordVoiceOver,
                        contentDescription = null,
                        tint = SignalMint,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.perm_voice_mode_title),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            StatusPillBadge(text = stringResource(R.string.status_ready), isPositive = true)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.perm_voice_mode_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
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
                    color = if (isGranted) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isGranted) Icons.Default.CheckCircle else icon,
                            contentDescription = null,
                            tint = if (isGranted) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            }
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "STEP $stepNumber",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                StatusPillBadge(text = statusLabel, isPositive = isGranted)
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onPrimaryClick,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag(primaryButtonTag)
                ) {
                    Text(primaryButtonText)
                }
                if (secondaryButtonText != null && onSecondaryClick != null && secondaryButtonTag != null) {
                    OutlinedButton(
                        onClick = onSecondaryClick,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag(secondaryButtonTag)
                    ) {
                        Text(secondaryButtonText)
                    }
                }
            }
        }
    }
}
