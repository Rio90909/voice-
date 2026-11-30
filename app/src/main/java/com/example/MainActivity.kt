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
import androidx.activity.viewModels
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
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Keyboard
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.service.FloatingVoiceOverlayService
import com.example.ui.VoicePilotTab
import com.example.ui.VoicePilotViewModel
import com.example.ui.screens.KeyboardReaderScreen
import com.example.ui.screens.LiveVoiceFeedbackBanner
import com.example.ui.screens.SetupHomeScreen
import com.example.ui.screens.VoiceHubScreen
import com.example.ui.screens.VoiceLockScreen
import com.example.ui.screens.VoicePulseOrbButton
import com.example.ui.theme.VoicePilotTheme

class MainActivity : ComponentActivity() {

    private val viewModel: VoicePilotViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VoicePilotTheme {
                VoicePilotApp(
                    viewModel = viewModel,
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

private data class NavItemSpec(
    val tab: VoicePilotTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

@Composable
private fun VoicePilotApp(
    viewModel: VoicePilotViewModel,
    onApplyWindowBrightness: (Float) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val speechState by viewModel.speechState.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()
    val brightnessLevel by viewModel.brightnessLevel.collectAsStateWithLifecycle()
    val volumePercent by viewModel.volumePercent.collectAsStateWithLifecycle()
    val isFloatingRunning by viewModel.isFloatingRunning.collectAsStateWithLifecycle()
    val highlightedTargetId by viewModel.highlightedTargetId.collectAsStateWithLifecycle()

    // Apply live window brightness when changed via voice or control
    LaunchedEffect(uiState.windowBrightness) {
        uiState.windowBrightness?.let(onApplyWindowBrightness)
    }

    // Refresh permissions every time user returns from Android Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Back press from secondary tabs returns to Setup Home
    BackHandler(enabled = uiState.activeTab != VoicePilotTab.SETUP) {
        viewModel.selectTab(VoicePilotTab.SETUP)
    }

    // Runtime permission launchers
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    // Zero-permission SAF text book loader
    val bookPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.loadBookFromUri(uri)
        }
    }

    val openKeyboardSettings = {
        val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
        context.startActivity(intent)
    }

    val showKeyboardPicker = {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showInputMethodPicker()
    }

    val openOverlaySettings = {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        context.startActivity(intent)
    }

    val toggleFloatingOverlay: (Boolean) -> Unit = { enable ->
        if (enable) {
            if (Settings.canDrawOverlays(context)) {
                FloatingVoiceOverlayService.start(context)
            } else {
                openOverlaySettings()
            }
        } else {
            FloatingVoiceOverlayService.stop(context)
        }
    }

    val startVoiceCommandWithPermission: () -> Unit = {
        if (uiState.permissions.micGranted) {
            viewModel.toggleVoiceListening(forDictationSandbox = false)
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val startDictationWithPermission: () -> Unit = {
        if (uiState.permissions.micGranted) {
            viewModel.toggleVoiceListening(forDictationSandbox = true)
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val navItems = listOf(
        NavItemSpec(VoicePilotTab.SETUP, R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home),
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
                            val selected = uiState.activeTab == item.tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                modifier = Modifier.testTag("nav_${item.tab.routeKey}")
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                VoicePulseOrbButton(
                    isListening = speechState.isListening,
                    isVerifyingOwner = uiState.isVerifyingOwner,
                    amplitude = if (uiState.isVerifyingOwner) uiState.ownerVerifyAmplitude else speechState.rmsNormalized,
                    onClick = startVoiceCommandWithPermission
                )
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        navItems.forEach { item ->
                            val selected = uiState.activeTab == item.tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                modifier = Modifier.testTag("rail_${item.tab.routeKey}")
                            )
                        }
                    }
                }

                Box(
                    contentAlignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 760.dp)
                    ) {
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
                                    isFloatingRunning = isFloatingRunning,
                                    isListening = speechState.isListening,
                                    isVerifyingOwner = uiState.isVerifyingOwner,
                                    highlightedTargetId = highlightedTargetId,
                                    onStartVoiceCommand = startVoiceCommandWithPermission,
                                    onRequestMic = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                    onRequestNotifications = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    },
                                    onOpenKeyboardSettings = openKeyboardSettings,
                                    onShowKeyboardPicker = showKeyboardPicker,
                                    onOpenOverlaySettings = openOverlaySettings,
                                    onToggleFloatingOverlay = toggleFloatingOverlay,
                                    onOpenVoiceHub = { viewModel.selectTab(VoicePilotTab.HUB) },
                                    onOpenVoiceLock = { viewModel.selectTab(VoicePilotTab.VOICE_LOCK) }
                                )

                                VoicePilotTab.HUB -> VoiceHubScreen(
                                    settings = settings,
                                    brightnessLevel = brightnessLevel,
                                    volumePercent = volumePercent,
                                    isSpeaking = isSpeaking,
                                    highlightedTargetId = highlightedTargetId,
                                    history = uiState.commandHistory,
                                    onRunCommand = viewModel::runTextCommand,
                                    onAddContact = viewModel::addQuickContact,
                                    onDeleteContact = viewModel::deleteQuickContact,
                                    onAddReminder = viewModel::addReminder,
                                    onToggleReminder = viewModel::toggleReminder,
                                    onDeleteReminder = viewModel::deleteReminder
                                )

                                VoicePilotTab.KEYBOARD_READER -> KeyboardReaderScreen(
                                    settings = settings,
                                    permissions = uiState.permissions,
                                    dictationDraft = uiState.dictationDraft,
                                    lastGrammarResult = uiState.lastGrammarResult,
                                    bookTitle = uiState.bookTitle,
                                    bookContent = uiState.bookContent,
                                    isSpeaking = isSpeaking,
                                    onDictationDraftChange = viewModel::updateDictationDraft,
                                    onStartSandboxDictation = startDictationWithPermission,
                                    onFixGrammarNow = viewModel::runGrammarFixOnDraft,
                                    onUndoGrammar = viewModel::undoLastGrammarFixInSandbox,
                                    onClearDraft = viewModel::clearDictationDraft,
                                    onToggleGrammarFix = viewModel::setGrammarFixEnabled,
                                    onOpenKeyboardSettings = openKeyboardSettings,
                                    onShowKeyboardPicker = showKeyboardPicker,
                                    onPickBookFile = { bookPickerLauncher.launch(arrayOf("text/plain", "text/*")) },
                                    onReadBook = viewModel::startBookReading,
                                    onStopReading = viewModel::stopReadingAloud,
                                    onSpeechRateChange = viewModel::setSpeechRate
                                )

                                VoicePilotTab.VOICE_LOCK -> VoiceLockScreen(
                                    settings = settings,
                                    micGranted = uiState.permissions.micGranted,
                                    isEnrollingSample = uiState.isEnrollingSample,
                                    isVerifyingOwner = uiState.isVerifyingOwner,
                                    amplitude = uiState.ownerVerifyAmplitude,
                                    enrollmentMessage = uiState.enrollmentMessage,
                                    lastVerification = uiState.lastVerification,
                                    onRequestMic = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                    onRecordEnrollmentSample = viewModel::recordOwnerEnrollmentSample,
                                    onTestVerification = viewModel::testOwnerVoiceVerification,
                                    onResetProfile = viewModel::resetOwnerVoiceProfile,
                                    onToggleOwnerLock = viewModel::setOwnerLockEnabled,
                                    onSetThreshold = viewModel::setOwnerThreshold,
                                    onToggleSpeakFeedback = viewModel::setSpeakFeedbackEnabled
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
