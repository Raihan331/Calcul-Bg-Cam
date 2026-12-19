package com.peerless.calculotor

import android.app.Dialog
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.MediaController
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.io.File

class MediaVaultActivity : AppCompatActivity() {

    data class MediaItem(val name: String, val uri: Uri, val sizeKb: Long)

    private lateinit var listView: ListView
    private lateinit var tvHeader: TextView
    private var mediaItems: MutableList<MediaItem> = mutableListOf()
    private var mediaType = "VIDEOS"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        mediaType = intent.getStringExtra("MEDIA_TYPE") ?: "VIDEOS"
        val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
        val videoCode = prefs.getString("code_video_vault", "345") ?: "345"
        val selfieCode = prefs.getString("code_selfie_vault", "567") ?: "567"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val btnBack = Button(this).apply {
            text = "← Back"
            setOnClickListener { finish() }
        }

        tvHeader = TextView(this).apply {
            text = if (mediaType == "VIDEOS") "  Saved Videos ($videoCode)" else "  Intruder Selfies ($selfieCode)"
            textSize = 20f
        }

        topBar.addView(btnBack)
        topBar.addView(tvHeader)
        root.addView(topBar)

        listView = ListView(this)
        root.addView(listView)

        setContentView(root)
        loadMediaFromInternalStorage()
    }

    private fun loadMediaFromInternalStorage() {
        mediaItems.clear()
        val prefs = getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
        val savedFolder = if (mediaType == "VIDEOS") {
            prefs.getString("video_save_folder", "${Environment.DIRECTORY_MOVIES}/Calculotor")
                ?: "${Environment.DIRECTORY_MOVIES}/Calculotor"
        } else {
            prefs.getString("photo_save_folder", "${Environment.DIRECTORY_PICTURES}/Calculotor")
                ?: "${Environment.DIRECTORY_PICTURES}/Calculotor"
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (mediaType == "VIDEOS") {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }

            val folderPath = "${savedFolder}%"

            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE
            )
            val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            val selectionArgs = arrayOf(folderPath)
            val sortOrder = "${MediaStore.MediaColumns.DATE_ADDED} DESC"

            contentResolver.query(collection, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol)
                    val size = cursor.getLong(sizeCol)
                    val uri = ContentUris.withAppendedId(collection, id)
                    mediaItems.add(MediaItem(name, uri, size / 1024))
                }
            }
        } else {
            val dir = File(Environment.getExternalStorageDirectory(), savedFolder)
            if (dir.exists()) {
                dir.listFiles()?.sortedByDescending { it.lastModified() }?.forEach { file ->
                    mediaItems.add(MediaItem(file.name, Uri.fromFile(file), file.length() / 1024))
                }
            }
        }

        if (mediaItems.isEmpty()) {
            Toast.makeText(this, "কোনো ফাইল পাওয়া যায়নি", Toast.LENGTH_SHORT).show()
        }

        val names = mediaItems.map { "${it.name} (${it.sizeKb} KB)" }
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, names)
        listView.adapter = adapter

        listView.setOnItemClickListener { _, _, position, _ ->
            val item = mediaItems[position]
            if (mediaType == "VIDEOS") {
                playVideoDialog(item.uri)
            } else {
                viewImageDialog(item.uri)
            }
        }

        listView.setOnItemLongClickListener { _, _, position, _ ->
            val item = mediaItems[position]
            AlertDialog.Builder(this)
                .setTitle("Delete File?")
                .setMessage("${item.name} ডিলিট করতে চান?")
                .setPositiveButton("Delete") { _, _ ->
                    try {
                        contentResolver.delete(item.uri, null, null)
                    } catch (_: Throwable) {
                        item.uri.path?.let { File(it).delete() }
                    }
                    loadMediaFromInternalStorage()
                }
                .setNegativeButton("Cancel", null)
                .show()
            true
        }
    }

    private fun playVideoDialog(uri: Uri) {
        val dialog = Dialog(this)
        val videoView = VideoView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                900
            )
            setVideoURI(uri)
            val controller = MediaController(this@MediaVaultActivity)
            controller.setAnchorView(this)
            setMediaController(controller)
        }
        dialog.setContentView(videoView)
        dialog.show()
        videoView.start()
    }

    private fun viewImageDialog(uri: Uri) {
        val dialog = Dialog(this)
        val imageView = ImageView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                900
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageURI(uri)
        }
        dialog.setContentView(imageView)
        dialog.show()
    }
}
