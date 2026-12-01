package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.PinkRoseBackground
import com.example.ui.theme.PinkRosePrimary
import com.example.ui.theme.PinkRoseText
import com.example.ui.theme.PinkRoseTextMuted
import com.example.voice.SUPPORTED_SPEECH_LANGUAGES

/**
 * v3 Phase 2 fix #23 — Translator: speak or type in one language, get
 * it in another, and hear it spoken aloud. English, Urdu, Hindi, Arabic.
 * Runs on the AI brain; offline, the on-device brain translates the
 * common words it knows.
 */
@Composable
fun TranslatorScreen(
    translateFrom: String,
    translateTo: String,
    translationResult: String,
    translationBusy: Boolean,
    onTranslate: (String) -> Unit,
    onSetLanguages: (String, String) -> Unit,
    onSpeakResult: (String) -> Unit,
    onStartVoiceCommand: () -> Unit
) {
    var draft by remember { mutableStateOf("") }
    val langs = SUPPORTED_SPEECH_LANGUAGES.filter { it.tag in listOf("en-US", "ur-PK", "hi-IN", "ar-SA") }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(PinkRoseBackground)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Translator", fontSize = 24.sp, color = PinkRoseText)
            Text("Speak or type in one language, get it in another, spoken aloud.", fontSize = 14.sp, color = PinkRoseTextMuted)
        }
        item {
            Text("From", fontSize = 15.sp, color = PinkRoseText)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                langs.forEach { lang ->
                    FilterChip(
                        selected = translateFrom == lang.tag,
                        onClick = { onSetLanguages(lang.tag, translateTo) },
                        label = { Text(lang.label) }
                    )
                }
            }
        }
        item {
            Text("To", fontSize = 15.sp, color = PinkRoseText)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                langs.forEach { lang ->
                    FilterChip(
                        selected = translateTo == lang.tag,
                        onClick = { onSetLanguages(translateFrom, lang.tag) },
                        label = { Text(lang.label) }
                    )
                }
            }
        }
        item {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("Type or speak something to translate…") },
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onTranslate(draft) },
                    colors = ButtonDefaults.buttonColors(containerColor = PinkRosePrimary)
                ) {
                    Icon(imageVector = Icons.Filled.Translate, contentDescription = null)
                    Text(" Translate")
                }
                IconButton(onClick = onStartVoiceCommand) {
                    Icon(imageVector = Icons.Filled.Mic, contentDescription = "Speak", tint = PinkRosePrimary)
                }
            }
        }
        item {
            if (translationBusy) {
                Text("Translating…", color = PinkRoseTextMuted)
            } else if (translationResult.isNotBlank()) {
                Text("Translation", fontSize = 16.sp, color = PinkRoseText)
                Text(translationResult, fontSize = 18.sp, color = PinkRoseText)
                IconButton(onClick = { onSpeakResult(translationResult) }) {
                    Icon(imageVector = Icons.Filled.VolumeUp, contentDescription = "Hear it", tint = PinkRosePrimary)
                }
            }
        }
        item { Spacer(modifier = Modifier.height(40.dp)) }
    }
}
