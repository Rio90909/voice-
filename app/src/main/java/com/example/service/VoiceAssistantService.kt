package com.example.service

import android.content.Intent
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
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
 */
class VoiceAssistantService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
    }

    override fun onNewSession(bundle: android.os.Bundle?): VoiceInteractionSession {
        return VoiceAssistantSession(this)
    }
}

class VoiceAssistantSession(
    private val service: VoiceInteractionService
) : VoiceInteractionSession(service) {

    override fun onHandleAssistData(data: android.os.Bundle?) {
        super.onHandleAssistData(data)
        openVoicePilot()
    }

    override fun onHandleAssist(
        data: android.os.Bundle?,
        structuredData: android.os.Bundle?,
        content: android.content.ContentProviderClient?
    ) {
        super.onHandleAssist(data, structuredData, content)
        openVoicePilot()
    }

    private fun openVoicePilot() {
        val intent = Intent(service, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        service.startActivity(intent)
        finish()
    }
}
