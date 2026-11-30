package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.data.VoicePilotSettings
import com.example.ui.CommandHistoryEntry
import com.example.ui.theme.ElectricCobaltBright
import com.example.ui.theme.ListeningCoral
import com.example.ui.theme.SignalMint

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceHubScreen(
    settings: VoicePilotSettings,
    brightnessLevel: Float,
    volumePercent: Int,
    isSpeaking: Boolean,
    highlightedTargetId: String?,
    history: List<CommandHistoryEntry>,
    onRunCommand: (String) -> Unit,
    onAddContact: (String, String) -> Unit,
    onDeleteContact: (String) -> Unit,
    onAddReminder: (String, String) -> Unit,
    onToggleReminder: (String) -> Unit,
    onDeleteReminder: (String) -> Unit
) {
    val listState = rememberLazyListState()
    RegisterVoiceScrollable(listState)

    RegisterReadableText(
        key = "hub_overview",
        order = 1,
        text = "Voice Hub. Screen brightness is ${(brightnessLevel * 100).toInt()} percent. " +
            "Media volume is $volumePercent percent. " +
            "You can say tap Messages, tap Chrome, tap WhatsApp, tap Facebook, brightness up, volume up, " +
            "search Chrome, search Facebook, send WhatsApp, or set a reminder."
    )

    var newContactName by remember { mutableStateOf("") }
    var newContactPhone by remember { mutableStateOf("") }
    var showAddContact by remember { mutableStateOf(false) }

    var newReminderTitle by remember { mutableStateOf("") }
    var newReminderTime by remember { mutableStateOf("") }
    var showAddReminder by remember { mutableStateOf(false) }

    // Register tap-by-voice app tiles & control targets
    val appTiles = listOf(
        Triple("Messages", Icons.Default.Sms, listOf("sms", "text messages")),
        Triple("Chrome", Icons.Default.Language, listOf("browser", "google chrome")),
        Triple("WhatsApp", Icons.AutoMirrored.Filled.Chat, listOf("whats app")),
        Triple("Facebook", Icons.Default.Public, listOf("fb")),
        Triple("YouTube", Icons.Default.SmartDisplay, listOf("videos")),
        Triple("Settings", Icons.Default.Settings, listOf("device settings"))
    )

    appTiles.forEach { (label, _, aliases) ->
        RegisterVoiceTarget(
            id = "tile_${label.lowercase()}",
            label = label,
            aliases = aliases,
            onClick = { onRunCommand("open $label") }
        )
    }

    RegisterVoiceTarget(
        id = "ctrl_brightness_up",
        label = "Brightness Up",
        aliases = listOf("brighter", "turn brightness up"),
        onClick = { onRunCommand("brightness up") }
    )
    RegisterVoiceTarget(
        id = "ctrl_brightness_down",
        label = "Brightness Down",
        aliases = listOf("dimmer", "turn brightness down"),
        onClick = { onRunCommand("brightness down") }
    )
    RegisterVoiceTarget(
        id = "ctrl_volume_up",
        label = "Volume Up",
        aliases = listOf("louder", "turn volume up"),
        onClick = { onRunCommand("volume up") }
    )
    RegisterVoiceTarget(
        id = "ctrl_volume_down",
        label = "Volume Down",
        aliases = listOf("quieter", "turn volume down"),
        onClick = { onRunCommand("volume down") }
    )
    RegisterVoiceTarget(
        id = "ctrl_read_screen",
        label = "Read Screen",
        aliases = listOf("read aloud", "read page"),
        onClick = { onRunCommand("read screen") }
    )
    RegisterVoiceTarget(
        id = "ctrl_stop_reading",
        label = "Stop Reading",
        aliases = listOf("quiet", "stop speaking"),
        onClick = { onRunCommand("stop reading") }
    )

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Header
        item {
            Column {
                Text(
                    text = "Tap-by-Voice Launchpad",
                    style = MaterialTheme.typography.headlineMedium
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Say \"tap Messages\", \"open Chrome\", or speak any app or game name on your phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 2x3 App Tiles Grid (Tap-by-Voice Highlightable)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                appTiles.chunked(2).forEach { pair ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        pair.forEach { (label, icon, _) ->
                            val id = "tile_${label.lowercase()}"
                            val highlighted = highlightedTargetId == id
                            VoiceActionTile(
                                label = label,
                                subtitle = "Say \"tap $label\"",
                                icon = icon,
                                isHighlighted = highlighted,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("hub_$id"),
                                onClick = { onRunCommand("open $label") }
                            )
                        }
                    }
                }
            }
        }

        // System Controls: Brightness, Volume, Read Screen
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text(
                        text = "Device & Screen Controls",
                        style = MaterialTheme.typography.titleLarge
                    )

                    // Brightness row
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Screen Brightness", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${(brightnessLevel * 100).toInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        LinearProgressIndicator(
                            progress = { brightnessLevel.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { onRunCommand("brightness down") },
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    if (highlightedTargetId == "ctrl_brightness_down") 2.5.dp else 1.dp,
                                    if (highlightedTargetId == "ctrl_brightness_down") ElectricCobaltBright else MaterialTheme.colorScheme.outline
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("btn_brightness_down")
                            ) {
                                Icon(Icons.Default.BrightnessLow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Dimmer")
                            }
                            Button(
                                onClick = { onRunCommand("brightness up") },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("btn_brightness_up")
                            ) {
                                Icon(Icons.Default.BrightnessHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Brighter")
                            }
                        }
                    }

                    // Volume row
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Media Volume", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "$volumePercent%",
                                style = MaterialTheme.typography.labelMedium,
                                color = SignalMint
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (volumePercent / 100f).coerceIn(0f, 1f) },
                            color = SignalMint,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { onRunCommand("volume down") },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("btn_volume_down")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.VolumeDown, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Volume Down")
                            }
                            Button(
                                onClick = { onRunCommand("volume up") },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("btn_volume_up")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Volume Up")
                            }
                        }
                    }

                    // Read screen aloud row
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onRunCommand("read screen") },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("btn_read_screen")
                        ) {
                            Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Read Screen")
                        }
                        if (isSpeaking) {
                            OutlinedButton(
                                onClick = { onRunCommand("stop reading") },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("btn_stop_reading")
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null, tint = ListeningCoral)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Stop", color = ListeningCoral)
                            }
                        }
                    }
                }
            }
        }

        // Voice Command Quick-Try Chips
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
                    Text("Try Spoken English Commands", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Speak any of these into the mic, or tap a chip to test immediately:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val sampleCommands = listOf(
                        "tap Messages",
                        "scroll down",
                        "read screen",
                        "search Chrome for weather today",
                        "search Facebook for local news",
                        "send WhatsApp to Alex saying I am on my way",
                        "set reminder take medicine at 8 pm"
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        sampleCommands.forEachIndexed { idx, cmd ->
                            AssistChip(
                                onClick = { onRunCommand(cmd) },
                                label = {
                                    Text(
                                        text = "\"$cmd\"",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                modifier = Modifier.testTag("sample_cmd_$idx")
                            )
                        }
                    }
                }
            }
        }

        // Quick WhatsApp Contacts (no READ_CONTACTS permission required)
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Quick WhatsApp Contacts", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Save a name + number so \"send WhatsApp to [Name] saying ...\" opens their chat directly.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { showAddContact = !showAddContact },
                            modifier = Modifier.testTag("toggle_add_contact_button")
                        ) {
                            Icon(Icons.Default.PersonAdd, contentDescription = "Add WhatsApp quick contact")
                        }
                    }

                    if (showAddContact) {
                        OutlinedTextField(
                            value = newContactName,
                            onValueChange = { newContactName = it },
                            label = { Text("Person's spoken name (e.g. Mom)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input_contact_name")
                        )
                        OutlinedTextField(
                            value = newContactPhone,
                            onValueChange = { newContactPhone = it },
                            label = { Text("Phone with country code (e.g. +15551234567)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input_contact_phone")
                        )
                        Button(
                            onClick = {
                                if (newContactName.isNotBlank() && newContactPhone.isNotBlank()) {
                                    onAddContact(newContactName, newContactPhone)
                                    newContactName = ""
                                    newContactPhone = ""
                                    showAddContact = false
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("save_contact_button")
                        ) {
                            Text("Save Contact")
                        }
                    }

                    if (settings.quickContacts.isEmpty()) {
                        Text(
                            text = "No quick contacts saved yet. You can still say \"send WhatsApp to John saying hello\" to draft and pick the chat in WhatsApp.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        settings.quickContacts.forEach { contact ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(contact.name, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            contact.phoneNumber,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteContact(contact.id) },
                                        modifier = Modifier.testTag("delete_contact_${contact.id}")
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete ${contact.name}")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Saved Voice Reminders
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Alarm, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Voice Reminders", style = MaterialTheme.typography.titleLarge)
                        }
                        IconButton(
                            onClick = { showAddReminder = !showAddReminder },
                            modifier = Modifier.testTag("toggle_add_reminder_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Add reminder manually")
                        }
                    }

                    if (showAddReminder) {
                        OutlinedTextField(
                            value = newReminderTitle,
                            onValueChange = { newReminderTitle = it },
                            label = { Text("Reminder title") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input_reminder_title")
                        )
                        OutlinedTextField(
                            value = newReminderTime,
                            onValueChange = { newReminderTime = it },
                            label = { Text("Time (e.g. 8:00 PM)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("input_reminder_time")
                        )
                        Button(
                            onClick = {
                                if (newReminderTitle.isNotBlank()) {
                                    onAddReminder(newReminderTitle, newReminderTime.ifBlank { "Anytime" })
                                    newReminderTitle = ""
                                    newReminderTime = ""
                                    showAddReminder = false
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("save_reminder_button")
                        ) {
                            Text("Save Reminder")
                        }
                    }

                    if (settings.reminders.isEmpty()) {
                        Text(
                            text = "No reminders yet. Say \"set reminder take medicine at 8 pm\" or \"remind me to call Alex in 15 minutes\".",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        settings.reminders.forEach { reminder ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    IconButton(onClick = { onToggleReminder(reminder.id) }) {
                                        Icon(
                                            imageVector = if (reminder.isDone) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                            contentDescription = "Toggle reminder ${reminder.title}",
                                            tint = if (reminder.isDone) SignalMint else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = reminder.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            textDecoration = if (reminder.isDone) TextDecoration.LineThrough else TextDecoration.None
                                        )
                                        Text(
                                            text = reminder.timeLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    IconButton(onClick = { onDeleteReminder(reminder.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete reminder")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Recent Voice History
        if (history.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text("Recent Voice Activity", style = MaterialTheme.typography.titleLarge)
                        history.take(5).forEach { entry ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "\"${entry.transcript}\"",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Text(
                                        text = entry.outcome.detail,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                StatusPillBadge(
                                    text = if (entry.outcome.success) "Done" else "Retry",
                                    isPositive = entry.outcome.success
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceActionTile(
    label: String,
    subtitle: String,
    icon: ImageVector,
    isHighlighted: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isHighlighted) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            width = if (isHighlighted) 2.5.dp else 1.dp,
            color = if (isHighlighted) ElectricCobaltBright else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .clickable(onClick = onClick)
            .minimumInteractiveComponentSize()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
