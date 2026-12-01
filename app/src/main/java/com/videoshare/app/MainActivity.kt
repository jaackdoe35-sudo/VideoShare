package com.videoshare.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executor

/**
 * Minimal display and WhatsApp single-app-sharing handoff.
 *
 * Playback is owned by PlaybackService. The video output is intentionally not
 * attached while the selected item is merely prepared: Media3 can render the
 * start-of-stream frame while paused. Attaching the output only after
 * playWhenReady becomes true keeps that frame behind the black standby cover
 * until the first frame for the active playback surface has rendered.
 */
@UnstableApi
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
    private var activityStarted = false
    private var connectionAttempts = 0
    private var handoffResumeElapsedMs: Long? = null
    private var retryAfterControllerConnection = false
    private var playbackErrorDialog: AlertDialog? = null
    private var connectionErrorDialog: AlertDialog? = null
    private val retryControllerConnection = Runnable { if (activityStarted && controller == null && controllerFuture == null) connectPlaybackService() }

    private val controllerListener = object : MediaController.Listener {
        override fun onDisconnected(disconnectedController: MediaController) {
            if (controller !== disconnectedController) return

            disconnectedController.removeListener(playerListener)
            // Media3 documents that a disconnected controller is already
            // unavailable and does not need to be released again here.
            controller = null
            controllerFuture = null
            playbackStarted = false
            detachPlayerSurface()
            if (videoPrepared && ::blackCover.isInitialized) {
                blackCover.visibility = View.VISIBLE
            }

            if (activityStarted) {
                scheduleControllerRetry(IllegalStateException("Playback session disconnected"))
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onRenderedFirstFrame() {
            if (controller?.playWhenReady == true && ::blackCover.isInitialized) {
                playbackStarted = true
                blackCover.visibility = View.GONE
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            playbackStarted = isPlaying
            preferences.edit()
                .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, isPlaying)
                .apply()
            if (isPlaying) {
                preferences.edit()
                    .putBoolean(PlaybackStateStore.KEY_PENDING_START, false)
                    .remove(PlaybackStateStore.KEY_PENDING_START_AT)
                    .apply()
                attachPlayerSurface()
            } else if (controller?.playWhenReady != true) {
                detachPlayerSurface()
            }
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            playbackStarted = false
            preferences.edit()
                .putString(PlaybackStateStore.KEY_PLAYBACK_ERROR, error.errorCodeName)
                .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
                .putBoolean(PlaybackStateStore.KEY_PENDING_START, false)
                .remove(PlaybackStateStore.KEY_PENDING_START_AT)
                .apply()
            if (activityResumed) showPlaybackErrorDialog(error.errorCodeName)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Attach the surface on a play request so the first frame can render
            // behind the black cover. Only isPlaying persists success.
            if (playWhenReady) {
                attachPlayerSurface()
            } else if (controller?.isPlaying != true) {
                playbackStarted = false
                preferences.edit()
                    .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
                    .apply()
                detachPlayerSurface()
            }
        }
    }

    private val startPlayback = Runnable {
        if (!activityResumed || !videoPrepared ||
            !preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false)
        ) return@Runnable

        val pendingAt = preferences.getLong(PlaybackStateStore.KEY_PENDING_START_AT, 0L)
        if (!HandoffPolicy.isPendingFresh(pendingAt, System.currentTimeMillis())) {
            clearPendingPlaybackStart()
            handoffResumeElapsedMs = null
            return@Runnable
        }

        val uri = selectedUri ?: return@Runnable
        var activeController = controller
        if (activeController != null && !activeController.isConnected) {
            activeController.removeListener(playerListener)
            controller = null
            controllerFuture = null
            activeController = null
        }
        if (activeController == null) {
            connectPlaybackService()
            return@Runnable
        }
        if (activeController.mediaItemCount <= 0) {
            showPlaybackErrorDialog("MEDIA_ITEM_NOT_READY")
            return@Runnable
        }

        val currentUri = activeController.currentMediaItem?.localConfiguration?.uri?.toString()
        if (currentUri != uri.toString()) {
            preferences.edit()
                .putString(PlaybackStateStore.KEY_PLAYBACK_ERROR, "SELECTED_MEDIA_MISMATCH")
                .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
                .apply()
            clearPendingPlaybackStart()
            handoffResumeElapsedMs = null
            showPlaybackErrorDialog("SELECTED_MEDIA_MISMATCH")
            return@Runnable
        }

        blackCover.visibility = View.VISIBLE
        // Keep the handoff armed until Media3 confirms actual playback.
        // If the controller disconnects before playback starts, the pending
        // handoff can be resumed after the service reconnects.
        preferences.edit()
            .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
            .putLong(PlaybackStateStore.KEY_POSITION_MS, 0L)
            .apply()
        handoffResumeElapsedMs = null
        activeController.seekTo(0L)
        activeController.play()
    }

    private fun clearPendingPlaybackStart() {
        preferences.edit()
            .putBoolean(PlaybackStateStore.KEY_PENDING_START, false)
            .remove(PlaybackStateStore.KEY_PENDING_START_AT)
            .apply()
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
            isFocusable = false
        }
        root.addView(blackCover, FrameLayout.LayoutParams(-1, -1))
        buildChooseScreen()
        selectedUri = preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
            ?.takeIf { it.isNotBlank() }?.let(Uri::parse)
        videoPrepared = selectedUri != null
        if (videoPrepared) {
            blackCover.visibility = View.VISIBLE
            choosePanel.visibility = View.GONE
            enterImmersiveMode()
        } else showChooseScreen(clearStoredSelection = false)
    }

    override fun onStart() {
        super.onStart()
        activityStarted = true
        connectPlaybackService()
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        if (videoPrepared) {
            enterImmersiveMode()
            showSavedPlaybackErrorIfNeeded()
        }

        if (videoPrepared && !playbackStarted) {
            val pendingAt = preferences.getLong(PlaybackStateStore.KEY_PENDING_START_AT, 0L)
            if (preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false) &&
                HandoffPolicy.isPendingFresh(pendingAt, System.currentTimeMillis())
            ) {
                handoffResumeElapsedMs = SystemClock.elapsedRealtime()
                schedulePlaybackIfArmed()
            }
        }
    }

    override fun onPause() {
        activityResumed = false
        handler.removeCallbacks(startPlayback)
        handoffResumeElapsedMs = null
        if (videoPrepared && !playbackStarted) {
            preferences.edit()
                .putBoolean(PlaybackStateStore.KEY_PENDING_START, true)
                .putLong(PlaybackStateStore.KEY_PENDING_START_AT, System.currentTimeMillis())
                .apply()
        }
        super.onPause()
    }

    override fun onStop() {
        activityStarted = false
        handler.removeCallbacks(startPlayback)
        handler.removeCallbacks(retryControllerConnection)
        val future = controllerFuture
        controllerFuture = null
        controller?.removeListener(playerListener)
        controller = null
        handoffResumeElapsedMs = null
        detachPlayerSurface()
        if (future != null) MediaController.releaseFuture(future)
        super.onStop()
    }

    private fun connectPlaybackService() {
        if (controllerFuture != null || controller != null) return
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token)
            .setListener(controllerListener)
            .buildAsync()
        controllerFuture = future
        future.addListener({
            if (controllerFuture !== future) return@addListener
            try {
                val connectedController = future.get()
                controller = connectedController
                connectionAttempts = 0
                handler.removeCallbacks(retryControllerConnection)
                connectedController.addListener(playerListener)
                if (retryAfterControllerConnection) {
                    retryAfterControllerConnection = false
                    retryCurrentVideo()
                } else {
                    restoreScreenFromSavedSelection(connectedController)
                    schedulePlaybackIfArmed()
                }
            } catch (error: Exception) {
                controllerFuture = null
                try { MediaController.releaseFuture(future) } catch (_: Exception) { }
                scheduleControllerRetry(error)
            }
        }, mainExecutor)
    }

    private fun scheduleControllerRetry(error: Exception) {
        if (!activityStarted) return
        connectionAttempts += 1
        if (connectionAttempts <= MAX_CONNECTION_RETRIES) {
            handler.postDelayed(retryControllerConnection, CONNECTION_RETRY_DELAYS_MS[connectionAttempts - 1])
        } else if (activityResumed) {
            showConnectionErrorDialog(error.message)
        }
    }

    private fun showConnectionErrorDialog(detail: String? = null) {
        if (!activityResumed || isFinishing || connectionErrorDialog?.isShowing == true) return
        connectionErrorDialog = AlertDialog.Builder(this)
            .setTitle("Playback service unavailable")
            .setMessage("VideoShare could not connect to its playback service. Retry or choose a video again.")
            .setPositiveButton("Retry") { _, _ ->
                connectionAttempts = 0
                handler.removeCallbacks(retryControllerConnection)
                connectPlaybackService()
            }
            .setNegativeButton("Choose video") { _, _ ->
                retryAfterControllerConnection = false
                showChooseScreen(clearStoredSelection = true)
            }
            .create().also { it.show() }
    }

    private fun showSavedPlaybackErrorIfNeeded() {
        val error = preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null)
        if (!error.isNullOrBlank() && activityResumed) showPlaybackErrorDialog(error)
    }

    private fun showPlaybackErrorDialog(detail: String) {
        if (!activityResumed || isFinishing || playbackErrorDialog?.isShowing == true) return
        blackCover.visibility = View.GONE
        playbackErrorDialog = AlertDialog.Builder(this)
            .setTitle("Unable to play this video")
            .setMessage("VideoShare could not read or decode the selected file. Retry or choose another video. Error: " + detail)
            .setPositiveButton("Retry") { _, _ -> retryCurrentVideo() }
            .setNegativeButton("Choose another video") { _, _ ->
                showChooseScreen(clearStoredSelection = true)
            }
            .create().also { it.show() }
    }

    private fun retryCurrentVideo() {
        val uri = selectedUri ?: return
        handler.removeCallbacks(startPlayback)
        preferences.edit().remove(PlaybackStateStore.KEY_PLAYBACK_ERROR)
            .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
            .putLong(PlaybackStateStore.KEY_POSITION_MS, 0L).apply()
        playbackStarted = false
        blackCover.visibility = View.VISIBLE
        var active = controller
        if (active != null && !active.isConnected) {
            active.removeListener(playerListener)
            controller = null
            controllerFuture = null
            active = null
        }
        if (active == null) {
            retryAfterControllerConnection = true
            connectionAttempts = 0
            handler.removeCallbacks(retryControllerConnection)
            connectPlaybackService()
            return
        }
        retryAfterControllerConnection = false
        active.setMediaItem(MediaItem.fromUri(uri))
        active.prepare()
        active.seekTo(0L)
        active.play()
    }

    private fun restoreScreenFromSavedSelection(activeController: MediaController) {
        val storedUri = preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
            ?.takeIf { it.isNotBlank() }?.let(Uri::parse)
        val uri = storedUri?.takeIf(::hasPersistedReadPermission)
        if (uri == null) {
            if (storedUri != null) clearUnavailableStoredSelection()
            selectedUri = null
            videoPrepared = false
            playbackStarted = false
            detachPlayerSurface()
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
        val currentUri = activeController.currentMediaItem?.localConfiguration?.uri?.toString()
        if (currentUri != uri.toString()) {
            playbackStarted = false
            detachPlayerSurface()
            activeController.pause()
            activeController.setMediaItem(MediaItem.fromUri(uri))
            activeController.prepare()
            activeController.pause()
        }
        playbackStarted = activeController.isPlaying
        if (playbackStarted) {
            preferences.edit()
                .putBoolean(PlaybackStateStore.KEY_PENDING_START, false)
                .remove(PlaybackStateStore.KEY_PENDING_START_AT)
                .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, true)
                .apply()
            attachPlayerSurface()
        } else if (activeController.playWhenReady) {
            attachPlayerSurface()
        } else {
            detachPlayerSurface()
        }
    }

    private fun attachPlayerSurface() {
        val activeController = controller ?: return
        if (!activeController.playWhenReady) return
        if (playerView.player !== activeController) playerView.player = activeController
    }

    private fun detachPlayerSurface() {
        if (::playerView.isInitialized && playerView.player != null) playerView.player = null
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
        val flags = data.flags
        if ((flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0 || (flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) == 0) {
            showSelectionAccessError()
            return
        }
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
            showSelectionAccessError()
            return
        }
        if (!hasPersistedReadPermission(uri)) {
            showSelectionAccessError()
            return
        }
        val readable = try { contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false } catch (_: Exception) { false }
        if (!readable) {
            showSelectionAccessError()
            return
        }
        prepareVideo(uri)
    }

    private fun hasPersistedReadPermission(uri: Uri): Boolean =
        contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }

    private fun clearUnavailableStoredSelection() {
        preferences.edit().remove(PlaybackStateStore.KEY_VIDEO_URI)
            .remove(PlaybackStateStore.KEY_POSITION_MS)
            .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
            .putBoolean(PlaybackStateStore.KEY_PENDING_START, false)
            .remove(PlaybackStateStore.KEY_PENDING_START_AT)
            .putString(PlaybackStateStore.KEY_PLAYBACK_ERROR, "VIDEO_ACCESS_EXPIRED").apply()
    }

    private fun showSelectionAccessError() {
        AlertDialog.Builder(this).setTitle("Video access unavailable")
            .setMessage("This provider did not grant persistent read access, or the file cannot be opened. Choose another video provider.")
            .setPositiveButton("Choose another video") { _, _ -> chooseVideo() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun releasePersistedReadPermission(uri: Uri) {
        try { contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
    }

    private fun prepareVideo(uri: Uri) {
        handler.removeCallbacks(startPlayback)
        handoffResumeElapsedMs = null
        detachPlayerSurface()
        blackCover.visibility = View.VISIBLE
        selectedUri = uri
        videoPrepared = true
        playbackStarted = false
        preferences.edit()
            .putString(PlaybackStateStore.KEY_VIDEO_URI, uri.toString())
            .putLong(PlaybackStateStore.KEY_POSITION_MS, 0L)
            .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
            .putBoolean(PlaybackStateStore.KEY_PENDING_START, false)
            .remove(PlaybackStateStore.KEY_PENDING_START_AT)
            .remove(PlaybackStateStore.KEY_PLAYBACK_ERROR)
            .apply()
        controller?.let { activeController ->
            activeController.pause()
            activeController.setMediaItem(MediaItem.fromUri(uri))
            activeController.prepare()
            activeController.pause()
        }
        choosePanel.visibility = View.GONE
        enterImmersiveMode()
    }

    private fun showChooseScreen(clearStoredSelection: Boolean) {
        handler.removeCallbacks(startPlayback)
        handoffResumeElapsedMs = null
        retryAfterControllerConnection = false
        detachPlayerSurface()
        videoPrepared = false
        playbackStarted = false
        selectedUri = null
        if (clearStoredSelection) {
            val oldUri = preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)?.let(Uri::parse)
            preferences.edit()
                .remove(PlaybackStateStore.KEY_VIDEO_URI)
                .remove(PlaybackStateStore.KEY_POSITION_MS)
                .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
                .putBoolean(PlaybackStateStore.KEY_PENDING_START, false)
                .remove(PlaybackStateStore.KEY_PENDING_START_AT)
                .remove(PlaybackStateStore.KEY_PLAYBACK_ERROR)
                .apply()
            controller?.pause()
            if (oldUri != null) releasePersistedReadPermission(oldUri)
            controller?.clearMediaItems()
        }
        blackCover.visibility = View.GONE
        choosePanel.visibility = View.VISIBLE
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
    }

    private fun schedulePlaybackIfArmed() {
        if (!activityResumed || !videoPrepared || playbackStarted) return
        if (!preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false)) return

        val resumedAt = handoffResumeElapsedMs ?: return
        val pendingAt = preferences.getLong(PlaybackStateStore.KEY_PENDING_START_AT, 0L)
        if (!HandoffPolicy.isPendingFresh(pendingAt, System.currentTimeMillis())) {
            clearPendingPlaybackStart()
            handoffResumeElapsedMs = null
            return
        }

        val remaining = HandoffPolicy.remainingStartDelayMs(
            resumedAt,
            SystemClock.elapsedRealtime()
        )
        handler.removeCallbacks(startPlayback)
        handler.postDelayed(startPlayback, remaining)
    }

    @Suppress("DEPRECATION")
    private fun enterImmersiveMode() {
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }

    @Deprecated("Use the system back dispatcher when migrating to AndroidX")
    override fun onBackPressed() {
        if (videoPrepared) showChooseScreen(clearStoredSelection = true) else super.onBackPressed()
    }

    override fun onDestroy() {
        handler.removeCallbacks(startPlayback)
        handler.removeCallbacks(retryControllerConnection)
        handoffResumeElapsedMs = null
        playbackErrorDialog?.dismiss()
        connectionErrorDialog?.dismiss()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_VIDEO = 410
        private const val MAX_CONNECTION_RETRIES = 3
        private val CONNECTION_RETRY_DELAYS_MS = longArrayOf(500L, 1_500L, 3_000L)
    }
}
