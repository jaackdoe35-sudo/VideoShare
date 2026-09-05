package com.videoshare.app

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.VideoView

class MainActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var videoView: VideoView
    private lateinit var controls: LinearLayout
    private lateinit var status: TextView
    private lateinit var selectButton: Button
    private lateinit var prepareButton: Button
    private lateinit var prefs: SharedPreferences

    private var selectedUri: Uri? = null
    private var prepared = false
    private val pickVideo = 1001
    private val prefUri = "selected_video_uri"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = getSharedPreferences("videoshare", MODE_PRIVATE)
        buildUi()
        restoreLastVideo()
    }

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        videoView = VideoView(this).apply {
            setBackgroundColor(Color.BLACK)
            setMediaController(null)
            setOnPreparedListener { player ->
                player.isLooping = true
                player.setAudioStreamType(AudioManager.STREAM_MUSIC)
                if (!isFinishing) {
                    status.text = "READY — share VideoShare in WhatsApp"
                }
            }
            setOnErrorListener { _, _, _ ->
                prepared = false
                showControls("This video could not be played. Choose another video.")
                true
            }
        }
        root.addView(videoView, FrameLayout.LayoutParams(-1, -1))

        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 32, 48, 32)
            setBackgroundColor(0xCC000000.toInt())
        }

        status = TextView(this).apply {
            text = "Select a video"
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 24)
        }
        controls.addView(status, LinearLayout.LayoutParams(-1, -2))

        selectButton = Button(this).apply {
            text = "SELECT VIDEO"
            setOnClickListener { chooseVideo() }
        }
        controls.addView(selectButton, LinearLayout.LayoutParams(-1, -2))

        prepareButton = Button(this).apply {
            text = "PREPARE FOR WHATSAPP"
            isEnabled = false
            setOnClickListener { prepare() }
        }
        controls.addView(prepareButton, LinearLayout.LayoutParams(-1, -2))

        val hint = TextView(this).apply {
            text = "Then use WhatsApp: Video call → Share screen → Share an app → VideoShare."
            setTextColor(0xFFE0E0E0.toInt())
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 0)
        }
        controls.addView(hint, LinearLayout.LayoutParams(-1, -2))

        root.addView(controls, FrameLayout.LayoutParams(-1, -2).apply {
            gravity = Gravity.CENTER
            leftMargin = 32
            rightMargin = 32
        })
        setContentView(root)
        setImmersive()
    }

    private fun restoreLastVideo() {
        val saved = prefs.getString(prefUri, null) ?: return
        val uri = Uri.parse(saved)
        try {
            contentResolver.openAssetFileDescriptor(uri, "r")?.use { }
            selectedUri = uri
            prepareButton.isEnabled = true
            status.text = "Last video ready"
        } catch (_: Exception) {
            prefs.edit().remove(prefUri).apply()
        }
    }

    private fun chooseVideo() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "video/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, pickVideo)
    }

    @Deprecated("Uses the platform activity result for a minimal dependency-free project")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickVideo || resultCode != RESULT_OK) return
        val uri = data?.data ?: return

        try {
            val flags = data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION
            if (flags != 0) {
                contentResolver.takePersistableUriPermission(uri, flags)
            }
        } catch (_: SecurityException) {
            // Some document providers do not offer persistable permissions.
        }

        selectedUri = uri
        prefs.edit().putString(prefUri, uri.toString()).apply()
        prepared = false
        prepareButton.isEnabled = true
        status.text = "Video selected"
    }

    private fun prepare() {
        val uri = selectedUri ?: return
        prepared = false
        videoView.stopPlayback()
        videoView.setVideoURI(uri)
        videoView.start()
        prepared = true
        hideControlsForSharing()
    }

    private fun hideControlsForSharing() {
        controls.visibility = View.GONE
        setImmersive()
    }

    private fun showControls(message: String) {
        controls.visibility = View.VISIBLE
        status.visibility = View.VISIBLE
        selectButton.visibility = View.VISIBLE
        prepareButton.visibility = View.VISIBLE
        status.text = message
        setImmersive()
    }

    override fun onResume() {
        super.onResume()
        setImmersive()
        if (prepared && selectedUri != null && !videoView.isPlaying) {
            videoView.start()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) setImmersive()
    }

    private fun setImmersive() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        )
    }
}
