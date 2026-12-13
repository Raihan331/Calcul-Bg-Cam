package com.peerless.calculotor

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.os.UserHandle
import androidx.core.content.ContextCompat

class LockScreenAdminReceiver : DeviceAdminReceiver() {

    override fun onPasswordFailed(context: Context, intent: Intent, user: UserHandle) {
        super.onPasswordFailed(context, intent, user)
        triggerBackgroundSelfieService(context)
    }

    @Deprecated("Deprecated in Java")
    override fun onPasswordFailed(context: Context, intent: Intent) {
        super.onPasswordFailed(context, intent)
        triggerBackgroundSelfieService(context)
    }

    private fun triggerBackgroundSelfieService(context: Context) {
        val prefs = context.getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
        val isEnabled = prefs.getBoolean("intruder_selfie_enabled", false)
        val isRecording = prefs.getBoolean("is_recording", false)

        if (!isEnabled || isRecording) return

        try {
            val serviceIntent = Intent(context, BackgroundCameraService::class.java).apply {
                action = "ACTION_TAKE_SELFIE"
            }
            ContextCompat.startForegroundService(context, serviceIntent)
        } catch (_: Throwable) {}
    }
}
