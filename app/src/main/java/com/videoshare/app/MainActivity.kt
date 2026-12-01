package com.videoshare.app

import android.app.Activity
import android.content.ComponentName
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
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executor

/**
 * Minimal screen for the WhatsApp single-app-sharing workflow.
 * Playback itself is owned by PlaybackService so Activity recreation does
 * not release the decoder or stop an active playback session.
 */
class MainActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var playerView: PlayerView
    private lateinit var blackCover: View
    private lateinit var choosePanel: LinearLayout

    private val handler = Handler(Looper.getMainLooper())
    private val mainExecutor = Executor { command -> handler.post(command) }
    private val preferences by lazy { PlaybackStateStore.preferences(this) }

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var selectedUri: Uri? = null
    private var videoPrepared = false
    private var playbackStarted = false
    private var activityResumed = false

    private val playerListener = object : Player.Listener {
        override fun onRenderedFirstFrame() {
            if (::blackCover.isInitialized) blackCover.visibility = View.GONE
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) playbackStarted = true
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (playWhenReady) playbackStarted = true
        }
    }

    private val startPlayback = Runnable {
        val activeController = controller
        val uri = selectedUri
        if (
            activityResumed &&
            videoPrepared &&
            !playbackStarted &&
            activeController != null &&
            uri != null &&
            activeController.mediaItemCount > 0
        ) {
            playbackStarted = true
            preferences.edit()
                .putBoolean(PlaybackStateStore.KEY_PENDING_START, false)
                .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, true)
                .putLong(PlaybackStateStore.KEY_POSITION_MS, 0L)
                .apply()
            activeController.seekTo(0L)
            activeController.play()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(root)

        playerView = PlayerView(this).apply {
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setBackgroundColor(Color.BLACK)
            setShutterBackgroundColor(Color.BLACK)
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            isClickable = false
            isFocusable = false
        }
        root.addView(playerView, FrameLayout.LayoutParams(-1, -1))

        blackCover = View(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            isClickable = false
        }
        root.addView(blackCover, FrameLayout.LayoutParams(-1, -1))

        buildChooseScreen()

        val savedUri = preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
        selectedUri = savedUri?.takeIf { it.isNotBlank() }?.let(Uri::parse)
        videoPrepared = selectedUri != null

        if (videoPrepared) {
            blackCover.visibility = View.VISIBLE
            choosePanel.visibility = View.GONE
            enterImmersiveMode()
        } else {
            showChooseScreen(clearStoredSelection = false)
        }
    }

    override fun onStart() {
        super.onStart()
        connectPlaybackService()
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        schedulePlaybackIfArmed()
        if (videoPrepared) enterImmersiveMode()
    }

    override fun onPause() {
        activityResumed = false
        handler.removeCallbacks(startPlayback)

        // Returning from WhatsApp's app-sharing flow is the public lifecycle
        // signal available to the selected app. Android does not identify the
        // calling/share-host app in this callback.
        if (videoPrepared && !playbackStarted) {
            preferences.edit()
                .putBoolean(PlaybackStateStore.KEY_PENDING_START, true)
                .apply()
        }
        super.onPause()
    }

    override fun onStop() {
        handler.removeCallbacks(startPlayback)
        val future = controllerFuture
        controllerFuture = null
        controller?.removeListener(playerListener)
        controller = null
        playerView.player = null
        if (future != null) MediaController.releaseFuture(future)
        super.onStop()
    }

    private fun connectPlaybackService() {
        if (controllerFuture != null || controller != null) return

        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            if (controllerFuture !== future) return@addListener
            try {
                val connectedController = future.get()
                controller = connectedController
                connectedController.addListener(playerListener)
                playerView.player = connectedController
                // If the service recovered an already-playing session before
                // this Activity reattached, the first-frame callback may have
                // occurred while no Activity listener was registered. PlayerView
                // keeps its own black shutter until a frame is available.
                if (
                    connectedController.isPlaying &&
                    connectedController.playbackState == Player.STATE_READY
                ) {
                    blackCover.visibility = View.GONE
                }
                restoreScreenFromSavedSelection(connectedController)
            } catch (_: Exception) {
                // Keep the selected-video screen black if the service cannot
                // connect. A later Activity start will attempt the connection again.
            }
        }, mainExecutor)
    }

    private fun restoreScreenFromSavedSelection(activeController: MediaController) {
        val savedUri = preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
        val uri = savedUri?.takeIf { it.isNotBlank() }?.let(Uri::parse)

        if (uri == null) {
            selectedUri = null
            videoPrepared = false
            playbackStarted = false
            activeController.pause()
            activeController.clearMediaItems()
            showChooseScreen(clearStoredSelection = false)
            return
        }

        selectedUri = uri
        videoPrepared = true
        blackCover.visibility = View.VISIBLE
        choosePanel.visibility = View.GONE
        enterImmersiveMode()

        val currentUri = activeController.currentMediaItem
            ?.localConfiguration
            ?.uri
            ?.toString()

        if (currentUri != uri.toString()) {
            activeController.setMediaItem(MediaItem.fromUri(uri))
            activeController.prepare()
            activeController.pause()
        }

        playbackStarted = activeController.playWhenReady
        if (playbackStarted) {
            preferences.edit()
                .putBoolean(PlaybackStateStore.KEY_PENDING_START, false)
                .apply()
        } else {
            schedulePlaybackIfArmed()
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

    @Deprecated("Retained for compatibility with the current Activity-based file picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_VIDEO || resultCode != RESULT_OK) return

        val uri = data?.data ?: return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Temporary URI access may still be valid for the current process.
        }
        prepareVideo(uri)
    }

    private fun prepareVideo(uri: Uri) {
        handler.removeCallbacks(startPlayback)
        selectedUri = uri
        videoPrepared = true
        playbackStarted = false

        preferences.edit()
            .putString(PlaybackStateStore.KEY_VIDEO_URI, uri.toString())
            .putLong(PlaybackStateStore.KEY_POSITION_MS, 0L)
            .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
            .putBoolean(PlaybackStateStore.KEY_PENDING_START, false)
            .apply()

        controller?.let { activeController ->
            activeController.pause()
            activeController.setMediaItem(MediaItem.fromUri(uri))
            activeController.prepare()
            activeController.pause()
        }

        blackCover.visibility = View.VISIBLE
        choosePanel.visibility = View.GONE
        enterImmersiveMode()
    }

    private fun showChooseScreen(clearStoredSelection: Boolean) {
        handler.removeCallbacks(startPlayback)
        videoPrepared = false
        playbackStarted = false
        selectedUri = null

        if (clearStoredSelection) {
            preferences.edit()
                .remove(PlaybackStateStore.KEY_VIDEO_URI)
                .remove(PlaybackStateStore.KEY_POSITION_MS)
                .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
                .putBoolean(PlaybackStateStore.KEY_PENDING_START, false)
                .apply()
            controller?.pause()
            controller?.clearMediaItems()
        }

        blackCover.visibility = View.GONE
        choosePanel.visibility = View.VISIBLE
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
    }

    private fun schedulePlaybackIfArmed() {
        if (
            activityResumed &&
            videoPrepared &&
            !playbackStarted &&
            controller != null &&
            preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false)
        ) {
            handler.removeCallbacks(startPlayback)
            handler.postDelayed(startPlayback, START_DELAY_MS)
        }
    }

    @Suppress("DEPRECATION")
    private fun enterImmersiveMode() {
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }

    @Deprecated("Use the system back dispatcher when migrating to AndroidX")
    override fun onBackPressed() {
        if (videoPrepared) {
            showChooseScreen(clearStoredSelection = true)
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(startPlayback)
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_VIDEO = 410
        private const val START_DELAY_MS = 3_000L
    }
}
