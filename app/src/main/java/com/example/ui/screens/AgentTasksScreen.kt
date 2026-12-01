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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import com.example.data.AgentTask
import com.example.data.AgentTaskStatus
import com.example.ui.theme.PinkRoseBackground
import com.example.ui.theme.PinkRosePrimary
import com.example.ui.theme.PinkRoseSurface
import com.example.ui.theme.PinkRoseText
import com.example.ui.theme.PinkRoseTextMuted

/**
 * v3 Phase 2 fix #24 — AI agent tasks: give it a job in plain words,
 * it works in the background and tells you when it is done. Results are
 * saved here to read any time. The AI only FINDS things — it never buys
 * anything by itself; buying is always Rio's decision.
 */
@Composable
fun AgentTasksScreen(
    tasks: List<AgentTask>,
    onStartTask: (String) -> Unit,
    onDeleteTask: (String) -> Unit
) {
    var draft by remember { mutableStateOf("") }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(PinkRoseBackground)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Agent Tasks", fontSize = 24.sp, color = PinkRoseText)
            Text(
                "Say a job in plain words — \"find that watch on Facebook groups\" — and the AI does it in the background and tells you when it is done.",
                fontSize = 14.sp,
                color = PinkRoseTextMuted
            )
        }
        item {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("What should I find for you?") },
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            Button(
                onClick = {
                    if (draft.isNotBlank()) {
                        onStartTask(draft)
                        draft = ""
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = PinkRosePrimary)
            ) {
                Icon(imageVector = Icons.Filled.PlayArrow, contentDescription = null)
                Text(" Start task")
            }
        }
        items(tasks) { task ->
            Card(
                colors = CardDefaults.cardColors(containerColor = PinkRoseSurface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = when (task.status) {
                                AgentTaskStatus.RUNNING -> "Working…"
                                AgentTaskStatus.DONE -> "Done"
                                AgentTaskStatus.FAILED -> "Could not finish"
                            },
                            color = PinkRoseTextMuted,
                            fontSize = 13.sp
                        )
                        IconButton(onClick = { onDeleteTask(task.id) }) {
                            Icon(imageVector = Icons.Filled.Delete, contentDescription = "Delete task")
                        }
                    }
                    Text(task.instruction, fontSize = 16.sp, color = PinkRoseText)
                    if (task.result.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(task.result, fontSize = 14.sp, color = PinkRoseTextMuted)
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(40.dp)) }
    }
}
