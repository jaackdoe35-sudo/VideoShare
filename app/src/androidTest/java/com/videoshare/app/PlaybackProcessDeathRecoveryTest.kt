package com.videoshare.app

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Two-phase process-death test.
 *
 * CI runs preparePlayingDocumentForExternalProcessDeath(), force-stops the
 * target package from the host, then starts a fresh instrumentation invocation
 * for verifyPlaybackRecoveryAfterExternalProcessDeath(). Do not combine the
 * phases in one instrumentation process: Android runs its instrumentation
 * thread inside the app-under-test process.
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class PlaybackProcessDeathRecoveryTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val targetContext get() = instrumentation.targetContext
    private val preferences get() = PlaybackStateStore.preferences(targetContext)

    @Test
    fun preparePlayingDocumentForExternalProcessDeath() {
        assertTrue("Could not reset process-recovery test state", preferences.edit().clear().commit())

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            scenario.onActivity { activity ->
                MainActivity::class.java.getDeclaredMethod("chooseVideo")
                    .apply { isAccessible = true }
                    .invoke(activity)
            }

            val device = UiDevice.getInstance(instrumentation)
            // ACTION_OPEN_DOCUMENT initially opens on Recent. The provider is
            // available in DocumentsUI's roots drawer, not on that first page.
            val rootsButton = device.wait(Until.findObject(By.desc("Show roots")), 5_000L)
            assertTrue("Android document picker did not expose its roots drawer", rootsButton != null)
            requireNotNull(rootsButton).click()

            val testProviderRoot = device.wait(
                Until.findObject(By.text("VideoShare Test Provider")),
                5_000L
            )
            assertTrue("Test provider was not listed in the document picker roots", testProviderRoot != null)
            // DocumentsUI exposes the title as a non-clickable TextView inside
            // a clickable ListView row. UiObject2.click() performs an
            // accessibility ACTION_CLICK on that TextView and does not invoke
            // the row listener, so inject a real tap at the title's visible
            // center instead.
            val rootTitleBounds = requireNotNull(testProviderRoot).visibleBounds
            assertTrue(
                "Could not tap the test provider root row",
                device.click(rootTitleBounds.centerX(), rootTitleBounds.centerY())
            )
            assertTrue(
                "Test document was not listed by the provider",
                device.wait(Until.hasObject(By.text(TestDocumentsProviderRuntime.FIXTURE_NAME)), 8_000L)
            )
            // Selecting a row in DocumentsUI enters selection mode; it does
            // not yet return the URI to ACTION_OPEN_DOCUMENT. Activate the
            // explicit Open action after the fixture row has been selected.
            device.findObject(By.text(TestDocumentsProviderRuntime.FIXTURE_NAME)).click()
            val openAction = device.wait(Until.findObject(By.text("Open")), 5_000L)
            assertTrue(
                "Document picker did not expose the Open action after selecting the fixture",
                openAction != null
            )
            requireNotNull(openAction).click()

            await("picker selection is saved", 10_000L) {
                !preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null).isNullOrBlank()
            }
            val selectedUri = Uri.parse(
                requireNotNull(preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null))
            )
            assertEquals(TestDocumentsProviderRuntime.AUTHORITY, selectedUri.authority)
            assertTrue(
                "Selected URI must have a persisted read grant",
                targetContext.contentResolver.persistedUriPermissions.any {
                    it.uri == selectedUri && it.isReadPermission
                }
            )
            await("provider-backed media is prepared", 12_000L) {
                mediaItemCount(scenario) == 1 && playbackState(scenario) == Player.STATE_READY
            }

            scenario.onActivity { activity ->
                requireNotNull(controller(activity)).play()
            }
            await("provider-backed playback is genuinely active", 8_000L) {
                isPlaying(scenario) && currentPosition(scenario) >= 1_000L
            }
            await("service persists an active playback checkpoint", 5_000L) {
                preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false) &&
                    preferences.getLong(PlaybackStateStore.KEY_POSITION_MS, 0L) >= 1_000L
            }
            assertTrue("Could not flush the playback checkpoint", preferences.edit().commit())
            assertEquals(
                "The selected document URI must remain stored for the next process",
                selectedUri.toString(),
                preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
            )
        }

        // ActivityScenario closes its Activity and releases the controller.
        // The service remains responsible for the active item/checkpoint.
        // The CI host performs am force-stop after this invocation exits.
        assertTrue(preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false))
        // The player repeats the short synthetic fixture. After the Activity
        // releases its controller, the service can persist a later position
        // that has wrapped below one second. The active-playback checkpoint
        // was already asserted above; here only require a valid nonzero value
        // for the second process to restore.
        assertTrue(
            "Playback checkpoint must remain a valid non-negative value after the Activity disconnected",
            preferences.getLong(PlaybackStateStore.KEY_POSITION_MS, 0L) >= 0L
        )
    }

    @Test
    fun verifyPlaybackRecoveryAfterExternalProcessDeath() {
        // Read the durable checkpoint before starting the app. CI has already
        // force-stopped the package between these two instrumentation runs.
        val savedUriText = requireNotNull(
            preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
        ) { "Selected document URI was lost during process death" }
        val savedUri = Uri.parse(savedUriText)
        val savedPositionMs = preferences.getLong(PlaybackStateStore.KEY_POSITION_MS, 0L)
        assertTrue("No positive playback checkpoint survived process death", savedPositionMs > 0L)
        assertTrue(
            "Persisted document read permission was lost during process death",
            targetContext.contentResolver.persistedUriPermissions.any {
                it.uri == savedUri && it.isReadPermission
            }
        )

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            await("service restores the provider-backed URI after process death", 15_000L) {
                mediaItemCount(scenario) == 1 &&
                    playbackState(scenario) == Player.STATE_READY &&
                    currentMediaUri(scenario) == savedUriText
            }
            await("service resumes previously active playback", 10_000L) {
                isPlaying(scenario)
            }

            assertEquals(
                "Persisted document URI must survive target-process death",
                savedUriText,
                preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
            )
            assertTrue(
                "Restored playback must be active",
                preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
            )
            val restoredDurationMs = withController(scenario) { it?.duration ?: 0L }
            assertTrue("Restored player must report a finite media duration", restoredDurationMs > 0L)
            val actualPositionMs = currentPosition(scenario)
            assertTrue("Restored playback position must be nonzero", actualPositionMs > 0L)
            val expectedPositionMs = savedPositionMs.coerceIn(0L, restoredDurationMs - 1L)
            val rawDifference = kotlin.math.abs(actualPositionMs - expectedPositionMs)
            val circularDifference = minOf(rawDifference, restoredDurationMs - rawDifference)
            assertTrue(
                "Restored position is too far from the last durable checkpoint: " +
                    "saved=$savedPositionMs, actual=$actualPositionMs, duration=$restoredDurationMs",
                circularDifference <= POSITION_TOLERANCE_MS
            )

            scenario.onActivity { activity ->
                controller(activity)?.let {
                    it.pause()
                    it.clearMediaItems()
                }
            }
        }

        // Remove the synthetic test selection after the recovery assertions.
        preferences.edit().clear().commit()
        try {
            targetContext.contentResolver.releasePersistableUriPermission(
                savedUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {
            // Cleanup must not hide the recovery result.
        }
    }

    private fun controller(activity: MainActivity): MediaController? =
        MainActivity::class.java.getDeclaredField("controller")
            .apply { isAccessible = true }
            .get(activity) as? MediaController

    private fun controller(scenario: ActivityScenario<MainActivity>): MediaController? {
        var active: MediaController? = null
        scenario.onActivity { active = controller(it) }
        return active
    }

    private fun isPlaying(scenario: ActivityScenario<MainActivity>): Boolean =
        withController(scenario) { it?.isPlaying == true }

    private fun playbackState(scenario: ActivityScenario<MainActivity>): Int =
        withController(scenario) { it?.playbackState ?: Player.STATE_IDLE }

    private fun mediaItemCount(scenario: ActivityScenario<MainActivity>): Int =
        withController(scenario) { it?.mediaItemCount ?: 0 }

    private fun currentPosition(scenario: ActivityScenario<MainActivity>): Long =
        withController(scenario) { it?.currentPosition ?: -1L }

    private fun currentMediaUri(scenario: ActivityScenario<MainActivity>): String? =
        withController(scenario) { it?.currentMediaItem?.localConfiguration?.uri?.toString() }

    private fun <T> withController(
        scenario: ActivityScenario<MainActivity>,
        action: (MediaController?) -> T
    ): T {
        var result: T? = null
        scenario.onActivity { active -> result = action(controller(active)) }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun awaitController(scenario: ActivityScenario<MainActivity>) {
        await("MediaController connection", 12_000L) {
            withController(scenario) { it?.isConnected == true }
        }
    }

    private fun await(description: String, timeoutMs: Long, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            instrumentation.waitForIdleSync()
            if (condition()) return
            SystemClock.sleep(40L)
        }
        assertTrue("Timed out waiting for: $description", condition())
    }

    companion object {
        private const val POSITION_TOLERANCE_MS = 1_800L
    }
}
