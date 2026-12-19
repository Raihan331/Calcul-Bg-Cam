package com.peerless.calculotor

import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class SettingsActivity : AppCompatActivity() {

    private val prefs by lazy {
        getSharedPreferences("CalcVaultPrefs", Context.MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scrollView = ScrollView(this).apply {
            setBackgroundColor(0xFF121212.toInt())
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }

        val header = TextView(this).apply {
            text = "Settings"
            textSize = 26f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, 0, 0, 32)
        }
        root.addView(header)

        // 1. Change Video Resolution
        root.addView(createMenuButton("Change Video Resolution") {
            showResolutionDialog()
        })

        // 2. Change Secret Codes
        root.addView(createMenuButton("Change Secret Codes") {
            showChangeSecretCodesDialog()
        })

        // 3. Change Save File Location for Video
        root.addView(createMenuButton("Change Save File Location for Video") {
            showFolderLocationDialog(
                title = "Video Save Folder",
                prefKey = "video_save_folder",
                defaultBase = "Movies/Calculotor",
                presets = arrayOf("Movies/Calculotor", "DCIM/Calculotor", "Download/Calculotor")
            )
        })

        // 4. Change Save File Location for Photo
        root.addView(createMenuButton("Change Save File Location for Photo") {
            showFolderLocationDialog(
                title = "Photo Save Folder",
                prefKey = "photo_save_folder",
                defaultBase = "Pictures/Calculotor",
                presets = arrayOf("Pictures/Calculotor", "DCIM/Calculotor", "Download/Calculotor")
            )
        })

        // 5. Lock Protection
        root.addView(createMenuButton("Lock Protection") {
            showLockProtectionDialog()
        })

        val btnBack = Button(this).apply {
            text = "← Back to Calculator"
            setTextColor(0xFF000000.toInt())
            setBackgroundColor(0xFFFF9800.toInt())
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 48
            }
            layoutParams = lp
            setOnClickListener { finish() }
        }
        root.addView(btnBack)

        scrollView.addView(root)
        setContentView(scrollView)
    }

    private fun createMenuButton(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 16f
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0xFF262626.toInt())
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = 24
            }
            layoutParams = lp
            setPadding(32, 36, 32, 36)
            setOnClickListener { onClick() }
        }
    }

    private fun showResolutionDialog() {
        val options = arrayOf("480p (SD)", "720p (HD)", "1080p (Full HD)")
        val values = arrayOf("480p", "720p", "1080p")
        val saved = prefs.getString("video_resolution", "720p")
        val checkedItem = values.indexOf(saved).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("Change Video Resolution")
            .setSingleChoiceItems(options, checkedItem) { dialog, which ->
                prefs.edit().putString("video_resolution", values[which]).apply()
                Toast.makeText(this, "Resolution saved: ${values[which]}", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showChangeSecretCodesDialog() {
        val scroll = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }

        val fields = listOf(
            Triple("code_front_video", "Front Camera Video (default: 123)", "123"),
            Triple("code_back_video", "Back Camera Video (default: 234)", "234"),
            Triple("code_video_vault", "Video Vault (default: 345)", "345"),
            Triple("code_intruder_toggle", "Intruder Selfie ON/OFF (default: 456)", "456"),
            Triple("code_selfie_vault", "Selfie Vault (default: 567)", "567"),
            Triple("code_settings", "Settings Page (default: 678)", "678")
        )

        val inputs = mutableMapOf<String, EditText>()

        for ((key, label, defaultCode) in fields) {
            val tv = TextView(this).apply {
                text = label
                textSize = 14f
                setPadding(0, 12, 0, 4)
            }
            val et = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER
                setText(prefs.getString(key, defaultCode))
            }
            inputs[key] = et
            container.addView(tv)
            container.addView(et)
        }

        scroll.addView(container)

        AlertDialog.Builder(this)
            .setTitle("Change Secret Codes")
            .setView(scroll)
            .setPositiveButton("Save") { _, _ ->
                val newValues = inputs.mapValues { it.value.text.toString().trim() }

                if (newValues.values.any { it.isEmpty() }) {
                    Toast.makeText(this, "কোনো কোড খালি রাখা যাবে না", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (newValues.values.toSet().size != newValues.size) {
                    Toast.makeText(this, "প্রতিটি সার্ভিসের কোড আলাদা হতে হবে", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                val editor = prefs.edit()
                for ((key, value) in newValues) {
                    editor.putString(key, value)
                }
                editor.apply()
                Toast.makeText(this, "Secret codes updated!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showFolderLocationDialog(
        title: String,
        prefKey: String,
        defaultBase: String,
        presets: Array<String>
    ) {
        val current = prefs.getString(prefKey, defaultBase) ?: defaultBase
        val items = presets + arrayOf("Custom path...")
        val checked = presets.indexOf(current).let { if (it >= 0) it else items.lastIndex }

        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(items, checked) { dialog, which ->
                dialog.dismiss()
                if (which == items.lastIndex) {
                    val input = EditText(this).apply {
                        setText(current)
                        hint = defaultBase
                    }
                    AlertDialog.Builder(this)
                        .setTitle("Custom Folder (e.g. Movies/MyHidden)")
                        .setView(input)
                        .setPositiveButton("Save") { _, _ ->
                            val path = input.text.toString().trim().trim('/')
                            if (path.isNotEmpty()) {
                                prefs.edit().putString(prefKey, path).apply()
                                Toast.makeText(this, "Saved: $path", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                } else {
                    prefs.edit().putString(prefKey, presets[which]).apply()
                    Toast.makeText(this, "Saved: ${presets[which]}", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showLockProtectionDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }

        val items = listOf(
            Triple("lock_front_video", "Front Camera Video", false),
            Triple("lock_back_video", "Back Camera Video", false),
            Triple("lock_video_vault", "Video Vault", true),
            Triple("lock_intruder_toggle", "Intruder Selfie ON/OFF", true),
            Triple("lock_selfie_vault", "Selfie Vault", true),
            Triple("lock_settings", "Settings Page", true)
        )

        val switches = mutableMapOf<String, Switch>()

        for ((key, title, defaultLocked) in items) {
            val sw = Switch(this).apply {
                text = title
                isChecked = prefs.getBoolean(key, defaultLocked)
                setPadding(0, 18, 0, 18)
            }
            switches[key] = sw
            container.addView(sw)
        }

        AlertDialog.Builder(this)
            .setTitle("Lock Protection (ON = Lock Required)")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                val editor = prefs.edit()
                for ((key, sw) in switches) {
                    editor.putBoolean(key, sw.isChecked)
                }
                editor.apply()
                Toast.makeText(this, "Lock protection updated!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
