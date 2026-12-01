package com.example.ui.screens

import android.graphics.BitmapFactory
import android.util.Base64
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.firebase.GEMINI_DIRECT_MODELS
import com.example.ui.ChatMessage
import com.example.ui.theme.PinkRoseBackground
import com.example.ui.theme.PinkRoseBorder
import com.example.ui.theme.PinkRosePrimary
import com.example.ui.theme.PinkRosePrimaryLight
import com.example.ui.theme.PinkRoseSurface
import com.example.ui.theme.PinkRoseSurfaceMuted
import com.example.ui.theme.PinkRoseText
import com.example.ui.theme.PinkRoseTextMuted
import com.example.voice.LiveMessage
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v3 Phase 2 fix #22 — AI chat section: a real assistant chat in the app.
 * Type or speak, the AI answers like ChatGPT/Gemini, and it remembers
 * the conversation (history is sent with every message).
 * Fix #25–28: the same screen starts the live voice loop — tap the mic
 * for a continuous back-and-forth conversation, tap stop to interrupt.
 *
 * v3 Phase 4 final version:
 * - #50: upload a picture — Gemini sees it, reads what is inside, and
 *   talks about it. The same section writes code and PREVIEWs it in-app.
 * - #56: pick the AI model right here (Gemini Flash / Lite / Pro…).
 * - #39: chat is text-only by default — tap the speaker on any AI reply
 *   to hear it, or switch "Voice replies" on.
 * - #49: Memory, Translator and Tasks live inside this page, so the app
 *   stays at only 5 pages.
 */
@Composable
fun AiChatScreen(
    chatMessages: List<ChatMessage>,
    chatBusy: Boolean,
    isLive: Boolean,
    liveMessages: List<LiveMessage>,
    aiModel: String,
    onAiModelChange: (String) -> Unit,
    chatVoiceEnabled: Boolean,
    onChatVoiceToggle: (Boolean) -> Unit,
    onSendChat: (String) -> Unit,
    onClearChat: () -> Unit,
    onStartLive: () -> Unit,
    onStopLive: () -> Unit,
    onSendLiveText: (String) -> Unit,
    onStartVoiceCommand: () -> Unit,
    onSpeakMessage: (String) -> Unit,
    onAskAboutImage: (String, String, String) -> Unit,
    onOpenMemory: () -> Unit,
    onOpenTranslator: () -> Unit,
    onOpenTasks: () -> Unit
) {
    var draft by remember { mutableStateOf("") }
    var modelMenuOpen by remember { mutableStateOf(false) }
    var previewHtml by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // v3 Phase 4 fix #50 — pick a picture; it is shrunk to ~1024 px so the
    // upload is fast, then Gemini reads it.
    val picturePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val (base64, mime) = withContext(Dispatchers.IO) {
                runCatching {
                    // Gemini review fix — never load the whole photo file
                    // into memory: read the size from the stream, then
                    // decode the small bitmap from a fresh stream.
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, bounds)
                    }
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1024) sample *= 2
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                    val bitmap = context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, opts)
                    } ?: return@runCatching null
                    val out = ByteArrayOutputStream()
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, out)
                    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP) to "image/jpeg"
                }.getOrNull()
            } ?: return@launch
            onAskAboutImage(base64, mime, draft.ifBlank { "" })
            draft = ""
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PinkRoseBackground)
            .padding(16.dp)
    ) {
        Text("AI Chat", fontSize = 24.sp, color = PinkRoseText)
        Text(
            "Talk with the AI — it remembers what you said. Ask by text or voice, send a picture, or ask for code and preview it here.",
            fontSize = 14.sp,
            color = PinkRoseTextMuted
        )
        Spacer(modifier = Modifier.height(10.dp))
        // v3 Phase 4 fix #56 — model picker + voice-replies switch.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { modelMenuOpen = true }) {
                Text("Model: ${aiModel.removePrefix("gemini-")}")
            }
            DropdownMenu(expanded = modelMenuOpen, onDismissRequest = { modelMenuOpen = false }) {
                GEMINI_DIRECT_MODELS.forEach { model ->
                    DropdownMenuItem(
                        text = { Text(model) },
                        onClick = {
                            onAiModelChange(model)
                            modelMenuOpen = false
                        }
                    )
                }
            }
            OutlinedButton(onClick = { onChatVoiceToggle(!chatVoiceEnabled) }) {
                Text(if (chatVoiceEnabled) "Voice replies: On" else "Voice replies: Off")
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { if (isLive) onStopLive() else onStartLive() },
                colors = ButtonDefaults.buttonColors(containerColor = PinkRosePrimary)
            ) {
                Icon(
                    imageVector = if (isLive) Icons.Filled.Stop else Icons.Filled.Mic,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isLive) "Stop live talk" else "Start live talk")
            }
            OutlinedButton(onClick = onClearChat) { Text("Clear chat") }
        }
        // v3 Phase 4 fix #49 — Memory, Translator and Tasks live in here.
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onOpenMemory) { Text("Memory") }
            OutlinedButton(onClick = onOpenTranslator) { Text("Translator") }
            OutlinedButton(onClick = onOpenTasks) { Text("Tasks") }
        }
        if (isLive) {
            Spacer(modifier = Modifier.height(8.dp))
            Text("Live talk is on — speak, or type below. Tap stop to interrupt.", fontSize = 13.sp, color = PinkRoseTextMuted)
        }
        Spacer(modifier = Modifier.height(10.dp))
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            items(chatMessages) { msg ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (msg.role == "user") PinkRosePrimaryLight else PinkRoseSurface
                    ),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = msg.text,
                            color = PinkRoseText,
                            fontSize = 15.sp
                        )
                        if (msg.role == "ai") {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // v3 Phase 4 fix #39 — hear this one reply.
                                IconButton(onClick = { onSpeakMessage(msg.text) }) {
                                    Icon(
                                        imageVector = Icons.Filled.VolumeUp,
                                        contentDescription = "Hear this reply",
                                        tint = PinkRosePrimary
                                    )
                                }
                                // v3 Phase 4 fix #50 — preview code the AI wrote.
                                val html = extractHtmlCode(msg.text)
                                if (html != null) {
                                    TextButton(onClick = { previewHtml = html }) {
                                        Text("Preview")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            items(liveMessages) { msg ->
                if (msg.role != "system") {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (msg.role == "user") PinkRoseSurfaceMuted else PinkRoseSurface
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            text = (if (msg.role == "user") "You (live): " else "AI (live): ") + msg.text,
                            color = PinkRoseText,
                            fontSize = 15.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
            if (chatBusy) {
                item { Text("Thinking…", color = PinkRoseTextMuted) }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("Ask something…") },
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { picturePicker.launch("image/*") }) {
                Icon(imageVector = Icons.Filled.Image, contentDescription = "Send a picture", tint = PinkRosePrimary)
            }
            IconButton(onClick = {
                if (draft.isNotBlank()) {
                    if (isLive) onSendLiveText(draft) else onSendChat(draft)
                    draft = ""
                }
            }) {
                Icon(imageVector = Icons.Filled.Send, contentDescription = "Send", tint = PinkRosePrimary)
            }
            IconButton(onClick = onStartVoiceCommand) {
                Icon(imageVector = Icons.Filled.Mic, contentDescription = "Speak", tint = PinkRosePrimary)
            }
        }
    }

    // v3 Phase 4 fix #50 — test the code right inside the AI section.
    previewHtml?.let { html ->
        AlertDialog(
            onDismissRequest = { previewHtml = null },
            title = { Text("Preview", color = PinkRoseText) },
            text = {
                // Gemini review fix — destroy the preview WebView when the
                // dialog closes, or it leaks memory on repeated previews.
                val webView = remember {
                    WebView(context).apply { settings.javaScriptEnabled = true }
                }
                DisposableEffect(webView) {
                    webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                    onDispose { webView.destroy() }
                }
                Box(modifier = Modifier.fillMaxWidth().height(420.dp)) {
                    AndroidView(factory = { webView })
                }
            },
            confirmButton = {
                TextButton(onClick = { previewHtml = null }) { Text("Close") }
            }
        )
    }
}

// v3 Phase 4 fix #50 — pull the first ```html … ``` block out of an AI
// reply so it can be previewed. Plain ``` blocks with <html> count too.
private fun extractHtmlCode(text: String): String? {
    val fence = Regex("```(?:html)?\\s*(.*?)```", RegexOption.DOT_MATCHES_ALL)
    val block = fence.find(text)?.groupValues?.getOrNull(1)?.trim() ?: return null
    return if (block.contains("<html", ignoreCase = true) || block.contains("<!DOCTYPE", ignoreCase = true)) block else null
}
