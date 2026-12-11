package com.peerless.calculotor

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var mainContainer: LinearLayout
    private lateinit var tvDisplay: TextView
    private lateinit var tvExpression: TextView
    private lateinit var btnStopRecording: Button

    private var currentInput = ""
    private var firstOperand = 0.0
    private var pendingOperator = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        mainContainer = findViewById(R.id.mainContainer)
        tvDisplay = findViewById(R.id.tvDisplay)
        tvExpression = findViewById(R.id.tvExpression)
        btnStopRecording = findViewById(R.id.btnStopRecording)

        setupKeypad()

        btnStopRecording.setOnClickListener {
            stopBackgroundCamera()
        }
    }

    override fun onStart() {
        super.onStart()
        mainContainer.visibility = View.GONE
        authenticateUser()
    }

    override fun onResume() {
        super.onResume()
        updateRecordingButtonState()
    }

    private fun updateRecordingButtonState() {
        val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
        val isRecording = prefs.getBoolean("is_recording", false)
        btnStopRecording.visibility = if (isRecording) View.VISIBLE else View.GONE
    }

    private fun authenticateUser() {
        val biometricManager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL

        if (biometricManager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            unlockCalculator()
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val biometricPrompt = BiometricPrompt(this, executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    unlockCalculator()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    finish()
                }
            })

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Calculotor Security")
            .setSubtitle("প্রবেশ করতে ফোনের পাসওয়ার্ড বা বায়োমেট্রিক দিন")
            .setAllowedAuthenticators(authenticators)
            .build()

        biometricPrompt.authenticate(promptInfo)
    }

    private fun unlockCalculator() {
        mainContainer.visibility = View.VISIBLE
        requestNecessaryPermissions()
        updateRecordingButtonState()
    }

    private fun requestNecessaryPermissions() {
        val perms = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 201)
        }
    }

    private fun setupKeypad() {
        val digits = listOf(
            R.id.btn0 to "0", R.id.btn1 to "1", R.id.btn2 to "2",
            R.id.btn3 to "3", R.id.btn4 to "4", R.id.btn5 to "5",
            R.id.btn6 to "6", R.id.btn7 to "7", R.id.btn8 to "8",
            R.id.btn9 to "9", R.id.btnDot to "."
        )

        for ((id, value) in digits) {
            findViewById<Button>(id).setOnClickListener {
                if (value == "." && currentInput.contains(".")) return@setOnClickListener
                currentInput += value
                tvDisplay.text = currentInput
            }
        }

        val operators = listOf(
            R.id.btnAdd to "+",
            R.id.btnSub to "-",
            R.id.btnMul to "×",
            R.id.btnDiv to "÷",
            R.id.btnPercent to "%"
        )

        for ((id, op) in operators) {
            findViewById<Button>(id).setOnClickListener {
                if (currentInput.isNotEmpty()) {
                    firstOperand = currentInput.toDoubleOrNull() ?: 0.0
                    pendingOperator = op
                    tvExpression.text = "$currentInput $op"
                    currentInput = ""
                }
            }
        }

        findViewById<Button>(R.id.btnClear).setOnClickListener {
            currentInput = ""
            firstOperand = 0.0
            pendingOperator = ""
            tvDisplay.text = "0"
            tvExpression.text = ""
        }

        findViewById<Button>(R.id.btnBack).setOnClickListener {
            if (currentInput.isNotEmpty()) {
                currentInput = currentInput.dropLast(1)
                tvDisplay.text = if (currentInput.isEmpty()) "0" else currentInput
            }
        }

        findViewById<Button>(R.id.btnEquals).setOnClickListener {
            handleEqualsAction()
        }
    }

    private fun handleEqualsAction() {
        val code = currentInput.trim()

        // গোপন কোড চেক (কোনো অপারেটর না থাকলে)
        if (pendingOperator.isEmpty() && code.isNotEmpty()) {
            when (code) {
                "123" -> {
                    clearDisplaySilently()
                    toggleBackgroundVideo(useFrontCamera = true)
                    return
                }
                "234" -> {
                    clearDisplaySilently()
                    toggleBackgroundVideo(useFrontCamera = false)
                    return
                }
                "345" -> {
                    clearDisplaySilently()
                    val intent = Intent(this, MediaVaultActivity::class.java).apply {
                        putExtra("MEDIA_TYPE", "VIDEOS")
                    }
                    startActivity(intent)
                    return
                }
                "456" -> {
                    clearDisplaySilently()
                    toggleIntruderSelfieMode()
                    return
                }
                "567" -> {
                    clearDisplaySilently()
                    val intent = Intent(this, MediaVaultActivity::class.java).apply {
                        putExtra("MEDIA_TYPE", "SELFIES")
                    }
                    startActivity(intent)
                    return
                }
                "678" -> {
                    clearDisplaySilently()
                    showResolutionSettingsDialog()
                    return
                }
                else -> {
                    // যদি Intruder Selfie অপশন চালু থাকে এবং ভুল কোড দিয়ে '=' চাপা হয়
                    val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
                    val intruderEnabled = prefs.getBoolean("intruder_selfie_enabled", false)
                    if (intruderEnabled && code.length >= 3) {
                        triggerIntruderSelfieCapture()
                        clearDisplaySilently()
                        Toast.makeText(this, "Invalid Input", Toast.LENGTH_SHORT).show()
                        return
                    }
                }
            }
        }

        // সাধারণ ক্যালকুলেটর হিসাব
        if (pendingOperator.isNotEmpty() && currentInput.isNotEmpty()) {
            val secondOperand = currentInput.toDoubleOrNull() ?: 0.0
            val result = when (pendingOperator) {
                "+" -> firstOperand + secondOperand
                "-" -> firstOperand - secondOperand
                "×" -> firstOperand * secondOperand
                "÷" -> if (secondOperand != 0.0) firstOperand / secondOperand else 0.0
                "%" -> (firstOperand * secondOperand) / 100.0
                else -> secondOperand
            }

            val formatted = if (result % 1.0 == 0.0) {
                result.toLong().toString()
            } else {
                String.format("%.4f", result).trimEnd('0').trimEnd('.')
            }

            tvExpression.text = ""
            tvDisplay.text = formatted
            currentInput = formatted
            pendingOperator = ""
        }
    }

    private fun clearDisplaySilently() {
        currentInput = ""
        pendingOperator = ""
        tvDisplay.text = "0"
        tvExpression.text = ""
    }

    private fun toggleBackgroundVideo(useFrontCamera: Boolean) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNecessaryPermissions()
            return
        }

        val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
        val isRecording = prefs.getBoolean("is_recording", false)

        if (isRecording) {
            stopBackgroundCamera()
        } else {
            val serviceIntent = Intent(this, BackgroundCameraService::class.java).apply {
                action = "ACTION_START_VIDEO"
                putExtra("USE_FRONT", useFrontCamera)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
            btnStopRecording.visibility = View.VISIBLE
            val camType = if (useFrontCamera) "Front" else "Back"
            Toast.makeText(this, "$camType Video Recording Started", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopBackgroundCamera() {
        val stopIntent = Intent(this, BackgroundCameraService::class.java).apply {
            action = "ACTION_STOP_VIDEO"
        }
        startService(stopIntent)
        btnStopRecording.visibility = View.GONE
        Toast.makeText(this, "Video Saved to Vault", Toast.LENGTH_SHORT).show()
    }

    private fun toggleIntruderSelfieMode() {
        val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
        val current = prefs.getBoolean("intruder_selfie_enabled", false)
        val next = !current
        prefs.edit().putBoolean("intruder_selfie_enabled", next).apply()

        val status = if (next) "ON (Wrong code দিলে Selfie নিবে)" else "OFF"
        Toast.makeText(this, "Wrong Password Selfie: $status", Toast.LENGTH_SHORT).show()
    }

    private fun triggerIntruderSelfieCapture() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        val serviceIntent = Intent(this, BackgroundCameraService::class.java).apply {
            action = "ACTION_TAKE_SELFIE"
        }
        ContextCompat.startForegroundService(this, serviceIntent)
    }

    private fun showResolutionSettingsDialog() {
        val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
        val options = arrayOf("480p (SD - কম মেমোরি)", "720p (HD - স্ট্যান্ডার্ড)", "1080p (Full HD - সর্বোচ্চ)")
        val values = arrayOf("480p", "720p", "1080p")
        val saved = prefs.getString("video_resolution", "720p")
        val checkedItem = values.indexOf(saved).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("Settings: Video Resolution")
            .setSingleChoiceItems(options, checkedItem) { dialog, which ->
                prefs.edit().putString("video_resolution", values[which]).apply()
                Toast.makeText(this, "Resolution set to ${values[which]}", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .setNegativeButton("Close", null)
            .show()
    }
}
