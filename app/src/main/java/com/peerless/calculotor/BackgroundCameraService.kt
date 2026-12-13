package com.peerless.calculotor

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.SurfaceTexture
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BackgroundCameraService : LifecycleService() {

    private var activeRecording: Recording? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var isTakingSelfie = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        createNotificationChannel()

        val notification = NotificationCompat.Builder(this, "CALC_BG_CHANNEL")
            .setContentTitle("Calculotor")
            .setContentText("Background service running")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                501,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(501, notification)
        }

        when (intent?.action) {
            "ACTION_START_VIDEO" -> {
                val useFront = intent.getBooleanExtra("USE_FRONT", true)
                startBackgroundVideoRecording(useFront)
            }
            "ACTION_STOP_VIDEO" -> {
                stopVideoRecordingAndService()
            }
            "ACTION_TAKE_SELFIE" -> {
                captureSilentFrontSelfie()
            }
        }

        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startBackgroundVideoRecording(useFront: Boolean) {
        val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
        val resPref = prefs.getString("video_resolution", "720p") ?: "720p"

        val quality = when (resPref) {
            "480p" -> Quality.SD
            "1080p" -> Quality.FHD
            else -> Quality.HD
        }

        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            try {
                cameraProvider = cameraProviderFuture.get()
                cameraProvider?.unbindAll()

                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(quality))
                    .build()
                val videoCapture = VideoCapture.withOutput(recorder)

                val selector = if (useFront) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }

                cameraProvider?.bindToLifecycle(this, selector, videoCapture)

                val prefix = if (useFront) "FRONT" else "BACK"
                val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                val fileName = "${prefix}_VID_${timeStamp}_${resPref}.mp4"

                val pendingRecording = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val contentValues = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                        put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Calculotor")
                    }
                    val mediaStoreOptions = MediaStoreOutputOptions.Builder(
                        contentResolver,
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    ).setContentValues(contentValues).build()

                    videoCapture.output.prepareRecording(this, mediaStoreOptions)
                } else {
                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Calculotor")
                    if (!dir.exists()) dir.mkdirs()
                    val outputFile = File(dir, fileName)
                    val fileOptions = FileOutputOptions.Builder(outputFile).build()

                    videoCapture.output.prepareRecording(this, fileOptions)
                }

                activeRecording = pendingRecording
                    .withAudioEnabled()
                    .start(ContextCompat.getMainExecutor(this)) { event ->
                        if (event is VideoRecordEvent.Start) {
                            prefs.edit().putBoolean("is_recording", true).apply()
                        } else if (event is VideoRecordEvent.Finalize) {
                            prefs.edit().putBoolean("is_recording", false).apply()
                        }
                    }
            } catch (e: Exception) {
                prefs.edit().putBoolean("is_recording", false).apply()
                stopSelf()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun stopVideoRecordingAndService() {
        try {
            activeRecording?.stop()
            activeRecording = null
            cameraProvider?.unbindAll()
        } catch (_: Throwable) {}

        val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("is_recording", false).apply()
        stopSelf()
    }

    private fun captureSilentFrontSelfie() {
        val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
        // ভিডিও রেকর্ডিং চললে বা ইতিমধ্যে সেলফি তোলার কাজ চললে নতুন করে শুরু করবে না
        if (prefs.getBoolean("is_recording", false) || isTakingSelfie) return
        isTakingSelfie = true

        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            try {
                val provider = cameraProviderFuture.get()
                provider.unbindAll()

                // Samsung ও Android 14+ ডিভাইসে ক্যামেরা সেন্সর সক্রিয় রাখতে ডামি সারফেস প্রিভিউ
                val surfaceTexture = SurfaceTexture(0)
                surfaceTexture.setDefaultBufferSize(640, 480)
                val dummySurface = Surface(surfaceTexture)

                val preview = Preview.Builder().build().apply {
                    setSurfaceProvider { request ->
                        request.provideSurface(dummySurface, ContextCompat.getMainExecutor(this@BackgroundCameraService)) {
                            dummySurface.release()
                            surfaceTexture.release()
                        }
                    }
                }

                val imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()

                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, preview, imageCapture)

                // ক্যামেরা সেন্সর ও আলো অ্যাডজাস্ট হওয়ার জন্য ২.০ সেকেন্ড (2000ms) অপেক্ষা
                Handler(Looper.getMainLooper()).postDelayed({
                    try {
                        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                        val fileName = "INTRUDER_${timeStamp}.jpg"
                        var pendingUri: Uri? = null

                        val outputOptions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val contentValues = ContentValues().apply {
                                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Calculotor")
                                put(MediaStore.Images.Media.IS_PENDING, 1)
                            }
                            val uri = contentResolver.insert(
                                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                contentValues
                            )
                            pendingUri = uri
                            if (uri != null) {
                                val outStream = contentResolver.openOutputStream(uri)
                                if (outStream != null) {
                                    ImageCapture.OutputFileOptions.Builder(outStream).build()
                                } else {
                                    ImageCapture.OutputFileOptions.Builder(
                                        contentResolver,
                                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                        contentValues
                                    ).build()
                                }
                            } else {
                                ImageCapture.OutputFileOptions.Builder(
                                    contentResolver,
                                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                    contentValues
                                ).build()
                            }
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
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pendingUri != null) {
                                        val updateValues = ContentValues().apply {
                                            put(MediaStore.Images.Media.IS_PENDING, 0)
                                        }
                                        contentResolver.update(pendingUri!!, updateValues, null, null)
                                    } else {
                                        outputFileResults.savedUri?.path?.let { path ->
                                            MediaScannerConnection.scanFile(this@BackgroundCameraService, arrayOf(path), null, null)
                                        }
                                    }
                                    // ফাইল নিরাপদে সেভ হওয়ার জন্য আরও ১.৫ সেকেন্ড (1500ms) ক্যামেরা চালু রেখে তারপর বন্ধ হবে
                                    releaseCameraAndStop(provider, 1500L)
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pendingUri != null) {
                                        try { contentResolver.delete(pendingUri!!, null, null) } catch (_: Throwable) {}
                                    }
                                    releaseCameraAndStop(provider, 500L)
                                }
                            }
                        )
                    } catch (_: Throwable) {
                        releaseCameraAndStop(provider, 500L)
                    }
                }, 2000L)

            } catch (_: Throwable) {
                isTakingSelfie = false
                stopSelf()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun releaseCameraAndStop(provider: ProcessCameraProvider, delayMs: Long) {
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                provider.unbindAll()
            } catch (_: Throwable) {}
            isTakingSelfie = false
            stopSelf()
        }, delayMs)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                "CALC_BG_CHANNEL",
                "Calculotor Background Service",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return null
    }
}
