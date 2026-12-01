package com.example.ui

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.accessibility.OverlayGuideMode
import com.example.accessibility.ScreenButtonNode
import com.example.accessibility.VoicePilotAccessibilityService
import com.example.data.AgentTask
import com.example.data.AgentTaskStatus
import com.example.data.AgentTaskStore
import com.example.data.VoicePilotPreferences
import com.example.data.VoicePilotSettings
import com.example.firebase.ByokProvider
import com.example.firebase.ProviderTestResult
import com.example.firebase.ScheduledMessageDoc
import com.example.firebase.UserPersonaProfile
import com.example.firebase.VaultNoteDoc
import com.example.firebase.VoiceMemoryItem
import com.example.firebase.VoicePilotAiBrain
import com.example.firebase.VoicePilotCloudRepository
import com.example.firebase.VoiceScript
import com.example.security.KeystoreCryptoManager
import com.example.security.PendingConfirmation
import com.example.security.SafetyLevel
import com.example.security.SafetyRunner
import com.example.service.AgentTaskNotifier
import com.example.service.FloatingVoiceOverlayService
import com.example.voice.AudiobookEngine
import com.example.voice.CommandExecutionOutcome
import com.example.voice.EnglishGrammarFixer
import com.example.voice.GrammarFixResult
import com.example.voice.HumDetectorEngine
import com.example.voice.LiveMessage
import com.example.voice.LiveVoiceSession
import com.example.voice.HumGesture
import com.example.voice.InAppScreenRegistry
import com.example.voice.LoadedAudiobook
import com.example.voice.OfflineTone
import com.example.voice.OfflineToneShifter
import com.example.voice.OwnerVoiceProfileEngine
import com.example.voice.ScrollDirection
import com.example.voice.SentenceMode
import com.example.voice.SharedSpeechRecognition
import com.example.voice.SpeechRecognitionController
import com.example.voice.SpeechUiState
import com.example.voice.VoiceCommand
import com.example.voice.VoiceCommandExecutor
import com.example.voice.VoiceCommandParser
import com.example.voice.VoiceVerificationResult
import com.example.voice.WakeWordListener
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "VoicePilotViewModel"

enum class VoicePilotTab(val routeKey: String) {
    SETUP("setup"),
    HUB("hub"),
    KEYBOARD_READER("keyboard"),
    MEMORY_VAULT("memory"),
    VOICE_LOCK("owner"),
    // v3 Phase 2 (#22/#23/#24): real sections for AI chat, translator, tasks.
    AI_CHAT("chat"),
    TRANSLATOR("translator"),
    TASKS("tasks")
}

data class ChatMessage(val role: String, val text: String)

enum class OrbFaceState(val label: String) {
    IDLE("Ready"),
    LISTENING("Listening"),
    THINKING("Thinking"),
    UNSURE("Needs Confirmation"),
    DONE("Done"),
    OFFLINE("Offline Mode"),
    PAUSED_BANKING("Banking Guard")
}

data class CommandHistoryEntry(
    val id: Long,
    val transcript: String,
    val outcome: CommandExecutionOutcome
)

data class VoicePilotUiState(
    val activeTab: VoicePilotTab = VoicePilotTab.SETUP,
    val permissions: PermissionSnapshot = PermissionSnapshot(),
    val orbFace: OrbFaceState = OrbFaceState.IDLE,
    val lastTranscript: String = "",
    val lastOutcome: CommandExecutionOutcome? = null,
    val lastModelUsed: String = "On-Device Ready",
    val lastSourceNote: String = "",
    val lastLatencyMs: Long = 0L,
    val commandHistory: List<CommandHistoryEntry> = emptyList(),
    val pendingConfirmation: PendingConfirmation? = null,
    val pendingSecondsLeft: Int = 0,
    val isVerifyingOwner: Boolean = false,
    val ownerVerifyAmplitude: Float = 0f,
    val isEnrollingSample: Boolean = false,
    val isHumListening: Boolean = false,
    val enrollmentMessage: String? = null,
    val lastVerification: VoiceVerificationResult? = null,
    val dictationDraft: String = "",
    val lastGrammarResult: GrammarFixResult? = null,
    val isPolishingWithAi: Boolean = false,
    val loadedBook: LoadedAudiobook = AudiobookEngine.defaultBook,
    val isRecordingScript: Boolean = false,
    val recordedScriptSteps: List<String> = emptyList(),
    val decryptedVaultTexts: Map<String, String> = emptyMap(),
    val savedByokProviders: Set<String> = emptySet(),
    val byokTestResults: Map<String, ProviderTestResult> = emptyMap(),
    val testingProviderId: String? = null,
    // v3 Final v4.0 — result of the "Test voice" button in Settings.
    val voiceTestMessage: String? = null,
    val doctorReport: String? = null,
    // v3 Phase 2: AI chat history, translator result, agent tasks.
    val chatMessages: List<ChatMessage> = emptyList(),
    val chatBusy: Boolean = false,
    val translationResult: String = "",
    val translationBusy: Boolean = false,
    val agentTasks: List<AgentTask> = emptyList(),
    val cloudStatusError: String? = null,
    val windowBrightness: Float? = null
)

class VoicePilotViewModel(
    private val appContext: Context,
    private val cloudRepo: VoicePilotCloudRepository,
    private val aiBrain: VoicePilotAiBrain,
    val currentUserId: String
) : ViewModel() {

    val preferences = VoicePilotPreferences(appContext)

    val settings: StateFlow<VoicePilotSettings> = preferences.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = VoicePilotSettings()
    )

    // Firestore reactive streams with two-tier CancellationException / FirebaseFirestoreException unwrapping
    val persona: StateFlow<UserPersonaProfile> = cloudRepo.observePersona(currentUserId)
        .catch { e ->
            handleFlowFailure("persona", e)
            emit(UserPersonaProfile(userId = currentUserId))
        }
        .let { flow ->
            kotlinx.coroutines.flow.flow {
                flow.collect { emit(it ?: UserPersonaProfile(userId = currentUserId)) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPersonaProfile(userId = currentUserId))

    val memories: StateFlow<List<VoiceMemoryItem>> = cloudRepo.observeMemories(currentUserId)
        .catch { e ->
            handleFlowFailure("memories", e)
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val scripts: StateFlow<List<VoiceScript>> = cloudRepo.observeScripts(currentUserId)
        .catch { e ->
            handleFlowFailure("scripts", e)
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val scheduledMessages: StateFlow<List<ScheduledMessageDoc>> = cloudRepo.observeScheduledMessages(currentUserId)
        .catch { e ->
            handleFlowFailure("scheduled messages", e)
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val vaultNotes: StateFlow<List<VaultNoteDoc>> = cloudRepo.observeVaultNotes(currentUserId)
        .catch { e ->
            handleFlowFailure("vault notes", e)
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val isFloatingRunning: StateFlow<Boolean> = FloatingVoiceOverlayService.isRunning
    val accessibilityConnected: StateFlow<Boolean> = VoicePilotAccessibilityService.isConnected
    val bankingPaused: StateFlow<Boolean> = VoicePilotAccessibilityService.bankingPaused
    val overlayGuideMode: StateFlow<OverlayGuideMode> = VoicePilotAccessibilityService.guideMode
    val visibleScreenButtons: StateFlow<List<ScreenButtonNode>> = VoicePilotAccessibilityService.visibleButtons

    private val _uiState = MutableStateFlow(VoicePilotUiState())
    val uiState: StateFlow<VoicePilotUiState> = _uiState.asStateFlow()

    private var activeDictationMode = false
    private var confirmationTickerJob: Job? = null

    private val agentTaskStore = AgentTaskStore(appContext)

    // v3 Phase 2 (#25–28): live voice loop. Persona comes from the cloud
    // profile when it is loaded, otherwise a plain profile.
    val liveSession: LiveVoiceSession by lazy {
        LiveVoiceSession(
            context = appContext,
            aiBrain = aiBrain,
            executor = VoiceCommandExecutor(appContext, preferences),
            preferences = preferences,
            scope = viewModelScope,
            personaProvider = { persona.value }
        )
    }
    val liveMessages: StateFlow<List<LiveMessage>> get() = liveSession.messages
    val isLiveConversation: StateFlow<Boolean> get() = liveSession.isLive

    private val wakeWordListener by lazy {
        WakeWordListener(appContext, preferences, viewModelScope) {
            // Wake word heard: start listening like a mic tap.
            toggleVoiceListening(false)
        }
    }

    val executor = VoiceCommandExecutor(
        context = appContext,
        preferences = preferences,
        onBrightnessChange = { level -> _uiState.value = _uiState.value.copy(windowBrightness = level) },
        onNavigateTab = { tabKey ->
            VoicePilotTab.entries.firstOrNull { it.routeKey == tabKey }?.let(::selectTab)
        }
    )

    // v3 fix #5: ONE shared recognizer for the whole app (see SharedSpeechRecognition).
    // This ViewModel is the foreground consumer — transcripts arrive here only while
    // the app is open; the floating orb service handles them when it is not.
    private val speechController: SpeechRecognitionController = SharedSpeechRecognition.get(appContext).also {
        SharedSpeechRecognition.foregroundTranscriptConsumer = { transcript ->
            if (activeDictationMode) {
                activeDictationMode = false
                applyDictationToSandbox(transcript)
            } else {
                processSpokenCommand(transcript)
            }
        }
        // v3 fix #5: 24/7 listening restarts after EVERY result AND every error.
        SharedSpeechRecognition.foregroundSessionEndHandler = {
            viewModelScope.launch {
                val s = preferences.getSnapshot()
                if (s.alwaysListeningEnabled && !speechController.state.value.isListening) {
                    delay(1000L)
                    if (!speechController.state.value.isListening) {
                        speechController.startListening(s.speechLanguageTag)
                    }
                }
            }
        }
    }

    val speechState: StateFlow<SpeechUiState> = speechController.state
    val isSpeaking: StateFlow<Boolean> = executor.isSpeaking
    val spokenWordRange: StateFlow<IntRange?> = executor.spokenWordRange
    val brightnessLevel: StateFlow<Float> = executor.brightnessLevel
    val volumePercent: StateFlow<Int> = executor.volumePercent
    val highlightedTargetId: StateFlow<String?> = InAppScreenRegistry.highlightedTargetId

    init {
        refreshPermissions()
        refreshSavedByokState()
        // v3 Phase 4 fix #56 — keep the AI brain on the model Rio picked in
        // the AI section, the moment he picks it.
        viewModelScope.launch {
            preferences.settingsFlow.collect { aiBrain.directModel = it.aiModel }
        }
        InAppScreenRegistry.setBookTextProvider { _uiState.value.loadedBook.currentChapter.text }

        // Observe banking pause & speech state to update expressive Orb Face
        viewModelScope.launch {
            bankingPaused.collect { paused ->
                if (paused) _uiState.value = _uiState.value.copy(orbFace = OrbFaceState.PAUSED_BANKING)
                else if (_uiState.value.orbFace == OrbFaceState.PAUSED_BANKING) {
                    _uiState.value = _uiState.value.copy(orbFace = OrbFaceState.IDLE)
                }
            }
        }
        viewModelScope.launch {
            speechState.collect { st ->
                // v3 fix #3: only change the orb face when the listening state
                // actually changes — never on every mic-level tick.
                val current = _uiState.value.orbFace
                if (st.isListening && current != OrbFaceState.LISTENING) {
                    _uiState.value = _uiState.value.copy(orbFace = OrbFaceState.LISTENING)
                } else if (!st.isListening && current == OrbFaceState.LISTENING) {
                    _uiState.value = _uiState.value.copy(orbFace = OrbFaceState.IDLE)
                }
            }
        }

        // Auto-purge expired Voice Vault notes & check due Scheduled WhatsApp messages
        viewModelScope.launch {
            vaultNotes.collect { list ->
                val now = System.currentTimeMillis()
                list.filter { it.expiresAtEpochMs in 1..now }.forEach { expired ->
                    cloudRepo.deleteVaultNote(expired.id)
                }
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(15_000L)
                val now = System.currentTimeMillis()
                val due = scheduledMessages.value.firstOrNull {
                    it.status == "scheduled" && it.scheduledForEpochMs in 1..now
                }
                if (due != null && _uiState.value.pendingConfirmation == null) {
                    val prompt = "Scheduled WhatsApp for ${due.recipientName} is ready: \"${due.messageText}\". Say Yes to open and send, or stay silent to cancel."
                    val pending = PendingConfirmation(
                        id = "sched_${due.id}",
                        title = "Scheduled WhatsApp Due",
                        readBackPrompt = prompt,
                        onConfirm = {
                            cloudRepo.markScheduledMessageStatus(due.id, "sent")
                            executor.launchWhatsAppConfirmed(due.recipientName, due.recipientPhone.ifBlank { null }, due.messageText)
                        }
                    )
                    setPendingConfirmation(pending)
                    if (settings.value.speakFeedbackEnabled) executor.speakAloud(prompt)
                }
            }
        }
    }

    private fun handleFlowFailure(label: String, e: Throwable) {
        val firestoreEx = generateSequence(e) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreEx == null && e is CancellationException) throw e
        Log.e(TAG, "Error observing $label", firestoreEx ?: e)
        _uiState.value = _uiState.value.copy(
            cloudStatusError = "Cloud sync paused for $label. On-device controls still work."
        )
    }

    fun refreshPermissions() {
        val snapshot = PermissionChecker.inspect(appContext)
        executor.refreshVolume()
        _uiState.value = _uiState.value.copy(permissions = snapshot)
    }

    fun selectTab(tab: VoicePilotTab) {
        _uiState.value = _uiState.value.copy(activeTab = tab)
    }

    fun toggleVoiceListening(forDictationSandbox: Boolean = false) {
        if (speechController.state.value.isListening) {
            speechController.stopListening()
            activeDictationMode = false
            _uiState.value = _uiState.value.copy(orbFace = OrbFaceState.IDLE)
            return
        }
        if (_uiState.value.isVerifyingOwner || _uiState.value.isEnrollingSample) return
        activeDictationMode = forDictationSandbox

        viewModelScope.launch {
            val currentSettings = preferences.getSnapshot()
            if (!forDictationSandbox && currentSettings.ownerLockEnabled && currentSettings.isOwnerEnrolled) {
                _uiState.value = _uiState.value.copy(
                    isVerifyingOwner = true,
                    ownerVerifyAmplitude = 0f,
                    orbFace = OrbFaceState.LISTENING
                )
                val capture = OwnerVoiceProfileEngine.captureVoiceprint(appContext, durationMs = 1500L) { amp ->
                    _uiState.value = _uiState.value.copy(ownerVerifyAmplitude = amp)
                }
                _uiState.value = _uiState.value.copy(isVerifyingOwner = false, ownerVerifyAmplitude = 0f)
                if (!capture.success) {
                    recordOutcome("", CommandExecutionOutcome(false, "Owner Voice Check", capture.errorMessage ?: "Could not hear voice."))
                    return@launch
                }
                val verification = OwnerVoiceProfileEngine.verifyVoiceprint(
                    ownerVector = currentSettings.ownerVoiceVector,
                    candidateVector = capture.featureVector,
                    estimatedPitchHz = capture.estimatedPitchHz,
                    threshold = currentSettings.ownerThreshold
                )
                _uiState.value = _uiState.value.copy(lastVerification = verification)
                if (!verification.isOwner) {
                    recordOutcome("", CommandExecutionOutcome(false, "Ignored — Not Owner", verification.message))
                    return@launch
                }
            }
            val langTag = if (forDictationSandbox) "en-US" else currentSettings.speechLanguageTag
            speechController.startListening(langTag)
        }
    }

    fun runTextCommand(rawCommand: String) {
        processSpokenCommand(rawCommand)
    }

    private fun processSpokenCommand(transcript: String) {
        viewModelScope.launch {
            val startMs = System.currentTimeMillis()
            val cleaned = transcript.trim()
            if (cleaned.isEmpty()) return@launch

            val parsed = VoiceCommandParser.parse(cleaned)

            // 1. Handle active 60-second Silence-Means-No confirmation first
            val activePending = _uiState.value.pendingConfirmation
            if (activePending != null && !activePending.isExpired() && parsed is VoiceCommand.ConfirmAnswer) {
                if (parsed.confirmed) confirmPendingAction() else cancelPendingAction()
                return@launch
            }

            // 2. If Do-It-Once script recording is active, capture step
            if (_uiState.value.isRecordingScript && parsed !is VoiceCommand.RunScript) {
                _uiState.value = _uiState.value.copy(
                    recordedScriptSteps = (_uiState.value.recordedScriptSteps + cleaned).take(25)
                )
            }

            val safetyLevel = runCatching { SafetyLevel.valueOf(persona.value.safetyLevel) }
                .getOrDefault(SafetyLevel.MEDIUM)

            // 3. Handle ViewModel-level stateful commands (Memory, Scripts, Audiobook, Tone, Doctor, Scheduled WA)
            val handledOutcome: CommandExecutionOutcome? = when (parsed) {
                is VoiceCommand.GoToChapter -> {
                    selectChapter(parsed.chapterNumber)
                    CommandExecutionOutcome(true, "Chapter ${parsed.chapterNumber}", "Switched to Chapter ${parsed.chapterNumber}.")
                }
                is VoiceCommand.ShiftTone -> {
                    shiftDraftTone(parsed.tone)
                    CommandExecutionOutcome(true, "${parsed.tone.label} Tone", "Shifted draft to ${parsed.tone.label} tone offline.")
                }
                is VoiceCommand.RememberFact -> {
                    val res = cloudRepo.addMemory(parsed.fact, category = "personal", status = "active")
                    if (res.isSuccess) CommandExecutionOutcome(true, "Remembered", "Saved: \"${parsed.fact}\".")
                    else CommandExecutionOutcome(false, "Memory Error", "Could not save right now.")
                }
                is VoiceCommand.RecallMemory -> {
                    val active = memories.value.filter { it.status == "active" }
                    val summary = if (active.isEmpty()) "I don't have any saved memories yet."
                    else "I remember: " + active.take(4).joinToString("; ") { it.fact }
                    CommandExecutionOutcome(true, "Your Memory", summary)
                }
                is VoiceCommand.ForgetFact -> {
                    val match = memories.value.firstOrNull { it.fact.contains(parsed.query, ignoreCase = true) }
                    if (match != null) {
                        cloudRepo.deleteMemory(match.id)
                        CommandExecutionOutcome(true, "Forgotten", "Removed \"${match.fact}\".")
                    } else {
                        CommandExecutionOutcome(false, "Not Found", "I couldn't find that memory.")
                    }
                }
                is VoiceCommand.RunScript -> {
                    val match = scripts.value.firstOrNull {
                        it.name.equals(parsed.scriptName, ignoreCase = true) ||
                            it.triggerPhrase.contains(parsed.scriptName.lowercase())
                    }
                    if (match != null) {
                        replayScriptOffline(match)
                        CommandExecutionOutcome(true, "Replaying ${match.name}", "Running ${match.steps.size} saved steps offline.")
                    } else {
                        CommandExecutionOutcome(false, "Script Not Found", "No script named \"${parsed.scriptName}\".")
                    }
                }
                is VoiceCommand.ScheduleWhatsApp -> {
                    val contact = settings.value.quickContacts.firstOrNull {
                        it.name.equals(parsed.recipient, ignoreCase = true)
                    }
                    val dueEpoch = System.currentTimeMillis() + parsed.delayMinutes * 60_000L
                    cloudRepo.addScheduledMessage(
                        recipientName = contact?.name ?: parsed.recipient,
                        recipientPhone = contact?.phoneNumber,
                        messageText = parsed.message,
                        scheduledForEpochMs = dueEpoch
                    )
                    CommandExecutionOutcome(
                        true,
                        "WhatsApp Scheduled",
                        "Scheduled for ${contact?.name ?: parsed.recipient} in ${parsed.delayMinutes} min (phone must be unlocked)."
                    )
                }
                is VoiceCommand.RunDoctor -> {
                    val report = runDoctorAudit()
                    CommandExecutionOutcome(true, "Doctor Check", report)
                }
                is VoiceCommand.WhySlowDiagnostics -> {
                    val warm = aiBrain.isPhoneWarm()
                    val online = aiBrain.isOnline()
                    val msg = "Last step took ${_uiState.value.lastLatencyMs} ms using ${_uiState.value.lastModelUsed}. " +
                        "Network is ${if (online) "online" else "offline"}; thermal status is ${if (warm) "warm (lite model)" else "cool"}."
                    CommandExecutionOutcome(true, "Diagnostics", msg)
                }
                is VoiceCommand.AskSource -> {
                    val src = _uiState.value.lastSourceNote.ifBlank { "That answer came from ${_uiState.value.lastModelUsed}." }
                    CommandExecutionOutcome(true, "Source", src)
                }
                is VoiceCommand.StartAgentTask -> {
                    startAgentTask(parsed.instruction)
                    CommandExecutionOutcome(true, "Task Started", "Working on: \"${parsed.instruction}\". I will tell you when it is done.")
                }
                is VoiceCommand.FamilyCheckIn -> {
                    cloudRepo.addMemory("Family check-in: I am okay.", category = "family_board", status = "active")
                    CommandExecutionOutcome(true, "Family Check-In", "Posted check-in to your Family Board.")
                }
                is VoiceCommand.ConfirmAnswer -> CommandExecutionOutcome(true, "No Pending Prompt", "Nothing waiting for confirmation.")
                else -> null
            }

            if (handledOutcome != null) {
                val ms = System.currentTimeMillis() - startMs
                _uiState.value = _uiState.value.copy(lastLatencyMs = ms, orbFace = if (handledOutcome.success) OrbFaceState.DONE else OrbFaceState.UNSURE)
                recordOutcome(cleaned, handledOutcome)
                if (settings.value.speakFeedbackEnabled && handledOutcome.spokenFeedback.isNotBlank()) {
                    executor.speakAloud(handledOutcome.spokenFeedback)
                }
                return@launch
            }

            // 4. Execute via VoiceCommandExecutor (Accessibility / System / WhatsApp confirmation / Intents)
            // v3 fix #1: command work runs off the main thread so a slow command
            // can never freeze the app ("VoicePilot isn't responding").
            val execOutcome = withContext(Dispatchers.Default) {
                executor.execute(parsed, rawTranscript = cleaned, safetyLevel = safetyLevel)
            }
            if (execOutcome.pendingConfirmation != null) {
                setPendingConfirmation(execOutcome.pendingConfirmation)
                recordOutcome(cleaned, execOutcome)
                return@launch
            }

            // 5. If open-ended speech, route through Firebase AI Logic (Gemini 3.5 / 3.8) + BYOK + Offline fallback
            if (execOutcome.needsAiFallback) {
                _uiState.value = _uiState.value.copy(orbFace = OrbFaceState.THINKING)
                val decision = withContext(Dispatchers.Default) {
                    aiBrain.askAssistant(
                        userSpeech = cleaned,
                        persona = persona.value,
                        memories = memories.value,
                        screenButtons = visibleScreenButtons.value.map { it.label },
                        offlineOnly = settings.value.offlineOnlyMode,
                        displayName = settings.value.userDisplayName.ifBlank { "Rio" }
                    )
                }
                val ms = System.currentTimeMillis() - startMs
                _uiState.value = _uiState.value.copy(
                    lastModelUsed = decision.modelUsed,
                    lastSourceNote = decision.sourceNote,
                    lastLatencyMs = ms,
                    orbFace = when {
                        decision.offlineFallback -> OrbFaceState.OFFLINE
                        decision.confidence < 0.75 -> OrbFaceState.UNSURE
                        else -> OrbFaceState.DONE
                    }
                )
                val aiOutcome = CommandExecutionOutcome(
                    success = !decision.offlineFallback,
                    title = decision.modelUsed,
                    detail = decision.reply,
                    spokenFeedback = decision.reply
                )
                recordOutcome(cleaned, aiOutcome)
                if (settings.value.speakFeedbackEnabled && decision.reply.isNotBlank()) {
                    executor.speakReply(decision.reply)
                }
                return@launch
            }

            val ms = System.currentTimeMillis() - startMs
            _uiState.value = _uiState.value.copy(
                lastModelUsed = "On-Device Engine",
                lastLatencyMs = ms,
                orbFace = if (execOutcome.success) OrbFaceState.DONE else OrbFaceState.UNSURE
            )
            recordOutcome(cleaned, execOutcome)

            if (InAppScreenRegistry.highlightedTargetId.value != null) {
                delay(900L)
                InAppScreenRegistry.clearHighlight()
            }
        }
    }

    private fun recordOutcome(transcript: String, outcome: CommandExecutionOutcome) {
        val entry = CommandHistoryEntry(System.currentTimeMillis(), transcript, outcome)
        _uiState.value = _uiState.value.copy(
            lastTranscript = transcript,
            lastOutcome = outcome,
            commandHistory = (listOf(entry) + _uiState.value.commandHistory).take(15)
        )
    }

    // --- 60-Second Silence-Means-No Confirmation ---

    private fun setPendingConfirmation(pending: PendingConfirmation) {
        confirmationTickerJob?.cancel()
        _uiState.value = _uiState.value.copy(
            pendingConfirmation = pending,
            pendingSecondsLeft = pending.remainingSeconds(),
            orbFace = OrbFaceState.UNSURE
        )
        confirmationTickerJob = viewModelScope.launch {
            while (isActive) {
                val left = pending.remainingSeconds()
                _uiState.value = _uiState.value.copy(pendingSecondsLeft = left)
                if (left <= 0) {
                    SafetyRunner.disarmMoneyGate()
                    _uiState.value = _uiState.value.copy(
                        pendingConfirmation = null,
                        pendingSecondsLeft = 0,
                        orbFace = OrbFaceState.IDLE
                    )
                    recordOutcome("timeout", CommandExecutionOutcome(false, "Cancelled (Silence)", "60 seconds passed. Action cancelled."))
                    break
                }
                delay(1000L)
            }
        }
    }

    fun confirmPendingAction() {
        val pending = _uiState.value.pendingConfirmation ?: return
        confirmationTickerJob?.cancel()
        _uiState.value = _uiState.value.copy(pendingConfirmation = null, pendingSecondsLeft = 0)
        viewModelScope.launch {
            if (pending.requiresMoneyGate) SafetyRunner.armMoneyGateFromYes()
            val msg = pending.onConfirm()
            _uiState.value = _uiState.value.copy(orbFace = OrbFaceState.DONE)
            recordOutcome("Yes", CommandExecutionOutcome(true, "Confirmed", msg))
            if (settings.value.speakFeedbackEnabled) executor.speakAloud(msg)
        }
    }

    fun cancelPendingAction() {
        confirmationTickerJob?.cancel()
        SafetyRunner.disarmMoneyGate()
        _uiState.value = _uiState.value.copy(
            pendingConfirmation = null,
            pendingSecondsLeft = 0,
            orbFace = OrbFaceState.IDLE
        )
        recordOutcome("No", CommandExecutionOutcome(false, "Cancelled", "Action cancelled."))
    }

    // --- Hum-to-Scroll ---

    fun startHumToScroll() {
        if (_uiState.value.isHumListening) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isHumListening = true, orbFace = OrbFaceState.LISTENING)
            val (gesture, pitch) = HumDetectorEngine.detectHum(appContext, durationMs = 1600L) { amp ->
                _uiState.value = _uiState.value.copy(ownerVerifyAmplitude = amp)
            }
            _uiState.value = _uiState.value.copy(isHumListening = false, ownerVerifyAmplitude = 0f)
            when (gesture) {
                HumGesture.LOW_HUM_SCROLL_DOWN -> {
                    val out = withContext(Dispatchers.Default) {
                        executor.execute(VoiceCommand.Scroll(ScrollDirection.DOWN), "go down")
                    }
                    recordOutcome("Low Hum (${pitch.toInt()} Hz)", out)
                }
                HumGesture.HIGH_HUM_SCROLL_UP -> {
                    val out = withContext(Dispatchers.Default) {
                        executor.execute(VoiceCommand.Scroll(ScrollDirection.UP), "go up")
                    }
                    recordOutcome("High Hum (${pitch.toInt()} Hz)", out)
                }
                HumGesture.NONE -> {
                    recordOutcome("Hum", CommandExecutionOutcome(false, "No Hum Heard", "Hold a steady hum to scroll."))
                }
            }
        }
    }

    // --- Keyboard Sandbox, Offline Tone Shifter & Gemini Polish ---

    private fun applyDictationToSandbox(rawTranscript: String) {
        viewModelScope.launch {
            val snap = preferences.getSnapshot()
            val mode = SentenceMode.fromId(snap.keyboardSentenceMode)
            val result = if (snap.grammarFixEnabled) {
                EnglishGrammarFixer.fix(rawTranscript, addEndingPunctuation = true, sentenceMode = mode)
            } else {
                GrammarFixResult(rawTranscript, rawTranscript, emptyList())
            }
            val current = _uiState.value.dictationDraft
            val nextDraft = if (current.isBlank()) result.fixed else "$current ${result.fixed}"
            _uiState.value = _uiState.value.copy(dictationDraft = nextDraft, lastGrammarResult = result)
        }
    }

    fun updateDictationDraft(text: String) {
        _uiState.value = _uiState.value.copy(dictationDraft = text)
    }

    fun runGrammarFixOnDraft() {
        val raw = _uiState.value.dictationDraft
        if (raw.isBlank()) return
        val mode = SentenceMode.fromId(settings.value.keyboardSentenceMode)
        val result = EnglishGrammarFixer.fix(raw, addEndingPunctuation = true, sentenceMode = mode)
        _uiState.value = _uiState.value.copy(dictationDraft = result.fixed, lastGrammarResult = result)
    }

    fun shiftDraftTone(tone: OfflineTone) {
        val raw = _uiState.value.dictationDraft.ifBlank { return }
        val shifted = OfflineToneShifter.shift(raw, tone)
        _uiState.value = _uiState.value.copy(
            dictationDraft = shifted,
            lastGrammarResult = GrammarFixResult(raw, shifted, listOf("Shifted offline to ${tone.label} tone"))
        )
    }

    fun polishDraftWithGemini() {
        val raw = _uiState.value.dictationDraft.ifBlank { return }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isPolishingWithAi = true)
            val (polished, engine) = withContext(Dispatchers.Default) {
                aiBrain.polishDictation(raw, tone = "clear and natural")
            }
            _uiState.value = _uiState.value.copy(
                isPolishingWithAi = false,
                dictationDraft = polished,
                lastModelUsed = engine,
                lastGrammarResult = GrammarFixResult(raw, polished, listOf("Polished by $engine"))
            )
        }
    }

    fun undoLastGrammarFixInSandbox() {
        val last = _uiState.value.lastGrammarResult ?: return
        val draft = _uiState.value.dictationDraft
        val updated = if (draft.endsWith(last.fixed)) draft.removeSuffix(last.fixed) + last.original else last.original
        _uiState.value = _uiState.value.copy(dictationDraft = updated, lastGrammarResult = null)
    }

    fun clearDictationDraft() {
        _uiState.value = _uiState.value.copy(dictationDraft = "", lastGrammarResult = null)
    }

    // --- Audiobook Engine (TXT + PDF + Chapters + Live Word Highlight) ---

    fun loadBookFromUri(uri: Uri) {
        viewModelScope.launch {
            val loaded = AudiobookEngine.loadFromUri(appContext, uri)
            if (loaded != null) {
                _uiState.value = _uiState.value.copy(loadedBook = loaded)
                InAppScreenRegistry.setBookTextProvider { _uiState.value.loadedBook.currentChapter.text }
            }
        }
    }

    fun selectChapter(chapterNumber: Int) {
        val book = _uiState.value.loadedBook
        val idx = (chapterNumber - 1).coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0))
        _uiState.value = _uiState.value.copy(loadedBook = book.copy(activeChapterIndex = idx))
        InAppScreenRegistry.setBookTextProvider { _uiState.value.loadedBook.currentChapter.text }
    }

    fun startBookReading() {
        val chapterText = _uiState.value.loadedBook.currentChapter.text
        executor.speakAloud(chapterText, trackBookRange = true)
    }

    fun stopReadingAloud() = executor.stopSpeaking()

    // --- Do-It-Once Scripts (Record & Zero-AI Offline Replay) ---

    fun startScriptRecording() {
        _uiState.value = _uiState.value.copy(isRecordingScript = true, recordedScriptSteps = emptyList())
    }

    fun stopAndSaveScript(name: String) {
        val steps = _uiState.value.recordedScriptSteps
        _uiState.value = _uiState.value.copy(isRecordingScript = false, recordedScriptSteps = emptyList())
        if (steps.isEmpty()) return
        viewModelScope.launch {
            cloudRepo.saveScript(name = name, triggerPhrase = name.lowercase(), steps = steps)
        }
    }

    fun cancelScriptRecording() {
        _uiState.value = _uiState.value.copy(isRecordingScript = false, recordedScriptSteps = emptyList())
    }

    fun replayScriptOffline(script: VoiceScript) {
        viewModelScope.launch {
            cloudRepo.incrementScriptRunCount(script.id)
            for (step in script.steps) {
                val cmd = VoiceCommandParser.parse(step)
                val out = withContext(Dispatchers.Default) {
                    executor.execute(cmd, rawTranscript = step)
                }
                recordOutcome("Script: $step", out)
                delay(650L)
            }
        }
    }

    fun deleteScript(scriptId: String) {
        viewModelScope.launch { cloudRepo.deleteScript(scriptId) }
    }

    // --- Persona, Memory, Family Board & Encrypted Voice Vault ---

    fun savePersonaProfile(
        soulText: String,
        userBioText: String,
        voiceCharacter: String,
        safetyLevel: String,
        trustedContactName: String,
        trustedContactPhone: String
    ) {
        viewModelScope.launch {
            val current = persona.value
            cloudRepo.savePersona(
                current.copy(
                    soulText = soulText,
                    userBioText = userBioText,
                    voiceCharacter = voiceCharacter,
                    safetyLevel = safetyLevel,
                    trustedContactName = trustedContactName,
                    trustedContactPhone = trustedContactPhone
                )
            )
        }
    }

    fun setSafetyLevel(level: SafetyLevel) {
        viewModelScope.launch {
            cloudRepo.savePersona(persona.value.copy(safetyLevel = level.name))
        }
    }

    fun addMemoryItem(fact: String, category: String = "personal", status: String = "active") {
        if (fact.isBlank()) return
        viewModelScope.launch { cloudRepo.addMemory(fact, category, status) }
    }

    fun approveMemory(id: String) {
        viewModelScope.launch { cloudRepo.approveMemory(id) }
    }

    fun deleteMemory(id: String) {
        viewModelScope.launch { cloudRepo.deleteMemory(id) }
    }

    fun cancelScheduledMessage(id: String) {
        viewModelScope.launch { cloudRepo.markScheduledMessageStatus(id, "cancelled") }
    }

    fun saveEncryptedVaultNote(title: String, secretPlaintext: String, ttlHours: Int) {
        if (secretPlaintext.isBlank()) return
        viewModelScope.launch {
            val enc = KeystoreCryptoManager.encrypt(secretPlaintext.trim())
            val expiresAt = if (ttlHours > 0) System.currentTimeMillis() + ttlHours * 3_600_000L else 0L
            cloudRepo.addVaultNote(title, enc.ciphertextB64, enc.ivB64, expiresAt)
        }
    }

    fun toggleDecryptVaultNote(note: VaultNoteDoc) {
        val currentMap = _uiState.value.decryptedVaultTexts.toMutableMap()
        if (currentMap.containsKey(note.id)) {
            currentMap.remove(note.id)
        } else {
            val plain = KeystoreCryptoManager.decrypt(note.ciphertextB64, note.ivB64)
                ?: "Encrypted on another device key."
            currentMap[note.id] = plain
        }
        _uiState.value = _uiState.value.copy(decryptedVaultTexts = currentMap)
    }

    fun deleteVaultNote(id: String) {
        viewModelScope.launch { cloudRepo.deleteVaultNote(id) }
    }

    // --- BYOK Encrypted Keys & Test Connection ---

    private fun refreshSavedByokState() {
        val saved = ByokProvider.entries
            .filter { it != ByokProvider.GEMINI_AI_LOGIC && KeystoreCryptoManager.hasProviderKey(appContext, it.id) }
            .map { it.id }
            .toSet()
        _uiState.value = _uiState.value.copy(savedByokProviders = saved)
    }

    // v3 Phase 2 fix #21: a saved key goes to the first free slot
    // (up to 10 per provider) instead of overwriting the only key.
    fun saveByokKey(provider: ByokProvider, rawKey: String) {
        if (rawKey.isBlank()) {
            KeystoreCryptoManager.saveProviderKey(appContext, provider.id, "")
        } else {
            KeystoreCryptoManager.addProviderKey(appContext, provider.id, rawKey)
        }
        refreshSavedByokState()
    }

    fun deleteByokKey(provider: ByokProvider, slot: Int) {
        KeystoreCryptoManager.deleteProviderKeyAt(appContext, provider.id, slot)
        refreshSavedByokState()
    }

    fun byokKeyCount(provider: ByokProvider): Int =
        KeystoreCryptoManager.loadProviderKeys(appContext, provider.id).size

    fun testProviderConnection(provider: ByokProvider) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(testingProviderId = provider.id)
            val result = withContext(Dispatchers.Default) {
                aiBrain.testProviderConnection(provider)
            }
            val updated = _uiState.value.byokTestResults.toMutableMap()
            updated[provider.id] = result
            _uiState.value = _uiState.value.copy(
                testingProviderId = null,
                byokTestResults = updated
            )
        }
    }

    // v3 Final v4.0 — "Test voice" in the Settings Voice card: speaks
    // one line and reports which voice answered (Gemini or phone).
    fun testGeminiVoice() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(voiceTestMessage = "Testing the Gemini voice…")
            val result = withContext(Dispatchers.IO) { executor.testVoice() }
            _uiState.value = _uiState.value.copy(voiceTestMessage = result)
        }
    }

    // --- Doctor Audit ---

    fun runDoctorAudit(): String {
        val p = PermissionChecker.inspect(appContext)
        val online = aiBrain.isOnline()
        val warm = aiBrain.isPhoneWarm()
        val report = buildString {
            append("Permissions: ${p.completedCount}/${p.totalCount}. ")
            append("Accessibility: ${if (p.accessibilityEnabled) "ON" else "OFF"}. ")
            append("Owner Lock: ${if (settings.value.ownerLockEnabled && settings.value.isOwnerEnrolled) "ON" else "OFF"}. ")
            append("Banking Guard: HARDLINE ON. ")
            append("Network: ${if (online) "Online (Gemini AI Logic ready)" else "Offline (On-device mode ready)"}. ")
            append("Thermal: ${if (warm) "Warm (Lite model)" else "Normal"}. ")
            // v3 fix #4: App Check uses the debug provider in debug builds. If AI
            // answers keep failing, the debug token printed in Logcat at first run
            // must be registered in the Firebase console (App Check → Apps →
            // debug token). That console step is done by Rio, not by code.
            append("App Check: debug provider — if Gemini says the token is invalid, register the debug token from Logcat in the Firebase console.")
        }
        _uiState.value = _uiState.value.copy(doctorReport = report)
        return report
    }

    // --- Owner Voice Enrollment & Verification ---

    fun recordOwnerEnrollmentSample() {
        if (_uiState.value.isEnrollingSample) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isEnrollingSample = true,
                enrollmentMessage = "Recording your voice… speak clearly.",
                ownerVerifyAmplitude = 0f
            )
            val capture = OwnerVoiceProfileEngine.captureVoiceprint(appContext, durationMs = 2600L) { amp ->
                _uiState.value = _uiState.value.copy(ownerVerifyAmplitude = amp)
            }
            if (!capture.success) {
                _uiState.value = _uiState.value.copy(
                    isEnrollingSample = false,
                    ownerVerifyAmplitude = 0f,
                    enrollmentMessage = capture.errorMessage ?: "Enrollment failed."
                )
                return@launch
            }
            val current = preferences.getSnapshot()
            val newCount = (current.ownerSampleCount + 1).coerceAtMost(3)
            val merged = OwnerVoiceProfileEngine.mergeEnrollmentVectors(
                current.ownerVoiceVector, current.ownerSampleCount, capture.featureVector
            )
            preferences.saveOwnerVoiceSample(merged, newCount)
            _uiState.value = _uiState.value.copy(
                isEnrollingSample = false,
                ownerVerifyAmplitude = 0f,
                enrollmentMessage = if (newCount >= 3) "Voice Lock active! Only your voice triggers VoicePilot."
                else "Sample $newCount of 3 saved. Record the next phrase."
            )
        }
    }

    fun testOwnerVoiceVerification() {
        if (_uiState.value.isVerifyingOwner || _uiState.value.isEnrollingSample) return
        viewModelScope.launch {
            val current = preferences.getSnapshot()
            if (!current.isOwnerEnrolled) {
                _uiState.value = _uiState.value.copy(enrollmentMessage = "Record all 3 samples first.")
                return@launch
            }
            _uiState.value = _uiState.value.copy(
                isVerifyingOwner = true,
                enrollmentMessage = "Listening for 2 seconds to verify…",
                ownerVerifyAmplitude = 0f
            )
            val capture = OwnerVoiceProfileEngine.captureVoiceprint(appContext, durationMs = 2000L) { amp ->
                _uiState.value = _uiState.value.copy(ownerVerifyAmplitude = amp)
            }
            if (!capture.success) {
                _uiState.value = _uiState.value.copy(isVerifyingOwner = false, enrollmentMessage = capture.errorMessage)
                return@launch
            }
            val result = OwnerVoiceProfileEngine.verifyVoiceprint(
                current.ownerVoiceVector, capture.featureVector, capture.estimatedPitchHz, current.ownerThreshold
            )
            _uiState.value = _uiState.value.copy(
                isVerifyingOwner = false,
                ownerVerifyAmplitude = 0f,
                lastVerification = result,
                enrollmentMessage = result.message
            )
        }
    }

    fun resetOwnerVoiceProfile() {
        viewModelScope.launch {
            preferences.clearOwnerVoiceProfile()
            _uiState.value = _uiState.value.copy(
                lastVerification = null,
                enrollmentMessage = "Owner voiceprint cleared."
            )
        }
    }

    // --- Preference Toggles ---
    fun setOwnerLockEnabled(enabled: Boolean) { viewModelScope.launch { preferences.setOwnerLockEnabled(enabled) } }
    fun setOwnerThreshold(threshold: Float) { viewModelScope.launch { preferences.setOwnerThreshold(threshold) } }
    fun setGrammarFixEnabled(enabled: Boolean) { viewModelScope.launch { preferences.setGrammarFixEnabled(enabled) } }
    fun setSpeakFeedbackEnabled(enabled: Boolean) { viewModelScope.launch { preferences.setSpeakFeedbackEnabled(enabled) } }
    fun setAlwaysListeningEnabled(enabled: Boolean) { viewModelScope.launch { preferences.setAlwaysListeningEnabled(enabled) } }
    // v3 fix #37 — floating mic-only voice typing switch.
    fun setVoiceTypingMicEnabled(enabled: Boolean) { viewModelScope.launch { preferences.setVoiceTypingMicEnabled(enabled) } }
    fun setDrivingModeEnabled(enabled: Boolean) { viewModelScope.launch { preferences.setDrivingModeEnabled(enabled) } }
    fun setOfflineOnlyMode(enabled: Boolean) { viewModelScope.launch { preferences.setOfflineOnlyMode(enabled) } }
    fun setSpeechRate(rate: Float) { viewModelScope.launch { preferences.setSpeechRate(rate) } }
    fun setSpeechLanguageTag(tag: String) { viewModelScope.launch { preferences.setSpeechLanguageTag(tag) } }
    fun setKeyboardTheme(themeId: String) { viewModelScope.launch { preferences.setKeyboardTheme(themeId) } }
    fun setKeyboardSentenceMode(modeId: String) { viewModelScope.launch { preferences.setKeyboardSentenceMode(modeId) } }
    fun setKeyboardHapticsEnabled(enabled: Boolean) { viewModelScope.launch { preferences.setKeyboardHapticsEnabled(enabled) } }
    fun setAutoTranslateEnabled(enabled: Boolean) { viewModelScope.launch { preferences.setAutoTranslateEnabled(enabled) } }
    fun addReminder(title: String, timeLabel: String) { viewModelScope.launch { preferences.addReminder(title, timeLabel) } }
    fun toggleReminder(id: String) { viewModelScope.launch { preferences.toggleReminder(id) } }
    fun deleteReminder(id: String) { viewModelScope.launch { preferences.deleteReminder(id) } }
    fun addQuickContact(name: String, phone: String) { viewModelScope.launch { preferences.addQuickContact(name, phone) } }
    fun deleteQuickContact(id: String) { viewModelScope.launch { preferences.deleteQuickContact(id) } }

    // --- v3 Phase 2: AI Chat (#22) ---
    fun sendChatMessage(text: String) {
        val clean = text.trim()
        if (clean.isBlank() || _uiState.value.chatBusy) return
        _uiState.value = _uiState.value.copy(
            chatMessages = _uiState.value.chatMessages + ChatMessage("user", clean),
            chatBusy = true
        )
        viewModelScope.launch {
            val settings = preferences.getSnapshot()
            val history = _uiState.value.chatMessages
                .filter { it.role != "system" }
                .map { it.role to it.text }
            val reply = withContext(Dispatchers.Default) {
                aiBrain.askChat(
                    history = history,
                    userMessage = clean,
                    persona = persona.value,
                    displayName = settings.userDisplayName,
                    offlineOnly = settings.offlineOnlyMode
                )
            }
            _uiState.value = _uiState.value.copy(
                chatMessages = _uiState.value.chatMessages + ChatMessage("ai", reply),
                chatBusy = false
            )
            // v3 Phase 4 fix #39 — AI Chat is TEXT ONLY by default. It speaks
            // only when Rio turns chat voice on (speaker button / "speak it").
            if (settings.chatVoiceEnabled) {
                executor.speakReply(reply, force = true)
            }
        }
    }

    fun speakChatReply(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch { executor.speakReply(text, force = true) }
    }

    // v3 Phase 4 fix #39 — one "Stop" that actually stops everything at
    // once: the AI voice, the phone voice, and the live conversation.
    fun stopSpeakingNow() {
        executor.stopSpeaking()
        runCatching { liveSession.stop() }
        _uiState.value = _uiState.value.copy(orbFace = OrbFaceState.IDLE)
    }

    // v3 Phase 4 fix #50 — ask Gemini about a picture: what is inside it.
    // The picture arrives as base64 from the AI section's picker.
    fun askAboutImage(base64Image: String, mimeType: String, question: String) {
        if (base64Image.isBlank() || _uiState.value.chatBusy) return
        val q = question.trim().ifBlank { "What is in this picture?" }
        _uiState.value = _uiState.value.copy(
            chatMessages = _uiState.value.chatMessages + ChatMessage("user", "Picture: $q"),
            chatBusy = true
        )
        viewModelScope.launch {
            val settings = preferences.getSnapshot()
            val reply = withContext(Dispatchers.Default) {
                aiBrain.askAboutImage(base64Image, mimeType, q)
            }
            _uiState.value = _uiState.value.copy(
                chatMessages = _uiState.value.chatMessages + ChatMessage("ai", reply),
                chatBusy = false
            )
            if (settings.chatVoiceEnabled) {
                executor.speakReply(reply, force = true)
            }
        }
    }

    // v3 Phase 4 fix #56: the model picked in the AI text section.

    fun clearChat() {
        _uiState.value = _uiState.value.copy(chatMessages = emptyList())
    }

    // --- v3 Phase 2: Translator (#23) ---
    fun translateNow(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        _uiState.value = _uiState.value.copy(translationBusy = true, translationResult = "")
        viewModelScope.launch {
            val settings = preferences.getSnapshot()
            val result = withContext(Dispatchers.Default) {
                aiBrain.translateText(clean, settings.translateFrom, settings.translateTo)
            }
            _uiState.value = _uiState.value.copy(translationResult = result, translationBusy = false)
            if (settings.speakFeedbackEnabled && result.isNotBlank()) {
                executor.speakReply(result)
            }
        }
    }

    // --- v3 Phase 2: Agent tasks (#24) ---
    fun startAgentTask(instruction: String) {
        val clean = instruction.trim()
        if (clean.isBlank()) return
        val task = AgentTask(
            id = System.currentTimeMillis().toString(),
            instruction = clean,
            status = AgentTaskStatus.RUNNING,
            result = "",
            createdAt = System.currentTimeMillis()
        )
        agentTaskStore.save(task)
        refreshAgentTasks()
        viewModelScope.launch {
            val done = withContext(Dispatchers.Default) {
                runAgentTask(clean)
            }
            agentTaskStore.save(task.copy(status = done.first, result = done.second, finishedAt = System.currentTimeMillis()))
            refreshAgentTasks()
            if (done.first == AgentTaskStatus.DONE) {
                AgentTaskNotifier.notifyTaskDone(appContext, clean, done.second)
            }
        }
    }

    private suspend fun runAgentTask(instruction: String): Pair<AgentTaskStatus, String> {
        return try {
            // The agent only FINDS things — it never buys anything.
            // It opens the search (Chrome, or Facebook for group searches)
            // and asks the brain for a short summary of what to look for.
            val isFacebook = instruction.contains("facebook", ignoreCase = true) ||
                instruction.contains("group", ignoreCase = true)
            val outcome = if (isFacebook) {
                executor.execute(VoiceCommand.SearchFacebook(instruction), rawTranscript = instruction)
            } else {
                executor.execute(VoiceCommand.SearchChrome(instruction), rawTranscript = instruction)
            }
            val note = aiBrain.askAssistant(
                userSpeech = "I am looking for: $instruction. In one short sentence, tell me what a good result looks like.",
                persona = persona.value,
                memories = memories.value,
                screenButtons = emptyList(),
                offlineOnly = settings.value.offlineOnlyMode
            ).reply
            AgentTaskStatus.DONE to
                "Search opened (${if (isFacebook) "Facebook" else "Chrome"}): ${outcome.detail} $note Results are on your screen — check them, and buying is always your decision."
        } catch (e: Exception) {
            AgentTaskStatus.FAILED to "The task could not finish: ${e.localizedMessage ?: "unknown error"}. Try again when you are online."
        }
    }

    fun refreshAgentTasks() {
        _uiState.value = _uiState.value.copy(agentTasks = agentTaskStore.list())
    }

    fun deleteAgentTask(id: String) {
        agentTaskStore.delete(id)
        refreshAgentTasks()
    }

    // --- v3 Phase 2: Live voice loop (#25–28) ---
    fun startLiveConversation() {
        liveSession.start()
    }

    fun stopLiveConversation() {
        liveSession.stop()
    }

    fun interruptLiveConversation() {
        liveSession.interrupt()
    }

    fun sendLiveText(text: String) {
        liveSession.sendText(text)
    }

    // --- v3 Phase 2: Wake word (#18) + AI voice / cloud mode (#15/#29) ---
    fun setAiVoiceEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setAiVoiceEnabled(enabled) }
    }

    // v3 Phase 4 (#56): the model picked in the AI text section.
    fun setAiModel(model: String) {
        viewModelScope.launch { preferences.setAiModel(model) }
    }

    // v3 Phase 4 (#39): AI Chat speaks only when Rio asks it to.
    fun setChatVoiceEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setChatVoiceEnabled(enabled) }
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setWakeWordEnabled(enabled)
            if (enabled) {
                wakeWordListener.updatePhrase(preferences.getSnapshot().wakeWordPhrase)
                wakeWordListener.start()
            } else {
                wakeWordListener.stop()
            }
        }
    }

    fun setCloudMode(mode: String) {
        viewModelScope.launch { preferences.setCloudMode(mode) }
    }

    fun setUserDisplayName(name: String) {
        viewModelScope.launch { preferences.setUserDisplayName(name) }
    }

    fun setTranslateLanguages(fromTag: String, toTag: String) {
        viewModelScope.launch { preferences.setTranslateLanguages(fromTag, toTag) }
    }

    override fun onCleared() {
        super.onCleared()
        confirmationTickerJob?.cancel()
        // Unregister from the shared recognizer — never destroy it here, the
        // floating orb service may still be using it (v3 fix #5).
        SharedSpeechRecognition.foregroundTranscriptConsumer = null
        SharedSpeechRecognition.foregroundSessionEndHandler = null
        runCatching { liveSession.stop() }
        runCatching { wakeWordListener.stop() }
        executor.shutdown()
    }
}
