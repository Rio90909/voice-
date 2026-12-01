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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.ScheduleSend
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.accessibility.OverlayGuideMode
import com.example.accessibility.ScreenButtonNode
import com.example.data.VoicePilotSettings
import com.example.firebase.ScheduledMessageDoc
import com.example.security.PendingConfirmation
import com.example.ui.CommandHistoryEntry
import com.example.ui.theme.ElectricCobaltBright
import com.example.ui.theme.ListeningCoral
import com.example.ui.theme.SignalMint
import com.example.voice.SUPPORTED_SPEECH_LANGUAGES
import com.example.voice.VoiceCommandCatalog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceHubScreen(
    settings: VoicePilotSettings,
    brightnessLevel: Float,
    volumePercent: Int,
    isSpeaking: Boolean,
    isHumListening: Boolean,
    isRecordingScript: Boolean,
    recordedScriptSteps: List<String>,
    overlayGuideMode: OverlayGuideMode,
    visibleScreenButtons: List<ScreenButtonNode>,
    pendingConfirmation: PendingConfirmation?,
    pendingSecondsLeft: Int,
    scheduledMessages: List<ScheduledMessageDoc>,
    highlightedTargetId: String?,
    history: List<CommandHistoryEntry>,
    onRunCommand: (String) -> Unit,
    onConfirmPending: () -> Unit,
    onCancelPending: () -> Unit,
    onStartHumToScroll: () -> Unit,
    onStartScriptRecording: () -> Unit,
    onSaveRecordedScript: (String) -> Unit,
    onCancelScriptRecording: () -> Unit,
    onCancelScheduledMessage: (String) -> Unit,
    onAddContact: (String, String) -> Unit,
    onDeleteContact: (String) -> Unit,
    onAddReminder: (String, String) -> Unit,
    onToggleReminder: (String) -> Unit,
    onDeleteReminder: (String) -> Unit,
    onSelectSpeechLanguage: (String) -> Unit
) {
    val listState = rememberLazyListState()
    RegisterVoiceScrollable(listState)

    RegisterReadableText(
        key = "hub_overview",
        order = 1,
        text = "Voice Control Hub. Brightness ${(brightnessLevel * 100).toInt()} percent. Volume $volumePercent percent. " +
            "Say show numbers, show grid, go down, neeche jao, upar jao, or tap any button label."
    )

    var newContactName by remember { mutableStateOf("") }
    var newContactPhone by remember { mutableStateOf("") }
    var showAddContact by remember { mutableStateOf(false) }
    var newReminderTitle by remember { mutableStateOf("") }
    var newReminderTime by remember { mutableStateOf("") }
    var showAddReminder by remember { mutableStateOf(false) }
    var scriptNameInput by remember { mutableStateOf("") }
    var commandSearchQuery by remember { mutableStateOf("") }
    var expandedCategoryIndex by remember { mutableStateOf<Int?>(0) }

    val appTiles = listOf(
        Triple("Messages", Icons.Default.Sms, listOf("sms", "text messages")),
        Triple("Chrome", Icons.Default.Language, listOf("browser")),
        Triple("WhatsApp", Icons.AutoMirrored.Filled.Chat, listOf("whats app")),
        Triple("Facebook", Icons.Default.Public, listOf("fb")),
        Triple("YouTube", Icons.Default.SmartDisplay, listOf("videos")),
        Triple("Settings", Icons.Default.Settings, listOf("device settings"))
    )

    appTiles.forEach { (label, _, aliases) ->
        RegisterVoiceTarget("tile_${label.lowercase()}", label, aliases) { onRunCommand("open $label") }
    }
    RegisterVoiceTarget("ctrl_show_numbers", "Show Numbers", listOf("numbers")) { onRunCommand("show numbers") }
    RegisterVoiceTarget("ctrl_show_grid", "Show Grid", listOf("grid")) { onRunCommand("show grid") }
    RegisterVoiceTarget("ctrl_read_screen", "Read Screen", listOf("read aloud")) { onRunCommand("read screen") }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 0. Active 60-second Silence-Means-No / Read-Back-Before-Send Confirmation Card
        if (pendingConfirmation != null) {
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    border = BorderStroke(2.dp, ListeningCoral)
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
                                Icon(Icons.Default.Warning, contentDescription = null, tint = ListeningCoral)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(pendingConfirmation.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                text = "${pendingSecondsLeft}s left",
                                style = MaterialTheme.typography.labelLarge,
                                color = ListeningCoral,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(pendingConfirmation.readBackPrompt, style = MaterialTheme.typography.bodyLarge)
                        if (!pendingConfirmation.scamWarning.isNullOrBlank()) {
                            Text(
                                text = pendingConfirmation.scamWarning,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onConfirmPending,
                                colors = ButtonDefaults.buttonColors(containerColor = SignalMint, contentColor = Color(0xFF042016)),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(48.dp).testTag("confirm_pending_yes")
                            ) { Text("Yes — Confirm", fontWeight = FontWeight.Bold) }
                            OutlinedButton(
                                onClick = onCancelPending,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(48.dp).testTag("confirm_pending_no")
                            ) { Text("No — Cancel") }
                        }
                    }
                }
            }
        }

        // 1. Voice Access Overlays, Global Controls & Multi-Language Listening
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
                    Text("Voice Access & Listening Language", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "Listen in any language (Auto-detect, English, Urdu, Hindi, Arabic & more):",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SUPPORTED_SPEECH_LANGUAGES.forEach { option ->
                            FilterChip(
                                selected = settings.speechLanguageTag == option.tag,
                                onClick = { onSelectSpeechLanguage(option.tag) },
                                label = { Text(option.label, style = MaterialTheme.typography.labelMedium) },
                                modifier = Modifier.testTag("lang_chip_${option.tag}")
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                onRunCommand(if (overlayGuideMode == OverlayGuideMode.NUMBERS) "hide numbers" else "show numbers")
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("btn_show_numbers")
                        ) {
                            Icon(Icons.Default.Numbers, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (overlayGuideMode == OverlayGuideMode.NUMBERS) "Hide #" else "Show #")
                        }
                        Button(
                            onClick = {
                                onRunCommand(if (overlayGuideMode == OverlayGuideMode.GRID) "hide grid" else "show grid")
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("btn_show_grid")
                        ) {
                            Icon(Icons.Default.GridOn, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (overlayGuideMode == OverlayGuideMode.GRID) "Hide Grid" else "Show Grid")
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val quickVoiceAccess = listOf(
                            "Open Settings" to "open settings",
                            "Wi-Fi" to "open wifi",
                            "Bluetooth" to "open bluetooth",
                            "Close" to "close",
                            "Close All" to "close all",
                            "Power Menu" to "power menu",
                            "Everything +" to "increase everything",
                            "Everything -" to "decrease everything",
                            "Flashlight On" to "flashlight on",
                            "Flashlight Off" to "flashlight off",
                            "Play / Pause" to "play music",
                            "Next Track" to "next song",
                            "Vibrate" to "vibrate mode",
                            "Go Home" to "go home",
                            "Recents" to "recent apps",
                            "Notifications" to "open notifications",
                            "Screenshot" to "take screenshot",
                            "Scroll Down" to "scroll down",
                            "Scroll Up" to "scroll up"
                        )
                        quickVoiceAccess.forEachIndexed { i, (label, cmd) ->
                            AssistChip(
                                onClick = { onRunCommand(cmd) },
                                label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                                modifier = Modifier.testTag("va_quick_$i")
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onStartHumToScroll,
                        enabled = !isHumListening,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("btn_hum_scroll")
                    ) {
                        Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isHumListening) "Listening for hum… (low = down, high = up)" else "Hum-to-Scroll (No Words Needed)")
                    }

                    if (visibleScreenButtons.isNotEmpty()) {
                        Text(
                            text = "Screen-as-Named-Buttons (${visibleScreenButtons.size} detected):",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            visibleScreenButtons.take(8).forEach { node ->
                                AssistChip(
                                    onClick = { onRunCommand("${node.index}") },
                                    label = { Text("#${node.index} ${node.label.take(18)}") }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Complete Searchable Directory of All Voice Commands
        item {
            val query = commandSearchQuery.trim().lowercase()
            val filteredCategories = remember(query) {
                if (query.isBlank()) {
                    VoiceCommandCatalog.categories
                } else {
                    VoiceCommandCatalog.categories.mapNotNull { cat ->
                        val matching = cat.commands.filter { (cmd, desc) ->
                            cmd.lowercase().contains(query) ||
                                desc.lowercase().contains(query) ||
                                cat.title.lowercase().contains(query)
                        }
                        if (matching.isEmpty()) null else cat.copy(commands = matching)
                    }
                }
            }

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
                            Icon(Icons.Default.MenuBook, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "All Voice Commands (${VoiceCommandCatalog.totalCommandCount})",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "Say anything written on screen to open it, or tap any command below",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = commandSearchQuery,
                        onValueChange = { commandSearchQuery = it },
                        placeholder = { Text("Search all commands (settings, urdu, grid, close...)") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search commands") },
                        trailingIcon = {
                            if (commandSearchQuery.isNotEmpty()) {
                                IconButton(onClick = { commandSearchQuery = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().testTag("command_catalog_search")
                    )

                    if (filteredCategories.isEmpty()) {
                        Text(
                            text = "No matching command. You can still say any word on screen to tap it.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        filteredCategories.forEachIndexed { catIdx, category ->
                            val isExpanded = query.isNotBlank() || expandedCategoryIndex == catIdx
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                expandedCategoryIndex = if (expandedCategoryIndex == catIdx) null else catIdx
                                            }
                                            .minimumInteractiveComponentSize()
                                            .padding(horizontal = 14.dp, vertical = 10.dp)
                                            .testTag("cmd_category_$catIdx")
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${category.title} (${category.commands.size})",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = category.subtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Icon(
                                            imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = if (isExpanded) "Collapse ${category.title}" else "Expand ${category.title}",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }

                                    if (isExpanded) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                        ) {
                                            category.commands.forEachIndexed { cmdIdx, (spoken, desc) ->
                                                val isTemplate = spoken.contains("<")
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable(enabled = !isTemplate) { onRunCommand(spoken) }
                                                        .minimumInteractiveComponentSize()
                                                        .padding(horizontal = 6.dp, vertical = 6.dp)
                                                        .testTag("catalog_cmd_${catIdx}_$cmdIdx")
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = "\"$spoken\"",
                                                            style = MaterialTheme.typography.labelLarge,
                                                            color = MaterialTheme.colorScheme.primary,
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                        Text(
                                                            text = desc,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                    if (!isTemplate) {
                                                        Icon(
                                                            imageVector = Icons.Default.PlayArrow,
                                                            contentDescription = "Run $spoken",
                                                            tint = SignalMint,
                                                            modifier = Modifier.size(20.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Do-It-Once Script Recorder (Zero-AI Offline Replay)
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    width = if (isRecordingScript) 2.dp else 1.dp,
                    color = if (isRecordingScript) ListeningCoral else MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text("Do-It-Once Script Recorder", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = if (isRecordingScript) {
                            "Recording (${recordedScriptSteps.size} steps). Speak or tap commands, then save for offline zero-AI replay."
                        } else {
                            "Record a sequence of voice steps once and replay anytime by saying \"run script <name>\"."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isRecordingScript) {
                        if (recordedScriptSteps.isNotEmpty()) {
                            Text(
                                text = recordedScriptSteps.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString(" → "),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        OutlinedTextField(
                            value = scriptNameInput,
                            onValueChange = { scriptNameInput = it },
                            label = { Text("Script name (e.g. Morning News)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("script_name_input")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    onSaveRecordedScript(scriptNameInput.ifBlank { "My Script" })
                                    scriptNameInput = ""
                                },
                                enabled = recordedScriptSteps.isNotEmpty(),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(48.dp).testTag("save_script_button")
                            ) { Text("Save Script") }
                            OutlinedButton(
                                onClick = onCancelScriptRecording,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.height(48.dp)
                            ) { Text("Cancel") }
                        }
                    } else {
                        OutlinedButton(
                            onClick = onStartScriptRecording,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("start_script_rec_button")
                        ) {
                            Icon(Icons.Default.FiberManualRecord, contentDescription = null, tint = ListeningCoral, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Record New Voice Script")
                        }
                    }
                }
            }
        }

        // 4. App Launchpad Tiles
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                appTiles.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        pair.forEach { (label, icon, _) ->
                            val id = "tile_${label.lowercase()}"
                            VoiceActionTile(
                                label = label,
                                subtitle = "Say \"open $label\"",
                                icon = icon,
                                isHighlighted = highlightedTargetId == id,
                                modifier = Modifier.weight(1f).testTag("hub_$id"),
                                onClick = { onRunCommand("open $label") }
                            )
                        }
                    }
                }
            }
        }

        // 5. Brightness, Volume, Read Screen
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(16.dp)) {
                    Text("Device & Screen Controls", style = MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Brightness", style = MaterialTheme.typography.titleMedium)
                        Text("${(brightnessLevel * 100).toInt()}%", color = MaterialTheme.colorScheme.primary)
                    }
                    LinearProgressIndicator(progress = { brightnessLevel.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onRunCommand("brightness down") }, modifier = Modifier.weight(1f).height(48.dp).testTag("btn_brightness_down")) {
                            Icon(Icons.Default.BrightnessLow, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Dimmer")
                        }
                        Button(onClick = { onRunCommand("brightness up") }, modifier = Modifier.weight(1f).height(48.dp).testTag("btn_brightness_up")) {
                            Icon(Icons.Default.BrightnessHigh, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Brighter")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Volume", style = MaterialTheme.typography.titleMedium)
                        Text("$volumePercent%", color = SignalMint)
                    }
                    LinearProgressIndicator(progress = { (volumePercent / 100f).coerceIn(0f, 1f) }, color = SignalMint, modifier = Modifier.fillMaxWidth().height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onRunCommand("volume down") }, modifier = Modifier.weight(1f).height(48.dp).testTag("btn_volume_down")) {
                            Icon(Icons.AutoMirrored.Filled.VolumeDown, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Down")
                        }
                        Button(onClick = { onRunCommand("volume up") }, modifier = Modifier.weight(1f).height(48.dp).testTag("btn_volume_up")) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Up")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onRunCommand("read screen") }, modifier = Modifier.weight(1f).height(48.dp).testTag("btn_read_screen")) {
                            Icon(Icons.Default.RecordVoiceOver, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Read Screen")
                        }
                        if (isSpeaking) {
                            OutlinedButton(onClick = { onRunCommand("stop reading") }, modifier = Modifier.height(48.dp).testTag("btn_stop_reading")) {
                                Icon(Icons.Default.Stop, null, tint = ListeningCoral); Spacer(Modifier.width(4.dp)); Text("Stop", color = ListeningCoral)
                            }
                        }
                    }
                }
            }
        }

        // 6. Scheduled WhatsApp Queue
        if (scheduledMessages.any { it.status == "scheduled" }) {
            item {
                val fmt = remember { SimpleDateFormat("hh:mm a", Locale.US) }
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.ScheduleSend, contentDescription = null, tint = SignalMint)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Scheduled WhatsApp Queue", style = MaterialTheme.typography.titleLarge)
                        }
                        Text(
                            "Phone must be unlocked at send time. VoicePilot reads back before sending.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        scheduledMessages.filter { it.status == "scheduled" }.forEach { msg ->
                            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${msg.recipientName} • ${fmt.format(Date(msg.scheduledForEpochMs))}", style = MaterialTheme.typography.titleMedium)
                                        Text("\"${msg.messageText}\"", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    IconButton(onClick = { onCancelScheduledMessage(msg.id) }) {
                                        Icon(Icons.Default.Close, contentDescription = "Cancel scheduled WhatsApp")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 7. Quick WhatsApp Contacts
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Quick WhatsApp Contacts", style = MaterialTheme.typography.titleLarge)
                        IconButton(onClick = { showAddContact = !showAddContact }, modifier = Modifier.testTag("toggle_add_contact_button")) {
                            Icon(Icons.Default.PersonAdd, contentDescription = "Add quick contact")
                        }
                    }
                    if (showAddContact) {
                        OutlinedTextField(value = newContactName, onValueChange = { newContactName = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("input_contact_name"))
                        OutlinedTextField(value = newContactPhone, onValueChange = { newContactPhone = it }, label = { Text("Phone (+countrycode...)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("input_contact_phone"))
                        Button(
                            onClick = {
                                if (newContactName.isNotBlank() && newContactPhone.isNotBlank()) {
                                    onAddContact(newContactName, newContactPhone)
                                    newContactName = ""; newContactPhone = ""; showAddContact = false
                                }
                            },
                            modifier = Modifier.height(48.dp).testTag("save_contact_button")
                        ) { Text("Save Contact") }
                    }
                    settings.quickContacts.forEach { c ->
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(c.name, style = MaterialTheme.typography.titleMedium)
                                    Text(c.phoneNumber, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { onDeleteContact(c.id) }) { Icon(Icons.Default.Delete, contentDescription = "Delete ${c.name}") }
                            }
                        }
                    }
                }
            }
        }

        // 8. Voice Reminders
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Alarm, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("Voice Reminders", style = MaterialTheme.typography.titleLarge)
                        }
                        IconButton(onClick = { showAddReminder = !showAddReminder }, modifier = Modifier.testTag("toggle_add_reminder_button")) {
                            Icon(Icons.Default.Add, contentDescription = "Add reminder")
                        }
                    }
                    if (showAddReminder) {
                        OutlinedTextField(value = newReminderTitle, onValueChange = { newReminderTitle = it }, label = { Text("Reminder") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("input_reminder_title"))
                        OutlinedTextField(value = newReminderTime, onValueChange = { newReminderTime = it }, label = { Text("Time (e.g. 8:00 PM)") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("input_reminder_time"))
                        Button(
                            onClick = {
                                if (newReminderTitle.isNotBlank()) {
                                    onAddReminder(newReminderTitle, newReminderTime.ifBlank { "Saved" })
                                    newReminderTitle = ""; newReminderTime = ""; showAddReminder = false
                                }
                            },
                            modifier = Modifier.height(48.dp).testTag("save_reminder_button")
                        ) { Text("Save Reminder") }
                    }
                    settings.reminders.forEach { rem ->
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                                IconButton(onClick = { onToggleReminder(rem.id) }) {
                                    Icon(
                                        imageVector = if (rem.isDone) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                        contentDescription = "Toggle reminder",
                                        tint = if (rem.isDone) SignalMint else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rem.title, style = MaterialTheme.typography.titleMedium, textDecoration = if (rem.isDone) TextDecoration.LineThrough else TextDecoration.None)
                                    Text(rem.timeLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                }
                                IconButton(onClick = { onDeleteReminder(rem.id) }) { Icon(Icons.Default.Delete, contentDescription = "Delete reminder") }
                            }
                        }
                    }
                }
            }
        }

        if (history.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
                        Text("Recent Voice Activity", style = MaterialTheme.typography.titleLarge)
                        history.take(5).forEach { entry ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("\"${entry.transcript}\"", style = MaterialTheme.typography.labelLarge)
                                    Text(entry.outcome.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                StatusPillBadge(text = if (entry.outcome.success) "Done" else "Info", isPositive = entry.outcome.success)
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
            containerColor = if (isHighlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            width = if (isHighlighted) 2.5.dp else 1.dp,
            color = if (isHighlighted) ElectricCobaltBright else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier.clickable(onClick = onClick).minimumInteractiveComponentSize()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(14.dp)) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(40.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
