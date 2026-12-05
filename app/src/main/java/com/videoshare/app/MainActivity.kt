package com.videoshare.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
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
    private lateinit var chooseButton: Button
    private var pickerLaunchInProgress = false

    private val handler = Handler(Looper.getMainLooper())
    private val mainExecutor = Executor { command -> handler.post(command) }
    private val preferences by lazy { PlaybackStateStore.preferences(this) }

    // Store the API 33 callback as Any so older Android releases do not need
    // to resolve an android.window type while constructing MainActivity.
    private var backInvokedCallback: Any? = null

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var selectedUri: Uri? = null
    private var videoPrepared = false
    private var playbackStarted = false
    private var firstFrameRendered = false
    private var firstFrameWatchdogScheduled = false
    private var startCommandIssued = false
    private var activityResumed = false
    private var activityStarted = false
    // Keep the TextureView attached while intentionally paused at 0:00 in the background.
    private var retainSurfaceWhileBackgroundPaused = false
    private var connectionAttempts = 0
    private var connectionErrorDetail: String? = null
    private var handoffResumeElapsedMs: Long? = null
    private var retryAfterControllerConnection = false
    private var playbackErrorDialog: AlertDialog? = null
    private var connectionErrorDialog: AlertDialog? = null
    private val retryControllerConnection = Runnable {
        if (activityStarted && controller == null && controllerFuture == null) {
            connectPlaybackService()
        }
    }

    private val playbackStartWatchdog = Runnable {
        if (!startCommandIssued || playbackStarted) return@Runnable
        startCommandIssued = false
        firstFrameRendered = false
        clearPendingPlaybackStart()
        handoffResumeElapsedMs = null
        val activeController = controller
        if (activeController != null) {
            try {
                activeController.pause()
            } catch (error: Exception) {
                handleControllerCommandFailure(activeController, error)
                return@Runnable
            }
        }
        preferences.edit()
            .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
            .putString(PlaybackStateStore.KEY_PLAYBACK_ERROR, "PLAYBACK_START_TIMEOUT")
            .apply()
        if (activityResumed) showPlaybackErrorDialog("PLAYBACK_START_TIMEOUT")
    }

    private val firstFrameWatchdog = Runnable {
        firstFrameWatchdogScheduled = false
        val activeController = controller
        if (!videoPrepared || firstFrameRendered || activeController?.isPlaying != true) {
            return@Runnable
        }

        startCommandIssued = false
        playbackStarted = false
        clearPendingPlaybackStart()
        handoffResumeElapsedMs = null
        try {
            activeController.pause()
        } catch (error: Exception) {
            handleControllerCommandFailure(activeController, error)
            return@Runnable
        }
        preferences.edit()
            .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
            .putString(PlaybackStateStore.KEY_PLAYBACK_ERROR, "FIRST_FRAME_TIMEOUT")
            .apply()
        detachPlayerSurface()
        if (activityResumed) showPlaybackErrorDialog("FIRST_FRAME_TIMEOUT")
    }

    private val controllerListener = object : MediaController.Listener {
        override fun onDisconnected(disconnectedController: MediaController) {
            if (controller !== disconnectedController) return

            removePlayerListener(disconnectedController)
            // Media3 documents that a disconnected controller is already
            // unavailable and does not need to be released again here.
            controller = null
            controllerFuture = null
            playbackStarted = false
            firstFrameRendered = false
            startCommandIssued = false
            handler.removeCallbacks(playbackStartWatchdog)
            detachPlayerSurface()
            if (videoPrepared && ::blackCover.isInitialized) {
                blackCover.visibility = View.VISIBLE
            }

            if (activityStarted) {
                scheduleControllerRetry(IllegalStateException("Playback session disconnected"))
            }
        }
    }

    private var playerListener: Player.Listener? = null

    private fun createPlayerListener(boundController: MediaController): Player.Listener =
        object : Player.Listener {
        override fun onRenderedFirstFrame() {
            if (!isCurrentSelection(boundController)) return
            // Surface attachment is gated by playWhenReady. Media3 may render
            // the first frame while buffering, before isPlaying becomes true.
            // Record that frame now; onIsPlayingChanged(true) will reveal it
            // once playback is actually advancing. Requiring isPlaying here
            // loses the one-shot callback and can leave the black cover stuck.
            if (!boundController.playWhenReady ||
                boundController.playbackState == Player.STATE_IDLE
            ) return
            firstFrameRendered = true
            if (boundController.isPlaying) {
                cancelFirstFrameWatchdog()
                if (::blackCover.isInitialized) {
                    blackCover.visibility = View.GONE
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (!isCurrentSelection(boundController)) return
            if (playbackState == Player.STATE_READY && boundController.isPlaying == true) {
                attachPlayerSurface()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isCurrentSelection(boundController)) return
            playbackStarted = isPlaying
            setScreenAwake(isPlaying)
            preferences.edit()
                .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, isPlaying)
                .apply()
            if (isPlaying) {
                startCommandIssued = false
                handler.removeCallbacks(playbackStartWatchdog)
                clearPendingPlaybackStart()
                handoffResumeElapsedMs = null
                attachPlayerSurface()
                if (firstFrameRendered) {
                    cancelFirstFrameWatchdog()
                    blackCover.visibility = View.GONE
                } else {
                    scheduleFirstFrameWatchdog()
                }
            } else if (boundController.playWhenReady != true) {
                startCommandIssued = false
                cancelFirstFrameWatchdog()
                if (!retainSurfaceWhileBackgroundPaused) detachPlayerSurface()
            }
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            if (!isCurrentSelection(boundController)) return
            playbackStarted = false
            firstFrameRendered = false
            startCommandIssued = false
            handler.removeCallbacks(playbackStartWatchdog)
            cancelFirstFrameWatchdog()
            clearPendingPlaybackStart()
            handoffResumeElapsedMs = null
            preferences.edit()
                .putString(PlaybackStateStore.KEY_PLAYBACK_ERROR, error.errorCodeName)
                .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
                .apply()
            // Never leave a frozen/last decoded frame exposed after a decoder error.
            if (::blackCover.isInitialized) blackCover.visibility = View.VISIBLE
            detachPlayerSurface()
            if (activityResumed) showPlaybackErrorDialog(error.errorCodeName)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!isCurrentSelection(boundController)) return
            // Attach the surface on a play request so the first frame can render
            // behind the black cover. Only isPlaying persists success.
            if (playWhenReady) {
                attachPlayerSurface()
            } else if (boundController.isPlaying != true) {
                playbackStarted = false
                startCommandIssued = false
                handler.removeCallbacks(playbackStartWatchdog)
                preferences.edit()
                    .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
                    .apply()
                if (!retainSurfaceWhileBackgroundPaused) detachPlayerSurface()
            }
        }
        }

    private fun isCurrentSelection(activeController: MediaController): Boolean {
        if (controller !== activeController) return false
        val currentUri = try {
            activeController.currentMediaItem?.localConfiguration?.uri?.toString()
        } catch (_: Exception) {
            return false
        }
        val storedUri = preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
        return HandoffPolicy.shouldPersistPlayerState(storedUri, currentUri)
    }

    private fun removePlayerListener(activeController: MediaController) {
        val listener = playerListener ?: return
        activeController.removeListener(listener)
        if (controller === activeController) playerListener = null
    }

    private val startPlayback = Runnable {
        if (!activityResumed || !videoPrepared ||
            !preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false) ||
            !preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null).isNullOrBlank() ||
            !connectionErrorDetail.isNullOrBlank() ||
            startCommandIssued
        ) return@Runnable

        // A recovered session may already be playing while its state callback
        // is still queued. Never restart the current selection at zero merely
        // because the Activity's cached playbackStarted flag is stale.
        val activeBeforeStart = controller
        val selectedUriText = preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
        val currentUriText = activeBeforeStart?.currentMediaItem
            ?.localConfiguration?.uri?.toString()
        val selectedItemAlreadyPlaying = activeBeforeStart?.isPlaying == true &&
            HandoffPolicy.shouldPersistPlayerState(selectedUriText, currentUriText)
        if (playbackStarted || selectedItemAlreadyPlaying) {
            clearPendingPlaybackStart()
            handoffResumeElapsedMs = null
            return@Runnable
        }

        if (!isPendingHandoffFresh()) {
            clearPendingPlaybackStart()
            handoffResumeElapsedMs = null
            return@Runnable
        }

        val uri = selectedUri ?: run {
            clearPendingPlaybackStart()
            handoffResumeElapsedMs = null
            return@Runnable
        }
        var activeController = controller
        if (activeController != null && !activeController.isConnected) {
            removePlayerListener(activeController)
            controller = null
            val staleFuture = controllerFuture
            controllerFuture = null
            if (staleFuture != null) {
                try { MediaController.releaseFuture(staleFuture) } catch (_: Exception) { }
            }
            activeController = null
        }
        if (activeController == null) {
            connectPlaybackService()
            return@Runnable
        }

        // Backgrounding stops the player to release decoder resources while
        // retaining its playlist. Re-prepare on foreground return, and rebuild
        // the selected item if the service restarted or the URI changed.
        try {
            // The app has one selected playlist item. Replacing it resets the
            // playback position to its default position without issuing a
            // separate seek command against an IDLE MediaSession controller.
            // A seek can be rejected until the service publishes the updated
            // available-command set after prepare().
            activeController.setMediaItem(MediaItem.fromUri(uri))
            activeController.prepare()

            blackCover.visibility = View.VISIBLE
            firstFrameRendered = false
            playbackStarted = false
            preferences.edit()
                .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
                .putLong(PlaybackStateStore.KEY_POSITION_MS, 0L)
                .apply()

            startCommandIssued = true
            // Consume the pending handoff before asking the service to play.
            // PlaybackService polls pending state to stop background playback;
            // leaving the flag true until the asynchronous isPlaying callback
            // arrives could make that poll stop a valid foreground start.
            clearPendingPlaybackStart()
            activeController.play()
            handler.removeCallbacks(playbackStartWatchdog)
            handler.postDelayed(playbackStartWatchdog, PLAYBACK_START_TIMEOUT_MS)
        } catch (error: Exception) {
            startCommandIssued = false
            handleControllerCommandFailure(activeController, error)
        }
    }

    private fun handleControllerCommandFailure(
        failedController: MediaController,
        error: Exception
    ) {
        if (controller === failedController) {
            removePlayerListener(failedController)
            controller = null
            val future = controllerFuture
            controllerFuture = null
            if (future != null) {
                try { MediaController.releaseFuture(future) } catch (_: Exception) { }
            }
        }
        startCommandIssued = false
        handler.removeCallbacks(playbackStartWatchdog)
        cancelFirstFrameWatchdog()
        playbackStarted = false
        firstFrameRendered = false
        clearPendingPlaybackStart()
        handoffResumeElapsedMs = null
        detachPlayerSurface()
        blackCover.visibility = View.VISIBLE
        val detail = "CONTROLLER_COMMAND_FAILED: " + error.javaClass.simpleName
        preferences.edit()
            .putString(PlaybackStateStore.KEY_PLAYBACK_ERROR, detail)
            .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
            .apply()
        scheduleControllerRetry(error)
        if (activityResumed) showPlaybackErrorDialog(detail)
    }

    private fun currentBootCount(): Int = try {
        Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)
    } catch (_: Exception) {
        -1
    }

    private fun isPendingHandoffFresh(): Boolean = HandoffPolicy.isPendingFresh(
        pendingAtElapsedMs = preferences.getLong(
            PlaybackStateStore.KEY_PENDING_START_ELAPSED_MS,
            0L
        ),
        pendingBootCount = preferences.getInt(
            PlaybackStateStore.KEY_PENDING_START_BOOT_COUNT,
            -1
        ),
        nowElapsedMs = SystemClock.elapsedRealtime(),
        currentBootCount = currentBootCount()
    )

    private fun clearPendingPlaybackStart() {
        preferences.edit()
            .putBoolean(PlaybackStateStore.KEY_PENDING_START, false)
            .remove(PlaybackStateStore.KEY_PENDING_START_ELAPSED_MS)
            .remove(PlaybackStateStore.KEY_PENDING_START_BOOT_COUNT)
            .remove(PlaybackStateStore.KEY_PENDING_START_AT_LEGACY)
            .apply()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val callback = OnBackInvokedCallback { handleSystemBack() }
            backInvokedCallback = callback
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                callback
            )
        }
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(root)
        playerView = layoutInflater.inflate(R.layout.video_player, root, false) as PlayerView
        playerView.apply {
            setBackgroundColor(Color.BLACK)
            setShutterBackgroundColor(Color.BLACK)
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
        setScreenAwake(false)
        if (videoPrepared) {
            blackCover.visibility = View.VISIBLE
            choosePanel.visibility = View.GONE
            enterImmersiveMode()
        } else showChooseScreen(clearStoredSelection = false)
    }

    private fun setScreenAwake(keepAwake: Boolean) {
        if (keepAwake) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onStart() {
        super.onStart()
        activityStarted = true
        connectPlaybackService()
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        PlaybackService.activityResumedForPlayback = true
        if (videoPrepared) {
            enterImmersiveMode()
            showSavedPlaybackErrorIfNeeded()
        }
        if (connectionErrorDetail == null) {
            connectionErrorDetail = preferences.getString(PlaybackStateStore.KEY_CONNECTION_ERROR, null)
        }
        showPendingConnectionErrorIfNeeded()
        resumePlaybackAfterBackgroundIfNeeded()

        if (videoPrepared && !playbackStarted) {
            val pending = preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false)
            val savedError = preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null)
            if (pending && savedError.isNullOrBlank() &&
                isPendingHandoffFresh()
            ) {
                handoffResumeElapsedMs = SystemClock.elapsedRealtime()
                schedulePlaybackIfArmed()
            } else if (pending) {
                clearPendingPlaybackStart()
            }
        }
    }

    override fun onPause() {
        activityResumed = false
        PlaybackService.activityResumedForPlayback = false
        // WhatsApp's single-app sharing can leave the selected Activity paused
        // without a full stop. Pause here so playback is at 0:00 before capture
        // begins; retain the player and TextureView to avoid a blank shared window.
        pausePlaybackForBackground()
        super.onPause()
    }

    override fun onStop() {
        activityStarted = false
        handler.removeCallbacks(retryControllerConnection)
        super.onStop()
    }

    /**
     * Pause and rewind only after the Activity is no longer visible. The service
     * keeps the prepared player and TextureView surface alive; stopping/releasing
     * the decoder here previously caused blank app-window capture and timeouts.
     */
    private fun pausePlaybackForBackground() {
        if (!videoPrepared) return
        val activeController = controller?.takeIf { it.isConnected }
        val shouldResume = activeController?.let { it.isPlaying || it.playWhenReady }
            ?: preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
        if (!shouldResume) return

        retainSurfaceWhileBackgroundPaused = true
        startCommandIssued = false
        handler.removeCallbacks(playbackStartWatchdog)
        cancelFirstFrameWatchdog()
        preferences.edit()
            .putBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, true)
            .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
            .putLong(PlaybackStateStore.KEY_POSITION_MS, 0L)
            .apply()

        if (activeController != null) {
            try {
                activeController.pause()
                activeController.seekTo(0L)
            } catch (error: Exception) {
                // The service also observes KEY_RESUME_AFTER_BACKGROUND and
                // pauses/rewinds on its own looper if this controller is stale.
                scheduleControllerRetry(error)
            }
        }
    }

    /**
     * Android launches/brings the selected app to the foreground when the user
     * chooses it in the single-app share picker. That lifecycle return is the
     * available signal; Android does not identify WhatsApp to the target app.
     */
    private fun resumePlaybackAfterBackgroundIfNeeded() {
        if (!activityResumed || !videoPrepared ||
            !preferences.getBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, false) ||
            !preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null).isNullOrBlank() ||
            !connectionErrorDetail.isNullOrBlank()
        ) return

        val uri = selectedUri ?: return
        var activeController = controller
        if (activeController != null && !activeController.isConnected) {
            removePlayerListener(activeController)
            controller = null
            val staleFuture = controllerFuture
            controllerFuture = null
            if (staleFuture != null) {
                try { MediaController.releaseFuture(staleFuture) } catch (_: Exception) { }
            }
            activeController = null
        }
        if (activeController == null) {
            connectPlaybackService()
            return
        }

        try {
            val currentUri = activeController.currentMediaItem
                ?.localConfiguration?.uri?.toString()
            if (currentUri != uri.toString()) {
                activeController.setMediaItem(MediaItem.fromUri(uri))
                activeController.prepare()
            } else if (activeController.playbackState == Player.STATE_IDLE) {
                activeController.prepare()
            } else {
                activeController.seekTo(0L)
            }

            if (playerView.player !== activeController) {
                blackCover.visibility = View.VISIBLE
                firstFrameRendered = false
            }
            retainSurfaceWhileBackgroundPaused = false
            playbackStarted = false
            startCommandIssued = true
            preferences.edit()
                .putBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, false)
                .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
                .putLong(PlaybackStateStore.KEY_POSITION_MS, 0L)
                .apply()
            activeController.play()
            attachPlayerSurface()
            handler.removeCallbacks(playbackStartWatchdog)
            handler.postDelayed(playbackStartWatchdog, PLAYBACK_START_TIMEOUT_MS)
        } catch (error: Exception) {
            handleControllerCommandFailure(activeController, error)
        }
    }

    private fun connectPlaybackService() {
        if (controllerFuture != null || controller != null) return
        // Media3 may defer the actual unbind while pending session commands are
        // drained. Binding with an Activity context lets Activity destruction
        // implicitly unbind first, so Media3's later explicit unbind can crash
        // with "Service not registered". Keep the binding on the application
        // context; the controller is explicitly released from onDestroy(), not
        // onStop(), so the app-sharing window can retain its video output.
        val appContext = applicationContext
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val future = MediaController.Builder(appContext, token)
            .setListener(controllerListener)
            .buildAsync()
        controllerFuture = future
        future.addListener({
            if (controllerFuture !== future) return@addListener
            try {
                val connectedController = future.get()
                controller = connectedController
                connectionAttempts = 0
                connectionErrorDetail = null
                preferences.edit().remove(PlaybackStateStore.KEY_CONNECTION_ERROR).apply()
                connectionErrorDialog?.dismiss()
                connectionErrorDialog = null
                handler.removeCallbacks(retryControllerConnection)
                val newPlayerListener = createPlayerListener(connectedController)
                playerListener = newPlayerListener
                connectedController.addListener(newPlayerListener)
                if (retryAfterControllerConnection) {
                    retryAfterControllerConnection = false
                    retryCurrentVideo()
                } else {
                    restoreScreenFromSavedSelection(connectedController)
                    resumePlaybackAfterBackgroundIfNeeded()
                    schedulePlaybackIfArmed()
                }
            } catch (error: Exception) {
                // A failure after future.get() can occur while restoring media
                // on a controller that disconnects mid-command. Do not leave
                // that stale controller installed or the retry guard will
                // permanently suppress reconnection.
                controller?.let(::removePlayerListener)
                controller = null
                playerListener = null
                controllerFuture = null
                playbackStarted = false
                firstFrameRendered = false
                startCommandIssued = false
                detachPlayerSurface()
                try { MediaController.releaseFuture(future) } catch (_: Exception) { }
                scheduleControllerRetry(error)
            }
        }, mainExecutor)
    }

    private fun scheduleControllerRetry(error: Exception) {
        if (!activityStarted) return
        connectionAttempts += 1
        val retryDelay = HandoffPolicy.controllerRetryDelayMs(connectionAttempts)
        if (retryDelay != null) {
            handler.removeCallbacks(retryControllerConnection)
            handler.postDelayed(retryControllerConnection, retryDelay)
        } else {
            connectionErrorDetail = error.message ?: error.javaClass.simpleName
            preferences.edit().putString(PlaybackStateStore.KEY_CONNECTION_ERROR, connectionErrorDetail).apply()
            if (activityResumed) showPendingConnectionErrorIfNeeded()
        }
    }

    private fun showPendingConnectionErrorIfNeeded() {
        val detail = connectionErrorDetail ?: return
        if (!preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null).isNullOrBlank()) return
        showConnectionErrorDialog(detail)
    }

    private fun showConnectionErrorDialog(detail: String? = null) {
        if (!activityResumed || isFinishing || connectionErrorDialog?.isShowing == true) return
        setScreenAwake(false)
        connectionErrorDialog = AlertDialog.Builder(this)
            .setTitle("Playback service unavailable")
            .setMessage("VideoShare could not connect to its playback service. Retry or choose a video again.")
            .setPositiveButton("Retry") { _, _ ->
                connectionErrorDetail = null
                preferences.edit().remove(PlaybackStateStore.KEY_CONNECTION_ERROR).apply()
                connectionErrorDialog = null
                connectionAttempts = 0
                handler.removeCallbacks(retryControllerConnection)
                connectPlaybackService()
            }
            .setNegativeButton("Choose video") { _, _ ->
                connectionErrorDetail = null
                preferences.edit().remove(PlaybackStateStore.KEY_CONNECTION_ERROR).apply()
                connectionErrorDialog = null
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
        setScreenAwake(false)
        blackCover.visibility = View.VISIBLE

        val uri = selectedUri
        val retryAvailable = PlaybackErrorPolicy.canRetry(
            detail = detail,
            hasSelectedUri = uri != null,
            hasPersistedReadPermission = uri?.let(::hasPersistedReadPermission) == true
        )
        val accessExpired = detail == PlaybackErrorPolicy.VIDEO_ACCESS_EXPIRED
        val builder = AlertDialog.Builder(this)
            .setTitle(if (accessExpired) "Video access expired" else "Unable to play this video")
            .setMessage(
                if (accessExpired) {
                    "VideoShare no longer has permission to read the selected file. Select the file again to grant access."
                } else {
                    "VideoShare could not read or decode the selected file. Error: " + detail
                }
            )

        if (retryAvailable) {
            builder
                .setPositiveButton("Retry") { _, _ -> retryCurrentVideo() }
                .setNegativeButton("Choose another video") { _, _ ->
                    showChooseScreen(clearStoredSelection = true)
                }
        } else {
            builder.setPositiveButton("Choose video") { _, _ ->
                showChooseScreen(clearStoredSelection = true)
                chooseVideo()
            }
        }

        playbackErrorDialog = builder.create().also { it.show() }
    }

    private fun retryCurrentVideo() {
        val uri = selectedUri ?: run {
            showChooseScreen(clearStoredSelection = true)
            return
        }
        connectionErrorDetail = null
        connectionErrorDialog?.dismiss()
        connectionErrorDialog = null
        handler.removeCallbacks(startPlayback)
        handler.removeCallbacks(playbackStartWatchdog)
        startCommandIssued = false
        firstFrameRendered = false
        clearPendingPlaybackStart()
        handoffResumeElapsedMs = null
        preferences.edit()
            .remove(PlaybackStateStore.KEY_PLAYBACK_ERROR)
            .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
            .putBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, false)
            .putLong(PlaybackStateStore.KEY_POSITION_MS, 0L)
            .apply()
        playbackStarted = false
        retainSurfaceWhileBackgroundPaused = false
        blackCover.visibility = View.VISIBLE
        var active = controller
        if (active != null && !active.isConnected) {
            removePlayerListener(active)
            controller = null
            val staleFuture = controllerFuture
            controllerFuture = null
            if (staleFuture != null) {
                try { MediaController.releaseFuture(staleFuture) } catch (_: Exception) { }
            }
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
        startCommandIssued = true
        try {
            val currentUri = active.currentMediaItem
                ?.localConfiguration?.uri?.toString()
            if (currentUri == uri.toString()) {
                // Reuse the selected item and its MediaSession identity. Replacing
                // an already-loaded item just to reset its position can race the
                // session notification's STOP transition on Android.
                active.seekTo(0L)
                if (active.playbackState == Player.STATE_IDLE) {
                    active.prepare()
                }
            } else {
                active.setMediaItem(MediaItem.fromUri(uri))
                active.prepare()
            }
            active.play()
            attachPlayerSurface()
            handler.removeCallbacks(playbackStartWatchdog)
            handler.postDelayed(playbackStartWatchdog, PLAYBACK_START_TIMEOUT_MS)
        } catch (error: Exception) {
            handleControllerCommandFailure(active, error)
        }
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
            try {
                activeController.pause()
                activeController.clearMediaItems()
            } catch (error: Exception) {
                handleControllerCommandFailure(activeController, error)
            }
            showChooseScreen(clearStoredSelection = false)
            // The Activity may already be resumed when the service reconnects.
            // Surface the saved access-expired error now instead of waiting for
            // another onResume() callback that may never occur.
            showSavedPlaybackErrorIfNeeded()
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
            try {
                activeController.pause()
                activeController.setMediaItem(MediaItem.fromUri(uri))
                activeController.prepare()
                activeController.pause()
            } catch (error: Exception) {
                handleControllerCommandFailure(activeController, error)
                return
            }
        }
        playbackStarted = activeController.isPlaying
        setScreenAwake(playbackStarted)
        if (playbackStarted) {
            startCommandIssued = false
            clearPendingPlaybackStart()
            handoffResumeElapsedMs = null
            preferences.edit()
                .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, true)
                .apply()
            attachPlayerSurface()
        } else if (activeController.playWhenReady) {
            startCommandIssued = true
            attachPlayerSurface()
            handler.removeCallbacks(playbackStartWatchdog)
            handler.postDelayed(playbackStartWatchdog, PLAYBACK_START_TIMEOUT_MS)
        } else {
            detachPlayerSurface()
        }
    }

    private fun attachPlayerSurface() {
        val activeController = controller ?: return
        if (!activeController.playWhenReady) return
        if (playerView.player !== activeController) playerView.player = activeController
    }

    private fun scheduleFirstFrameWatchdog() {
        if (firstFrameRendered || firstFrameWatchdogScheduled) return
        firstFrameWatchdogScheduled = true
        handler.postDelayed(firstFrameWatchdog, FIRST_FRAME_TIMEOUT_MS)
    }

    private fun cancelFirstFrameWatchdog() {
        handler.removeCallbacks(firstFrameWatchdog)
        firstFrameWatchdogScheduled = false
    }

    private fun detachPlayerSurface() {
        cancelFirstFrameWatchdog()
        // A newly attached surface must render its own first frame. The previous
        // surface's rendered-frame callback cannot be reused after detachment.
        firstFrameRendered = false
        if (videoPrepared && ::blackCover.isInitialized) {
            blackCover.visibility = View.VISIBLE
        }
        if (::playerView.isInitialized && playerView.player != null) playerView.player = null
    }

    private fun buildChooseScreen() {
        choosePanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
            setBackgroundColor(Color.BLACK)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            choosePanel.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                view.setPadding(
                    maxOf(32, bars.left + 16),
                    maxOf(32, bars.top + 16),
                    maxOf(32, bars.right + 16),
                    maxOf(32, bars.bottom + 16)
                )
                insets
            }
        }
        chooseButton = Button(this).apply {
            text = "Choose video"
            contentDescription = "Choose video"
            setOnClickListener { chooseVideo() }
        }
        choosePanel.addView(chooseButton, LinearLayout.LayoutParams(-1, -2))
        root.addView(choosePanel, FrameLayout.LayoutParams(-1, -1))
    }

    private fun chooseVideo() {
        if (pickerLaunchInProgress) return
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "video/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        pickerLaunchInProgress = true
        chooseButton.isEnabled = false
        try {
            startActivityForResult(intent, REQUEST_VIDEO)
        } catch (_: android.content.ActivityNotFoundException) {
            pickerLaunchInProgress = false
            chooseButton.isEnabled = true
            showPickerUnavailableError()
        } catch (_: SecurityException) {
            pickerLaunchInProgress = false
            chooseButton.isEnabled = true
            showPickerUnavailableError()
        }
    }

    private fun showPickerUnavailableError() {
        AlertDialog.Builder(this)
            .setTitle("Video picker unavailable")
            .setMessage("Android could not open a document picker. Check that a file provider is available, then try again.")
            .setPositiveButton("OK", null)
            .show()
    }

    @Deprecated("Retained for compatibility with the current Activity-based file picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_VIDEO) return
        pickerLaunchInProgress = false
        chooseButton.isEnabled = true
        if (resultCode != RESULT_OK) return
        val uri = data?.data
        if (uri == null) {
            showSelectionAccessError()
            return
        }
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
            releasePersistedReadPermission(uri)
            showSelectionAccessError()
            return
        }
        val readable = try { contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false } catch (_: Exception) { false }
        if (!readable) {
            releasePersistedReadPermission(uri)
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
            .remove(PlaybackStateStore.KEY_PENDING_START_ELAPSED_MS)
            .remove(PlaybackStateStore.KEY_PENDING_START_BOOT_COUNT)
            .remove(PlaybackStateStore.KEY_PENDING_START_AT_LEGACY)
            .putString(PlaybackStateStore.KEY_PLAYBACK_ERROR, PlaybackErrorPolicy.VIDEO_ACCESS_EXPIRED).apply()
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
        val previousUri = preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
            ?.takeIf { it.isNotBlank() }?.let(Uri::parse)
        handler.removeCallbacks(startPlayback)
        handler.removeCallbacks(playbackStartWatchdog)
        startCommandIssued = false
        firstFrameRendered = false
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
            .putBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, false)
            .putBoolean(PlaybackStateStore.KEY_PENDING_START, false)
            .remove(PlaybackStateStore.KEY_PENDING_START_ELAPSED_MS)
            .remove(PlaybackStateStore.KEY_PENDING_START_BOOT_COUNT)
            .remove(PlaybackStateStore.KEY_PENDING_START_AT_LEGACY)
            .remove(PlaybackStateStore.KEY_PLAYBACK_ERROR)
            .apply()
        if (previousUri != null && previousUri != uri) {
            releasePersistedReadPermission(previousUri)
        }
        choosePanel.visibility = View.GONE
        enterImmersiveMode()

        // Preview the selected file immediately. onPause() restores the black
        // standby cover and arms the delayed restart when leaving the foreground.
        retryCurrentVideo()
    }

    private fun showChooseScreen(clearStoredSelection: Boolean) {
        setScreenAwake(false)
        if (clearStoredSelection) {
            connectionErrorDetail = null
            preferences.edit().remove(PlaybackStateStore.KEY_CONNECTION_ERROR).apply()
        }
        handler.removeCallbacks(startPlayback)
        handoffResumeElapsedMs = null
        startCommandIssued = false
        firstFrameRendered = false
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
                .putBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, false)
                .putBoolean(PlaybackStateStore.KEY_PENDING_START, false)
                .remove(PlaybackStateStore.KEY_PENDING_START_ELAPSED_MS)
                .remove(PlaybackStateStore.KEY_PENDING_START_BOOT_COUNT)
                .remove(PlaybackStateStore.KEY_PENDING_START_AT_LEGACY)
                .remove(PlaybackStateStore.KEY_PLAYBACK_ERROR)
                .apply()
            val activeController = controller
            if (activeController != null) {
                try {
                    activeController.pause()
                    activeController.clearMediaItems()
                } catch (error: Exception) {
                    // Clearing the local selection must still succeed even if
                    // the remote MediaSession has disconnected.
                    handleControllerCommandFailure(activeController, error)
                }
            } else if (activityStarted) {
                // The service can keep playing after its controller disconnects.
                // Reconnect after clearing the stored URI; restoreScreenFromSavedSelection()
                // will then see no selection and explicitly pause/clear the service player.
                connectPlaybackService()
            }
            if (oldUri != null) releasePersistedReadPermission(oldUri)
        }
        pickerLaunchInProgress = false
        if (::chooseButton.isInitialized) chooseButton.isEnabled = true
        blackCover.visibility = View.GONE
        choosePanel.visibility = View.VISIBLE
        showSystemBars()
        choosePanel.requestApplyInsets()
    }

    private fun schedulePlaybackIfArmed() {
        if (!activityResumed || !videoPrepared || playbackStarted || startCommandIssued ||
            !connectionErrorDetail.isNullOrBlank()
        ) return
        if (!preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null).isNullOrBlank()) {
            clearPendingPlaybackStart()
            handoffResumeElapsedMs = null
            return
        }
        if (!preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false)) return

        val resumedAt = handoffResumeElapsedMs ?: return
        if (!isPendingHandoffFresh()) {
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

    private fun handleSystemBack() {
        if (videoPrepared) showChooseScreen(clearStoredSelection = true) else finish()
    }

    private fun enterImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.apply {
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsets.Type.systemBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
    }

    private fun showSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.show(WindowInsets.Type.systemBars())
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        }
    }

    @Deprecated("Used only on Android versions before OnBackInvokedDispatcher")
    override fun onBackPressed() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            if (videoPrepared) showChooseScreen(clearStoredSelection = true) else super.onBackPressed()
        }
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (backInvokedCallback as? OnBackInvokedCallback)?.let {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it)
            }
            backInvokedCallback = null
        }
        handler.removeCallbacks(startPlayback)
        handler.removeCallbacks(retryControllerConnection)
        handler.removeCallbacks(playbackStartWatchdog)
        cancelFirstFrameWatchdog()
        handoffResumeElapsedMs = null
        startCommandIssued = false
        playbackErrorDialog?.dismiss()
        connectionErrorDialog?.dismiss()
        // Release the Activity-owned output/controller only when the Activity
        // is being destroyed. onStop intentionally retains them for app sharing.
        controller?.let { active ->
            removePlayerListener(active)
            detachPlayerSurface()
            controller = null
        }
        val future = controllerFuture
        controllerFuture = null
        if (future != null) {
            try { MediaController.releaseFuture(future) } catch (_: Exception) { }
        }
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_VIDEO = 410
        private const val PLAYBACK_START_TIMEOUT_MS = 15_000L
        private const val FIRST_FRAME_TIMEOUT_MS = 15_000L
    }
}
