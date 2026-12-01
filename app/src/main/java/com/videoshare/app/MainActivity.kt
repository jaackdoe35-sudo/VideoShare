package com.videoshare.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/**
 * VideoShare's only playback screen.
 *
 * After a video is selected, the UI is covered by black. When Android brings
 * the prepared app back to the foreground after the user chooses it in the
 * screen-sharing picker, playback begins after a short delay.
 */
class MainActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var playerView: PlayerView
    private lateinit var blackCover: View
    private lateinit var choosePanel: LinearLayout
    private lateinit var player: ExoPlayer

    private val handler = Handler(Looper.getMainLooper())
    private var selectedUri: Uri? = null
    private var videoPrepared = false
    private var leftAfterPreparing = false
    private var playbackStarted = false
    private var activityResumed = false

    private val startPlayback = Runnable {
        if (activityResumed && videoPrepared && !playbackStarted && selectedUri != null) {
            playbackStarted = true
            leftAfterPreparing = false
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_PENDING_START, false).apply()
            player.seekTo(0L)
            player.playWhenReady = true
            player.play()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }
        setContentView(root)

        player = ExoPlayer.Builder(this).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = false
        }

        playerView = PlayerView(this).apply {
            player = this@MainActivity.player
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setBackgroundColor(Color.BLACK)
            setShutterBackgroundColor(Color.BLACK)
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            isClickable = false
            isFocusable = false
        }
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                blackCover.visibility = View.GONE
            }
        })
        root.addView(playerView, FrameLayout.LayoutParams(-1, -1))

        blackCover = View(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            isClickable = false
        }
        root.addView(blackCover, FrameLayout.LayoutParams(-1, -1))

        buildChooseScreen()

        val savedUri = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_VIDEO_URI, null)
        if (!savedUri.isNullOrBlank()) {
            try {
                prepareVideo(Uri.parse(savedUri))
                leftAfterPreparing = getSharedPreferences(PREFS, MODE_PRIVATE)
                    .getBoolean(KEY_PENDING_START, false)
            } catch (_: Exception) {
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_VIDEO_URI).apply()
                showChooseScreen()
            }
        } else {
            showChooseScreen()
        }
    }

    private fun buildChooseScreen() {
        choosePanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
            setBackgroundColor(Color.BLACK)
        }

        val chooseButton = Button(this).apply {
            text = "Choose video"
            setOnClickListener { chooseVideo() }
        }
        choosePanel.addView(chooseButton, LinearLayout.LayoutParams(-1, -2))
        root.addView(choosePanel, FrameLayout.LayoutParams(-1, -1))
    }

    private fun chooseVideo() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "video/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_VIDEO)
    }

    @Deprecated("Retained for compatibility with the app's current Activity-based file picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_VIDEO || resultCode != RESULT_OK) return

        val uri = data?.data ?: return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Some document providers grant only temporary access. Playback can
            // still work for this process; the next launch may require reselecting.
        }
        getSharedPreferences(PREFS, MODE_PRIVATE)
            .edit()
            .putString(KEY_VIDEO_URI, uri.toString())
            .apply()
        prepareVideo(uri)
    }

    private fun prepareVideo(uri: Uri) {
        handler.removeCallbacks(startPlayback)
        selectedUri = uri
        videoPrepared = true
        leftAfterPreparing = false
        playbackStarted = false
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_PENDING_START, false).apply()

        player.stop()
        player.clearMediaItems()
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.pause()

        blackCover.visibility = View.VISIBLE
        choosePanel.visibility = View.GONE
        enterImmersiveMode()
    }

    private fun showChooseScreen() {
        handler.removeCallbacks(startPlayback)
        videoPrepared = false
        playbackStarted = false
        leftAfterPreparing = false
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_PENDING_START, false).apply()
        selectedUri = null
        if (::player.isInitialized) {
            player.pause()
            player.clearMediaItems()
        }
        blackCover.visibility = View.GONE
        choosePanel.visibility = View.VISIBLE
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
    }

    private fun enterImmersiveMode() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }

    override fun onPause() {
        super.onPause()
        activityResumed = false
        handler.removeCallbacks(startPlayback)

        // The file picker is opened before a video is prepared, so it cannot
        // arm playback. Once prepared, leaving for WhatsApp arms the next
        // foreground return (the app selected for sharing).
        if (videoPrepared && !playbackStarted) {
            leftAfterPreparing = true
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_PENDING_START, true).apply()
        }
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        val pendingStart = getSharedPreferences(PREFS, MODE_PRIVATE)
            .getBoolean(KEY_PENDING_START, false)
        if (videoPrepared && (leftAfterPreparing || pendingStart) && !playbackStarted) {
            leftAfterPreparing = false
            handler.removeCallbacks(startPlayback)
            handler.postDelayed(startPlayback, START_DELAY_MS)
        }
        if (videoPrepared) enterImmersiveMode()
    }

    @Deprecated("Use the system back dispatcher when migrating to AndroidX")
    override fun onBackPressed() {
        if (videoPrepared) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_VIDEO_URI).apply()
            showChooseScreen()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(startPlayback)
        player.release()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_VIDEO = 410
        private const val PREFS = "videoshare"
        private const val KEY_VIDEO_URI = "selected_video_uri"
        private const val KEY_PENDING_START = "pending_delayed_start"
        private const val START_DELAY_MS = 3_000L
    }
}
