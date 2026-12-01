package com.example.service

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.accessibility.VoicePilotAccessibilityService
import com.example.data.VoicePilotPreferences
import com.example.security.PendingConfirmation
import com.example.security.SafetyRunner
import com.example.firebase.UserPersonaProfile
import com.example.firebase.VoicePilotAiBrain
import com.example.voice.OwnerVoiceProfileEngine
import com.example.voice.SharedSpeechRecognition
import com.example.voice.SpeechRecognitionController
import com.example.voice.VoiceCommand
import com.example.voice.VoiceCommandExecutor
import com.example.voice.VoiceCommandParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Floating voice orb sitting over every app.
 * - Tap-to-talk default + optional 24/7 Always-Listening mode
 * - Owner-only voiceprint check
 * - Auto-pauses when a banking app is on screen
 * - Read-back-before-send + 60-second silence-means-No confirmation support
 */
class FloatingVoiceOverlayService : Service() {

    companion object {
        const val ACTION_START = "com.example.action.START_FLOATING_VOICE"
        const val ACTION_STOP = "com.example.action.STOP_FLOATING_VOICE"
        // v3 fix #37: re-read the mic-only switch and swap the floating view
        // (full orb <-> tiny dictation mic) without restarting the service.
        const val ACTION_REFRESH_MODE = "com.example.action.REFRESH_FLOATING_MODE"
        private const val CHANNEL_ID = "voicepilot_floating_channel"
        private const val NOTIF_ID = 4102

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, FloatingVoiceOverlayService::class.java).apply { action = ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(Intent(context, FloatingVoiceOverlayService::class.java).apply { action = ACTION_STOP })
        }

        fun refreshMode(context: Context) {
            context.startService(Intent(context, FloatingVoiceOverlayService::class.java).apply { action = ACTION_REFRESH_MODE })
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var hidePillRunnable: Runnable? = null

    private lateinit var windowManager: WindowManager
    private lateinit var preferences: VoicePilotPreferences
    private lateinit var executor: VoiceCommandExecutor
    // v3 Phase 4 fix #43 — the AI brain, so Rio can talk with the AI from
    // the small floating mic outside the app.
    private lateinit var aiBrain: VoicePilotAiBrain
    private lateinit var speechController: SpeechRecognitionController

    private var overlayView: View? = null
    private var micButton: ImageButton? = null
    private var statusPill: LinearLayout? = null
    private var statusTitle: TextView? = null
    private var statusBody: TextView? = null
    private var isVerifyingOwner = false
    // v3 fix #37 — mic-only voice typing mode (Wispr Flow style). When true
    // the floating view is just the tiny mic, transcripts are typed into the
    // focused box instead of run as commands, and no pill is ever shown.
    // micOnlyDictating stays true across recognizer restarts so Rio can keep
    // speaking without re-tapping, until he taps the mic again to stop.
    private var micOnlyMode = false
    private var micOnlyDictating = false
    // Last saved mic-only position (-1 = never placed yet, use the default).
    private var micOnlyPosX = -1
    private var micOnlyPosY = -1
    // v3 Final v4.0 — the voice access button is a SEPARATE floating
    // button from the voice-typing mic: its own view, its own place, its
    // own job (pause/resume voice access). The two never share one slot.
    private var vaView: View? = null
    private var vaButton: ImageButton? = null
    private var vaPosX = -1
    private var vaPosY = -1
    private var voiceAccessPaused = false
    private var alwaysListeningOn = false
    private var pendingConfirmation: PendingConfirmation? = null
    private var pulseAnimator: ValueAnimator? = null
    private var lastOrbListeningState: Boolean? = null
    private var lastPillBody: String? = null
    private var lastPillUpdateMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        preferences = VoicePilotPreferences(applicationContext)
        executor = VoiceCommandExecutor(applicationContext, preferences)
        aiBrain = VoicePilotAiBrain(applicationContext)
        // The model sync lives in onStartCommand (it runs on every start);
        // onCreate cannot read preferences because getSnapshot() is suspend.
        // v3 fix #5: ONE shared recognizer for the whole app — the orb and the app
        // never fight for the mic any more. This service is the background consumer.
        speechController = SharedSpeechRecognition.get(applicationContext)
        SharedSpeechRecognition.backgroundTranscriptConsumer = { transcript ->
            handleSpokenCommand(transcript)
        }
        // v3 fix #5: 24/7 listening restarts after EVERY result AND every error,
        // with a short pause — one missed word never kills listening.
        SharedSpeechRecognition.backgroundSessionEndHandler = {
            serviceScope.launch { maybeContinueAlwaysListening() }
        }

        // v3 fix #9: hide the floating orb while the VoicePilot app itself is open,
        // so it never covers the app's own text. The app's own mic button is there.
        serviceScope.launch {
            SharedSpeechRecognition.isAppForeground.collect { foreground ->
                if (foreground) {
                    stopOrbPulse()
                    overlayView?.visibility = View.GONE
                    vaView?.visibility = View.GONE
                } else {
                    overlayView?.visibility = View.VISIBLE
                    vaView?.visibility = View.VISIBLE
                }
            }
        }

        // v3 Final v4.0 — when the keyboard finishes dictating, voice
        // access comes back on its own. One mic, one owner at a time.
        serviceScope.launch {
            SharedSpeechRecognition.keyboardDictating.collect { dictating ->
                if (!dictating) maybeContinueAlwaysListening()
            }
        }

        serviceScope.launch {
            VoicePilotAccessibilityService.bankingPaused.collect { paused ->
                if (paused) {
                    speechController.stopListening()
                    micOnlyDictating = false
                    pendingConfirmation = null
                    showPill("Banking Guard", "VoicePilot paused automatically.", autoHideMs = 3500L)
                }
            }
        }

        // v3 fix #37: mic-only mode is read from preferences whenever the
        // service starts or the switch changes (ACTION_REFRESH_MODE).
        serviceScope.launch {
            micOnlyMode = preferences.getSnapshot().voiceTypingMicEnabled
        }

        serviceScope.launch {
            speechController.state.collect { st ->
                // Only touch the orb face when the listening state actually changed,
                // never on every mic-level tick (v3 fix #3).
                val listeningNow = st.isListening || isVerifyingOwner
                if (lastOrbListeningState != listeningNow) {
                    lastOrbListeningState = listeningNow
                    micButton?.setBackgroundResource(
                        if (listeningNow) R.drawable.bg_keyboard_mic_listening
                        else R.drawable.bg_keyboard_mic_idle
                    )
                    updateVaButtonVisual(listeningNow)
                    if (listeningNow) startOrbPulse() else stopOrbPulse()
                }
                // v3 fix #37: mic-only mode shows NO pill at all — the pulsing
                // mic is the whole listening state. Skip every pill update.
                if (micOnlyMode) return@collect
                if (st.isListening) {
                    val body = st.partialText.ifBlank { getString(R.string.listening_now) }
                    // v3 fix #3: only rewrite the pill when the heard text
                    // actually changes — never on every mic-level tick.
                    // v3 Phase 3 fix #32: partial text arrives word by word;
                    // rewriting the pill (TextView layout) on every word
                    // janks the overlay. Throttle to ~4/second.
                    val now = System.currentTimeMillis()
                    if (body != lastPillBody && now - lastPillUpdateMs >= 250L) {
                        lastPillBody = body
                        lastPillUpdateMs = now
                        showPill("Listening (${st.activeLanguageLabel})", body, autoHideMs = 0L)
                    }
                } else if (st.lastError != null) {
                    if (st.lastError != lastPillBody) {
                        lastPillBody = st.lastError
                        showPill("VoicePilot", st.lastError, autoHideMs = 2800L)
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundSafely()
        // v3 fix #37: the mic-only switch is read (again) before attaching,
        // so a mode change swaps the floating view without a restart.
        // ACTION_REFRESH_MODE re-attaches the other view; a plain start
        // re-attaches only if nothing is showing yet.
        val forceReattach = intent?.action == ACTION_REFRESH_MODE
        serviceScope.launch {
            val snapshot = preferences.getSnapshot()
            micOnlyMode = snapshot.voiceTypingMicEnabled
            micOnlyPosX = snapshot.voiceTypingMicX
            micOnlyPosY = snapshot.voiceTypingMicY
            vaPosX = snapshot.voiceAccessBtnX
            vaPosY = snapshot.voiceAccessBtnY
            alwaysListeningOn = snapshot.alwaysListeningEnabled
            if (forceReattach) {
                detachOverlay()
                attachOverlayIfNeeded()
            } else {
                attachOverlayIfNeeded()
            }
            // v3 Phase 4 fix #47 — invisible voice access: when always
            // listening is on and there is no mic to tap, start listening
            // by itself so the service never sits silent.
            // Gemini review fix — "Hey AI" outside the app must use the
            // model Rio picked, not the default. Refresh it every start.
            aiBrain.directModel = snapshot.aiModel
            if (!micOnlyMode && snapshot.alwaysListeningEnabled &&
                !speechController.state.value.isListening &&
                !VoicePilotAccessibilityService.bankingPaused.value &&
                !SharedSpeechRecognition.keyboardDictating.value &&
                !voiceAccessPaused
            ) {
                speechController.startListening(snapshot.speechLanguageTag)
            }
        }
        _isRunning.value = true
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        _isRunning.value = false
        hidePillRunnable?.let { mainHandler.removeCallbacks(it) }
        stopOrbPulse()
        // Unregister from the shared recognizer — never destroy it here, the app
        // ViewModel may still be using it (v3 fix #5).
        SharedSpeechRecognition.backgroundTranscriptConsumer = null
        SharedSpeechRecognition.backgroundSessionEndHandler = null
        micOnlyDictating = false
        executor.shutdown()
        detachOverlay()
        serviceScope.cancel()
    }

    private fun startForegroundSafely() {
        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.floating_notif_channel),
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openPending = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopPending = PendingIntent.getService(
            this, 1,
            Intent(this, FloatingVoiceOverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic_white)
            .setContentTitle(getString(R.string.floating_notif_title))
            .setContentText(getString(R.string.floating_notif_text))
            .setContentIntent(openPending)
            .setOngoing(true)
            .addAction(0, getString(R.string.floating_notif_stop), stopPending)
            .build()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachOverlayIfNeeded() {
        // v3 Final v4.0 — TWO separate floating buttons, never one shared
        // slot: the tiny voice-typing mic (fix #37) and the voice access
        // button. Each has its own view, its own place, its own job, so
        // they can never sit on top of each other or fight for the mic.
        if (micOnlyMode) attachMicOnlyIfNeeded()
        if (alwaysListeningOn) attachVoiceAccessIfNeeded()
    }

    /**
     * v3 Final v4.0 — the voice access button: a small white circle with a
     * pink ring and a pink mic (different from the solid pink typing mic,
     * on purpose). It shows while Always-Listening is on. Tap pauses
     * voice access, tap again resumes it. Drag it anywhere — its place is
     * saved separately from the mic's place.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachVoiceAccessIfNeeded() {
        if (vaView != null) return
        val view = LayoutInflater.from(this).inflate(R.layout.view_floating_voice_mic, null)
        vaButton = view.findViewById(R.id.floating_mic_button)
        vaButton?.contentDescription = "Voice access — tap to pause or resume"
        updateVaButtonVisual(speechController.state.value.isListening)

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        // Default: right edge, a little ABOVE the mic's default spot, so
        // the two buttons never overlap on first use.
        val metrics = resources.displayMetrics
        val defaultX = metrics.widthPixels - (72 * metrics.density).toInt()
        val defaultY = (metrics.heightPixels * 0.62f).toInt() - (110 * metrics.density).toInt()
        val startPosX = vaPosX.takeIf { it >= 0 } ?: defaultX
        val startPosY = vaPosY.takeIf { it >= 0 } ?: defaultY

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = startPosX
            y = startPosY
        }

        var startX = 0
        var startY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var moved = false

        vaButton?.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x; startY = params.y
                    touchStartX = event.rawX; touchStartY = event.rawY
                    moved = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchStartX).toInt()
                    val dy = (event.rawY - touchStartY).toInt()
                    if (abs(dx) > 14 || abs(dy) > 14) {
                        moved = true
                        params.x = startX + dx; params.y = startY + dy
                        windowManager.updateViewLayout(view, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        val finalX = params.x
                        val finalY = params.y
                        serviceScope.launch {
                            preferences.setVoiceAccessBtnPosition(finalX, finalY)
                        }
                    } else {
                        onVoiceAccessTapped()
                    }
                    true
                }
                else -> false
            }
        }
        vaView = view
        windowManager.addView(view, params)
    }

    private fun updateVaButtonVisual(listening: Boolean) {
        val btn = vaButton ?: return
        if (voiceAccessPaused) {
            btn.setBackgroundResource(R.drawable.bg_voice_access_idle)
            btn.setColorFilter(Color.parseColor("#9CA3AF"))
        } else if (listening) {
            btn.setBackgroundResource(R.drawable.bg_voice_access_listening)
            btn.clearColorFilter()
        } else {
            btn.setBackgroundResource(R.drawable.bg_voice_access_idle)
            btn.setColorFilter(Color.parseColor("#DB2777"))
        }
    }

    private fun onVoiceAccessTapped() {
        if (VoicePilotAccessibilityService.bankingPaused.value) {
            Toast.makeText(this, "VoicePilot is paused on banking apps.", Toast.LENGTH_SHORT).show()
            return
        }
        if (voiceAccessPaused) {
            voiceAccessPaused = false
            Toast.makeText(this, "Voice access on — listening.", Toast.LENGTH_SHORT).show()
            updateVaButtonVisual(speechController.state.value.isListening)
            serviceScope.launch { maybeContinueAlwaysListening() }
        } else {
            voiceAccessPaused = true
            speechController.stopListening()
            updateVaButtonVisual(false)
            Toast.makeText(this, "Voice access paused.", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * v3 fix #37 — the tiny floating mic ONLY for voice typing (Wispr Flow
     * style). One small pink mic, nothing else: no status pill, no command
     * menu. Draggable anywhere — the position is saved in preferences and
     * restored next time. Tap toggles dictation (see onFloatingMicTapped).
     * The mic's pulse while listening is the only listening state shown.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachMicOnlyIfNeeded() {
        if (overlayView != null) return
        val view = LayoutInflater.from(this).inflate(R.layout.view_floating_voice_mic, null)
        micButton = view.findViewById(R.id.floating_mic_button)
        statusPill = null
        statusTitle = null
        statusBody = null

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        // Restore Rio's last position, or park at the right edge, about
        // two-thirds down the screen, on first use.
        val metrics = resources.displayMetrics
        val defaultX = metrics.widthPixels - (72 * metrics.density).toInt()
        val defaultY = (metrics.heightPixels * 0.62f).toInt()
        val startPosX = micOnlyPosX.takeIf { it >= 0 } ?: defaultX
        val startPosY = micOnlyPosY.takeIf { it >= 0 } ?: defaultY

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = startPosX
            y = startPosY
        }

        var startX = 0
        var startY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var moved = false

        micButton?.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x; startY = params.y
                    touchStartX = event.rawX; touchStartY = event.rawY
                    moved = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchStartX).toInt()
                    val dy = (event.rawY - touchStartY).toInt()
                    if (abs(dx) > 14 || abs(dy) > 14) {
                        moved = true
                        params.x = startX + dx; params.y = startY + dy
                        windowManager.updateViewLayout(view, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        // Remember where Rio put it, so it is there next time.
                        val finalX = params.x
                        val finalY = params.y
                        serviceScope.launch {
                            preferences.setVoiceTypingMicPosition(finalX, finalY)
                        }
                    } else {
                        onFloatingMicTapped()
                    }
                    true
                }
                else -> false
            }
        }
        overlayView = view
        windowManager.addView(view, params)
    }

    private fun detachOverlay() {
        overlayView?.let { runCatching { windowManager.removeView(it) } }
        overlayView = null
        vaView?.let { runCatching { windowManager.removeView(it) } }
        vaView = null
        vaButton = null
    }

    private fun onFloatingMicTapped() {
        if (VoicePilotAccessibilityService.bankingPaused.value) {
            micOnlyDictating = false
            showPill("Banking Guard", "VoicePilot is paused on banking apps.", autoHideMs = 3000L)
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            showPill("Microphone Needed", "Allow microphone in VoicePilot.", autoHideMs = 3200L)
            return
        }
        if (speechController.state.value.isListening) {
            micOnlyDictating = false
            speechController.stopListening()
            hidePill()
            return
        }
        if (isVerifyingOwner) return

        serviceScope.launch {
            val settings = preferences.getSnapshot()
            if (settings.ownerLockEnabled && settings.isOwnerEnrolled) {
                isVerifyingOwner = true
                micButton?.setBackgroundResource(R.drawable.bg_keyboard_mic_listening)
                showPill("Owner Voice Check", "Speak briefly to verify your voice…", autoHideMs = 0L)
                val capture = OwnerVoiceProfileEngine.captureVoiceprint(applicationContext, durationMs = 1500L)
                isVerifyingOwner = false
                if (!capture.success) {
                    micButton?.setBackgroundResource(R.drawable.bg_keyboard_mic_idle)
                    showPill("Voice Lock", capture.errorMessage ?: "No speech heard.", autoHideMs = 2800L)
                    return@launch
                }
                val verification = OwnerVoiceProfileEngine.verifyVoiceprint(
                    ownerVector = settings.ownerVoiceVector,
                    candidateVector = capture.featureVector,
                    estimatedPitchHz = capture.estimatedPitchHz,
                    threshold = settings.ownerThreshold
                )
                if (!verification.isOwner) {
                    micButton?.setBackgroundResource(R.drawable.bg_keyboard_mic_idle)
                    showPill("Ignored — Not Owner", verification.message, autoHideMs = 3200L)
                    return@launch
                }
            }
            // v3 fix #37: in mic-only mode the tap starts a dictation session
            // that keeps re-listening after every phrase until Rio taps again.
            if (micOnlyMode) micOnlyDictating = true
            speechController.startListening(settings.speechLanguageTag)
        }
    }

    private fun handleSpokenCommand(transcript: String) {
        // v3 fix #37: mic-only mode never runs commands — every transcript is
        // dictated into the focused text box of whatever app Rio is in.
        if (micOnlyMode) {
            handleDictation(transcript)
            return
        }
        serviceScope.launch {
            val parsed = VoiceCommandParser.parse(transcript)
            val activePending = pendingConfirmation
            if (activePending != null && !activePending.isExpired() && parsed is VoiceCommand.ConfirmAnswer) {
                pendingConfirmation = null
                if (parsed.confirmed) {
                    if (activePending.requiresMoneyGate) SafetyRunner.armMoneyGateFromYes()
                    val result = activePending.onConfirm()
                    showPill("Confirmed", result, autoHideMs = 3200L)
                    if (preferences.getSnapshot().speakFeedbackEnabled) executor.speakAloud(result)
                } else {
                    SafetyRunner.disarmMoneyGate()
                    showPill("Cancelled", "Action cancelled.", autoHideMs = 2600L)
                }
                // 24/7 restart after this result happens in
                // backgroundSessionEndHandler (v3 fix #5), not here.
                return@launch
            }

            val outcome = withContext(Dispatchers.Default) {
                executor.execute(parsed, rawTranscript = transcript)
            }
            if (outcome.pendingConfirmation != null) {
                pendingConfirmation = outcome.pendingConfirmation
                showPill(outcome.title, outcome.detail, autoHideMs = 60_000L)
                // Listen again for Yes/No confirmation
                delay(1200L)
                if (pendingConfirmation != null && !VoicePilotAccessibilityService.bankingPaused.value) {
                    val lang = preferences.getSnapshot().speechLanguageTag
                    speechController.startListening(lang)
                }
            } else {
                showPill(outcome.title, outcome.detail, autoHideMs = 3400L)
            }
            // Note: 24/7 restart after this result happens in
            // backgroundSessionEndHandler (v3 fix #5), not here.
        }
    }

    /**
     * v3 fix #37 — mic-only dictation. The transcript is typed into the
     * focused text box of whatever app Rio is in, using the Accessibility
     * service's appendIntoFocused(): read the field's current text, append
     * the spoken words, rewrite with ACTION_SET_TEXT (which replaces the
     * whole field — hence read-then-rewrite). Runs on Dispatchers.Default,
     * never Main. No pill, no talk-back, no command parsing. Two tiny
     * spoken edits are honoured so he can fix a word without the keyboard:
     * "delete word" and "delete all" — everything else is typed as-is.
     * Saying "stop dictation" ends the session instead of typing the words.
     */
    private fun handleDictation(transcript: String) {
        val clean = transcript.trim()
        if (clean.isEmpty()) return
        val lower = clean.lowercase()
        if (lower == "stop dictation" || lower == "stop typing" || lower == "stop listening") {
            micOnlyDictating = false
            speechController.stopListening()
            return
        }
        // v3 Phase 4 fix #43 — talk with the AI from the small floating mic,
        // outside the app: say "Hey VoicePilot …" or "Ask AI …" and the
        // answer is spoken back, not typed into the box.
        val aiQuestion = when {
            lower.startsWith("hey voicepilot ") -> clean.substring("hey voicepilot ".length)
            lower.startsWith("ask ai ") -> clean.substring("ask ai ".length)
            lower.startsWith("hey ai ") -> clean.substring("hey ai ".length)
            else -> null
        }
        if (aiQuestion != null && aiQuestion.isNotBlank()) {
            serviceScope.launch {
                val answer = withContext(Dispatchers.Default) {
                    aiBrain.askChat(emptyList(), aiQuestion, UserPersonaProfile(), "Rio")
                }
                executor.speakReply(answer, force = true)
            }
            return
        }
        serviceScope.launch {
            val a11y = VoicePilotAccessibilityService.getInstance()
            if (a11y == null) return@launch
            withContext(Dispatchers.Default) {
                when (lower) {
                    "delete word", "delete last word" -> a11y.performFocusedTextEdit("delete_word")
                    "delete letter", "delete one letter", "delete last letter" -> a11y.performFocusedTextEdit("delete_letter")
                    "delete all", "clear text", "clear all" -> a11y.performFocusedTextEdit("delete_all")
                    else -> a11y.appendIntoFocused(clean)
                }
            }
        }
    }

    private suspend fun maybeContinueAlwaysListening() {
        // Never restart while waiting for a Yes/No confirmation — that flow
        // re-listens by itself after 1.2 seconds.
        if (pendingConfirmation != null) return
        val settings = preferences.getSnapshot()
        // v3 fix #37: in mic-only mode the session restarts only while a
        // dictation session is live (tap to start, tap to stop) — never
        // because always-listening is on. That keeps dictation continuous
        // across pauses without turning the mic into a command listener.
        if (micOnlyMode) {
            if (micOnlyDictating && !VoicePilotAccessibilityService.bankingPaused.value && _isRunning.value &&
                !SharedSpeechRecognition.keyboardDictating.value
            ) {
                delay(1000L)
                if (!speechController.state.value.isListening && _isRunning.value && micOnlyDictating &&
                    !SharedSpeechRecognition.keyboardDictating.value
                ) {
                    speechController.startListening(settings.speechLanguageTag)
                }
            }
            return
        }
        if (settings.alwaysListeningEnabled && !VoicePilotAccessibilityService.bankingPaused.value && _isRunning.value &&
            !SharedSpeechRecognition.keyboardDictating.value && !voiceAccessPaused
        ) {
            delay(1000L)
            if (!speechController.state.value.isListening && _isRunning.value && pendingConfirmation == null &&
                !SharedSpeechRecognition.keyboardDictating.value && !voiceAccessPaused
            ) {
                speechController.startListening(settings.speechLanguageTag)
            }
        }
    }

    /** v3 Pink Mic listening glow: gentle scale pulse while listening. */
    private fun startOrbPulse() {
        val button = micButton ?: return
        if (pulseAnimator?.isRunning == true) return
        pulseAnimator = ValueAnimator.ofFloat(1f, 1.08f, 1f).apply {
            duration = 1100L
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { anim ->
                val scale = anim.animatedValue as Float
                button.scaleX = scale
                button.scaleY = scale
            }
            start()
        }
    }

    private fun stopOrbPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        micButton?.scaleX = 1f
        micButton?.scaleY = 1f
    }

    private fun showPill(title: String, body: String, autoHideMs: Long) {
        hidePillRunnable?.let { mainHandler.removeCallbacks(it) }
        statusTitle?.text = title
        statusBody?.text = body
        statusPill?.visibility = View.VISIBLE
        if (autoHideMs > 0L) {
            val r = Runnable { hidePill() }
            hidePillRunnable = r
            mainHandler.postDelayed(r, autoHideMs)
        }
    }

    private fun hidePill() {
        statusPill?.visibility = View.GONE
    }
}
