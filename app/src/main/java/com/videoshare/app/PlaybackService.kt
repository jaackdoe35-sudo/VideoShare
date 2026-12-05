package com.videoshare.app

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.content.SharedPreferences
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionResult
import androidx.media3.session.MediaSessionService

/**
 * Owns the video player independently of MainActivity.
 *
 * MediaSessionService promotes active playback to a mediaPlayback foreground
 * service and provides sticky service recovery. Playback state is periodically
 * persisted so a system restart can reconstruct the selected video and resume
 * near the last saved position.
 */
@UnstableApi
class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var mediaSession: MediaSession

    private val handler = Handler(Looper.getMainLooper())
    private val preferences by lazy { PlaybackStateStore.preferences(this) }

    private val handoffPreferenceListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == PlaybackStateStore.KEY_PENDING_START ||
                key == PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND
            ) {
                // SharedPreferences listeners run on the thread that applies
                // the edit. ExoPlayer must only be touched on its application
                // looper, so marshal the lifecycle pause onto the service handler.
                handler.post {
                    stopPlayerForPendingHandoff()
                    pauseAndRewindForBackground()
                }
            }
        }

    private var resumeAfterServiceRecovery = false
    private var recoveryPlayScheduled = false

    private val persistState = object : Runnable {
        override fun run() {
            // Poll durable lifecycle state as a fallback if the Activity's
            // MediaController disconnected while backgrounding.
            stopPlayerForPendingHandoff()
            pauseAndRewindForBackground()
            persistPlaybackState()
            handler.postDelayed(this, SAVE_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        activeInstanceForTesting = this
        preferences.registerOnSharedPreferenceChangeListener(handoffPreferenceListener)

        val playbackAudioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .setAllowedCapturePolicy(C.ALLOW_CAPTURE_BY_ALL)
            .build()

        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                playbackAudioAttributes,
                PlaybackAudioPolicy.HANDLE_AUDIO_FOCUS
            )
            .build()
            .apply {
                volume = PlaybackAudioPolicy.DEFAULT_VOLUME
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = false
            }
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                persistPlaybackState()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // Ignore callbacks from the previous item while MainActivity has
                // already persisted a newer selection but has not replaced this item.
                if (!isCurrentSelection()) return
                // A pending handoff is a background-only state. Reject playback
                // immediately if any controller or service caller tries to start
                // the retained item before MainActivity consumes the handoff.
                if (isPlaying && isPendingHandoff()) {
                    stopPlayerForPendingHandoff()
                    return
                }
                preferences.edit()
                    .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, isPlaying)
                    .apply()
                persistPlaybackState()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // playWhenReady is only a request; it is not proof that media
                // is actually advancing. Persist success from isPlaying instead.
                if (!isCurrentSelection()) return
                // Enforce the pending-handoff invariant before decoding starts;
                // waiting for isPlaying would allow an audible/video start while
                // the decoder is preparing in the background.
                if (playWhenReady && isPendingHandoff()) {
                    stopPlayerForPendingHandoff()
                    return
                }
                if (!playWhenReady) {
                    preferences.edit()
                        .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
                        .apply()
                }
                persistPlaybackState()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                persistPlaybackState()
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // An old item's late error must not poison a newer selection.
                if (!isCurrentSelection()) return
                // Stop retrying a source that cannot currently be read/decoded.
                // Keep the selected URI so the user can reselect the file.
                preferences.edit()
                    .putString(PlaybackStateStore.KEY_PLAYBACK_ERROR, error.errorCodeName)
                    .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
                    .apply()
                player.pause()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                persistPlaybackState()
            }
        })

        mediaSession = buildMediaSession()
        restoreSavedMedia()
        handler.postDelayed(persistState, SAVE_INTERVAL_MS)
    }

    private fun buildMediaSession(): MediaSession =
        MediaSession.Builder(this, player)
            .setCallback(object : MediaSession.Callback {
                @Deprecated("Media3 currently exposes command interception through this callback.")
                override fun onPlayerCommandRequest(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    playerCommand: Int
                ): Int {
                    val rejectStaleSystemStop = MediaSessionCommandPolicy.shouldRejectSystemStop(
                        controllerPackageName = controller.packageName,
                        playerCommand = playerCommand,
                        activityResumed = activityResumedForPlayback,
                        hasSelectedMedia = player.currentMediaItem != null
                    )
                    if (rejectStaleSystemStop) {
                        Log.w(LOG_TAG, "Rejected system STOP while VideoShare is foreground")
                        return SessionResult.RESULT_ERROR_NOT_SUPPORTED
                    }
                    return SessionResult.RESULT_SUCCESS
                }
            })
            .build()

    private fun pauseAndRewindForBackground() {
        if (!::player.isInitialized ||
            !preferences.getBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, false)
        ) return
        if (player.playWhenReady || player.isPlaying) player.pause()
        if (player.currentMediaItem != null && player.currentPosition != 0L) {
            player.seekTo(0L)
        }
        preferences.edit()
            .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
            .putLong(PlaybackStateStore.KEY_POSITION_MS, 0L)
            .apply()
    }

    private fun stopPlayerForPendingHandoff() {
        if (!::player.isInitialized ||
            !preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false)
        ) return

        // stop() releases loaded decoder resources but retains the playlist.
        // Avoid repeatedly stopping an already-idle player during the poll.
        if (player.playbackState != Player.STATE_IDLE || player.isPlaying) {
            player.stop()
        }
        if (preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, true)) {
            preferences.edit()
                .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
                .apply()
        }
    }


    /**
     * Replaces the service's active session without replacing its player.
     * Instrumentation uses this to exercise the actual MediaController
     * disconnection callback and its reconnect path.
     */
    internal fun recreateMediaSessionForTesting() {
        check(android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            "MediaSession must be replaced on the service application thread"
        }
        mediaSession.release()
        mediaSession = buildMediaSession()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        // The service is exported for Android's trusted media controls. Do not
        // expose the local player's controls or selected media to arbitrary apps.
        // Media3 uses this package for fallback controllers. Permit only its
        // documented media-button and START_STICKY crash-recovery types.
        val controllerInfoType = controllerInfo.connectionHints.getString(
            MediaSessionService.CONNECTION_HINT_KEY_CONTROLLER_INFO_TYPE
        )
        val servicePackageName = applicationContext.packageName
        if (!SessionAccessPolicy.isAllowed(
                controllerInfo.isTrusted,
                controllerInfo.packageName,
                controllerInfoType,
                servicePackageName
            )
        ) return null

        // Any authorized controller can be the first client after Android
        // recreates the service. Resume only when the durable state said playback
        // was active and no delayed foreground handoff was pending.
        if (resumeAfterServiceRecovery && !recoveryPlayScheduled) {
            recoveryPlayScheduled = true
            handler.post {
                if (::player.isInitialized && player.mediaItemCount > 0) {
                    player.play()
                }
                resumeAfterServiceRecovery = false
                recoveryPlayScheduled = false
            }
        }
        return mediaSession
    }

    private fun restoreSavedMedia() {
        val savedUri = preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
            ?.takeIf { it.isNotBlank() } ?: return
        val uri = Uri.parse(savedUri)
        val hasPersistedReadGrant = contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
        if (!hasPersistedReadGrant) {
            preferences.edit()
                .remove(PlaybackStateStore.KEY_VIDEO_URI)
                .remove(PlaybackStateStore.KEY_POSITION_MS)
                .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
                .putBoolean(PlaybackStateStore.KEY_PENDING_START, false)
                .remove(PlaybackStateStore.KEY_PENDING_START_ELAPSED_MS)
                .remove(PlaybackStateStore.KEY_PENDING_START_BOOT_COUNT)
                .remove(PlaybackStateStore.KEY_PENDING_START_AT_LEGACY)
                .putString(PlaybackStateStore.KEY_PLAYBACK_ERROR, PlaybackErrorPolicy.VIDEO_ACCESS_EXPIRED)
                .apply()
            resumeAfterServiceRecovery = false
            return
        }

        val position = preferences.getLong(PlaybackStateStore.KEY_POSITION_MS, 0L)
            .coerceAtLeast(0L)
        // The video must remain active while another app captures this
        // Activity's window. Restore playback after a service process restart
        // only when the last confirmed state was playing and access is valid.
        val savedPlaybackError = preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null)
        resumeAfterServiceRecovery =
            preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false) &&
                !preferences.getBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, false) &&
                hasPersistedReadGrant && savedPlaybackError.isNullOrBlank()
        player.setMediaItem(MediaItem.fromUri(uri), position)
        if (savedPlaybackError.isNullOrBlank()) {
            player.prepare()
        }
    }

    private fun isPendingHandoff(): Boolean =
        preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false)

    private fun isCurrentSelection(): Boolean {
        if (!::player.isInitialized) return false
        val currentUri = player.currentMediaItem?.localConfiguration?.uri?.toString()
        val selectedUri = preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
        return HandoffPolicy.shouldPersistPlayerState(selectedUri, currentUri)
    }

    private fun persistPlaybackState() {
        if (!::player.isInitialized) return

        val currentItem = player.currentMediaItem
        if (currentItem == null) {
            // An empty player can be a short-lived state while MainActivity is
            // reconnecting or has persisted a newly selected URI but has not
            // yet sent setMediaItem() through its MediaController. A callback
            // during that window has no item identity, so it must not mutate
            // any durable playback state belonging to the new selection.
            // Explicit selection clearing is owned by MainActivity.
            return
        }

        // The Activity persists a new selection before its MediaController
        // command reaches this service. During that IPC window the service can
        // still hold the previous item; never let its checkpoint overwrite the
        // newly selected URI, position, or play state.
        val currentUri = currentItem.localConfiguration?.uri?.toString()
        val selectedUri = preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
        if (!HandoffPolicy.shouldPersistPlayerState(selectedUri, currentUri)) return

        // A restored player can temporarily report position zero while its
        // asynchronous prepare/seek is still buffering. Preserve the previous
        // durable checkpoint rather than overwriting it with that transient 0.
        val currentPosition = player.currentPosition.coerceAtLeast(0L)
        val previousPosition = preferences.getLong(PlaybackStateStore.KEY_POSITION_MS, 0L)
            .coerceAtLeast(0L)
        val positionToPersist = if (
            player.playbackState == Player.STATE_BUFFERING && currentPosition == 0L
        ) previousPosition else currentPosition

        val edit = preferences.edit()
            .putLong(PlaybackStateStore.KEY_POSITION_MS, positionToPersist)
            .putBoolean(
                PlaybackStateStore.KEY_WAS_PLAYING,
                player.isPlaying && player.playbackState != Player.STATE_ENDED
            )

        edit.apply()
    }

    override fun onDestroy() {
        preferences.unregisterOnSharedPreferenceChangeListener(handoffPreferenceListener)
        handler.removeCallbacks(persistState)
        persistPlaybackState()
        mediaSession.release()
        player.release()
        if (activeInstanceForTesting === this) activeInstanceForTesting = null
        super.onDestroy()
    }

    companion object {
        private const val LOG_TAG = "PlaybackService"
        private const val SAVE_INTERVAL_MS = 1_000L
        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"

        @Volatile
        internal var activityResumedForPlayback: Boolean = false

        @Volatile
        internal var activeInstanceForTesting: PlaybackService? = null
    }
}

/** Prevents a delayed System UI stop callback from killing a foreground resume. */
internal object MediaSessionCommandPolicy {
    fun shouldRejectSystemStop(
        controllerPackageName: String,
        playerCommand: Int,
        activityResumed: Boolean,
        hasSelectedMedia: Boolean
    ): Boolean = controllerPackageName == "com.android.systemui" &&
        playerCommand == Player.COMMAND_STOP &&
        activityResumed &&
        hasSelectedMedia
}

/** Restricts the exported MediaSessionService to trusted clients and Media3's media-button fallback. */
internal object SessionAccessPolicy {
    private const val FALLBACK_PACKAGE_NAME = "androidx.media3.session.MediaSessionService"
    private const val MEDIA_BUTTON_FALLBACK_TYPE = "android.intent.action.MEDIA_BUTTON"
    private const val CRASH_RECOVERY_FALLBACK_TYPE = "androidx.media3.session.sticky.crash"

    /**
     * Media3's component-targeted media-button placeholder reports the package
     * of the targeted service component (this app), not FALLBACK_PACKAGE_NAME.
     */
    fun isMediaButtonFallback(
        packageName: String,
        servicePackageName: String,
        controllerInfoType: String?
    ): Boolean = packageName == servicePackageName &&
        controllerInfoType == MEDIA_BUTTON_FALLBACK_TYPE

    fun isCrashRecoveryFallback(packageName: String, controllerInfoType: String?): Boolean =
        packageName == FALLBACK_PACKAGE_NAME && controllerInfoType == CRASH_RECOVERY_FALLBACK_TYPE

    fun isAllowed(
        isTrusted: Boolean,
        packageName: String,
        controllerInfoType: String?,
        servicePackageName: String
    ): Boolean = isTrusted ||
        isMediaButtonFallback(packageName, servicePackageName, controllerInfoType) ||
        isCrashRecoveryFallback(packageName, controllerInfoType)
}

/** Shared preference keys used by the Activity and playback service. */
internal object PlaybackStateStore {
    const val PREFS = "videoshare"
    const val KEY_VIDEO_URI = "selected_video_uri"
    const val KEY_POSITION_MS = "playback_position_ms"
    const val KEY_WAS_PLAYING = "playback_was_active"
    const val KEY_RESUME_AFTER_BACKGROUND = "resume_after_background"
    const val KEY_PENDING_START = "pending_delayed_start"
    const val KEY_PENDING_START_ELAPSED_MS = "pending_delayed_start_elapsed_ms"
    const val KEY_PENDING_START_BOOT_COUNT = "pending_delayed_start_boot_count"
    const val KEY_PENDING_START_AT_LEGACY = "pending_delayed_start_at"
    const val KEY_PLAYBACK_ERROR = "playback_error"
    const val KEY_CONNECTION_ERROR = "connection_error"

    fun preferences(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
