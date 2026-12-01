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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.firebase.UserPersonaProfile
import com.example.firebase.VaultNoteDoc
import com.example.firebase.VoiceMemoryItem
import com.example.firebase.VoiceScript
import com.example.ui.theme.SignalMint
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoryVaultScreen(
    persona: UserPersonaProfile,
    memories: List<VoiceMemoryItem>,
    scripts: List<VoiceScript>,
    vaultNotes: List<VaultNoteDoc>,
    decryptedVaultTexts: Map<String, String>,
    onSavePersona: (soul: String, userBio: String, character: String) -> Unit,
    onAddMemory: (fact: String, category: String) -> Unit,
    onApproveMemory: (String) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onFamilyCheckIn: () -> Unit,
    onReplayScript: (VoiceScript) -> Unit,
    onDeleteScript: (String) -> Unit,
    onAddVaultNote: (title: String, secret: String, ttlHours: Int) -> Unit,
    onToggleDecryptVaultNote: (VaultNoteDoc) -> Unit,
    onDeleteVaultNote: (String) -> Unit
) {
    val listState = rememberLazyListState()
    RegisterVoiceScrollable(listState)

    var soulText by remember { mutableStateOf(persona.soulText) }
    var userBioText by remember { mutableStateOf(persona.userBioText) }
    var voiceCharText by remember { mutableStateOf(persona.voiceCharacter) }
    LaunchedEffect(persona.soulText, persona.userBioText, persona.voiceCharacter) {
        soulText = persona.soulText
        userBioText = persona.userBioText
        voiceCharText = persona.voiceCharacter
    }

    var newMemoryText by remember { mutableStateOf("") }
    var newVaultTitle by remember { mutableStateOf("") }
    var newVaultSecret by remember { mutableStateOf("") }
    var selectedTtlHours by remember { mutableIntStateOf(24) }

    val personalMemories = memories.filter { it.category != "family_board" }
    val familyItems = memories.filter { it.category == "family_board" }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // 1. Voice Memory & Axon Review Queue (Cloud Firestore Synced)
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Psychology, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Voice Memory (Cloud Synced)", style = MaterialTheme.typography.titleLarge)
                    }
                    Text(
                        "Say \"remember that ...\", \"what do you remember\", or \"forget ...\" anytime.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newMemoryText,
                            onValueChange = { newMemoryText = it },
                            label = { Text("Add a memory or preference") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("memory_input")
                        )
                        Button(
                            onClick = {
                                if (newMemoryText.isNotBlank()) {
                                    onAddMemory(newMemoryText, "personal")
                                    newMemoryText = ""
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.height(54.dp).testTag("add_memory_button")
                        ) { Icon(Icons.Default.Add, contentDescription = "Add memory") }
                    }
                    if (personalMemories.isEmpty()) {
                        Text("No memories saved yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        personalMemories.take(12).forEach { mem ->
                            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(mem.fact, style = MaterialTheme.typography.bodyLarge)
                                        Text(
                                            text = if (mem.status == "pending_review") "Pending review" else mem.category,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (mem.status == "pending_review") MaterialTheme.colorScheme.tertiary else SignalMint
                                        )
                                    }
                                    if (mem.status == "pending_review") {
                                        IconButton(onClick = { onApproveMemory(mem.id) }) {
                                            Icon(Icons.Default.Check, contentDescription = "Approve memory", tint = SignalMint)
                                        }
                                    }
                                    IconButton(onClick = { onDeleteMemory(mem.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Forget memory")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Encrypted Voice Vault (AES-256-GCM + Auto-Delete Expiry)
        item {
            val fmt = remember { SimpleDateFormat("MMM d, hh:mm a", Locale.US) }
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = SignalMint)
                        Spacer(Modifier.width(8.dp))
                        Text("Encrypted Voice Vault", style = MaterialTheme.typography.titleLarge)
                    }
                    Text(
                        "Encrypted on-device with Android Keystore AES-256-GCM before cloud backup. Optional auto-delete timer.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = newVaultTitle,
                        onValueChange = { newVaultTitle = it },
                        label = { Text("Vault note title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("vault_title_input")
                    )
                    OutlinedTextField(
                        value = newVaultSecret,
                        onValueChange = { newVaultSecret = it },
                        label = { Text("Private voice note") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("vault_secret_input")
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1 to "1h", 24 to "24h", 168 to "7d", 0 to "Keep").forEach { (hrs, lbl) ->
                            FilterChip(
                                selected = selectedTtlHours == hrs,
                                onClick = { selectedTtlHours = hrs },
                                label = { Text("Auto-delete: $lbl") }
                            )
                        }
                    }
                    Button(
                        onClick = {
                            if (newVaultSecret.isNotBlank()) {
                                onAddVaultNote(newVaultTitle.ifBlank { "Private Note" }, newVaultSecret, selectedTtlHours)
                                newVaultTitle = ""
                                newVaultSecret = ""
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_vault_note_button")
                    ) {
                        Icon(Icons.Default.Lock, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Encrypt & Save to Vault")
                    }

                    vaultNotes.forEach { note ->
                        val plain = decryptedVaultTexts[note.id]
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(note.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = plain ?: "Locked (AES-256-GCM ciphertext)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (plain != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (note.expiresAtEpochMs > 0L) {
                                        Text(
                                            text = "Auto-deletes ${fmt.format(Date(note.expiresAtEpochMs))}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                IconButton(onClick = { onToggleDecryptVaultNote(note) }) {
                                    Icon(
                                        imageVector = if (plain != null) Icons.Default.Lock else Icons.Default.LockOpen,
                                        contentDescription = if (plain != null) "Lock note" else "Decrypt note"
                                    )
                                }
                                IconButton(onClick = { onDeleteVaultNote(note.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete vault note")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Do-It-Once Saved Scripts (Zero-AI Offline Replay)
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Do-It-Once Scripts (Offline Replay)", style = MaterialTheme.typography.titleLarge)
                    }
                    if (scripts.isEmpty()) {
                        Text(
                            "Record a sequence in the Control tab to replay steps offline with zero AI calls.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        scripts.forEach { script ->
                            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${script.name} (${script.steps.size} steps)", style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            text = script.steps.joinToString(" → "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { onReplayScript(script) }) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = "Replay ${script.name}", tint = SignalMint)
                                    }
                                    IconButton(onClick = { onDeleteScript(script.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete ${script.name}")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Family Room Spoken Check-In Board
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.FamilyRestroom, contentDescription = null, tint = SignalMint)
                            Spacer(Modifier.width(8.dp))
                            Text("Family Room Board", style = MaterialTheme.typography.titleLarge)
                        }
                        OutlinedButton(onClick = onFamilyCheckIn, modifier = Modifier.height(44.dp).testTag("family_checkin_button")) {
                            Text("Check In")
                        }
                    }
                    if (familyItems.isEmpty()) {
                        Text("Say \"family check in\" to post an update here.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        familyItems.take(5).forEach { item ->
                            Text("• ${item.fact}", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }

        // 5. Editable Persona Studio (SOUL, USER, Voice Character)
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
                    Text("Assistant Persona (SOUL & USER)", style = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(
                        value = soulText,
                        onValueChange = { soulText = it },
                        label = { Text("SOUL — How VoicePilot behaves") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("persona_soul_input")
                    )
                    OutlinedTextField(
                        value = userBioText,
                        onValueChange = { userBioText = it },
                        label = { Text("USER — About you & preferences") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("persona_user_input")
                    )
                    OutlinedTextField(
                        value = voiceCharText,
                        onValueChange = { voiceCharText = it },
                        label = { Text("Voice Character (e.g. calm warm helper, clear pace)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("persona_character_input")
                    )
                    Button(
                        onClick = { onSavePersona(soulText, userBioText, voiceCharText) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_persona_button")
                    ) {
                        Icon(Icons.Default.Save, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Persona to Cloud")
                    }
                }
            }
        }
    }
}
