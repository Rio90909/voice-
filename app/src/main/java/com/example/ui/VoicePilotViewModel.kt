package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.VoicePilotPreferences
import com.example.data.VoicePilotSettings
import com.example.service.FloatingVoiceOverlayService
import com.example.voice.CommandExecutionOutcome
import com.example.voice.EnglishGrammarFixer
import com.example.voice.GrammarFixResult
import com.example.voice.InAppScreenRegistry
import com.example.voice.OwnerVoiceProfileEngine
import com.example.voice.SpeechRecognitionController
import com.example.voice.SpeechUiState
import com.example.voice.VoiceCommandExecutor
import com.example.voice.VoiceCommandParser
import com.example.voice.VoiceVerificationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class VoicePilotTab(val routeKey: String) {
    SETUP("setup"),
    HUB("hub"),
    KEYBOARD_READER("keyboard"),
    VOICE_LOCK("owner")
}

data class CommandHistoryEntry(
    val id: Long,
    val transcript: String,
    val outcome: CommandExecutionOutcome
)

data class VoicePilotUiState(
    val activeTab: VoicePilotTab = VoicePilotTab.SETUP,
    val permissions: PermissionSnapshot = PermissionSnapshot(),
    val lastTranscript: String = "",
    val lastOutcome: CommandExecutionOutcome? = null,
    val commandHistory: List<CommandHistoryEntry> = emptyList(),
    val isVerifyingOwner: Boolean = false,
    val ownerVerifyAmplitude: Float = 0f,
    val isEnrollingSample: Boolean = false,
    val enrollmentMessage: String? = null,
    val lastVerification: VoiceVerificationResult? = null,
    val dictationDraft: String = "",
    val lastGrammarResult: GrammarFixResult? = null,
    val bookTitle: String = "The Adventures of Sherlock Holmes — Chapter I",
    val bookContent: String = DEFAULT_SAMPLE_BOOK,
    val windowBrightness: Float? = null
) {
    companion object {
        val DEFAULT_SAMPLE_BOOK = """
            To Sherlock Holmes she is always the woman. I have seldom heard him mention her under any other name. In his eyes she eclipses and predominates the whole of her sex.
            
            One night — it was on the twentieth of March, 1888 — I was returning from a journey to a patient, when my way led me through Baker Street. As I passed the well-remembered door, I was seized with a keen desire to see Holmes again, and to know how he was employing his extraordinary powers.
            
            His rooms were brilliantly lit, and even as I looked up, I saw his tall, spare figure pass twice in a dark silhouette against the blind. Say "read book" to listen aloud, or "stop reading" at any time.
        """.trimIndent()
    }
}

class VoicePilotViewModel(application: Application) : AndroidViewModel(application) {

    val preferences = VoicePilotPreferences(application.applicationContext)

    val settings: StateFlow<VoicePilotSettings> = preferences.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = VoicePilotSettings()
    )

    val isFloatingRunning: StateFlow<Boolean> = FloatingVoiceOverlayService.isRunning

    private val _uiState = MutableStateFlow(VoicePilotUiState())
    val uiState: StateFlow<VoicePilotUiState> = _uiState.asStateFlow()

    private var activeDictationMode = false

    val executor = VoiceCommandExecutor(
        context = application.applicationContext,
        preferences = preferences,
        onBrightnessChange = { level ->
            _uiState.value = _uiState.value.copy(windowBrightness = level)
        },
        onNavigateTab = { tabKey ->
            val target = VoicePilotTab.entries.firstOrNull { it.routeKey == tabKey }
            if (target != null) {
                selectTab(target)
            }
        }
    )

    private val speechController = SpeechRecognitionController(application.applicationContext) { transcript ->
        if (activeDictationMode) {
            activeDictationMode = false
            applyDictationToSandbox(transcript)
        } else {
            processSpokenCommand(transcript)
        }
    }

    val speechState: StateFlow<SpeechUiState> = speechController.state
    val isSpeaking: StateFlow<Boolean> = executor.isSpeaking
    val brightnessLevel: StateFlow<Float> = executor.brightnessLevel
    val volumePercent: StateFlow<Int> = executor.volumePercent
    val highlightedTargetId: StateFlow<String?> = InAppScreenRegistry.highlightedTargetId

    init {
        refreshPermissions()
        InAppScreenRegistry.setBookTextProvider { _uiState.value.bookContent }
    }

    fun refreshPermissions() {
        val snapshot = PermissionChecker.inspect(getApplication())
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
            return
        }
        if (_uiState.value.isVerifyingOwner || _uiState.value.isEnrollingSample) return

        activeDictationMode = forDictationSandbox

        viewModelScope.launch {
            val currentSettings = preferences.getSnapshot()
            if (!forDictationSandbox && currentSettings.ownerLockEnabled && currentSettings.isOwnerEnrolled) {
                _uiState.value = _uiState.value.copy(
                    isVerifyingOwner = true,
                    ownerVerifyAmplitude = 0f
                )
                val capture = OwnerVoiceProfileEngine.captureVoiceprint(
                    context = getApplication(),
                    durationMs = 1600L,
                    onAmplitude = { amp ->
                        _uiState.value = _uiState.value.copy(ownerVerifyAmplitude = amp)
                    }
                )
                _uiState.value = _uiState.value.copy(
                    isVerifyingOwner = false,
                    ownerVerifyAmplitude = 0f
                )

                if (!capture.success) {
                    _uiState.value = _uiState.value.copy(
                        lastOutcome = CommandExecutionOutcome(
                            success = false,
                            title = "Owner Voice Check",
                            detail = capture.errorMessage ?: "Could not hear speech to verify owner voice."
                        )
                    )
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
                    _uiState.value = _uiState.value.copy(
                        lastOutcome = CommandExecutionOutcome(
                            success = false,
                            title = "Ignored — Not Owner",
                            detail = verification.message
                        )
                    )
                    return@launch
                }
            }

            speechController.startListening()
        }
    }

    fun runTextCommand(rawCommand: String) {
        processSpokenCommand(rawCommand)
    }

    private fun processSpokenCommand(transcript: String) {
        viewModelScope.launch {
            val currentSettings = preferences.getSnapshot()
            val cleaned = transcript.trim()

            // Optional passphrase check if owner enabled lock + set passphrase and invoked via text/command
            val command = VoiceCommandParser.parse(cleaned)
            val outcome = executor.execute(command)

            val entry = CommandHistoryEntry(
                id = System.currentTimeMillis(),
                transcript = cleaned,
                outcome = outcome
            )
            _uiState.value = _uiState.value.copy(
                lastTranscript = cleaned,
                lastOutcome = outcome,
                commandHistory = (listOf(entry) + _uiState.value.commandHistory).take(12)
            )

            // Clear visual tap highlight after brief pulse
            if (InAppScreenRegistry.highlightedTargetId.value != null) {
                delay(900L)
                InAppScreenRegistry.clearHighlight()
            }
        }
    }

    private fun applyDictationToSandbox(rawTranscript: String) {
        viewModelScope.launch {
            val fixEnabled = preferences.getSnapshot().grammarFixEnabled
            val result = if (fixEnabled) {
                EnglishGrammarFixer.fix(rawTranscript, addEndingPunctuation = true)
            } else {
                GrammarFixResult(rawTranscript, rawTranscript, emptyList())
            }
            val current = _uiState.value.dictationDraft
            val nextDraft = if (current.isBlank()) result.fixed else "$current ${result.fixed}"
            _uiState.value = _uiState.value.copy(
                dictationDraft = nextDraft,
                lastGrammarResult = result
            )
        }
    }

    fun updateDictationDraft(text: String) {
        _uiState.value = _uiState.value.copy(dictationDraft = text)
    }

    fun runGrammarFixOnDraft() {
        val raw = _uiState.value.dictationDraft
        if (raw.isBlank()) return
        val result = EnglishGrammarFixer.fix(raw, addEndingPunctuation = true)
        _uiState.value = _uiState.value.copy(
            dictationDraft = result.fixed,
            lastGrammarResult = result
        )
    }

    fun undoLastGrammarFixInSandbox() {
        val last = _uiState.value.lastGrammarResult ?: return
        val draft = _uiState.value.dictationDraft
        val updated = if (draft.endsWith(last.fixed)) {
            draft.removeSuffix(last.fixed) + last.original
        } else {
            last.original
        }
        _uiState.value = _uiState.value.copy(dictationDraft = updated, lastGrammarResult = null)
    }

    fun clearDictationDraft() {
        _uiState.value = _uiState.value.copy(dictationDraft = "", lastGrammarResult = null)
    }

    fun loadBookFromUri(uri: Uri) {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                try {
                    val resolver = getApplication<Application>().contentResolver
                    resolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                        reader.readText().take(18000)
                    }
                } catch (_: Exception) {
                    null
                }
            }
            if (!loaded.isNullOrBlank()) {
                val title = uri.lastPathSegment?.substringAfterLast('/') ?: "Loaded Book"
                _uiState.value = _uiState.value.copy(
                    bookTitle = title,
                    bookContent = loaded
                )
            }
        }
    }

    fun startBookReading() {
        executor.speakAloud(_uiState.value.bookContent)
    }

    fun stopReadingAloud() {
        executor.stopSpeaking()
    }

    fun recordOwnerEnrollmentSample() {
        if (_uiState.value.isEnrollingSample) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isEnrollingSample = true,
                enrollmentMessage = "Recording your voice… speak the English phrase clearly.",
                ownerVerifyAmplitude = 0f
            )
            val capture = OwnerVoiceProfileEngine.captureVoiceprint(
                context = getApplication(),
                durationMs = 2700L,
                onAmplitude = { amp ->
                    _uiState.value = _uiState.value.copy(ownerVerifyAmplitude = amp)
                }
            )
            if (!capture.success) {
                _uiState.value = _uiState.value.copy(
                    isEnrollingSample = false,
                    ownerVerifyAmplitude = 0f,
                    enrollmentMessage = capture.errorMessage ?: "Enrollment sample failed."
                )
                return@launch
            }

            val current = preferences.getSnapshot()
            val newCount = (current.ownerSampleCount + 1).coerceAtMost(3)
            val merged = OwnerVoiceProfileEngine.mergeEnrollmentVectors(
                existingVector = current.ownerVoiceVector,
                existingCount = current.ownerSampleCount,
                newVector = capture.featureVector
            )
            preferences.saveOwnerVoiceSample(merged, newCount)

            val pitchNote = if (capture.estimatedPitchHz > 0f) {
                " (${capture.estimatedPitchHz.toInt()} Hz pitch captured)"
            } else ""

            _uiState.value = _uiState.value.copy(
                isEnrollingSample = false,
                ownerVerifyAmplitude = 0f,
                enrollmentMessage = if (newCount >= 3) {
                    "Owner voice profile complete! Voice Lock is now active$pitchNote."
                } else {
                    "Sample $newCount of 3 saved$pitchNote. Record the next phrase."
                }
            )
        }
    }

    fun testOwnerVoiceVerification() {
        if (_uiState.value.isVerifyingOwner || _uiState.value.isEnrollingSample) return
        viewModelScope.launch {
            val current = preferences.getSnapshot()
            if (!current.isOwnerEnrolled) {
                _uiState.value = _uiState.value.copy(
                    enrollmentMessage = "Record all 3 enrollment phrases first to test voice verification."
                )
                return@launch
            }

            _uiState.value = _uiState.value.copy(
                isVerifyingOwner = true,
                enrollmentMessage = "Listening for 2.2 seconds to verify speaker…",
                ownerVerifyAmplitude = 0f
            )
            val capture = OwnerVoiceProfileEngine.captureVoiceprint(
                context = getApplication(),
                durationMs = 2200L,
                onAmplitude = { amp ->
                    _uiState.value = _uiState.value.copy(ownerVerifyAmplitude = amp)
                }
            )
            if (!capture.success) {
                _uiState.value = _uiState.value.copy(
                    isVerifyingOwner = false,
                    ownerVerifyAmplitude = 0f,
                    enrollmentMessage = capture.errorMessage
                )
                return@launch
            }

            val result = OwnerVoiceProfileEngine.verifyVoiceprint(
                ownerVector = current.ownerVoiceVector,
                candidateVector = capture.featureVector,
                estimatedPitchHz = capture.estimatedPitchHz,
                threshold = current.ownerThreshold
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
                enrollmentMessage = "Owner voiceprint cleared. Record 3 phrases to enroll again."
            )
        }
    }

    fun setOwnerLockEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setOwnerLockEnabled(enabled) }
    }

    fun setOwnerThreshold(threshold: Float) {
        viewModelScope.launch { preferences.setOwnerThreshold(threshold) }
    }

    fun setGrammarFixEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setGrammarFixEnabled(enabled) }
    }

    fun setSpeakFeedbackEnabled(enabled: Boolean) {
        viewModelScope.launch { preferences.setSpeakFeedbackEnabled(enabled) }
    }

    fun setSpeechRate(rate: Float) {
        viewModelScope.launch { preferences.setSpeechRate(rate) }
    }

    fun addReminder(title: String, timeLabel: String) {
        viewModelScope.launch { preferences.addReminder(title, timeLabel) }
    }

    fun toggleReminder(id: String) {
        viewModelScope.launch { preferences.toggleReminder(id) }
    }

    fun deleteReminder(id: String) {
        viewModelScope.launch { preferences.deleteReminder(id) }
    }

    fun addQuickContact(name: String, phone: String) {
        viewModelScope.launch { preferences.addQuickContact(name, phone) }
    }

    fun deleteQuickContact(id: String) {
        viewModelScope.launch { preferences.deleteQuickContact(id) }
    }

    override fun onCleared() {
        super.onCleared()
        speechController.destroy()
        executor.shutdown()
    }
}
