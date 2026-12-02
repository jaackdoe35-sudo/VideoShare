package com.videoshare.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Emulator integration tests for the selected-video / foreground-handoff workflow. */
@OptIn(UnstableApi::class)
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
        File(instrumentation.context.cacheDir, TestDocumentsProvider.FIXTURE_NAME).delete()
    }

    @Test
    fun selectedLocalUriIsPreparedPausedAndCovered() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            val uri = prepareSelectedVideo(scenario)
            await("selected media becomes ready") {
                mediaItemCount(scenario) == 1 && playbackState(scenario) == Player.STATE_READY
            }
            scenario.onActivity { activity ->
                val controller = field(activity, "controller") as MediaController
                assertEquals(uri.toString(), preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null))
                assertEquals(uri, controller.currentMediaItem?.localConfiguration?.uri)
                assertFalse(controller.playWhenReady)
                assertFalse(controller.isPlaying)
                assertEquals(View.VISIBLE, (field(activity, "blackCover") as View).visibility)
                assertNull((field(activity, "playerView") as androidx.media3.ui.PlayerView).player)
            }
        }
    }

    @Test
    fun foregroundReturnWaitsThreeSecondsAndSeeksBackToZero() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            prepareSelectedVideo(scenario)
            await("fixture is prepared") { playbackState(scenario) == Player.STATE_READY }

            // Move away from the beginning: the handoff must issue a fresh seek to 0.
            val seekedToZero = AtomicBoolean(false)
            scenario.onActivity { activity ->
                val controller = field(activity, "controller") as MediaController
                controller.seekTo(1_600L)
                controller.pause()
                controller.addListener(object : Player.Listener {
                    override fun onPositionDiscontinuity(
                        oldPosition: Player.PositionInfo,
                        newPosition: Player.PositionInfo,
                        reason: Int
                    ) {
                        if (newPosition.positionMs == 0L) seekedToZero.set(true)
                    }
                })
            }
            await("pre-handoff seek completes") { currentPosition(scenario) >= 1_300L }

            val resumedAt = armForegroundReturn(scenario)
            SystemClock.sleep(1_600L)
            assertFalse("Playback started before the three-second delay", isPlaying(scenario))
            await("delayed playback starts", timeoutMs = 6_000L) { isPlaying(scenario) }
            assertTrue("Playback started before three seconds elapsed", SystemClock.elapsedRealtime() - resumedAt >= 2_800L)
            assertTrue("The foreground handoff did not seek the selected media to timestamp zero", seekedToZero.get())
            assertTrue("Playback position should still be near the beginning", currentPosition(scenario) < 1_000L)
        }
    }

    @Test
    fun blackCoverStaysUntilTheFirstFrameIsRendered() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            prepareSelectedVideo(scenario)
            await("fixture is prepared") { playbackState(scenario) == Player.STATE_READY }
            scenario.onActivity { activity ->
                assertEquals(View.VISIBLE, (field(activity, "blackCover") as View).visibility)
                assertFalse((field(activity, "controller") as MediaController).isPlaying)
                setField(activity, "firstFrameRendered", false)
                val listener = field(activity, "playerListener") as Player.Listener
                listener.onRenderedFirstFrame()
                assertFalse(
                    "A stale first-frame callback while paused must not uncover the video",
                    field(activity, "firstFrameRendered") as Boolean
                )
                assertEquals(View.VISIBLE, (field(activity, "blackCover") as View).visibility)
            }

            armForegroundReturn(scenario)
            await("first frame is rendered and cover is removed", timeoutMs = 8_000L) {
                scenarioField<Boolean>(scenario, "firstFrameRendered") && coverVisibility(scenario) == View.GONE
            }
            assertTrue(isPlaying(scenario))
            assertFalse("The first-frame callback must cancel its scheduled watchdog", scenarioField<Boolean>(scenario, "firstFrameWatchdogScheduled"))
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
            armForegroundReturn(scenario)
            await("playback starts", timeoutMs = 8_000L) { isPlaying(scenario) }
            await("playback approaches the end of the fixture", timeoutMs = 6_000L) {
                currentPosition(scenario) > 2_400L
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

            scenario.onActivity { activity ->
                val cover = field(activity, "blackCover") as View
                cover.visibility = View.VISIBLE
                setField(activity, "firstFrameRendered", false)
                oldPlayerListener!!.onRenderedFirstFrame()
                oldPlayerListener!!.onIsPlayingChanged(false)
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
    fun abruptAppProcessDeathRestoresPlayingDocumentAndCheckpointedPosition() {
        val fixture = File(instrumentation.context.cacheDir, TestDocumentsProvider.FIXTURE_NAME)
        val encoded = instrumentation.context.assets.open(FIXTURE_ASSET)
            .bufferedReader(Charsets.US_ASCII).use { it.readText() }
        fixture.writeBytes(Base64.decode(encoded, Base64.DEFAULT))

        var selectedUri: Uri? = null
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            scenario.onActivity { activity ->
                val chooseVideo = MainActivity::class.java
                    .getDeclaredMethod("chooseVideo").apply { isAccessible = true }
                chooseVideo.invoke(activity)
            }

            val device = UiDevice.getInstance(instrumentation)
            assertTrue(
                "Android document picker did not display the test provider",
                device.wait(Until.hasObject(By.textContains("VideoShare Test Provider")), 10_000L)
            )
            device.findObject(By.textContains("VideoShare Test Provider")).click()
            assertTrue(
                "Test document was not listed by the provider",
                device.wait(Until.hasObject(By.text(TestDocumentsProvider.FIXTURE_NAME)), 8_000L)
            )
            device.findObject(By.text(TestDocumentsProvider.FIXTURE_NAME)).click()

            await("picker selection is saved", timeoutMs = 10_000L) {
                !preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null).isNullOrBlank()
            }
            selectedUri = Uri.parse(
                requireNotNull(preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null))
            )
            assertEquals(TestDocumentsProvider.AUTHORITY, selectedUri!!.authority)
            assertTrue(
                "Selected URI must retain a persisted read grant across process death",
                targetContext.contentResolver.persistedUriPermissions.any {
                    it.uri == selectedUri && it.isReadPermission
                }
            )
            await("provider-backed item is prepared", timeoutMs = 12_000L) {
                playbackState(scenario) == Player.STATE_READY && mediaItemCount(scenario) == 1
            }

            scenario.onActivity {
                (field(it, "controller") as MediaController).play()
            }
            await("provider-backed playback is genuinely active", timeoutMs = 8_000L) {
                isPlaying(scenario) && currentPosition(scenario) >= 1_500L
            }
            await("service persists an active playback checkpoint", timeoutMs = 5_000L) {
                preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false) &&
                    preferences.getLong(PlaybackStateStore.KEY_POSITION_MS, 0L) >= 1_000L
            }
        }

        val savedUri = requireNotNull(selectedUri)
        val savedPositionMs = preferences.getLong(PlaybackStateStore.KEY_POSITION_MS, 0L)
        val durationMs = run {
            var duration = 0L
            // The controller has been released with ActivityScenario, but the
            // MediaSessionService remains alive until the explicit process kill.
            val session = PlaybackService.activeInstanceForTesting
            if (session != null) {
                val player = field(session, "player") as androidx.media3.exoplayer.ExoPlayer
                duration = player.duration
            }
            duration
        }
        assertTrue("A positive playback checkpoint must be persisted", savedPositionMs >= 1_000L)
        assertTrue("The service must have persisted a finite media duration", durationMs > 0L)
        assertTrue(
            "The durable state must record that playback was active",
            preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
        )
        assertTrue("Persisted selection must match the document URI", preferences.getString(
            PlaybackStateStore.KEY_VIDEO_URI, null
        ) == savedUri.toString())
        // Flush apply()-based state writes before the target process is killed.
        assertTrue("Could not flush playback checkpoint to disk", preferences.edit().commit())
        val checkpointTimeMs = SystemClock.elapsedRealtime()

        // This force-stop is deliberately different from ActivityScenario.close()
        // or stopService(): it kills the target package without lifecycle callbacks.
        val processCheck = instrumentation.uiAutomation.executeShellCommand(
            "am force-stop ${targetContext.packageName}; sleep 1; pidof ${targetContext.packageName}"
        ).use { descriptor ->
            android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use {
                it.bufferedReader().readText().trim()
            }
        }
        assertTrue("Target app process was still alive after force-stop: $processCheck", processCheck.isEmpty())

        ActivityScenario.launch(MainActivity::class.java).use { relaunched ->
            awaitController(relaunched)
            await("service restores the provider-backed URI and prepares it after process death", timeoutMs = 15_000L) {
                mediaItemCount(relaunched) == 1 &&
                    playbackState(relaunched) == Player.STATE_READY &&
                    preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null) == savedUri.toString()
            }
            await("service automatically resumes previously active playback", timeoutMs = 10_000L) {
                isPlaying(relaunched)
            }
            assertEquals(
                "Persisted document URI must survive target-process death",
                savedUri.toString(),
                preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
            )
            assertTrue(
                "Restored playback must have a nonzero position",
                currentPosition(relaunched) > 0L
            )
            val restoredDurationMs = withController(relaunched) { it?.duration ?: 0L }
            assertTrue("Restored player must report a finite duration", restoredDurationMs > 0L)
            val elapsedMs = SystemClock.elapsedRealtime() - checkpointTimeMs
            val expectedPositionMs = (savedPositionMs + elapsedMs) % restoredDurationMs
            val actualPositionMs = currentPosition(relaunched)
            val rawDifference = kotlin.math.abs(actualPositionMs - expectedPositionMs)
            val circularDifference = minOf(rawDifference, restoredDurationMs - rawDifference)
            assertTrue(
                "Playback position was not restored near the saved checkpoint: saved=$savedPositionMs, " +
                    "elapsed=$elapsedMs, expected=$expectedPositionMs, actual=$actualPositionMs, " +
                    "duration=$restoredDurationMs",
                circularDifference <= 1_500L
            )
            assertEquals(View.VISIBLE, coverVisibility(relaunched))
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
    fun savedPlaybackErrorDoesNotArmAnAutomaticForegroundRetry() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            prepareSelectedVideo(scenario)
            await("fixture is prepared") { playbackState(scenario) == Player.STATE_READY }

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
    fun repeatedForegroundInterruptionsRestartTheFullDelayWithoutStartingEarly() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            prepareSelectedVideo(scenario)
            await("fixture is prepared") { playbackState(scenario) == Player.STATE_READY }

            repeat(2) {
                armForegroundReturn(scenario)
                SystemClock.sleep(850L)
                assertFalse("Playback started during an interrupted handoff", isPlaying(scenario))
                scenario.moveToState(Lifecycle.State.STARTED)
                assertTrue(preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false))
            }

            val resumedAt = SystemClock.elapsedRealtime()
            scenario.moveToState(Lifecycle.State.RESUMED)
            SystemClock.sleep(1_700L)
            assertFalse("Repeated return should restart the three-second delay", isPlaying(scenario))
            await("playback starts after the final uninterrupted foreground return", timeoutMs = 5_000L) {
                isPlaying(scenario)
            }
            assertTrue(SystemClock.elapsedRealtime() - resumedAt >= 2_800L)
        }
    }

    @Test
    fun systemDocumentPickerGrantsPersistableReadAccessAndPreparesVideo() {
        var selected: Uri? = null
        val fixture = File(instrumentation.context.cacheDir, TestDocumentsProvider.FIXTURE_NAME)
        val encoded = instrumentation.context.assets.open(FIXTURE_ASSET)
            .bufferedReader(Charsets.US_ASCII).use { it.readText() }
        fixture.writeBytes(Base64.decode(encoded, Base64.DEFAULT))

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            scenario.onActivity { activity ->
                val chooseVideo = MainActivity::class.java
                    .getDeclaredMethod("chooseVideo").apply { isAccessible = true }
                chooseVideo.invoke(activity)
            }

            val device = UiDevice.getInstance(instrumentation)
            val pickerReady = device.wait(
                Until.hasObject(By.textContains("VideoShare Test Provider")),
                10_000L
            )
            assertTrue("Android document picker did not display the test provider", pickerReady)
            device.findObject(By.textContains("VideoShare Test Provider")).click()
            assertTrue(
                "Test document was not listed by the provider",
                device.wait(Until.hasObject(By.text(TestDocumentsProvider.FIXTURE_NAME)), 8_000L)
            )
            device.findObject(By.text(TestDocumentsProvider.FIXTURE_NAME)).click()

            await("picker returns a selected document URI", timeoutMs = 10_000L) {
                !preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null).isNullOrBlank()
            }
            selected = Uri.parse(
                requireNotNull(preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null))
            )
            assertEquals(TestDocumentsProvider.AUTHORITY, selected!!.authority)
            assertTrue(
                "Selected document URI does not have a persisted read grant",
                targetContext.contentResolver.persistedUriPermissions.any {
                    it.uri == selected && it.isReadPermission
                }
            )
            await("provider-backed video becomes prepared", timeoutMs = 12_000L) {
                playbackState(scenario) == Player.STATE_READY && mediaItemCount(scenario) == 1
            }
            assertFalse("Selected video must remain paused behind the black cover", isPlaying(scenario))
            assertEquals(View.VISIBLE, coverVisibility(scenario))
            // Exercise an actual playing service state before its binding is
            // released; the service's onDestroy checkpoint must retain it.
            scenario.onActivity {
                (field(it, "controller") as MediaController).play()
            }
            await("provider-backed playback starts before service restart", timeoutMs = 8_000L) {
                isPlaying(scenario)
            }
        }

        // ActivityScenario has released the MediaController binding at this
        // point, so stopService can destroy the service rather than merely
        // marking a still-bound service for deferred shutdown.
        val serviceStopped = targetContext.stopService(
            Intent(targetContext, PlaybackService::class.java)
        )
        assertTrue("PlaybackService was not running when restart was requested", serviceStopped)

        ActivityScenario.launch(MainActivity::class.java).use { recovered ->
            awaitController(recovered)
            await("service restores the selected provider URI after service restart", timeoutMs = 12_000L) {
                mediaItemCount(recovered) == 1 &&
                    playbackState(recovered) == Player.STATE_READY &&
                    isPlaying(recovered)
            }
            assertEquals(
                requireNotNull(selected).toString(),
                preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
            )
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
        assertTrue("onPause should persist the pending handoff", preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false))
        scenario.moveToState(Lifecycle.State.RESUMED)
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
        condition: () -> Boolean
    ) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            instrumentation.waitForIdleSync()
            if (condition()) return
            SystemClock.sleep(40L)
        }
        assertTrue("Timed out waiting for: $description", condition())
    }

    companion object {
        private const val FIXTURE_NAME = "videoshare-handoff-fixture.mp4"
        private const val MISSING_FIXTURE_NAME = "videoshare-missing-fixture.mp4"
        private const val FIXTURE_ASSET = "handoff_fixture.mp4.b64"
        private const val REQUEST_VIDEO = 410
    }
}
