package com.peerless.calculotor

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var tvDisplay: TextView
    private lateinit var tvExpression: TextView
    private lateinit var btnStopRecording: View

    private var currentInput = ""
    private var firstOperand = 0.0
    private var pendingOperator = ""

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

        val btnEquals = findViewById<Button>(R.id.btnEquals)
        btnEquals.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    isLongHoldTriggered = false
                    holdHandler.postDelayed(holdRunnable, 500L) // আধা সেকেন্ড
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

    private fun onEqualsHeldForHalfSecond() {
        val code = currentInput.trim()
        val validCodes = setOf("123", "234", "345", "456", "567", "678")

        if (pendingOperator.isEmpty() && code in validCodes) {
            promptBiometricOrPassword {
                executeSecretAction(code)
            }
        } else {
            val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
            val intruderEnabled = prefs.getBoolean("intruder_selfie_enabled", false)
            if (intruderEnabled && code.isNotEmpty()) {
                captureDirectFrontSelfie()
                clearDisplaySilently()
                Toast.makeText(this, "Invalid Code", Toast.LENGTH_SHORT).show()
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
                    val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
                    if (prefs.getBoolean("intruder_selfie_enabled", false)) {
                        captureDirectFrontSelfie()
                    }
                    clearDisplaySilently()
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
                    if (prefs.getBoolean("intruder_selfie_enabled", false)) {
                        captureDirectFrontSelfie()
                    }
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
            "456" -> toggleIntruderSelfieMode()
            "567" -> {
                val intent = Intent(this, MediaVaultActivity::class.java).apply {
                    putExtra("MEDIA_TYPE", "SELFIES")
                }
                startActivity(intent)
            }
            "678" -> showResolutionSettingsDialog()
        }
    }

    private fun performNormalCalculation() {
        if (pendingOperator.isEmpty() && currentInput.isNotEmpty()) {
            val code = currentInput.trim()
            val validCodes = setOf("123", "234", "345", "456", "567", "678")
            val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
            if (prefs.getBoolean("intruder_selfie_enabled", false) && code !in validCodes) {
                captureDirectFrontSelfie()
            }
            return
        }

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
            Toast.makeText(this, "$camType Camera Recording Started", Toast.LENGTH_SHORT).show()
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

    private fun toggleIntruderSelfieMode() {
        val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
        val current = prefs.getBoolean("intruder_selfie_enabled", false)
        val next = !current
        prefs.edit().putBoolean("intruder_selfie_enabled", next).apply()

        val status = if (next) "ON" else "OFF"
        Toast.makeText(this, "Wrong Password Selfie: $status", Toast.LENGTH_SHORT).show()
    }

    // সরাসরি MainActivity থেকে প্রিভিউ ছাড়াই ফ্রন্ট ক্যামেরায় নিঃশব্দ সেলফি ক্যাপচার
    private fun captureDirectFrontSelfie() {
        val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean("is_recording", false)) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return
        }

        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            try {
                val provider = cameraProviderFuture.get()
                provider.unbindAll()

                val imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()

                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, imageCapture)

                holdHandler.postDelayed({
                    try {
                        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                        val fileName = "INTRUDER_${timeStamp}.jpg"

                        val outputOptions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val contentValues = ContentValues().apply {
                                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Calculotor")
                            }
                            ImageCapture.OutputFileOptions.Builder(
                                contentResolver,
                                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                contentValues
                            ).build()
                        } else {
                            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Calculotor")
                            if (!dir.exists()) dir.mkdirs()
                            val photoFile = File(dir, fileName)
                            ImageCapture.OutputFileOptions.Builder(photoFile).build()
                        }

                        imageCapture.takePicture(
                            outputOptions,
                            ContextCompat.getMainExecutor(this),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                    provider.unbindAll()
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    provider.unbindAll()
                                }
                            }
                        )
                    } catch (_: Throwable) {
                        provider.unbindAll()
                    }
                }, 400L)
            } catch (_: Throwable) {}
        }, ContextCompat.getMainExecutor(this))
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
                Toast.makeText(this, "Resolution set to ${values[which]}", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .setNegativeButton("Close", null)
            .show()
    }
}
