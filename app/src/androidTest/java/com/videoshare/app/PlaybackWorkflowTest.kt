package com.videoshare.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import android.view.View
import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Emulator integration tests for the selected-video / foreground-handoff workflow. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class PlaybackWorkflowTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val targetContext get() = instrumentation.targetContext
    private val preferences get() = PlaybackStateStore.preferences(targetContext)

    @Before
    fun resetPlaybackState() {
        instrumentation.waitForIdleSync()
        preferences.edit().clear().commit()
    }

    @After
    fun stopPlaybackAndClearState() {
        // Do not force-stop MediaSessionService while MediaController is releasing
        // its binding. Clear the selected media through the app first, then allow
        // ActivityScenario to release the controller normally.
        val pendingEdit = preferences.edit()
            .putBoolean(PlaybackStateStore.KEY_PENDING_START, false)
            .putBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
            .remove(PlaybackStateStore.KEY_PENDING_START_ELAPSED_MS)
            .remove(PlaybackStateStore.KEY_PENDING_START_BOOT_COUNT)
            .remove(PlaybackStateStore.KEY_PENDING_START_AT_LEGACY)
        pendingEdit.commit()

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            scenario.onActivity { activity ->
                val clearSelection = MainActivity::class.java
                    .getDeclaredMethod("showChooseScreen", Boolean::class.javaPrimitiveType)
                    .apply { isAccessible = true }
                clearSelection.invoke(activity, true)
            }
            await("cleanup clears the service media item") {
                mediaItemCount(scenario) == 0
            }
        }

        instrumentation.waitForIdleSync()
        preferences.edit().clear().commit()
        File(targetContext.cacheDir, FIXTURE_NAME).delete()
        File(targetContext.cacheDir, MISSING_FIXTURE_NAME).delete()
        File(instrumentation.context.cacheDir, TestDocumentsProviderRuntime.FIXTURE_NAME).delete()
    }

    @Test
    fun playbackServiceUsesCapturableReducedVolumeMovieAudio() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            scenario.onActivity {
                val service = requireNotNull(PlaybackService.activeInstanceForTesting) {
                    "PlaybackService instance was not available"
                }
                val player = PlaybackService::class.java
                    .getDeclaredField("player")
                    .apply { isAccessible = true }
                    .get(service) as ExoPlayer

                // ExoPlayer enforces access on its application (main) thread.
                assertEquals(PlaybackAudioPolicy.DEFAULT_VOLUME, player.volume, 0.0001f)
                assertEquals(C.USAGE_MEDIA, player.audioAttributes.usage)
                assertEquals(C.AUDIO_CONTENT_TYPE_MOVIE, player.audioAttributes.contentType)
                assertEquals(C.ALLOW_CAPTURE_BY_ALL, player.audioAttributes.allowedCapturePolicy)
                assertFalse(PlaybackAudioPolicy.HANDLE_AUDIO_FOCUS)
            }
        }
    }

    @Test
    fun expiredPersistedUriShowsAccessErrorAfterControllerReconnects() {
        val expiredUri = Uri.parse("content://com.example.expired/video.mp4")
        assertTrue(
            "Could not seed expired selection",
            preferences.edit()
                .putString(PlaybackStateStore.KEY_VIDEO_URI, expiredUri.toString())
                .putString(PlaybackStateStore.KEY_PLAYBACK_ERROR, "VIDEO_ACCESS_EXPIRED")
                .commit()
        )

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            await("expired-access dialog is displayed after saved-selection restoration") {
                scenarioFieldOrNull<AlertDialog>(scenario, "playbackErrorDialog")?.isShowing == true
            }
            scenario.onActivity { activity ->
                val dialog = field(activity, "playbackErrorDialog") as AlertDialog
                assertTrue(dialog.isShowing)
                assertEquals(
                    "Expired access must offer file reselection rather than a dead Retry action",
                    "Choose video",
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).text.toString()
                )
                assertEquals(
                    "Expired access must not expose a visible Retry button",
                    View.GONE,
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).visibility
                )
                assertEquals(
                    "VIDEO_ACCESS_EXPIRED",
                    preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null)
                )
                assertEquals(
                    "An expired URI must not remain selected",
                    null,
                    preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
                )
            }
        }
    }

    @Test
    fun selectedLocalUriStartsPreviewAndRevealsTheRenderedFrame() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            val uri = prepareSelectedVideo(scenario)
            await("selected video preview starts and renders its first frame", timeoutMs = 8_000L) {
                mediaItemCount(scenario) == 1 &&
                    playbackState(scenario) == Player.STATE_READY &&
                    isPlaying(scenario) &&
                    scenarioField<Boolean>(scenario, "firstFrameRendered") &&
                    coverVisibility(scenario) == View.GONE
            }
            scenario.onActivity { activity ->
                val controller = field(activity, "controller") as MediaController
                assertEquals(uri.toString(), preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null))
                assertEquals(uri, controller.currentMediaItem?.localConfiguration?.uri)
                assertTrue(controller.playWhenReady)
                assertTrue(controller.isPlaying)
                assertEquals(View.GONE, (field(activity, "blackCover") as View).visibility)
                assertTrue(
                    "The visible PlayerView must be attached to the active MediaController",
                    (field(activity, "playerView") as androidx.media3.ui.PlayerView).player === controller
                )
                assertEquals(
                    "Video must scale to fill the full-screen player viewport while preserving aspect ratio",
                    androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
                    (field(activity, "playerView") as androidx.media3.ui.PlayerView).resizeMode
                )
                val playerView = field(activity, "playerView") as androidx.media3.ui.PlayerView
                val videoSurface = requireNotNull(playerView.videoSurfaceView)
                assertTrue(
                    "TextureView output must remain part of the app window hierarchy for screen capture",
                    videoSurface is android.view.TextureView
                )
                val videoSize = controller.videoSize
                assertTrue("Decoded video width must be known", videoSize.width > 0)
                assertTrue("Decoded video height must be known", videoSize.height > 0)
                assertTrue(
                    "Decoded source pixel aspect ratio must be valid",
                    videoSize.pixelWidthHeightRatio > 0f
                )
                assertTrue(
                    "Active preview playback must keep the display awake",
                    activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
                )
            }
        }
    }

    @Test
    fun systemBackClearsSelectedVideoAndReturnsToChooser() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            prepareSelectedVideo(scenario)
            await("selected preview starts before Back navigation") { isPlaying(scenario) }

            val device = UiDevice.getInstance(instrumentation)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                await("first-use immersive confirmation, if shown") {
                    TestDocumentsPicker.dismissFirstUseImmersivePrompt(device) ||
                        device.findObject(androidx.test.uiautomator.By.res("com.android.systemui:id/immersive_cling_title")) == null
                }
            }
            device.pressBack()

            await("Back returns to the chooser") {
                scenarioField<View>(scenario, "choosePanel").visibility == View.VISIBLE &&
                    preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null) == null
            }
            await("Back clears the service media item") { mediaItemCount(scenario) == 0 }
            assertEquals(View.GONE, coverVisibility(scenario))
        }
    }

    @Test
    fun backgroundingPausesAndRewindsThenForegroundReturnRestartsAtZero() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            prepareSelectedVideo(scenario)
            await("preview starts and renders its first frame", 8_000L) {
                isPlaying(scenario) &&
                    scenarioField<Boolean>(scenario, "firstFrameRendered") &&
                    coverVisibility(scenario) == View.GONE
            }
            await("preview advances before backgrounding") { currentPosition(scenario) > 500L }
            scenario.moveToState(Lifecycle.State.STARTED)
            await("background transition pauses playback and rewinds to zero", 5_000L) {
                !isPlaying(scenario) && currentPosition(scenario) <= 100L &&
                    preferences.getBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, false)
            }
            assertFalse("Background pause must not arm the old delayed handoff", preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false))
            assertFalse("Paused background playback must not be persisted as active", preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, true))
            scenario.onActivity { activity ->
                val activeController = field(activity, "controller") as MediaController
                val playerView = field(activity, "playerView") as androidx.media3.ui.PlayerView
                assertSame("TextureView must remain attached while playback is paused", activeController, playerView.player)
                assertEquals(View.GONE, (field(activity, "blackCover") as View).visibility)
            }
            scenario.moveToState(Lifecycle.State.RESUMED)
            await("foreground return restarts playback from the beginning", 8_000L) {
                isPlaying(scenario) && currentPosition(scenario) < 700L &&
                    !preferences.getBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, true)
            }
            assertTrue("Playback must render after restart", scenarioField<Boolean>(scenario, "firstFrameRendered"))
            assertEquals(View.GONE, coverVisibility(scenario))
            assertTrue(preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null).isNullOrBlank())
        }
    }

    @Test
    fun retryRestartsSelectedVideoFromDefaultPosition() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            prepareSelectedVideo(scenario)
            await("selected preview starts before retry") { isPlaying(scenario) }

            scenario.onActivity { activity ->
                val active = field(activity, "controller") as MediaController
                active.seekTo(1_600L)
                active.pause()
            }
            await("retry test moves away from the beginning") { currentPosition(scenario) >= 1_300L }

            scenario.onActivity { activity ->
                PlaybackStateStore.preferences(activity).edit()
                    .putString(PlaybackStateStore.KEY_PLAYBACK_ERROR, "SIMULATED_RETRY")
                    .apply()
                MainActivity::class.java.getDeclaredMethod("retryCurrentVideo").apply {
                    isAccessible = true
                    invoke(activity)
                }
            }
            await("retry restarts playback from the beginning", timeoutMs = 8_000L) {
                isPlaying(scenario) && currentPosition(scenario) < 1_000L
            }
            assertTrue(
                "Retry must not record a MediaSession command failure",
                preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null).isNullOrBlank()
            )
        }
    }

    @Test
    fun backgroundHandoffPausesAtZeroWithoutDetachingTheCaptureSurface() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            prepareSelectedVideo(scenario)
            await("local preview starts and renders a frame", timeoutMs = 8_000L) {
                isPlaying(scenario) && scenarioField<Boolean>(scenario, "firstFrameRendered") &&
                    coverVisibility(scenario) == View.GONE
            }
            await("preview advances before backgrounding") { currentPosition(scenario) > 500L }
            scenario.moveToState(Lifecycle.State.STARTED)
            await("backgrounding pauses at zero", 5_000L) {
                !isPlaying(scenario) && currentPosition(scenario) <= 100L
            }
            scenario.onActivity { activity ->
                val activeController = field(activity, "controller") as MediaController
                val playerView = field(activity, "playerView") as androidx.media3.ui.PlayerView
                assertFalse(activeController.isPlaying)
                assertSame("PlayerView must stay attached to the paused capture session", activeController, playerView.player)
                assertEquals(View.GONE, (field(activity, "blackCover") as View).visibility)
            }
            scenario.moveToState(Lifecycle.State.RESUMED)
            await("foreground return restarts the selected video", 8_000L) {
                isPlaying(scenario) && currentPosition(scenario) < 700L
            }
        }
    }

    @Test
    fun missingFirstFrameStopsPlaybackAndRecordsTimeout() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            prepareSelectedVideo(scenario)
            await("fixture is prepared") { playbackState(scenario) == Player.STATE_READY }
            armForegroundReturn(scenario)
            await("playback starts before first-frame timeout test", timeoutMs = 8_000L) { isPlaying(scenario) }

            scenario.onActivity { activity ->
                // Detach the rendering surface while playback continues, then exercise the
                // real Handler delay instead of invoking the watchdog Runnable directly.
                val detach = MainActivity::class.java.getDeclaredMethod("detachPlayerSurface")
                    .apply { isAccessible = true }
                detach.invoke(activity)
                val schedule = MainActivity::class.java.getDeclaredMethod("scheduleFirstFrameWatchdog")
                    .apply { isAccessible = true }
                schedule.invoke(activity)
                assertTrue(field(activity, "firstFrameWatchdogScheduled") as Boolean)
            }

            await("scheduled watchdog pauses playback and records the first-frame timeout", timeoutMs = 20_000L) {
                !isPlaying(scenario) &&
                    preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null) == "FIRST_FRAME_TIMEOUT"
            }
            assertEquals(
                "FIRST_FRAME_TIMEOUT",
                preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null)
            )
            assertFalse(preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false))
        }
    }

    @Test
    fun selectedVideoLoopsContinuously() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            prepareSelectedVideo(scenario)
            await("fixture is prepared") { playbackState(scenario) == Player.STATE_READY }
            await("playback starts", timeoutMs = 8_000L) { isPlaying(scenario) }

            // Keep this test focused on repeat playback. Foreground/background
            // restart behavior is covered independently by
            // repeatedAppSharingLifecycleTransitionsAlwaysRestartFromBeginning.
            // Mixing a lifecycle handoff into the loop test made its player
            // state dependent on ActivityScenario's temporary activities.

            // Preserve the original loop assertion, but record enough state to
            // distinguish a stalled player from a missed position sample.
            var highestObservedPositionMs = -1L
            var lastLoopSnapshot = "No player sample was captured"
            await(
                "playback approaches the end of the fixture",
                timeoutMs = 6_000L,
                diagnostics = {
                    "highestObservedPositionMs=$highestObservedPositionMs; $lastLoopSnapshot"
                }
            ) {
                withController(scenario) { activeController ->
                    if (activeController == null) {
                        lastLoopSnapshot = "controller=null"
                        false
                    } else {
                        // MediaController is main-thread confined. Read every
                        // player property inside withController/scenario.onActivity.
                        val position = activeController.currentPosition
                        highestObservedPositionMs = maxOf(highestObservedPositionMs, position)
                        lastLoopSnapshot = "connected=${activeController.isConnected}, " +
                            "state=${activeController.playbackState}, positionMs=$position, " +
                            "durationMs=${activeController.duration}, isPlaying=${activeController.isPlaying}, " +
                            "playWhenReady=${activeController.playWhenReady}, repeatMode=${activeController.repeatMode}, " +
                            "mediaItemCount=${activeController.mediaItemCount}, " +
                            "playbackError=${preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null)}, " +
                            "resumeAfterBackground=${preferences.getBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, false)}, " +
                            "pendingStart=${preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false)}, " +
                            "wasPlaying=${preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)}"
                        position > 2_400L
                    }
                }
            }
            await("playback wraps to the beginning", timeoutMs = 6_000L) {
                isPlaying(scenario) && currentPosition(scenario) < 650L
            }
            assertTrue("Playback stopped instead of repeating", isPlaying(scenario))
        }
    }

    @Test
    fun actualMediaSessionReleaseDisconnectsControllerAndRejectsStalePlayerCallbacks() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            prepareSelectedVideo(scenario)
            await("fixture is prepared") { playbackState(scenario) == Player.STATE_READY }

            var oldController: MediaController? = null
            var oldPlayerListener: Player.Listener? = null
            scenario.onActivity { activity ->
                setField(activity, "retryAfterControllerConnection", true)
                oldController = field(activity, "controller") as MediaController
                oldPlayerListener = field(activity, "playerListener") as Player.Listener
                requireNotNull(PlaybackService.activeInstanceForTesting) {
                    "PlaybackService instance was not available to the instrumentation test"
                }.recreateMediaSessionForTesting()
            }

            await("Media3 disconnects the old controller after session release", timeoutMs = 8_000L) {
                oldController?.isConnected == false
            }
            await("a replacement controller reconnects and retries selected media", timeoutMs = 15_000L) {
                val replacement = controllerOrNull(scenario)
                replacement != null && replacement !== oldController &&
                    isConnected(scenario) && isPlaying(scenario)
            }
            assertNotSame(oldController, controllerOrNull(scenario))
            assertEquals(1, mediaItemCount(scenario))
            assertTrue(isPlaying(scenario))

            val staleListener = requireNotNull(oldPlayerListener) {
                "The original controller listener was not captured before session replacement"
            }
            scenario.onActivity { activity ->
                val cover = field(activity, "blackCover") as View
                cover.visibility = View.VISIBLE
                setField(activity, "firstFrameRendered", false)
                staleListener.onRenderedFirstFrame()
                staleListener.onIsPlayingChanged(false)
                assertEquals(
                    "A callback from a replaced controller must not uncover the active video",
                    View.VISIBLE,
                    cover.visibility
                )
                assertTrue(
                    "A stale callback must not overwrite the replacement controller's state",
                    preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
                )
            }
        }
    }

    @Test
    fun clearingSelectionWhileControllerDisconnectedClearsServicePlaybackAfterReconnect() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            prepareSelectedVideo(scenario)
            await("fixture is prepared before controller disconnect") {
                playbackState(scenario) == Player.STATE_READY
            }
            assertTrue(
                "Selected URI must be saved before disconnect",
                !preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null).isNullOrBlank()
            )

            scenario.onActivity { activity ->
                requireNotNull(PlaybackService.activeInstanceForTesting) {
                    "PlaybackService instance was not available to the instrumentation test"
                }.recreateMediaSessionForTesting()
            }
            await("controller disconnects before selection is cleared", timeoutMs = 8_000L) {
                controllerOrNull(scenario) == null
            }

            scenario.onActivity { activity ->
                MainActivity::class.java
                    .getDeclaredMethod("showChooseScreen", Boolean::class.javaPrimitiveType)
                    .apply { isAccessible = true }
                    .invoke(activity, true)
            }

            assertNull(
                "Clearing the selection must remove its stored URI immediately",
                preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
            )
            await("controller reconnects and clears the service's stale media item", timeoutMs = 15_000L) {
                isConnected(scenario) && mediaItemCount(scenario) == 0
            }
            assertFalse(
                "Clearing the selected video must clear persisted playing state",
                preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
            )
        }
    }

    @Test
    fun repeatedPendingHandoffRejectsPlaybackEvenWhenFlagWasAlreadyTrue() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            prepareSelectedVideo(scenario)
            await("preview starts before pending handoff is set") { isPlaying(scenario) }

            assertTrue(
                "Pending handoff flag must be set",
                preferences.edit()
                    .putBoolean(PlaybackStateStore.KEY_PENDING_START, true)
                    .commit()
            )
            await("first pending handoff stops the service player", 4_000L) {
                servicePlaybackState() == Player.STATE_IDLE
            }

            // Keep the Activity backgrounded so its three-second foreground
            // handoff timer cannot interfere with this service-level regression.
            scenario.moveToState(Lifecycle.State.STARTED)
            val servicePlayer = servicePlayer()
            instrumentation.runOnMainSync {
                // Restart the retained item without changing the already-true
                // pending flag. The service must reject this play request itself.
                servicePlayer.prepare()
                servicePlayer.play()
            }
            await("service rejects playback while pending handoff remains true", 4_000L) {
                servicePlaybackState() == Player.STATE_IDLE &&
                    !preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, true)
            }
            assertTrue(
                "Rejected playback must preserve pending handoff for foreground resume",
                preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false)
            )
        }
    }

    private fun servicePlayer(): ExoPlayer {
        val service = requireNotNull(PlaybackService.activeInstanceForTesting) {
            "PlaybackService must remain alive while the selected playlist is retained"
        }
        return PlaybackService::class.java
            .getDeclaredField("player")
            .apply { isAccessible = true }
            .get(service) as ExoPlayer
    }

    private fun servicePlaybackState(): Int {
        val player = servicePlayer()
        var state = Player.STATE_IDLE
        instrumentation.runOnMainSync {
            state = player.playbackState
        }
        return state
    }

    @Test
    fun backgroundingAfterControllerDisconnectPausesAtZeroAndRetainsPreparedServicePlayer() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            val device = UiDevice.getInstance(instrumentation)
            val chooseButton = device.wait(
                androidx.test.uiautomator.Until.findObject(
                    androidx.test.uiautomator.By.desc("Choose video")
                ),
                5_000L
            )
            assertNotNull("Visible Choose video control was not available", chooseButton)
            chooseButton!!.click()
            TestDocumentsPicker.selectVideoFixture(device)

            await("provider-backed preview starts", timeoutMs = 12_000L) {
                isPlaying(scenario)
            }
            scenario.onActivity {
                requireNotNull(PlaybackService.activeInstanceForTesting) {
                    "PlaybackService instance was not available"
                }.recreateMediaSessionForTesting()
            }
            await("controller disconnects", timeoutMs = 8_000L) {
                controllerOrNull(scenario) == null
            }
            scenario.moveToState(Lifecycle.State.CREATED)

            val service = requireNotNull(PlaybackService.activeInstanceForTesting) {
                "PlaybackService must remain alive while its Activity controller is disconnected"
            }
            val player = PlaybackService::class.java
                .getDeclaredField("player")
                .apply { isAccessible = true }
                .get(service) as ExoPlayer
            await("service player pauses and rewinds after Activity backgrounding", 5_000L) {
                var pausedAtZero = false
                instrumentation.runOnMainSync {
                    pausedAtZero = !player.isPlaying &&
                        player.currentPosition <= 100L &&
                        player.mediaItemCount == 1 &&
                        player.playbackState != Player.STATE_IDLE
                }
                pausedAtZero &&
                    preferences.getBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, false)
            }
            assertFalse(
                "Background playback must not be persisted as active",
                preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, true)
            )
            assertFalse(
                "App sharing must not arm the unrelated delayed restart path",
                preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false)
            )
            var retainedMediaItemCount = 0
            instrumentation.runOnMainSync {
                retainedMediaItemCount = player.mediaItemCount
            }
            assertEquals(
                "The service player must retain the selected media item for foreground restart",
                1,
                retainedMediaItemCount
            )
        }
    }

    @Test
    fun invalidMediaUriRecordsPlaybackErrorAndDoesNotClaimSuccess() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            val missing = Uri.fromFile(File(targetContext.cacheDir, MISSING_FIXTURE_NAME))
            invokePrepareVideo(scenario, missing)
            await("unreadable source produces a recorded playback error", timeoutMs = 8_000L) {
                !preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null).isNullOrBlank()
            }
            assertFalse("An unreadable source must not be reported as playing", isPlaying(scenario))
            assertEquals(missing.toString(), preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null))
        }
    }

    @Test
    fun invalidMediaErrorWithoutPersistedGrantLaunchesPickerAndClearsSelection() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            val missing = Uri.fromFile(File(targetContext.cacheDir, MISSING_FIXTURE_NAME))
            invokePrepareVideo(scenario, missing)

            await("invalid media source records a playback error", timeoutMs = 8_000L) {
                !preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null).isNullOrBlank()
            }
            await("invalid media error dialog is displayed") {
                scenarioFieldOrNull<AlertDialog>(scenario, "playbackErrorDialog")?.isShowing == true
            }

            scenario.onActivity { activity ->
                val dialog = field(activity, "playbackErrorDialog") as AlertDialog
                assertTrue("Playback error dialog should be visible", dialog.isShowing)
                val chooseButton = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                assertEquals(
                    "A file URI without a persisted document grant must offer Choose video, not Retry",
                    "Choose video",
                    chooseButton.text.toString()
                )
                chooseButton.performClick()
            }

            await("choosing a replacement clears the failed URI") {
                preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null) == null
            }
            assertTrue(
                "Choosing a replacement must clear the saved playback error",
                preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null).isNullOrBlank()
            )
            scenario.onActivity { activity ->
                assertEquals(
                    "The chooser screen must remain underneath the system document picker",
                    View.VISIBLE,
                    (field(activity, "choosePanel") as View).visibility
                )
            }
            // Close the system document picker opened by the Choose video action.
            UiDevice.getInstance(instrumentation).pressBack()
        }
    }

    @Test
    fun savedPlaybackErrorDoesNotArmAnAutomaticForegroundRetry() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            prepareSelectedVideo(scenario)
            await("fixture is prepared") { playbackState(scenario) == Player.STATE_READY }
            scenario.onActivity { activity ->
                (field(activity, "controller") as MediaController).pause()
            }
            await("preview is paused before a saved playback error is restored") {
                !isPlaying(scenario)
            }

            preferences.edit()
                .putString(PlaybackStateStore.KEY_PLAYBACK_ERROR, "SAVED_TEST_ERROR")
                .apply()
            scenario.moveToState(Lifecycle.State.STARTED)
            assertFalse(
                "A saved playback error must not arm an automatic retry",
                preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false)
            )

            scenario.moveToState(Lifecycle.State.RESUMED)
            SystemClock.sleep(3_300L)
            assertFalse("Playback must remain paused while a saved error is present", isPlaying(scenario))
            assertFalse(preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false))
        }
    }

    @Test
    fun playbackStartWatchdogRecordsTimeoutAndClearsPendingStart() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            prepareSelectedVideo(scenario)
            await("preview starts before watchdog setup") { isPlaying(scenario) }
            scenario.onActivity { activity ->
                (field(activity, "controller") as MediaController).pause()
                setField(activity, "playbackStarted", false)
            }
            await("preview pauses before watchdog setup") { !isPlaying(scenario) }
            scenario.moveToState(Lifecycle.State.STARTED)
            assertFalse("App sharing must not arm the delayed handoff", preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false))
            scenario.onActivity { activity ->
                setField(activity, "startCommandIssued", true)
                preferences.edit()
                    .putBoolean(PlaybackStateStore.KEY_PENDING_START, true)
                    .putLong(
                        PlaybackStateStore.KEY_PENDING_START_ELAPSED_MS,
                        SystemClock.elapsedRealtime()
                    )
                    .putInt(
                        PlaybackStateStore.KEY_PENDING_START_BOOT_COUNT,
                        Settings.Global.getInt(
                            targetContext.contentResolver,
                            Settings.Global.BOOT_COUNT,
                            -1
                        )
                    )
                    .apply()
                (field(activity, "playbackStartWatchdog") as Runnable).run()
            }
            assertEquals("PLAYBACK_START_TIMEOUT", preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null))
            assertFalse(preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false))
            scenario.onActivity { activity ->
                assertFalse(field(activity, "startCommandIssued") as Boolean)
            }
        }
    }

    @Test
    fun repeatedAppSharingLifecycleTransitionsAlwaysRestartFromBeginning() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            prepareSelectedVideo(scenario)
            await("fixture starts playing", 8_000L) { isPlaying(scenario) }
            repeat(3) {
                await("playback advances before background transition") { currentPosition(scenario) > 500L }
                scenario.moveToState(Lifecycle.State.STARTED)
                await("each background transition pauses and rewinds", 5_000L) {
                    !isPlaying(scenario) && currentPosition(scenario) <= 100L
                }
                scenario.moveToState(Lifecycle.State.RESUMED)
                await("each foreground return restarts at zero", 8_000L) {
                    isPlaying(scenario) && currentPosition(scenario) < 700L
                }
            }
            assertTrue(preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null).isNullOrBlank())
            assertFalse(preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false))
        }
    }

    @Test
    fun systemDocumentPickerGrantsPersistableReadAccessAndPreparesVideo() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            val device = UiDevice.getInstance(instrumentation)
            val chooseButton = device.wait(
                androidx.test.uiautomator.Until.findObject(
                    androidx.test.uiautomator.By.desc("Choose video")
                ),
                5_000L
            )
            assertNotNull("Visible Choose video control was not available", chooseButton)
            chooseButton!!.click()
            TestDocumentsPicker.selectVideoFixture(device)

            await("picker returns a selected document URI", timeoutMs = 10_000L) {
                !preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null).isNullOrBlank()
            }
            val selectedUriText = requireNotNull(
                preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
            ) { "Document picker returned without saving a selected URI" }
            val selectedUri = Uri.parse(selectedUriText)
            assertEquals(TestDocumentsProviderRuntime.AUTHORITY, selectedUri.authority)
            assertTrue(
                "Selected document URI does not have a persisted read grant",
                targetContext.contentResolver.persistedUriPermissions.any {
                    it.uri == selectedUri && it.isReadPermission
                }
            )
            await("provider-backed video becomes prepared", timeoutMs = 12_000L) {
                playbackState(scenario) == Player.STATE_READY && mediaItemCount(scenario) == 1
            }
            await("provider-backed selection starts a visible preview", timeoutMs = 8_000L) {
                isPlaying(scenario) &&
                    scenarioField<Boolean>(scenario, "firstFrameRendered") &&
                    coverVisibility(scenario) == View.GONE
            }
        }


    }

    @Test
    fun activityRejectsASelectionWithoutPersistableReadGrant() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val uri = Uri.parse("content://example.invalid/videos/without-grant")
            scenario.onActivity { activity ->
                val resultHandler = MainActivity::class.java
                    .getDeclaredMethod("onActivityResult", Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType, Intent::class.java)
                    .apply { isAccessible = true }
                resultHandler.invoke(
                    activity,
                    REQUEST_VIDEO,
                    Activity.RESULT_OK,
                    Intent().setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                )
                assertNull(preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null))
                assertEquals(View.VISIBLE, (field(activity, "choosePanel") as View).visibility)
            }
        }
    }


    @Test
    fun exhaustedConnectionRetriesAreReportedAfterActivityReturnsToForeground() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.onActivity { activity ->
                val scheduleRetry = MainActivity::class.java
                    .getDeclaredMethod("scheduleControllerRetry", Exception::class.java)
                    .apply { isAccessible = true }
                val handler = field(activity, "handler") as android.os.Handler
                val retry = field(activity, "retryControllerConnection") as Runnable
                repeat(5) {
                    scheduleRetry.invoke(activity, IllegalStateException("simulated playback-service disconnect"))
                    handler.removeCallbacks(retry)
                }
                assertNull("The connection dialog must not be shown while the Activity is paused", field(activity, "connectionErrorDialog"))
            }

            scenario.moveToState(Lifecycle.State.RESUMED)
            await("the exhausted connection error is shown after foreground return") {
                (scenarioFieldOrNull<AlertDialog>(scenario, "connectionErrorDialog")?.isShowing == true)
            }
        }
    }

    private fun prepareSelectedVideo(scenario: ActivityScenario<MainActivity>): Uri {
        val file = File(targetContext.cacheDir, FIXTURE_NAME)
        val encoded = instrumentation.context.assets.open(FIXTURE_ASSET)
            .bufferedReader(Charsets.US_ASCII).use { it.readText() }
        file.writeBytes(Base64.decode(encoded, Base64.DEFAULT))
        val uri = Uri.fromFile(file)
        invokePrepareVideo(scenario, uri)
        return uri
    }

    private fun invokePrepareVideo(scenario: ActivityScenario<MainActivity>, uri: Uri) {
        scenario.onActivity { activity ->
            val method = MainActivity::class.java.getDeclaredMethod("prepareVideo", Uri::class.java)
            method.isAccessible = true
            method.invoke(activity, uri)
        }
    }

    private fun armForegroundReturn(scenario: ActivityScenario<MainActivity>): Long {
        scenario.moveToState(Lifecycle.State.STARTED)
        await("backgrounding pauses playback and records resume intent") {
            !isPlaying(scenario) &&
                preferences.getBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, false)
        }
        scenario.moveToState(Lifecycle.State.RESUMED)
        await("foreground return resumes the selected video") { isPlaying(scenario) }
        return SystemClock.elapsedRealtime()
    }

    private fun awaitController(scenario: ActivityScenario<MainActivity>) {
        await("MediaController connection", timeoutMs = 12_000L) { isConnected(scenario) }
    }

    private fun controllerOrNull(scenario: ActivityScenario<MainActivity>): MediaController? =
        scenarioFieldOrNull(scenario, "controller")

    private fun isConnected(scenario: ActivityScenario<MainActivity>): Boolean =
        withController(scenario) { it?.isConnected == true }

    private fun isPlaying(scenario: ActivityScenario<MainActivity>): Boolean =
        withController(scenario) { it?.isPlaying == true }

    private fun playbackState(scenario: ActivityScenario<MainActivity>): Int =
        withController(scenario) { it?.playbackState ?: Player.STATE_IDLE }

    private fun mediaItemCount(scenario: ActivityScenario<MainActivity>): Int =
        withController(scenario) { it?.mediaItemCount ?: 0 }

    private fun currentPosition(scenario: ActivityScenario<MainActivity>): Long =
        withController(scenario) { it?.currentPosition ?: -1L }

    private fun <T> withController(
        scenario: ActivityScenario<MainActivity>,
        action: (MediaController?) -> T
    ): T {
        var result: T? = null
        scenario.onActivity { activity ->
            result = action(field(activity, "controller") as? MediaController)
        }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun coverVisibility(scenario: ActivityScenario<MainActivity>): Int =
        scenarioField<View>(scenario, "blackCover").visibility

    private fun <T> scenarioField(scenario: ActivityScenario<MainActivity>, name: String): T =
        requireNotNull(scenarioFieldOrNull<T>(scenario, name))

    private fun <T> scenarioFieldOrNull(scenario: ActivityScenario<MainActivity>, name: String): T? {
        var value: T? = null
        scenario.onActivity { activity -> value = field(activity, name) as T? }
        return value
    }

    private fun field(activity: MainActivity, name: String): Any? =
        MainActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(activity)

    private fun setField(activity: MainActivity, name: String, value: Any?) {
        MainActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.set(activity, value)
    }

    private fun await(
        description: String,
        timeoutMs: Long = 5_000L,
        diagnostics: (() -> String)? = null,
        condition: () -> Boolean
    ) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            instrumentation.waitForIdleSync()
            if (condition()) return
            SystemClock.sleep(40L)
        }
        val detail = diagnostics?.invoke()?.takeIf { it.isNotBlank() }?.let { "; $it" } ?: ""
        assertTrue("Timed out waiting for: $description$detail", condition())
    }

    companion object {
        private const val FIXTURE_NAME = "videoshare-handoff-fixture.mp4"
        private const val MISSING_FIXTURE_NAME = "videoshare-missing-fixture.mp4"
        private const val FIXTURE_ASSET = "handoff_fixture.mp4.b64"
        private const val REQUEST_VIDEO = 410
    }
}
