package com.example.service

import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import com.example.MainActivity

/**
 * v3 Phase 2 fix #20 — VoicePilot as the default assistant app.
 *
 * This makes Android offer VoicePilot in Settings → Default apps →
 * Digital assistant app. When Rio picks it there, the assistant button
 * / long-press power opens VoicePilot instead of Google.
 *
 * Android only lets the USER choose the default assistant — no app can
 * set itself. So this service only registers VoicePilot as a choice;
 * Rio picks it himself in Settings.
 *
 * API note: the session is created by VoiceInteractionSessionService,
 * not by VoiceInteractionService — onNewSession lives on the session
 * service. The assist callback is onHandleAssist(Bundle, AssistStructure,
 * AssistContent); there is no onHandleAssistData on VoiceInteractionSession.
 */
class VoiceAssistantService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
    }
}

class VoiceAssistantSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession {
        return VoiceAssistantSession(this)
    }
}

class VoiceAssistantSession(
    context: Context
) : VoiceInteractionSession(context) {

    override fun onHandleAssist(
        data: Bundle?,
        structure: AssistStructure?,
        content: AssistContent?
    ) {
        super.onHandleAssist(data, structure, content)
        openVoicePilot()
    }

    private fun openVoicePilot() {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        context.startActivity(intent)
        finish()
    }
}
