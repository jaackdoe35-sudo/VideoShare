package com.videoshare.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var fileLabel: TextView
    private val pickVideo = 1001
    private val selectedFileName = "selected-video.mp4"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        updateState()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            setBackgroundColor(Color.BLACK)
        }
        root.addView(TextView(this).apply {
            text = "VideoShare 2.0"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }, match())
        status = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 24)
        }
        root.addView(status, match())
        fileLabel = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFFCCCCCC.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 24)
        }
        root.addView(fileLabel, match())
        root.addView(Button(this).apply {
            text = "SELECT VIDEO"
            setOnClickListener { chooseVideo() }
        }, match())
        root.addView(Button(this).apply {
            text = "CLEAR VIDEO"
            setOnClickListener {
                File(filesDir, selectedFileName).delete()
                updateState()
            }
        }, match())
        root.addView(TextView(this).apply {
            text = "EXPERIMENTAL CAMERA MODE\n\nSelect an MP4, then enable VideoShare as a LibXposed/LSPatch module for WhatsApp. Restart WhatsApp and start a video call. The module will attempt to replace the Camera2 preview with decoded video frames."
            textSize = 14f
            setTextColor(0xFFE0E0E0.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 32, 0, 0)
        }, match())
        setContentView(root)
    }

    private fun chooseVideo() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "video/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }, pickVideo)
    }

    @Deprecated("Platform activity result is sufficient for this dependency-light module")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickVideo || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        contentResolver.openInputStream(uri)?.use { input ->
            File(filesDir, selectedFileName).outputStream().use { output -> input.copyTo(output, 1024 * 1024) }
        }
        updateState()
    }

    private fun updateState() {
        val file = File(filesDir, selectedFileName)
        if (file.isFile && file.length() > 0) {
            status.text = "VIDEO READY FOR INJECTION"
            fileLabel.text = "${file.name} • ${file.length() / (1024 * 1024)} MB"
        } else {
            status.text = "NO VIDEO SELECTED"
            fileLabel.text = "Select an MP4 to begin"
        }
    }

    private fun match() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
}
