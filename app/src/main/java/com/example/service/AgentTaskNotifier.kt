package com.example.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.MainActivity
import com.example.R

/**
 * v3 Phase 2 fix #30 — push-style notifications for agent tasks.
 *
 * Local notifications (no server): when a background agent task finishes,
 * Rio gets a notification + the result is saved in the Tasks section.
 * Also used for the morning voice-briefing reminder.
 *
 * Honest limit: true Firebase Cloud Messaging is NOT wired here — the
 * firebase-messaging dependency is not in this app's build, and FCM needs
 * a server sender + a VAPID/server key Rio would have to add. Local
 * notifications cover the same "tell me when it is done" job on this
 * phone, with no account or key needed.
 */
object AgentTaskNotifier {
    private const val CHANNEL_ID = "voicepilot_tasks"
    private const val CHANNEL_NAME = "VoicePilot Tasks"

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        CHANNEL_NAME,
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply { description = "Agent task results and reminders" }
                )
            }
        }
    }

    fun notifyTaskDone(context: Context, instruction: String, result: String) {
        ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_voicepilot_logo)
            .setContentTitle("Your task is done")
            .setContentText(result.take(120))
            .setStyle(NotificationCompat.BigTextStyle().bigText("Task: $instruction\n\n$result"))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        runCatching {
            NotificationManagerCompat.from(context)
                .notify(instruction.hashCode(), notification)
        }
    }

    fun notifyReminder(context: Context, title: String, body: String) {
        ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context, 1, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_voicepilot_logo)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(title.hashCode(), notification)
        }
    }
}
