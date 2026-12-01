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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/**
 * v3 Phase 2 fix #22 — AI chat section: a real assistant chat in the app.
 * Type or speak, the AI answers like ChatGPT/Gemini, and it remembers
 * the conversation (history is sent with every message).
 * Fix #25–28: the same screen starts the live voice loop — tap the mic
 * for a continuous back-and-forth conversation, tap stop to interrupt.
 */
@Composable
fun AiChatScreen(
    chatMessages: List<ChatMessage>,
    chatBusy: Boolean,
    isLive: Boolean,
    liveMessages: List<LiveMessage>,
    onSendChat: (String) -> Unit,
    onClearChat: () -> Unit,
    onStartLive: () -> Unit,
    onStopLive: () -> Unit,
    onSendLiveText: (String) -> Unit,
    onStartVoiceCommand: () -> Unit
) {
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PinkRoseBackground)
            .padding(16.dp)
    ) {
        Text("AI Chat", fontSize = 24.sp, color = PinkRoseText)
        Text(
            "Talk with the AI — it remembers what you said. Cloud mode uses Gemini, Moon mode uses the on-device brain.",
            fontSize = 14.sp,
            color = PinkRoseTextMuted
        )
        Spacer(modifier = Modifier.height(10.dp))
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
                    Text(
                        text = msg.text,
                        color = PinkRoseText,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(12.dp)
                    )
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
}
