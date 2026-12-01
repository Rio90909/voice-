package com.example

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.firebase.ByokProvider
import com.example.firebase.ScheduledMessageDoc
import com.example.firebase.UserPersonaProfile
import com.example.firebase.VaultNoteDoc
import com.example.firebase.VoiceMemoryItem
import com.example.firebase.VoicePilotAiBrain
import com.example.firebase.VoicePilotCloudRepository
import com.example.firebase.VoiceScript
import com.example.firebase.configureAppCheck
import com.example.service.FloatingVoiceOverlayService
import com.example.voice.SharedSpeechRecognition
import com.example.ui.VoicePilotTab
import com.example.ui.VoicePilotViewModel
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.authStateFlow
import com.example.ui.auth.signOutUser
import com.example.ui.screens.AgentTasksScreen
import com.example.ui.screens.AiChatScreen
import com.example.ui.screens.KeyboardReaderScreen
import com.example.ui.screens.TranslatorScreen
import com.example.ui.screens.LiveVoiceFeedbackBanner
import com.example.ui.screens.MemoryVaultScreen
import com.example.ui.screens.SetupHomeScreen
import com.example.ui.screens.VoiceHubScreen
import com.example.ui.screens.VoiceLockScreen
import com.example.ui.screens.VoicePulseOrbButton
import com.example.ui.theme.VoicePilotTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onResume() {
        super.onResume()
        // v3 fix #5/#9: the shared recognizer routes transcripts to the app
        // while it is open, and the floating orb hides while the app is open.
        SharedSpeechRecognition.setAppForeground(true)
    }

    override fun onPause() {
        // The app is no longer in front — the orb takes over listening.
        SharedSpeechRecognition.setAppForeground(false)
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // v3 Phase 2 fix #14: crash guard — log any uncaught crash, then
        // let Android handle it as before. Never silently swallow a crash.
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            android.util.Log.e("VoicePilotCrash", "Uncaught in " + thread.name, error)
            defaultHandler?.uncaughtException(thread, error)
        }
        // CRITICAL: Configure Firebase App Check FIRST before any UI, ViewModel, or Firebase call
        configureAppCheck(this, intent)
        enableEdgeToEdge()

        setContent {
            VoicePilotTheme {
                VoicePilotRoot(
                    onApplyWindowBrightness = { level ->
                        val params = window.attributes
                        params.screenBrightness = level.coerceIn(0.08f, 1.0f)
                        window.attributes = params
                    }
                )
            }
        }
    }
}

@Composable
private fun VoicePilotRoot(
    onApplyWindowBrightness: (Float) -> Unit
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val currentUser by remember { authStateFlow() }
        .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    val user = currentUser
    if (user == null) {
        AuthScreen()
    } else {
        key(user.uid) {
            val cloudRepo = remember(appContext) { VoicePilotCloudRepository(appContext) }
            val aiBrain = remember(appContext) { VoicePilotAiBrain(appContext) }
            val vm: VoicePilotViewModel = viewModel(
                key = user.uid,
                factory = viewModelFactory {
                    initializer {
                        VoicePilotViewModel(
                            appContext = appContext,
                            cloudRepo = cloudRepo,
                            aiBrain = aiBrain,
                            currentUserId = user.uid
                        )
                    }
                }
            )
            VoicePilotAuthenticatedApp(
                viewModel = vm,
                userEmail = user.email.orEmpty(),
                onApplyWindowBrightness = onApplyWindowBrightness
            )
        }
    }
}

private data class NavItemSpec(
    val tab: VoicePilotTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

@Composable
private fun VoicePilotAuthenticatedApp(
    viewModel: VoicePilotViewModel,
    userEmail: String,
    onApplyWindowBrightness: (Float) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    // v3 fix #7: home screen first, cloud second. The Firestore listeners for
    // persona / memories / scripts / scheduled messages / vault notes only
    // start ~1.2 s after the home screen appears, so the app opens fast —
    // the home UI draws before any cloud work begins. The home tab does not
    // use any of these; they populate if Rio opens Memory / Voice / Safety.
    var cloudReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(1200L)
        cloudReady = true
    }
    val persona by if (cloudReady) viewModel.persona.collectAsStateWithLifecycle()
        else remember { mutableStateOf(UserPersonaProfile(userId = viewModel.currentUserId)) }
    val memories by if (cloudReady) viewModel.memories.collectAsStateWithLifecycle()
        else remember { mutableStateOf(emptyList<VoiceMemoryItem>()) }
    val scripts by if (cloudReady) viewModel.scripts.collectAsStateWithLifecycle()
        else remember { mutableStateOf(emptyList<VoiceScript>()) }
    val scheduledMessages by if (cloudReady) viewModel.scheduledMessages.collectAsStateWithLifecycle()
        else remember { mutableStateOf(emptyList<ScheduledMessageDoc>()) }
    val vaultNotes by if (cloudReady) viewModel.vaultNotes.collectAsStateWithLifecycle()
        else remember { mutableStateOf(emptyList<VaultNoteDoc>()) }
    val speechState by viewModel.speechState.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()
    val spokenWordRange by viewModel.spokenWordRange.collectAsStateWithLifecycle()
    val brightnessLevel by viewModel.brightnessLevel.collectAsStateWithLifecycle()
    val volumePercent by viewModel.volumePercent.collectAsStateWithLifecycle()
    val isFloatingRunning by viewModel.isFloatingRunning.collectAsStateWithLifecycle()
    val overlayGuideMode by viewModel.overlayGuideMode.collectAsStateWithLifecycle()
    val visibleScreenButtons by viewModel.visibleScreenButtons.collectAsStateWithLifecycle()
    val highlightedTargetId by viewModel.highlightedTargetId.collectAsStateWithLifecycle()
    val liveMessages by viewModel.liveMessages.collectAsStateWithLifecycle()
    val isLiveConversation by viewModel.isLiveConversation.collectAsStateWithLifecycle()

    LaunchedEffect(uiState.activeTab) {
        if (uiState.activeTab == VoicePilotTab.TASKS) viewModel.refreshAgentTasks()
    }

    LaunchedEffect(uiState.windowBrightness) {
        uiState.windowBrightness?.let(onApplyWindowBrightness)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = uiState.activeTab != VoicePilotTab.SETUP) {
        viewModel.selectTab(VoicePilotTab.SETUP)
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.refreshPermissions()
    }
    val notifPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.refreshPermissions()
    }
    val bookPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.loadBookFromUri(uri)
    }

    val openAccessibilitySettings = {
        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }
    val openKeyboardSettings = {
        context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
    }
    val showKeyboardPicker = {
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }
    val openOverlaySettings = {
        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
    }
    val openWriteSettings = {
        context.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")))
    }
    val toggleFloatingOverlay: (Boolean) -> Unit = { enable ->
        if (enable) {
            if (Settings.canDrawOverlays(context)) FloatingVoiceOverlayService.start(context) else openOverlaySettings()
        } else {
            FloatingVoiceOverlayService.stop(context)
        }
    }
    // v3 fix #37 — Voice Typing Mic switch. Turning it on starts the same
    // overlay service in mic-only mode (tiny mic, dictation only); turning
    // it off swaps the floating view back to the full orb while the service
    // keeps running. Needs the same draw-over-apps permission as the orb.
    val toggleVoiceTypingMic: (Boolean) -> Unit = { enable ->
        viewModel.setVoiceTypingMicEnabled(enable)
        if (enable) {
            if (Settings.canDrawOverlays(context)) FloatingVoiceOverlayService.start(context) else openOverlaySettings()
        } else {
            FloatingVoiceOverlayService.refreshMode(context)
        }
    }

    val startVoiceCommandWithPermission: () -> Unit = {
        if (uiState.permissions.micGranted) viewModel.toggleVoiceListening(false)
        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }
    val startDictationWithPermission: () -> Unit = {
        if (uiState.permissions.micGranted) viewModel.toggleVoiceListening(true)
        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    // v3 Phase 4 fix #49 — only FIVE pages: Home, AI, Voice, Keyboard,
    // Settings. Memory, Translator and Tasks live inside the AI page now.
    val navItems = listOf(
        NavItemSpec(VoicePilotTab.SETUP, R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home),
        NavItemSpec(VoicePilotTab.AI_CHAT, R.string.nav_ai, Icons.Filled.Chat, Icons.Outlined.Chat),
        NavItemSpec(VoicePilotTab.HUB, R.string.nav_hub, Icons.Filled.RecordVoiceOver, Icons.Outlined.RecordVoiceOver),
        NavItemSpec(VoicePilotTab.KEYBOARD_READER, R.string.nav_keyboard, Icons.Filled.Keyboard, Icons.Outlined.Keyboard),
        NavItemSpec(VoicePilotTab.VOICE_LOCK, R.string.nav_owner, Icons.Filled.Shield, Icons.Outlined.Shield)
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        navItems.forEach { item ->
                            val selected = uiState.activeTab == item.tab ||
                                (item.tab == VoicePilotTab.AI_CHAT && uiState.activeTab in setOf(VoicePilotTab.MEMORY_VAULT, VoicePilotTab.TRANSLATOR, VoicePilotTab.TASKS))
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                // v3 Final v4.0 — labels never wrap mid-word ("Settin gs").
                                label = {
                                    Text(
                                        stringResource(item.labelRes),
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                },
                                modifier = Modifier.testTag("nav_${item.tab.routeKey}")
                            )
                        }
                    }
                }
            },
            // v3 Final v4.0 — NO big mic button on the AI page: it sat
            // on top of the chat input and covered the picture button and
            // the send arrow. The AI page has its own mic in the input row.
            floatingActionButton = {
                if (uiState.activeTab != VoicePilotTab.AI_CHAT) {
                    VoicePulseOrbButton(
                        isListening = speechState.isListening,
                        isVerifyingOwner = uiState.isVerifyingOwner,
                        amplitude = if (uiState.isVerifyingOwner) uiState.ownerVerifyAmplitude else speechState.rmsNormalized,
                        onClick = startVoiceCommandWithPermission
                    )
                }
            }
        ) { innerPadding ->
            Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (useRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        navItems.forEach { item ->
                            val selected = uiState.activeTab == item.tab ||
                                (item.tab == VoicePilotTab.AI_CHAT && uiState.activeTab in setOf(VoicePilotTab.MEMORY_VAULT, VoicePilotTab.TRANSLATOR, VoicePilotTab.TASKS))
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                // v3 Final v4.0 — labels never wrap mid-word.
                                label = {
                                    Text(
                                        stringResource(item.labelRes),
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                },
                                modifier = Modifier.testTag("rail_${item.tab.routeKey}")
                            )
                        }
                    }
                }

                Box(contentAlignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize()) {
                    Column(modifier = Modifier.fillMaxSize().widthIn(max = 760.dp)) {
                        LiveVoiceFeedbackBanner(
                            speechState = speechState,
                            isVerifyingOwner = uiState.isVerifyingOwner,
                            isSpeaking = isSpeaking,
                            ownerLockEnabled = settings.ownerLockEnabled && settings.isOwnerEnrolled,
                            lastTranscript = uiState.lastTranscript,
                            lastOutcome = uiState.lastOutcome,
                            onStopSpeaking = viewModel::stopReadingAloud,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )

                        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                            when (uiState.activeTab) {
                                VoicePilotTab.SETUP -> SetupHomeScreen(
                                    permissions = uiState.permissions,
                                    settings = settings,
                                    orbFace = uiState.orbFace,
                                    lastModelUsed = uiState.lastModelUsed,
                                    doctorReport = uiState.doctorReport,
                                    isFloatingRunning = isFloatingRunning,
                                    isListening = speechState.isListening,
                                    isVerifyingOwner = uiState.isVerifyingOwner,
                                    highlightedTargetId = highlightedTargetId,
                                    lastTranscript = uiState.lastTranscript,
                                    onStartVoiceCommand = startVoiceCommandWithPermission,
                                    onRunDoctor = { viewModel.runDoctorAudit() },
                                    onRequestMic = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                    onOpenAccessibilitySettings = openAccessibilitySettings,
                                    onRequestNotifications = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    },
                                    onOpenKeyboardSettings = openKeyboardSettings,
                                    onShowKeyboardPicker = showKeyboardPicker,
                                    onOpenOverlaySettings = openOverlaySettings,
                                    onOpenWriteSettings = openWriteSettings,
                                    onToggleFloatingOverlay = toggleFloatingOverlay,
                                    onToggleVoiceTypingMic = toggleVoiceTypingMic,
                                    onToggleAlwaysListening = viewModel::setAlwaysListeningEnabled,
                                    onToggleTalkBack = viewModel::setSpeakFeedbackEnabled,
                                    onToggleOfflineOnly = viewModel::setOfflineOnlyMode,
                                    onOpenVoiceHub = { viewModel.selectTab(VoicePilotTab.HUB) },
                                    onOpenVoiceLock = { viewModel.selectTab(VoicePilotTab.VOICE_LOCK) },
                                    onOpenKeyboard = { viewModel.selectTab(VoicePilotTab.KEYBOARD_READER) },
                                    onOpenMemory = { viewModel.selectTab(VoicePilotTab.MEMORY_VAULT) },
                                    onOpenAiChat = { viewModel.selectTab(VoicePilotTab.AI_CHAT) },
                                    onOpenTranslator = { viewModel.selectTab(VoicePilotTab.TRANSLATOR) },
                                    onOpenTasks = { viewModel.selectTab(VoicePilotTab.TASKS) }
                                )

                                VoicePilotTab.HUB -> VoiceHubScreen(
                                    settings = settings,
                                    brightnessLevel = brightnessLevel,
                                    volumePercent = volumePercent,
                                    isSpeaking = isSpeaking,
                                    isHumListening = uiState.isHumListening,
                                    isRecordingScript = uiState.isRecordingScript,
                                    recordedScriptSteps = uiState.recordedScriptSteps,
                                    overlayGuideMode = overlayGuideMode,
                                    visibleScreenButtons = visibleScreenButtons,
                                    pendingConfirmation = uiState.pendingConfirmation,
                                    pendingSecondsLeft = uiState.pendingSecondsLeft,
                                    scheduledMessages = scheduledMessages,
                                    highlightedTargetId = highlightedTargetId,
                                    history = uiState.commandHistory,
                                    onRunCommand = viewModel::runTextCommand,
                                    onConfirmPending = viewModel::confirmPendingAction,
                                    onCancelPending = viewModel::cancelPendingAction,
                                    onStartHumToScroll = {
                                        if (uiState.permissions.micGranted) viewModel.startHumToScroll()
                                        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    },
                                    onStartScriptRecording = viewModel::startScriptRecording,
                                    onSaveRecordedScript = viewModel::stopAndSaveScript,
                                    onCancelScriptRecording = viewModel::cancelScriptRecording,
                                    onCancelScheduledMessage = viewModel::cancelScheduledMessage,
                                    onAddContact = viewModel::addQuickContact,
                                    onDeleteContact = viewModel::deleteQuickContact,
                                    onAddReminder = viewModel::addReminder,
                                    onToggleReminder = viewModel::toggleReminder,
                                    onDeleteReminder = viewModel::deleteReminder,
                                    onSelectSpeechLanguage = viewModel::setSpeechLanguageTag
                                )

                                VoicePilotTab.KEYBOARD_READER -> KeyboardReaderScreen(
                                    settings = settings,
                                    permissions = uiState.permissions,
                                    dictationDraft = uiState.dictationDraft,
                                    lastGrammarResult = uiState.lastGrammarResult,
                                    isPolishingWithAi = uiState.isPolishingWithAi,
                                    loadedBook = uiState.loadedBook,
                                    spokenWordRange = spokenWordRange,
                                    isSpeaking = isSpeaking,
                                    onDictationDraftChange = viewModel::updateDictationDraft,
                                    onStartSandboxDictation = startDictationWithPermission,
                                    onFixGrammarNow = viewModel::runGrammarFixOnDraft,
                                    onShiftToneOffline = viewModel::shiftDraftTone,
                                    onPolishWithGemini = viewModel::polishDraftWithGemini,
                                    onUndoGrammar = viewModel::undoLastGrammarFixInSandbox,
                                    onClearDraft = viewModel::clearDictationDraft,
                                    onToggleGrammarFix = viewModel::setGrammarFixEnabled,
                                    onOpenKeyboardSettings = openKeyboardSettings,
                                    onShowKeyboardPicker = showKeyboardPicker,
                                    onPickBookFile = { bookPickerLauncher.launch(arrayOf("text/plain", "text/*", "application/pdf")) },
                                    onSelectChapter = viewModel::selectChapter,
                                    onReadBook = viewModel::startBookReading,
                                    onStopReading = viewModel::stopReadingAloud,
                                    onSpeechRateChange = viewModel::setSpeechRate,
                                    onSelectKeyboardTheme = viewModel::setKeyboardTheme,
                                    onSelectSentenceMode = viewModel::setKeyboardSentenceMode,
                                    onToggleKeyboardHaptics = viewModel::setKeyboardHapticsEnabled
                                )

                                VoicePilotTab.MEMORY_VAULT -> MemoryVaultScreen(
                                    persona = persona,
                                    memories = memories,
                                    scripts = scripts,
                                    vaultNotes = vaultNotes,
                                    decryptedVaultTexts = uiState.decryptedVaultTexts,
                                    onSavePersona = { soul, bio, ch ->
                                        viewModel.savePersonaProfile(
                                            soulText = soul,
                                            userBioText = bio,
                                            voiceCharacter = ch,
                                            safetyLevel = persona.safetyLevel,
                                            trustedContactName = persona.trustedContactName,
                                            trustedContactPhone = persona.trustedContactPhone
                                        )
                                    },
                                    onAddMemory = { fact, cat -> viewModel.addMemoryItem(fact, cat) },
                                    onApproveMemory = viewModel::approveMemory,
                                    onDeleteMemory = viewModel::deleteMemory,
                                    onFamilyCheckIn = { viewModel.runTextCommand("family check in") },
                                    onReplayScript = viewModel::replayScriptOffline,
                                    onDeleteScript = viewModel::deleteScript,
                                    onAddVaultNote = viewModel::saveEncryptedVaultNote,
                                    onToggleDecryptVaultNote = viewModel::toggleDecryptVaultNote,
                                    onDeleteVaultNote = viewModel::deleteVaultNote
                                )

                                VoicePilotTab.AI_CHAT -> AiChatScreen(
                                    chatMessages = uiState.chatMessages,
                                    chatBusy = uiState.chatBusy,
                                    isLive = isLiveConversation,
                                    liveMessages = liveMessages,
                                    aiModel = settings.aiModel,
                                    onAiModelChange = viewModel::setAiModel,
                                    chatVoiceEnabled = settings.chatVoiceEnabled,
                                    onChatVoiceToggle = viewModel::setChatVoiceEnabled,
                                    onSendChat = viewModel::sendChatMessage,
                                    onClearChat = viewModel::clearChat,
                                    onStartLive = viewModel::startLiveConversation,
                                    onStopLive = viewModel::stopLiveConversation,
                                    onSendLiveText = viewModel::sendLiveText,
                                    onStartVoiceCommand = startVoiceCommandWithPermission,
                                    onSpeakMessage = viewModel::speakChatReply,
                                    onAskAboutImage = viewModel::askAboutImage,
                                    onOpenMemory = { viewModel.selectTab(VoicePilotTab.MEMORY_VAULT) },
                                    onOpenTranslator = { viewModel.selectTab(VoicePilotTab.TRANSLATOR) },
                                    onOpenTasks = { viewModel.selectTab(VoicePilotTab.TASKS) },
                                    hasGeminiKey = ByokProvider.GEMINI_DIRECT.id in uiState.savedByokProviders
                                )

                                VoicePilotTab.TRANSLATOR -> TranslatorScreen(
                                    translateFrom = settings.translateFrom,
                                    translateTo = settings.translateTo,
                                    translationResult = uiState.translationResult,
                                    translationBusy = uiState.translationBusy,
                                    onTranslate = viewModel::translateNow,
                                    onSetLanguages = viewModel::setTranslateLanguages,
                                    onSpeakResult = { text ->
                                        scope.launch { viewModel.executor.speakReply(text) }
                                    },
                                    onStartVoiceCommand = startVoiceCommandWithPermission
                                )

                                VoicePilotTab.TASKS -> AgentTasksScreen(
                                    tasks = uiState.agentTasks,
                                    onStartTask = viewModel::startAgentTask,
                                    onDeleteTask = viewModel::deleteAgentTask
                                )

                                VoicePilotTab.VOICE_LOCK -> VoiceLockScreen(
                                    settings = settings,
                                    persona = persona,
                                    userEmail = userEmail,
                                    micGranted = uiState.permissions.micGranted,
                                    isEnrollingSample = uiState.isEnrollingSample,
                                    isVerifyingOwner = uiState.isVerifyingOwner,
                                    amplitude = uiState.ownerVerifyAmplitude,
                                    enrollmentMessage = uiState.enrollmentMessage,
                                    lastVerification = uiState.lastVerification,
                                    savedByokProviders = uiState.savedByokProviders,
                                    byokTestResults = uiState.byokTestResults,
                                    testingProviderId = uiState.testingProviderId,
                                    onRequestMic = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                    onRecordEnrollmentSample = viewModel::recordOwnerEnrollmentSample,
                                    onTestVerification = viewModel::testOwnerVoiceVerification,
                                    onResetProfile = viewModel::resetOwnerVoiceProfile,
                                    onToggleOwnerLock = viewModel::setOwnerLockEnabled,
                                    onSetThreshold = viewModel::setOwnerThreshold,
                                    onToggleSpeakFeedback = viewModel::setSpeakFeedbackEnabled,
                                    onToggleAiVoice = viewModel::setAiVoiceEnabled,
                                    onChatVoiceToggle = viewModel::setChatVoiceEnabled,
                                    onSetSafetyLevel = viewModel::setSafetyLevel,
                                    onSaveByokKey = viewModel::saveByokKey,
                                    onTestProvider = viewModel::testProviderConnection,
                                    voiceTestMessage = uiState.voiceTestMessage,
                                    onTestVoice = viewModel::testGeminiVoice,
                                    onSignOut = {
                                        scope.launch { signOutUser(context) }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
