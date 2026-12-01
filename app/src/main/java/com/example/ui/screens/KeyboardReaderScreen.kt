package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.VoicePilotSettings
import com.example.ime.KeyboardThemeStyle
import com.example.ui.PermissionSnapshot
import com.example.ui.theme.ElectricCobaltBright
import com.example.ui.theme.ListeningCoral
import com.example.ui.theme.SignalMint
import com.example.voice.GrammarFixResult
import com.example.voice.LoadedAudiobook
import com.example.voice.OfflineTone
import com.example.voice.SentenceMode

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KeyboardReaderScreen(
    settings: VoicePilotSettings,
    permissions: PermissionSnapshot,
    dictationDraft: String,
    lastGrammarResult: GrammarFixResult?,
    isPolishingWithAi: Boolean,
    loadedBook: LoadedAudiobook,
    spokenWordRange: IntRange?,
    isSpeaking: Boolean,
    onDictationDraftChange: (String) -> Unit,
    onStartSandboxDictation: () -> Unit,
    onFixGrammarNow: () -> Unit,
    onShiftToneOffline: (OfflineTone) -> Unit,
    onPolishWithGemini: () -> Unit,
    onUndoGrammar: () -> Unit,
    onClearDraft: () -> Unit,
    onToggleGrammarFix: (Boolean) -> Unit,
    onOpenKeyboardSettings: () -> Unit,
    onShowKeyboardPicker: () -> Unit,
    onPickBookFile: () -> Unit,
    onSelectChapter: (Int) -> Unit,
    onReadBook: () -> Unit,
    onStopReading: () -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onSelectKeyboardTheme: (String) -> Unit,
    onSelectSentenceMode: (String) -> Unit,
    onToggleKeyboardHaptics: (Boolean) -> Unit
) {
    val listState = rememberLazyListState()
    RegisterVoiceScrollable(listState)

    val chapter = loadedBook.currentChapter

    RegisterReadableText("reader_book_title", 1, "Audiobook: ${loadedBook.title}, ${chapter.title}")
    RegisterReadableText("reader_book_body", 2, chapter.text)

    RegisterVoiceTarget("kb_dictate", "Dictate", listOf("voice typing"), onStartSandboxDictation)
    RegisterVoiceTarget("kb_fix_grammar", "Fix Grammar", listOf("grammar fix"), onFixGrammarNow)
    RegisterVoiceTarget("reader_read_book", "Read Book", listOf("read aloud", "play book"), onReadBook)
    RegisterVoiceTarget("reader_load_book", "Load Document", listOf("open book", "load pdf"), onPickBookFile)

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Section 1: Voice Keyboard, Offline Tone Shifter & Gemini Polish
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Keyboard, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("Pro English Keyboard", style = MaterialTheme.typography.titleLarge)
                        }
                        StatusPillBadge(
                            text = if (permissions.keyboardSelected) "Active IME" else if (permissions.keyboardEnabled) "Enabled" else "Turn On",
                            isPositive = permissions.keyboardEnabled
                        )
                    }

                    Text(
                        text = "Full English QWERTY + Voice Studio (en-US only) with spacebar cursor trackpad, swipe-delete word, Clipboard History, Emoji, and built-in Voice Access Grid/# bar.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onOpenKeyboardSettings,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("kb_screen_enable_button")
                        ) { Text("IME Settings") }
                        Button(
                            onClick = onShowKeyboardPicker,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("kb_screen_switch_button")
                        ) { Text("Switch Keyboard") }
                    }

                    // Keyboard Theme Selector
                    Text("Keyboard Theme:", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        KeyboardThemeStyle.entries.forEach { theme ->
                            FilterChip(
                                selected = settings.keyboardTheme.equals(theme.id, ignoreCase = true),
                                onClick = { onSelectKeyboardTheme(theme.id) },
                                label = { Text(theme.displayName) },
                                modifier = Modifier.testTag("kb_theme_${theme.id}")
                            )
                        }
                    }

                    // 100% Offline Sentence Mode Rules (Always works even if API limit is over)
                    Text("Offline Sentence Mode (Zero API / Always On):", style = MaterialTheme.typography.labelLarge, color = SignalMint)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SentenceMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.keyboardSentenceMode.equals(mode.id, ignoreCase = true),
                                onClick = { onSelectSentenceMode(mode.id) },
                                label = { Text(mode.displayName) },
                                modifier = Modifier.testTag("kb_sentence_mode_${mode.id.lowercase()}")
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto English Grammar Fix (Offline)", style = MaterialTheme.typography.titleMedium)
                            Text("Cleans filler words, contractions, tense, and questions 100% offline.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = settings.grammarFixEnabled, onCheckedChange = onToggleGrammarFix, modifier = Modifier.testTag("grammar_fix_switch"))
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Haptic Key Feel", style = MaterialTheme.typography.titleMedium)
                            Text("Crisp vibration feedback on key taps and cursor trackpad.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = settings.keyboardHapticsEnabled, onCheckedChange = onToggleKeyboardHaptics, modifier = Modifier.testTag("kb_haptics_switch"))
                    }

                    OutlinedTextField(
                        value = dictationDraft,
                        onValueChange = onDictationDraftChange,
                        label = { Text("Voice Typing & Tone Sandbox") },
                        placeholder = { Text("Example: hey can u send the file asap im gonna check it later") },
                        minLines = 3,
                        maxLines = 6,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().testTag("keyboard_sandbox_input")
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onStartSandboxDictation,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("sandbox_dictate_button")
                        ) {
                            Icon(Icons.Default.Mic, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Dictate")
                        }
                        OutlinedButton(
                            onClick = onFixGrammarNow,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("sandbox_fix_grammar_button")
                        ) {
                            Icon(Icons.Default.AutoFixHigh, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Offline Fix")
                        }
                    }

                    // Offline Tone Shifter chips (nothing leaves the phone) + Gemini Polish
                    Text("Offline Tone Shifter (100% On-Device):", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OfflineTone.entries.forEach { tone ->
                            AssistChip(
                                onClick = { onShiftToneOffline(tone) },
                                label = { Text(tone.label) },
                                modifier = Modifier.testTag("tone_chip_${tone.name.lowercase()}")
                            )
                        }
                        AssistChip(
                            onClick = onPolishWithGemini,
                            enabled = !isPolishingWithAi && dictationDraft.isNotBlank(),
                            leadingIcon = { Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.size(16.dp)) },
                            label = { Text(if (isPolishingWithAi) "Polishing…" else "Gemini AI Polish") },
                            modifier = Modifier.testTag("gemini_polish_chip")
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (lastGrammarResult != null) {
                            OutlinedButton(onClick = onUndoGrammar, shape = RoundedCornerShape(14.dp), modifier = Modifier.height(44.dp).testTag("sandbox_undo_button")) {
                                Icon(Icons.AutoMirrored.Filled.Undo, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Undo")
                            }
                        }
                        if (dictationDraft.isNotEmpty()) {
                            OutlinedButton(onClick = onClearDraft, shape = RoundedCornerShape(14.dp), modifier = Modifier.height(44.dp).testTag("sandbox_clear_button")) {
                                Icon(Icons.Default.Clear, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Clear")
                            }
                        }
                    }
                }
            }
        }

        // Section 2: Documents as Multi-Speed Audiobooks (TXT + PDF + Chapters + Live Word Highlight)
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = SignalMint)
                            Spacer(Modifier.width(8.dp))
                            Text("Document Audiobook", style = MaterialTheme.typography.titleLarge)
                        }
                        OutlinedButton(
                            onClick = onPickBookFile,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.height(44.dp).testTag("load_book_button")
                        ) {
                            Icon(Icons.Default.FolderOpen, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("TXT / PDF")
                        }
                    }

                    Text(loadedBook.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Text(chapter.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    // Chapter picker ("go to chapter 3")
                    if (loadedBook.chapters.size > 1) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            loadedBook.chapters.forEach { ch ->
                                FilterChip(
                                    selected = ch.number == chapter.number,
                                    onClick = { onSelectChapter(ch.number) },
                                    label = { Text("Ch ${ch.number}") },
                                    modifier = Modifier.testTag("chapter_chip_${ch.number}")
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onReadBook,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("read_book_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Read Chapter Aloud")
                        }
                        if (isSpeaking) {
                            OutlinedButton(
                                onClick = onStopReading,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.height(48.dp).testTag("stop_book_button")
                            ) {
                                Icon(Icons.Default.Stop, null, tint = ListeningCoral)
                                Spacer(Modifier.width(4.dp))
                                Text("Stop", color = ListeningCoral)
                            }
                        }
                    }

                    // Speed selector
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0.8f to "0.8x", 1.0f to "1.0x", 1.25f to "1.25x", 1.5f to "1.5x", 1.75f to "1.75x").forEach { (rate, label) ->
                            FilterChip(
                                selected = kotlin.math.abs(settings.speechRate - rate) < 0.05f,
                                onClick = { onSpeechRateChange(rate) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("speech_rate_$label")
                            )
                        }
                    }

                    // Live Word-Highlighted Audiobook Text
                    val highlightedText = buildAnnotatedString {
                        append(chapter.text)
                        val range = spokenWordRange
                        if (range != null && range.first >= 0 && range.last < chapter.text.length) {
                            addStyle(
                                style = SpanStyle(
                                    background = ElectricCobaltBright.copy(alpha = 0.35f),
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                ),
                                start = range.first,
                                end = (range.last + 1).coerceAtMost(chapter.text.length)
                            )
                        }
                    }

                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Text(
                            text = highlightedText,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
        }
    }
}
