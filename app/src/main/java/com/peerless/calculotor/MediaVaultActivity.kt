package com.peerless.calculotor

import android.app.Dialog
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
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

    private lateinit var listView: ListView
    private lateinit var tvHeader: TextView
    private var mediaFiles: MutableList<File> = mutableListOf()
    private var mediaType = "VIDEOS"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        mediaType = intent.getStringExtra("MEDIA_TYPE") ?: "VIDEOS"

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
            text = if (mediaType == "VIDEOS") "  Saved Videos (345)" else "  Intruder Selfies (567)"
            textSize = 20f
        }

        topBar.addView(btnBack)
        topBar.addView(tvHeader)
        root.addView(topBar)

        listView = ListView(this)
        root.addView(listView)

        setContentView(root)
        loadFiles()
    }

    private fun loadFiles() {
        val folderName = if (mediaType == "VIDEOS") "vault_videos" else "vault_selfies"
        val dir = File(filesDir, folderName)
        mediaFiles = if (dir.exists()) {
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.toMutableList() ?: mutableListOf()
        } else {
            mutableListOf()
        }

        if (mediaFiles.isEmpty()) {
            Toast.makeText(this, "কোনো ফাইল পাওয়া যায়নি", Toast.LENGTH_SHORT).show()
        }

        val names = mediaFiles.map { "${it.name} (${it.length() / 1024} KB)" }
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, names)
        listView.adapter = adapter

        listView.setOnItemClickListener { _, _, position, _ ->
            val file = mediaFiles[position]
            if (mediaType == "VIDEOS") {
                playVideoDialog(file)
            } else {
                viewImageDialog(file)
            }
        }

        listView.setOnItemLongClickListener { _, _, position, _ ->
            val file = mediaFiles[position]
            AlertDialog.Builder(this)
                .setTitle("Delete File?")
                .setMessage("${file.name} ডিলিট করতে চান?")
                .setPositiveButton("Delete") { _, _ ->
                    file.delete()
                    loadFiles()
                }
                .setNegativeButton("Cancel", null)
                .show()
            true
        }
    }

    private fun playVideoDialog(file: File) {
        val dialog = Dialog(this)
        val videoView = VideoView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                900
            )
            setVideoURI(Uri.fromFile(file))
            val controller = MediaController(this@MediaVaultActivity)
            controller.setAnchorView(this)
            setMediaController(controller)
        }
        dialog.setContentView(videoView)
        dialog.show()
        videoView.start()
    }

    private fun viewImageDialog(file: File) {
        val dialog = Dialog(this)
        val imageView = ImageView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                900
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(BitmapFactory.decodeFile(file.absolutePath))
        }
        dialog.setContentView(imageView)
        dialog.show()
    }
}
