package com.example.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import com.example.accessibility.VoicePilotAccessibilityService

data class PermissionSnapshot(
    val micGranted: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val overlayGranted: Boolean = false,
    val notificationsGranted: Boolean = true,
    val keyboardEnabled: Boolean = false,
    val keyboardSelected: Boolean = false,
    val canWriteSystemSettings: Boolean = false
) {
    val completedCount: Int
        get() = listOf(
            micGranted,
            accessibilityEnabled,
            keyboardEnabled,
            overlayGranted,
            notificationsGranted
        ).count { it }

    val totalCount: Int = 5
}

object PermissionChecker {
    fun inspect(context: Context): PermissionSnapshot {
        val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

        val overlay = Settings.canDrawOverlays(context)
        val canWriteSystem = Settings.System.canWrite(context)

        val notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val pkg = context.packageName
        val keyboardEnabled = imm.enabledInputMethodList.any { it.packageName == pkg }

        val defaultIme = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        } catch (_: Exception) {
            ""
        }
        val keyboardSelected = defaultIme.contains(pkg)

        val accessibilityEnabled = VoicePilotAccessibilityService.isConnected.value || try {
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            enabledServices.contains(pkg) && enabledServices.contains("VoicePilotAccessibilityService")
        } catch (_: Exception) {
            false
        }

        return PermissionSnapshot(
            micGranted = mic,
            accessibilityEnabled = accessibilityEnabled,
            overlayGranted = overlay,
            notificationsGranted = notifications,
            keyboardEnabled = keyboardEnabled,
            keyboardSelected = keyboardSelected,
            canWriteSystemSettings = canWriteSystem
        )
    }
}
