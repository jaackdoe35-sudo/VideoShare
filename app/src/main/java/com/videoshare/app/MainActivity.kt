package com.videoshare.app

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.Window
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
    private lateinit var playButton: Button
    private lateinit var shareButton: Button
    private lateinit var prefs: SharedPreferences
    private var selectedUri: Uri? = null
    private var presenting = false
    private var pausedByLifecycle = false
    private val pickVideo = 1001
    private val prefUri = "selected_video_uri"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        prefs = getSharedPreferences("videoshare", MODE_PRIVATE)
        buildUi()
        restoreLastVideo()
    }

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        videoView = VideoView(this).apply {
            setBackgroundColor(Color.BLACK)
            setMediaController(null)
            setOnPreparedListener { mp ->
                mp.isLooping = true
                mp.setVolume(0f, 0f)
                updateStatus("Ready — tap Present to share")
                playButton.isEnabled = true
                shareButton.isEnabled = true
            }
            setOnErrorListener { _, _, _ ->
                presenting = false
                showControls("This video cannot be played. Please choose another file.")
                true
            }
        }
        root.addView(videoView, FrameLayout.LayoutParams(-1, -1))

        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(44, 36, 44, 36)
            setBackgroundColor(0xDD000000.toInt())
        }
        val title = TextView(this).apply {
            text = "VideoShare"
            setTextColor(Color.WHITE)
            textSize = 28f
            gravity = Gravity.CENTER
        }
        controls.addView(title, LinearLayout.LayoutParams(-1, -2))

        status = TextView(this).apply {
            text = "Choose a video"
            setTextColor(0xFFE5E5E5.toInt())
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 24)
        }
        controls.addView(status, LinearLayout.LayoutParams(-1, -2))

        val selectButton = Button(this).apply {
            text = "CHOOSE VIDEO"
            setOnClickListener { chooseVideo() }
        }
        controls.addView(selectButton, LinearLayout.LayoutParams(-1, -2))

        playButton = Button(this).apply {
            text = "PRESENT VIDEO"
            isEnabled = false
            setOnClickListener { startPresentation() }
        }
        controls.addView(playButton, LinearLayout.LayoutParams(-1, -2))

        shareButton = Button(this).apply {
            text = "SHARE SCREEN"
            isEnabled = false
            setOnClickListener { startPresentation() }
        }
        controls.addView(shareButton, LinearLayout.LayoutParams(-1, -2))

        val hint = TextView(this).apply {
            text = "In your call, choose screen sharing and select VideoShare. The shared window contains only the video."
            setTextColor(0xFFBDBDBD.toInt())
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 0)
        }
        controls.addView(hint, LinearLayout.LayoutParams(-1, -2))
        root.addView(controls, FrameLayout.LayoutParams(-1, -2).apply {
            gravity = Gravity.CENTER
            leftMargin = 28
            rightMargin = 28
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
            loadVideo(uri)
            updateStatus("Last video loaded")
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

    @Deprecated("Uses platform activity result for a dependency-free project")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickVideo || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val flags = data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION
            if (flags != 0) contentResolver.takePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) { }
        selectedUri = uri
        prefs.edit().putString(prefUri, uri.toString()).apply()
        presenting = false
        loadVideo(uri)
        showControls("Video selected")
    }

    private fun loadVideo(uri: Uri) {
        videoView.stopPlayback()
        videoView.setVideoURI(uri)
        videoView.setOnPreparedListener { mp ->
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            playButton.isEnabled = true
            shareButton.isEnabled = true
            updateStatus("Ready — tap Present to share")
        }
        videoView.start()
    }

    private fun startPresentation() {
        if (selectedUri == null) return
        presenting = true
        controls.visibility = View.GONE
        setImmersive()
        if (!videoView.isPlaying) videoView.start()
    }

    private fun showControls(message: String) {
        controls.visibility = View.VISIBLE
        updateStatus(message)
        setImmersive()
    }

    private fun updateStatus(message: String) {
        if (::status.isInitialized) status.text = message
    }

    override fun onPause() {
        super.onPause()
        if (presenting && videoView.isPlaying) {
            videoView.pause()
            pausedByLifecycle = true
        }
    }

    override fun onResume() {
        super.onResume()
        setImmersive()
        if (presenting && pausedByLifecycle) {
            videoView.start()
            pausedByLifecycle = false
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) setImmersive()
    }

    private fun setImmersive() {
        @Suppress("DEPRECATION")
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
