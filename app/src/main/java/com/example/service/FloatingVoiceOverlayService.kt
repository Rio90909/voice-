package com.example.service

import android.Manifest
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
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.accessibility.VoicePilotAccessibilityService
import com.example.data.VoicePilotPreferences
import com.example.security.PendingConfirmation
import com.example.security.SafetyRunner
import com.example.voice.OwnerVoiceProfileEngine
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
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var hidePillRunnable: Runnable? = null

    private lateinit var windowManager: WindowManager
    private lateinit var preferences: VoicePilotPreferences
    private lateinit var executor: VoiceCommandExecutor
    private lateinit var speechController: SpeechRecognitionController

    private var overlayView: View? = null
    private var micButton: ImageButton? = null
    private var statusPill: LinearLayout? = null
    private var statusTitle: TextView? = null
    private var statusBody: TextView? = null
    private var isVerifyingOwner = false
    private var pendingConfirmation: PendingConfirmation? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        preferences = VoicePilotPreferences(applicationContext)
        executor = VoiceCommandExecutor(applicationContext, preferences)
        speechController = SpeechRecognitionController(applicationContext) { transcript ->
            handleSpokenCommand(transcript)
        }

        serviceScope.launch {
            VoicePilotAccessibilityService.bankingPaused.collect { paused ->
                if (paused) {
                    speechController.stopListening()
                    pendingConfirmation = null
                    showPill("Banking Guard", "VoicePilot paused automatically.", autoHideMs = 3500L)
                }
            }
        }

        serviceScope.launch {
            speechController.state.collect { st ->
                micButton?.setBackgroundResource(
                    if (st.isListening || isVerifyingOwner) R.drawable.bg_keyboard_mic_listening
                    else R.drawable.bg_keyboard_mic_idle
                )
                if (st.isListening) {
                    val body = st.partialText.ifBlank { getString(R.string.listening_now) }
                    showPill("Listening (${st.activeLanguageLabel})", body, autoHideMs = 0L)
                } else if (st.lastError != null) {
                    showPill("VoicePilot", st.lastError, autoHideMs = 2800L)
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
        attachOverlayIfNeeded()
        _isRunning.value = true
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        _isRunning.value = false
        hidePillRunnable?.let { mainHandler.removeCallbacks(it) }
        speechController.destroy()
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
        if (overlayView != null) return
        val view = LayoutInflater.from(this).inflate(R.layout.view_floating_voice_orb, null)
        micButton = view.findViewById(R.id.floating_mic_button)
        statusPill = view.findViewById(R.id.floating_status_pill)
        statusTitle = view.findViewById(R.id.floating_status_title)
        statusBody = view.findViewById(R.id.floating_status_body)

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 320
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
                    if (!moved) onFloatingMicTapped()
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
    }

    private fun onFloatingMicTapped() {
        if (VoicePilotAccessibilityService.bankingPaused.value) {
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
            speechController.startListening(settings.speechLanguageTag)
        }
    }

    private fun handleSpokenCommand(transcript: String) {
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
                maybeContinueAlwaysListening()
                return@launch
            }

            val outcome = executor.execute(parsed, rawTranscript = transcript)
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
                maybeContinueAlwaysListening()
            }
        }
    }

    private suspend fun maybeContinueAlwaysListening() {
        val settings = preferences.getSnapshot()
        if (settings.alwaysListeningEnabled && !VoicePilotAccessibilityService.bankingPaused.value && _isRunning.value) {
            delay(1400L)
            if (!speechController.state.value.isListening && _isRunning.value) {
                speechController.startListening(settings.speechLanguageTag)
            }
        }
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
