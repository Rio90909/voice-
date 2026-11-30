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
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.example.ui.PermissionSnapshot
import com.example.ui.theme.ListeningCoral
import com.example.ui.theme.SignalMint
import com.example.voice.GrammarFixResult

@Composable
fun KeyboardReaderScreen(
    settings: VoicePilotSettings,
    permissions: PermissionSnapshot,
    dictationDraft: String,
    lastGrammarResult: GrammarFixResult?,
    bookTitle: String,
    bookContent: String,
    isSpeaking: Boolean,
    onDictationDraftChange: (String) -> Unit,
    onStartSandboxDictation: () -> Unit,
    onFixGrammarNow: () -> Unit,
    onUndoGrammar: () -> Unit,
    onClearDraft: () -> Unit,
    onToggleGrammarFix: (Boolean) -> Unit,
    onOpenKeyboardSettings: () -> Unit,
    onShowKeyboardPicker: () -> Unit,
    onPickBookFile: () -> Unit,
    onReadBook: () -> Unit,
    onStopReading: () -> Unit,
    onSpeechRateChange: (Float) -> Unit
) {
    val listState = rememberLazyListState()
    RegisterVoiceScrollable(listState)

    RegisterReadableText(
        key = "reader_book_title",
        order = 1,
        text = "Book Reader: $bookTitle"
    )
    RegisterReadableText(
        key = "reader_book_body",
        order = 2,
        text = bookContent
    )

    RegisterVoiceTarget(
        id = "kb_dictate",
        label = "Dictate",
        aliases = listOf("dictate here", "voice typing", "start typing"),
        onClick = onStartSandboxDictation
    )
    RegisterVoiceTarget(
        id = "kb_fix_grammar",
        label = "Fix Grammar",
        aliases = listOf("fix grammar now", "grammar fix"),
        onClick = onFixGrammarNow
    )
    RegisterVoiceTarget(
        id = "kb_switch_keyboard",
        label = "Switch Keyboard",
        aliases = listOf("select keyboard", "voice keyboard"),
        onClick = onShowKeyboardPicker
    )
    RegisterVoiceTarget(
        id = "reader_read_book",
        label = "Read Book",
        aliases = listOf("read aloud", "start reading", "play book"),
        onClick = onReadBook
    )
    RegisterVoiceTarget(
        id = "reader_load_book",
        label = "Load Book",
        aliases = listOf("open book", "pick book"),
        onClick = onPickBookFile
    )

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Section 1: VoicePilot Keyboard & Grammar Fix Studio
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Keyboard,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Voice Keyboard & Grammar Fix", style = MaterialTheme.typography.titleLarge)
                        }
                        StatusPillBadge(
                            text = if (permissions.keyboardSelected) "Active IME" else if (permissions.keyboardEnabled) "Enabled" else "Setup Needed",
                            isPositive = permissions.keyboardEnabled
                        )
                    }

                    Text(
                        text = "Tap inside the box below to test the VoicePilot Keyboard, or tap Dictate to speak in English with automatic grammar & punctuation repair.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onOpenKeyboardSettings,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("kb_screen_enable_button")
                        ) {
                            Text("IME Settings")
                        }
                        Button(
                            onClick = onShowKeyboardPicker,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("kb_screen_switch_button")
                        ) {
                            Text("Switch Keyboard")
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto English Grammar Fix", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Fixes contractions, 'a'/'an', subject-verb slips, capitalization, and punctuation.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.grammarFixEnabled,
                            onCheckedChange = onToggleGrammarFix,
                            modifier = Modifier.testTag("grammar_fix_switch")
                        )
                    }

                    OutlinedTextField(
                        value = dictationDraft,
                        onValueChange = onDictationDraftChange,
                        label = { Text("Voice Typing Sandbox (tap to open VoicePilot Keyboard)") },
                        placeholder = {
                            Text("Example: im gonna go to the store he dont know if i should of called")
                        },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("keyboard_sandbox_input")
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onStartSandboxDictation,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sandbox_dictate_button")
                        ) {
                            Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Dictate")
                        }
                        OutlinedButton(
                            onClick = onFixGrammarNow,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sandbox_fix_grammar_button")
                        ) {
                            Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Fix Grammar")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (lastGrammarResult != null) {
                            OutlinedButton(
                                onClick = onUndoGrammar,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("sandbox_undo_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Undo Fix")
                            }
                        }
                        if (dictationDraft.isNotEmpty()) {
                            OutlinedButton(
                                onClick = onClearDraft,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("sandbox_clear_button")
                            ) {
                                Icon(Icons.Default.Clear, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Clear")
                            }
                        }
                    }

                    if (lastGrammarResult != null) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, SignalMint.copy(alpha = 0.6f))
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = "GRAMMAR REPAIR REPORT",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SignalMint,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Spoken: \"${lastGrammarResult.original}\"",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Fixed: \"${lastGrammarResult.fixed}\"",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (lastGrammarResult.appliedFixes.isNotEmpty()) {
                                    Text(
                                        text = lastGrammarResult.appliedFixes.joinToString(" • "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Section 2: Voice Book & Screen Reader
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                contentDescription = null,
                                tint = SignalMint
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Voice Book Reader", style = MaterialTheme.typography.titleLarge)
                        }
                        OutlinedButton(
                            onClick = onPickBookFile,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(44.dp)
                                .testTag("load_book_button")
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Load .txt")
                        }
                    }

                    Text(
                        text = bookTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onReadBook,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("read_book_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Read Aloud")
                        }
                        if (isSpeaking) {
                            OutlinedButton(
                                onClick = onStopReading,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("stop_book_button")
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null, tint = ListeningCoral)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Stop", color = ListeningCoral)
                            }
                        }
                    }

                    // Speech speed selector
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Speed:",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        listOf(0.8f to "0.8x", 1.0f to "1.0x", 1.25f to "1.25x", 1.5f to "1.5x").forEach { (rate, label) ->
                            FilterChip(
                                selected = kotlin.math.abs(settings.speechRate - rate) < 0.05f,
                                onClick = { onSpeechRateChange(rate) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("speech_rate_$label")
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = bookContent,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
        }
    }
}
