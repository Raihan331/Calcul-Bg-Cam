package com.peerless.calculotor

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.MediaStore
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SelfieCaptureActivity : ComponentActivity() {

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null
    private var isPhotoCaptured = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(false)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }

        window.attributes = window.attributes.apply {
            alpha = 0.01f
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            finish()
            return
        }

        startBackgroundThread()
        openFrontCameraAndCapture()
    }

    private fun startBackgroundThread() {
        backgroundThread = HandlerThread("Camera2SelfieThread").also { it.start() }
        backgroundHandler = Handler(backgroundThread!!.looper)
    }

    @SuppressLint("MissingPermission")
    private fun openFrontCameraAndCapture() {
        try {
            val manager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            var frontCameraId: String? = null

            for (id in manager.cameraIdList) {
                val characteristics = manager.getCameraCharacteristics(id)
                val facing = characteristics.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    frontCameraId = id
                    break
                }
            }

            if (frontCameraId == null) {
                showToast("No Front Camera Found")
                cleanupAndFinish()
                return
            }

            imageReader = ImageReader.newInstance(1280, 720, ImageFormat.JPEG, 2)
            imageReader?.setOnImageAvailableListener({ reader ->
                if (isPhotoCaptured) return@setOnImageAvailableListener
                val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                isPhotoCaptured = true

                val buffer = image.planes[0].buffer
                val bytes = ByteArray(buffer.remaining())
                buffer.get(bytes)
                image.close()

                saveJpegBytesToGallery(bytes)
                cleanupAndFinish()
            }, backgroundHandler)

            manager.openCamera(frontCameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    createCaptureSessionAndShoot()
                }

                override fun onDisconnected(camera: CameraDevice) {
                    cleanupAndFinish()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    showToast("Camera2 Error: $error")
                    cleanupAndFinish()
                }
            }, backgroundHandler)

        } catch (t: Throwable) {
            showToast("Open Error: ${t.message}")
            cleanupAndFinish()
        }
    }

    private fun createCaptureSessionAndShoot() {
        try {
            val device = cameraDevice ?: return
            val reader = imageReader ?: return
            val surface = reader.surface

            @Suppress("DEPRECATION")
            device.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    captureSession = session
                    try {
                        val captureBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                            addTarget(surface)
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                            set(CaptureRequest.JPEG_ORIENTATION, 270)
                        }

                        // এক্সপোজার ঠিক হওয়ার জন্য ৫০০ms পর শট নেওয়া
                        backgroundHandler?.postDelayed({
                            try {
                                session.capture(captureBuilder.build(), null, backgroundHandler)
                            } catch (t: Throwable) {
                                showToast("Shoot Error: ${t.message}")
                                cleanupAndFinish()
                            }
                        }, 500L)
                    } catch (t: Throwable) {
                        showToast("Request Error: ${t.message}")
                        cleanupAndFinish()
                    }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    showToast("Session Configure Failed")
                    cleanupAndFinish()
                }
            }, backgroundHandler)
        } catch (t: Throwable) {
            showToast("Session Error: ${t.message}")
            cleanupAndFinish()
        }
    }

    private fun saveJpegBytesToGallery(bytes: ByteArray) {
        try {
            val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val fileName = "INTRUDER_${timeStamp}.jpg"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val contentValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Calculotor")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }

                val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                    }
                    val updateValues = ContentValues().apply {
                        put(MediaStore.Images.Media.IS_PENDING, 0)
                    }
                    contentResolver.update(uri, updateValues, null, null)
                    showToast("Selfie Saved")
                }
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Calculotor")
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, fileName)
                FileOutputStream(file).use { out ->
                    out.write(bytes)
                }
                MediaScannerConnection.scanFile(this, arrayOf(file.absolutePath), null, null)
                showToast("Selfie Saved")
            }
        } catch (t: Throwable) {
            showToast("Save Error: ${t.message}")
        }
    }

    private fun showToast(msg: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
        }
    }

    private fun cleanupAndFinish() {
        try {
            captureSession?.close()
            cameraDevice?.close()
            imageReader?.close()
            backgroundThread?.quitSafely()
        } catch (_: Throwable) {}

        Handler(Looper.getMainLooper()).post {
            finish()
        }
    }

    override fun onDestroy() {
        try {
            captureSession?.close()
            cameraDevice?.close()
            imageReader?.close()
            backgroundThread?.quitSafely()
        } catch (_: Throwable) {}
        super.onDestroy()
    }
}
