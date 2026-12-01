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
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.VoicePilotSettings
import com.example.firebase.ByokProvider
import com.example.firebase.ProviderTestResult
import com.example.firebase.UserPersonaProfile
import com.example.security.SafetyLevel
import com.example.ui.theme.ListeningCoral
import com.example.ui.theme.SignalMint
import com.example.voice.OwnerVoiceProfileEngine
import com.example.voice.VoiceVerificationResult

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceLockScreen(
    settings: VoicePilotSettings,
    persona: UserPersonaProfile,
    userEmail: String,
    micGranted: Boolean,
    isEnrollingSample: Boolean,
    isVerifyingOwner: Boolean,
    amplitude: Float,
    enrollmentMessage: String?,
    lastVerification: VoiceVerificationResult?,
    savedByokProviders: Set<String>,
    byokTestResults: Map<String, ProviderTestResult>,
    testingProviderId: String?,
    onRequestMic: () -> Unit,
    onRecordEnrollmentSample: () -> Unit,
    onTestVerification: () -> Unit,
    onResetProfile: () -> Unit,
    onToggleOwnerLock: (Boolean) -> Unit,
    onSetThreshold: (Float) -> Unit,
    onToggleSpeakFeedback: (Boolean) -> Unit,
    // v3 Phase 4 fix #57 — voice-option switches for the Voice card below.
    onToggleAiVoice: (Boolean) -> Unit,
    onChatVoiceToggle: (Boolean) -> Unit,
    onSetSafetyLevel: (SafetyLevel) -> Unit,
    onSaveByokKey: (ByokProvider, String) -> Unit,
    onTestProvider: (ByokProvider) -> Unit,
    // v3 Final v4.0 — "Test voice" button in the Voice card.
    voiceTestMessage: String? = null,
    onTestVoice: () -> Unit = {},
    onSignOut: () -> Unit
) {
    val listState = rememberLazyListState()
    RegisterVoiceScrollable(listState)

    var selectedProvider by remember { mutableStateOf(ByokProvider.GEMINI_AI_LOGIC) }
    var byokKeyInput by remember { mutableStateOf("") }

    RegisterReadableText(
        key = "voice_lock_summary",
        order = 1,
        text = "Safety and Voice Lock. Owner lock is ${if (settings.ownerLockEnabled) "on" else "off"}. " +
            "Safety level is ${persona.safetyLevel}. Banking apps and passwords are blocked forever."
    )

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // v3 Phase 4 fix #57 — which voice option HAS a voice, and which
        // does not. The AI voice needs a saved Gemini key; the phone voice
        // always works. Chat voice replies are text-only unless switched on.
        item {
            val geminiKeySaved = ByokProvider.GEMINI_DIRECT.id in savedByokProviders
            val aiVoiceHasVoice = geminiKeySaved && settings.aiVoiceEnabled
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("Voice", style = MaterialTheme.typography.titleLarge)
                        }
                        StatusPillBadge(
                            text = if (aiVoiceHasVoice) "AI VOICE READY" else "PHONE VOICE",
                            isPositive = true
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("AI voice (Gemini)", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (geminiKeySaved) "Has voice — your Gemini key is saved."
                                else "No voice — add your Gemini key below first.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.aiVoiceEnabled,
                            enabled = geminiKeySaved,
                            onCheckedChange = onToggleAiVoice,
                            modifier = Modifier.testTag("ai_voice_switch")
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Phone voice", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Has voice — always works, no key needed.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPillBadge(text = "HAS VOICE", isPositive = true)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("AI Chat voice replies", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (settings.chatVoiceEnabled) "AI reads its chat replies aloud."
                                else "Off — chat replies are text only. Tap the speaker on any reply to hear it.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.chatVoiceEnabled,
                            onCheckedChange = onChatVoiceToggle,
                            modifier = Modifier.testTag("chat_voice_switch")
                        )
                    }
                    // v3 Final v4.0 — "Test voice": speaks one line and says
                    // which voice answered, so Rio can prove on his phone
                    // whether the Gemini voice works or the phone voice had
                    // to step in.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = onTestVoice,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Test voice", maxLines = 1)
                        }
                        if (voiceTestMessage != null) {
                            Text(
                                voiceTestMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(2f)
                            )
                        }
                    }
                }
            }
        }

        // 1. 3 Safety Levels + Hardline Banking & Password Guard
        item {
            val activeSafety = runCatching { SafetyLevel.valueOf(persona.safetyLevel) }.getOrDefault(SafetyLevel.MEDIUM)
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.5.dp, SignalMint)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Security, contentDescription = null, tint = SignalMint)
                            Spacer(Modifier.width(8.dp))
                            Text("Safety Guard & Banking Shield", style = MaterialTheme.typography.titleLarge)
                        }
                        StatusPillBadge("HARDLINE ON", isPositive = true)
                    }
                    Text(
                        "Banking & finance apps are blocked forever. Passwords are refused at the action layer. OTP codes are never spoken aloud. WhatsApp never auto-sends.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SafetyLevel.entries.forEach { lvl ->
                            val lbl = when (lvl) {
                                SafetyLevel.LOW -> "Low (Small free)"
                                SafetyLevel.MEDIUM -> "Medium (Asks)"
                                SafetyLevel.HIGH -> "High (Strict)"
                            }
                            FilterChip(
                                selected = activeSafety == lvl,
                                onClick = { onSetSafetyLevel(lvl) },
                                label = { Text(lbl) },
                                modifier = Modifier.testTag("safety_level_${lvl.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        }

        // 2. Owner-Only Voice Lock (Learn-My-Voice)
        item {
            val nextIdx = settings.ownerSampleCount.coerceIn(0, 2)
            val currentPrompt = OwnerVoiceProfileEngine.enrollmentPrompts[nextIdx]

            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("Owner-Only Voice Lock", style = MaterialTheme.typography.titleLarge)
                        }
                        StatusPillBadge(
                            text = if (settings.isOwnerEnrolled) "3/3 Enrolled" else "${settings.ownerSampleCount}/3",
                            isPositive = settings.isOwnerEnrolled
                        )
                    }

                    AcousticWaveformBars(amplitude = amplitude, active = isEnrollingSample || isVerifyingOwner)

                    if (!enrollmentMessage.isNullOrBlank()) {
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                            Text(enrollmentMessage, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth().padding(12.dp))
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Listen Only to Owner's Voice", style = MaterialTheme.typography.titleMedium)
                            Text("Blocks TV and background voices.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = settings.ownerLockEnabled,
                            enabled = settings.isOwnerEnrolled,
                            onCheckedChange = onToggleOwnerLock,
                            modifier = Modifier.testTag("owner_lock_master_switch")
                        )
                    }

                    LinearProgressIndicator(
                        progress = { (settings.ownerSampleCount / 3f).coerceIn(0f, 1f) },
                        color = SignalMint,
                        modifier = Modifier.fillMaxWidth().height(8.dp)
                    )

                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(
                                text = if (settings.isOwnerEnrolled) "ENROLLMENT COMPLETE" else "READ ALOUD (PHRASE ${nextIdx + 1}/3)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(Modifier.height(4.dp))
                            Text("\"$currentPrompt\"", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { if (micGranted) onRecordEnrollmentSample() else onRequestMic() },
                            enabled = !isEnrollingSample && !isVerifyingOwner,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("enroll_sample_button")
                        ) {
                            Icon(Icons.Default.Mic, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isEnrollingSample) "Recording…" else if (settings.isOwnerEnrolled) "Refine Voice" else "Record ${nextIdx + 1}/3")
                        }
                        Button(
                            onClick = { if (micGranted) onTestVerification() else onRequestMic() },
                            enabled = settings.isOwnerEnrolled && !isVerifyingOwner && !isEnrollingSample,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.height(48.dp).testTag("test_owner_voice_button")
                        ) {
                            Icon(Icons.Default.VerifiedUser, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Test")
                        }
                        if (settings.ownerSampleCount > 0) {
                            OutlinedButton(onClick = onResetProfile, shape = RoundedCornerShape(14.dp), modifier = Modifier.height(48.dp).testTag("reset_voice_profile_button")) {
                                Icon(Icons.Default.Refresh, contentDescription = "Reset voice profile")
                            }
                        }
                    }

                    if (lastVerification != null) {
                        val accent = if (lastVerification.isOwner) SignalMint else ListeningCoral
                        Text(
                            text = "${if (lastVerification.isOwner) "OWNER VERIFIED" else "IGNORED"} • ${(lastVerification.similarityScore * 100).toInt()}% match",
                            style = MaterialTheme.typography.labelLarge,
                            color = accent,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Fingerprint, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        FilterChip(
                            selected = settings.ownerThreshold < 0.77f,
                            onClick = { onSetThreshold(0.72f) },
                            label = { Text("Standard (72%)") }
                        )
                        FilterChip(
                            selected = settings.ownerThreshold >= 0.77f,
                            onClick = { onSetThreshold(0.82f) },
                            label = { Text("Strict (82%)") }
                        )
                    }
                }
            }
        }

        // 3. Gemini AI Logic + Encrypted BYOK Providers & "Test Connection"
        item {
            val testResult = byokTestResults[selectedProvider.id]
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("AI Brain & Bring-Your-Own Key", style = MaterialTheme.typography.titleLarge)
                    }
                    Text(
                        "Gemini runs securely via Firebase AI Logic (no raw API key in APK). If AI answers fail, add your own FREE Gemini key — pick “Gemini (Direct Key)” below, paste the key, and it is tried first. You can also add encrypted failover keys for Groq, OpenRouter, OpenAI, or Hugging Face. Keys are pasted here and encrypted on your phone — never in the app's code.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ByokProvider.entries.forEach { provider ->
                            val hasKey = provider == ByokProvider.GEMINI_AI_LOGIC || savedByokProviders.contains(provider.id)
                            FilterChip(
                                selected = selectedProvider == provider,
                                onClick = {
                                    selectedProvider = provider
                                    byokKeyInput = ""
                                },
                                label = { Text(if (hasKey) "${provider.id.uppercase()} ✓" else provider.id.uppercase()) },
                                modifier = Modifier.testTag("byok_chip_${provider.id}")
                            )
                        }
                    }

                    Text(selectedProvider.displayName, style = MaterialTheme.typography.titleMedium)

                    if (selectedProvider != ByokProvider.GEMINI_AI_LOGIC) {
                        OutlinedTextField(
                            value = byokKeyInput,
                            onValueChange = { byokKeyInput = it },
                            label = { Text("Paste ${selectedProvider.displayName} API Key (encrypted on phone)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("byok_key_input")
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (selectedProvider != ByokProvider.GEMINI_AI_LOGIC) {
                            Button(
                                onClick = {
                                    onSaveByokKey(selectedProvider, byokKeyInput)
                                    byokKeyInput = ""
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(48.dp).testTag("save_byok_button")
                            ) {
                                Text(if (byokKeyInput.isBlank() && savedByokProviders.contains(selectedProvider.id)) "Clear Key" else "Encrypt & Save")
                            }
                        }
                        OutlinedButton(
                            onClick = { onTestProvider(selectedProvider) },
                            enabled = testingProviderId == null,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("test_connection_button")
                        ) {
                            Icon(Icons.Default.NetworkCheck, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (testingProviderId == selectedProvider.id) "Testing…" else "Test Connection")
                        }
                    }

                    if (testResult != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, if (testResult.success) SignalMint else ListeningCoral)
                        ) {
                            Text(
                                text = testResult.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (testResult.success) SignalMint else ListeningCoral,
                                modifier = Modifier.fillMaxWidth().padding(10.dp)
                            )
                        }
                    }
                }
            }
        }

        // 4. Account & Sign Out
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth().padding(16.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Signed-In Account", style = MaterialTheme.typography.titleMedium)
                        Text(userEmail.ifBlank { "Google Account" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(
                        onClick = onSignOut,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.height(48.dp).testTag("sign_out_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sign Out")
                    }
                }
            }
        }
    }
}
