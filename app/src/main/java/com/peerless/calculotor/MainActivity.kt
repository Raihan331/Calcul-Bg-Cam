package com.peerless.calculotor

import android.Manifest
import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var tvDisplay: TextView
    private lateinit var tvExpression: TextView
    private lateinit var btnStopRecording: View

    private var currentInput = ""
    private var firstOperand: Double? = null
    private var pendingOperator = ""
    private var justCalculated = false

    private val holdHandler = Handler(Looper.getMainLooper())
    private var isLongHoldTriggered = false
    private val holdRunnable = Runnable {
        isLongHoldTriggered = true
        onEqualsHeldForHalfSecond()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvDisplay = findViewById(R.id.tvDisplay)
        tvExpression = findViewById(R.id.tvExpression)
        btnStopRecording = findViewById(R.id.btnStopRecording)

        requestNecessaryPermissions()
        setupKeypad()

        btnStopRecording.setOnClickListener {
            stopBackgroundCamera()
        }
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

    private fun requestNecessaryPermissions() {
        val perms = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
            perms.add(Manifest.permission.READ_MEDIA_VIDEO)
            perms.add(Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 201)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupKeypad() {
        val digits = listOf(
            R.id.btn0 to "0", R.id.btn1 to "1", R.id.btn2 to "2",
            R.id.btn3 to "3", R.id.btn4 to "4", R.id.btn5 to "5",
            R.id.btn6 to "6", R.id.btn7 to "7", R.id.btn8 to "8",
            R.id.btn9 to "9", R.id.btnDot to "."
        )

        for ((id, value) in digits) {
            findViewById<Button>(id).setOnClickListener {
                if (justCalculated) {
                    currentInput = ""
                    justCalculated = false
                }
                if (value == ".") {
                    if (currentInput.contains(".")) return@setOnClickListener
                    currentInput = if (currentInput.isEmpty() || currentInput == "-") {
                        "${currentInput}0."
                    } else {
                        "$currentInput."
                    }
                } else {
                    if (currentInput == "0") {
                        currentInput = value
                    } else if (currentInput == "-0") {
                        currentInput = "-$value"
                    } else {
                        currentInput += value
                    }
                }
                tvDisplay.text = currentInput
            }
        }

        val operators = listOf(
            R.id.btnAdd to "+",
            R.id.btnSub to "-",
            R.id.btnMul to "×",
            R.id.btnDiv to "÷"
        )

        for ((id, op) in operators) {
            findViewById<Button>(id).setOnClickListener {
                handleOperatorClick(op)
            }
        }

        // আসল ক্যালকুলেটরের মতো % বাটন (যেমন: 200% = 2, এবং 200 + 10% = 220)
        findViewById<Button>(R.id.btnPercent).setOnClickListener {
            handlePercentClick()
        }

        findViewById<Button>(R.id.btnClear).setOnClickListener {
            clearDisplaySilently()
        }

        findViewById<Button>(R.id.btnBack).setOnClickListener {
            if (justCalculated) {
                justCalculated = false
            }
            if (currentInput.isNotEmpty()) {
                currentInput = currentInput.dropLast(1)
                if (currentInput == "-") currentInput = ""
                tvDisplay.text = if (currentInput.isEmpty()) "0" else currentInput
            }
        }

        val btnEquals = findViewById<Button>(R.id.btnEquals)
        btnEquals.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    isLongHoldTriggered = false
                    holdHandler.postDelayed(holdRunnable, 500L)
                    false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    holdHandler.removeCallbacks(holdRunnable)
                    if (!isLongHoldTriggered && event.action == MotionEvent.ACTION_UP) {
                        performNormalCalculation()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun handleOperatorClick(op: String) {
        // শুরুতে মাইনাস চিহ্ন দিয়ে নেগেটিভ সংখ্যা লেখার সুবিধা
        if (currentInput.isEmpty() && firstOperand == null && op == "-") {
            currentInput = "-"
            tvDisplay.text = currentInput
            return
        }

        if (currentInput == "-") return

        if (currentInput.isNotEmpty()) {
            val enteredVal = currentInput.toDoubleOrNull() ?: return
            if (firstOperand != null && pendingOperator.isNotEmpty()) {
                // চেইন ক্যালকুলেশন: যেমন 1 + 1 দেওয়ার পর আবার + চাপলে আগে 2 হিসাব হবে
                val intermediate = compute(firstOperand!!, enteredVal, pendingOperator)
                if (intermediate == null) {
                    showMathError()
                    return
                }
                firstOperand = intermediate
                val formatted = formatNumber(intermediate)
                tvDisplay.text = formatted
                tvExpression.text = "$formatted $op"
            } else {
                firstOperand = enteredVal
                tvExpression.text = "${formatNumber(enteredVal)} $op"
            }
            pendingOperator = op
            currentInput = ""
            justCalculated = false
        } else if (firstOperand != null) {
            // ভুল করে + চাপার পর - বা × চাপলে অপারেটর পরিবর্তন হবে
            pendingOperator = op
            tvExpression.text = "${formatNumber(firstOperand!!)} $op"
        }
    }

    private fun handlePercentClick() {
        val currentVal = if (currentInput.isNotEmpty() && currentInput != "-") {
            currentInput.toDoubleOrNull()
        } else if (justCalculated && firstOperand != null) {
            firstOperand
        } else {
            null
        } ?: return

        val percentResult = if (firstOperand != null && (pendingOperator == "+" || pendingOperator == "-")) {
            // যেমন: 500 + 10% চাপলে 10% এর মান হবে 50
            (firstOperand!! * currentVal) / 100.0
        } else {
            // যেমন: 50% চাপলে 0.5 বা 500 × 10% চাপলে 0.1
            currentVal / 100.0
        }

        val formatted = formatNumber(percentResult)
        currentInput = formatted
        tvDisplay.text = formatted
        justCalculated = false
    }

    private fun performNormalCalculation() {
        if (firstOperand != null && pendingOperator.isNotEmpty()) {
            val secondVal = if (currentInput.isNotEmpty() && currentInput != "-") {
                currentInput.toDoubleOrNull() ?: 0.0
            } else {
                // সংখ্যা না দিয়ে = চাপলে প্রথম সংখ্যাকেই দ্বিতীয় সংখ্যা ধরবে (যেমন 5 + = দিলে 10)
                firstOperand!!
            }

            val result = compute(firstOperand!!, secondVal, pendingOperator)
            if (result == null) {
                showMathError()
                return
            }

            val formatted = formatNumber(result)
            tvExpression.text = "${formatNumber(firstOperand!!)} $pendingOperator ${formatNumber(secondVal)} ="
            tvDisplay.text = formatted
            currentInput = formatted
            firstOperand = null
            pendingOperator = ""
            justCalculated = true
        }
    }

    private fun compute(a: Double, b: Double, op: String): Double? {
        return when (op) {
            "+" -> a + b
            "-" -> a - b
            "×" -> a * b
            "÷" -> if (b == 0.0) null else a / b
            else -> b
        }
    }

    private fun formatNumber(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return "Error"
        return try {
            val bd = BigDecimal.valueOf(value)
                .setScale(8, RoundingMode.HALF_UP)
                .stripTrailingZeros()
            if (bd.compareTo(BigDecimal.ZERO) == 0) "0" else bd.toPlainString()
        } catch (_: Exception) {
            if (value % 1.0 == 0.0) {
                value.toLong().toString()
            } else {
                String.format(Locale.US, "%.8f", value).trimEnd('0').trimEnd('.')
            }
        }
    }

    private fun showMathError() {
        currentInput = ""
        firstOperand = null
        pendingOperator = ""
        justCalculated = false
        tvExpression.text = ""
        tvDisplay.text = "Error"
    }

    private fun onEqualsHeldForHalfSecond() {
        val code = currentInput.trim()
        val noLockCodes = setOf("123", "234")
        val lockCodes = setOf("345", "456", "567", "678")

        if (pendingOperator.isEmpty() && firstOperand == null) {
            if (code in noLockCodes) {
                executeSecretAction(code)
            } else if (code in lockCodes) {
                promptBiometricOrPassword {
                    executeSecretAction(code)
                }
            }
        }
    }

    private fun promptBiometricOrPassword(onSuccess: () -> Unit) {
        val biometricManager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL

        if (biometricManager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            onSuccess()
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val biometricPrompt = BiometricPrompt(this, executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    clearDisplaySilently()
                }
            })

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Verify Identity")
            .setSubtitle("গোপন অপশন চালু করতে বায়োমেট্রিক বা পাসওয়ার্ড দিন")
            .setAllowedAuthenticators(authenticators)
            .build()

        biometricPrompt.authenticate(promptInfo)
    }

    private fun executeSecretAction(code: String) {
        clearDisplaySilently()
        when (code) {
            "123" -> toggleBackgroundVideo(useFrontCamera = true)
            "234" -> toggleBackgroundVideo(useFrontCamera = false)
            "345" -> {
                val intent = Intent(this, MediaVaultActivity::class.java).apply {
                    putExtra("MEDIA_TYPE", "VIDEOS")
                }
                startActivity(intent)
            }
            "456" -> toggleLockScreenIntruderSelfie()
            "567" -> {
                val intent = Intent(this, MediaVaultActivity::class.java).apply {
                    putExtra("MEDIA_TYPE", "SELFIES")
                }
                startActivity(intent)
            }
            "678" -> showResolutionSettingsDialog()
        }
    }

    private fun clearDisplaySilently() {
        currentInput = ""
        firstOperand = null
        pendingOperator = ""
        justCalculated = false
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
        }
    }

    private fun stopBackgroundCamera() {
        val stopIntent = Intent(this, BackgroundCameraService::class.java).apply {
            action = "ACTION_STOP_VIDEO"
        }
        startService(stopIntent)
        btnStopRecording.visibility = View.GONE
        Toast.makeText(this, "Off", Toast.LENGTH_SHORT).show()
    }

    private fun toggleLockScreenIntruderSelfie() {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val adminComponent = ComponentName(this, LockScreenAdminReceiver::class.java)
        val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)

        if (!dpm.isAdminActive(adminComponent)) {
            prefs.edit().putBoolean("intruder_selfie_enabled", true).apply()
            val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "লকস্ক্রিনে ভুল পাসওয়ার্ড দিলে সেলফি তোলার জন্য Activate করুন।"
                )
            }
            startActivity(intent)
            return
        }

        if (!Settings.canDrawOverlays(this)) {
            prefs.edit().putBoolean("intruder_selfie_enabled", true).apply()
            val overlayIntent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(overlayIntent)
            return
        }

        val current = prefs.getBoolean("intruder_selfie_enabled", false)
        val next = !current
        prefs.edit().putBoolean("intruder_selfie_enabled", next).apply()
    }

    private fun showResolutionSettingsDialog() {
        val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
        val options = arrayOf("480p (SD)", "720p (HD)", "1080p (Full HD)")
        val values = arrayOf("480p", "720p", "1080p")
        val saved = prefs.getString("video_resolution", "720p")
        val checkedItem = values.indexOf(saved).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("Settings: Video Resolution")
            .setSingleChoiceItems(options, checkedItem) { dialog, which ->
                prefs.edit().putString("video_resolution", values[which]).apply()
                dialog.dismiss()
            }
            .setNegativeButton("Close", null)
            .show()
    }
}
