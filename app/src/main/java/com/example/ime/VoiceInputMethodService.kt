package com.example.ime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.voice.EnglishGrammarFixer

/**
 * Custom Android InputMethodService providing an English-only voice keyboard
 * with automatic grammar and punctuation repair.
 */
class VoiceInputMethodService : InputMethodService() {

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var grammarFixEnabled = true

    private var lastCommittedFixed: String? = null
    private var lastCommittedRaw: String? = null

    private var statusText: TextView? = null
    private var micButton: ImageButton? = null
    private var micLabel: TextView? = null
    private var grammarButton: Button? = null
    private var undoButton: Button? = null

    override fun onCreateInputView(): View {
        val view = layoutInflater.inflate(R.layout.view_voice_keyboard, null)

        statusText = view.findViewById(R.id.kb_status_text)
        micButton = view.findViewById(R.id.kb_btn_mic)
        micLabel = view.findViewById(R.id.kb_mic_label)
        grammarButton = view.findViewById(R.id.kb_btn_grammar)
        undoButton = view.findViewById(R.id.kb_btn_undo)

        micButton?.setOnClickListener {
            if (isListening) {
                stopVoiceInput()
            } else {
                startVoiceInput()
            }
        }

        grammarButton?.setOnClickListener {
            grammarFixEnabled = !grammarFixEnabled
            updateGrammarButtonUi()
        }

        undoButton?.setOnClickListener {
            revertLastGrammarFix()
        }

        view.findViewById<Button>(R.id.kb_key_period)?.setOnClickListener { commitRaw(". ") }
        view.findViewById<Button>(R.id.kb_key_comma)?.setOnClickListener { commitRaw(", ") }
        view.findViewById<Button>(R.id.kb_key_question)?.setOnClickListener { commitRaw("? ") }
        view.findViewById<Button>(R.id.kb_key_exclaim)?.setOnClickListener { commitRaw("! ") }
        view.findViewById<Button>(R.id.kb_btn_space)?.setOnClickListener { commitRaw(" ") }

        view.findViewById<Button>(R.id.kb_btn_backspace)?.setOnClickListener {
            currentInputConnection?.deleteSurroundingText(1, 0)
        }
        view.findViewById<Button>(R.id.kb_btn_backspace)?.setOnLongClickListener {
            // Delete previous word on long press
            val before = currentInputConnection?.getTextBeforeCursor(40, 0)?.toString().orEmpty()
            val trimmed = before.trimEnd()
            val lastSpace = trimmed.lastIndexOf(' ')
            val countToDelete = if (lastSpace >= 0) before.length - lastSpace else before.length
            if (countToDelete > 0) {
                currentInputConnection?.deleteSurroundingText(countToDelete, 0)
            }
            true
        }

        view.findViewById<Button>(R.id.kb_btn_enter)?.setOnClickListener {
            handleEnterAction()
        }

        view.findViewById<Button>(R.id.kb_btn_next_ime)?.setOnClickListener {
            switchKeyboard()
        }

        updateGrammarButtonUi()
        updateMicVisuals(false)
        return view
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        stopVoiceInput()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopVoiceInput()
    }

    private fun startVoiceInput() {
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            statusText?.text = getString(R.string.kb_need_mic)
            val openApp = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(openApp)
            return
        }

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            statusText?.text = "Speech recognition unavailable on this device"
            return
        }

        stopVoiceInput()

        val sr = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListening = true
                updateMicVisuals(true)
                statusText?.text = getString(R.string.kb_listening)
            }

            override fun onBeginningOfSpeech() = Unit

            override fun onRmsChanged(rmsdB: Float) {
                val scale = (1f + ((rmsdB + 2f) / 36f).coerceIn(0f, 0.16f))
                micButton?.scaleX = scale
                micButton?.scaleY = scale
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                isListening = false
                updateMicVisuals(false)
            }

            override fun onError(error: Int) {
                isListening = false
                updateMicVisuals(false)
                statusText?.text = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "No English speech heard. Tap mic to retry."
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Timed out. Tap mic and speak."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> getString(R.string.kb_need_mic)
                    else -> "Could not recognize speech. Tap mic again."
                }
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                updateMicVisuals(false)
                val raw = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                    .trim()
                if (raw.isNotEmpty()) {
                    commitDictatedEnglish(raw)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (partial.isNotBlank()) {
                    statusText?.text = partial
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "en-US")
            putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        isListening = true
        updateMicVisuals(true)
        sr.startListening(intent)
    }

    private fun stopVoiceInput() {
        try {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
        isListening = false
        updateMicVisuals(false)
    }

    private fun commitDictatedEnglish(rawSpoken: String) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        val needsLeadingSpace = before.isNotEmpty() && !before.last().isWhitespace()

        val result = if (grammarFixEnabled) {
            EnglishGrammarFixer.fix(rawSpoken, addEndingPunctuation = true)
        } else {
            com.example.voice.GrammarFixResult(rawSpoken, rawSpoken, emptyList())
        }

        val prefix = if (needsLeadingSpace) " " else ""
        val committed = prefix + result.fixed
        ic.commitText(committed, 1)

        if (grammarFixEnabled && result.fixed != rawSpoken) {
            lastCommittedFixed = committed
            lastCommittedRaw = prefix + rawSpoken
            undoButton?.visibility = View.VISIBLE
            statusText?.text = "Fixed: ${result.fixed}"
        } else {
            lastCommittedFixed = null
            lastCommittedRaw = null
            undoButton?.visibility = View.GONE
            statusText?.text = "Typed: ${result.fixed}"
        }
    }

    private fun revertLastGrammarFix() {
        val fixed = lastCommittedFixed ?: return
        val raw = lastCommittedRaw ?: return
        val ic = currentInputConnection ?: return

        val before = ic.getTextBeforeCursor(fixed.length, 0)?.toString().orEmpty()
        if (before == fixed) {
            ic.deleteSurroundingText(fixed.length, 0)
            ic.commitText(raw, 1)
            statusText?.text = "Reverted to raw speech"
        }
        lastCommittedFixed = null
        lastCommittedRaw = null
        undoButton?.visibility = View.GONE
    }

    private fun commitRaw(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    private fun handleEnterAction() {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo
        val actionId = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        if (actionId != EditorInfo.IME_ACTION_NONE && actionId != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(actionId)
        } else {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
    }

    private fun switchKeyboard() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (!switchToNextInputMethod(false)) {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showInputMethodPicker()
            }
        } else {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }
    }

    private fun updateGrammarButtonUi() {
        grammarButton?.text = if (grammarFixEnabled) {
            getString(R.string.kb_grammar_on)
        } else {
            getString(R.string.kb_grammar_off)
        }
        grammarButton?.setTextColor(
            if (grammarFixEnabled) Color.parseColor("#34D399") else Color.parseColor("#94A3B8")
        )
    }

    private fun updateMicVisuals(listening: Boolean) {
        micButton?.setBackgroundResource(
            if (listening) R.drawable.bg_keyboard_mic_listening else R.drawable.bg_keyboard_mic_idle
        )
        micButton?.scaleX = 1f
        micButton?.scaleY = 1f
        micLabel?.text = if (listening) "TAP TO STOP" else "ENGLISH VOICE"
        micLabel?.setTextColor(
            if (listening) Color.parseColor("#FCA5A5") else Color.parseColor("#94A3B8")
        )
    }
}
