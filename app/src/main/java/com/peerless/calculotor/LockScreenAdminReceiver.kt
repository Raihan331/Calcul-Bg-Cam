package com.peerless.calculotor

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.os.UserHandle

class LockScreenAdminReceiver : DeviceAdminReceiver() {

    override fun onPasswordFailed(context: Context, intent: Intent, user: UserHandle) {
        super.onPasswordFailed(context, intent, user)
        launchTransparentSelfieActivity(context)
    }

    @Deprecated("Deprecated in Java")
    override fun onPasswordFailed(context: Context, intent: Intent) {
        super.onPasswordFailed(context, intent)
        launchTransparentSelfieActivity(context)
    }

    private fun launchTransparentSelfieActivity(context: Context) {
        val prefs = context.getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
        val isEnabled = prefs.getBoolean("intruder_selfie_enabled", false)
        val isRecording = prefs.getBoolean("is_recording", false)

        if (!isEnabled || isRecording) return

        try {
            val captureIntent = Intent(context, SelfieCaptureActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            context.startActivity(captureIntent)
        } catch (_: Throwable) {}
    }
}
