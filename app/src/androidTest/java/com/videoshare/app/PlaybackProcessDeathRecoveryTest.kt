package com.videoshare.app

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Two-phase process-death test. App-window sharing keeps playback active while the
 * Activity is backgrounded. CI force-stops the target package between phases,
 * then verifies the service restores the selected video and resumes playback.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class PlaybackProcessDeathRecoveryTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val targetContext get() = instrumentation.targetContext
    private val preferences get() = PlaybackStateStore.preferences(targetContext)

    @Test
    fun prepareActivePlaybackForExternalProcessDeath() {
        assertTrue("Could not reset process-recovery test state", preferences.edit().clear().commit())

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
            await("picker selection is saved", 10_000L) {
                !preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null).isNullOrBlank()
            }
            val uri = Uri.parse(requireNotNull(
                preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
            ))
            assertEquals(TestDocumentsProviderRuntime.AUTHORITY, uri.authority)
            assertPersistedReadGrant(uri)
            await("provider-backed preview is visibly playing", 15_000L) {
                isPlaying(scenario) &&
                    scenarioField<Boolean>(scenario, "firstFrameRendered") &&
                    coverVisibility(scenario) == View.GONE
            }

            val positionBeforeBackground = currentPosition(scenario)
            scenario.moveToState(Lifecycle.State.STARTED)
            await("preview continues while the Activity is backgrounded", 8_000L) {
                isPlaying(scenario) && currentPosition(scenario) > positionBeforeBackground
            }
            assertFalse(
                "App sharing must not arm a delayed handoff",
                preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false)
            )
            assertTrue(
                "Confirmed playback must remain persisted while sharing",
                preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)
            )
            scenario.onActivity { activity ->
                val playerView = MainActivity::class.java.getDeclaredField("playerView")
                    .apply { isAccessible = true }.get(activity) as androidx.media3.ui.PlayerView
                assertNotNull("Video surface must remain attached during app sharing", playerView.player)
                assertEquals(View.GONE, MainActivity::class.java.getDeclaredField("blackCover")
                    .apply { isAccessible = true }.get(activity).let { (it as View).visibility })
            }
        }

        await("Activity close preserves active playback state", 8_000L) {
            preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false) &&
                !preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, true)
        }
        val uri = Uri.parse(requireNotNull(
            preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
        ))
        assertPersistedReadGrant(uri)
        }
    }

    @Test
    fun verifyPlaybackAfterExternalProcessDeath() {
        val uriText = requireNotNull(preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)) {
            "Selected document URI was lost during process death"
        }
        val uri = Uri.parse(uriText)
        assertTrue("Last confirmed playback state must survive process death",
            preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false))
        assertFalse("No delayed handoff should be pending", preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, true))
        assertPersistedReadGrant(uri)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            await("service restores and resumes the selected video", 15_000L) {
                isPlaying(scenario) &&
                    currentMediaUri(scenario) == uriText &&
                    scenarioField<Boolean>(scenario, "firstFrameRendered") &&
                    coverVisibility(scenario) == View.GONE
            }
            assertTrue("Recovered playback must remain persisted",
                preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false))
            assertFalse("Recovered playback must not arm delayed handoff",
                preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, true))
            scenario.onActivity { activity ->
                controller(activity)?.let { it.pause(); it.clearMediaItems() }
            }
        }

        preferences.edit().clear().commit()
        try {
            targetContext.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) { /* Cleanup must not hide the test result. */ }
    }

    private fun currentBootCount(): Int = try {
        Settings.Global.getInt(targetContext.contentResolver, Settings.Global.BOOT_COUNT, -1)
    } catch (_: Exception) { -1 }

    private fun assertPersistedReadGrant(uri: Uri) {
        assertTrue("Selected URI must retain its persisted read grant",
            targetContext.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission })
    }

    private fun controller(activity: MainActivity): MediaController? =
        MainActivity::class.java.getDeclaredField("controller").apply { isAccessible = true }.get(activity) as? MediaController

    private fun isPlaying(scenario: ActivityScenario<MainActivity>) = withController(scenario) { it?.isPlaying == true }
    private fun playbackState(scenario: ActivityScenario<MainActivity>) = withController(scenario) { it?.playbackState ?: Player.STATE_IDLE }
    private fun mediaItemCount(scenario: ActivityScenario<MainActivity>) = withController(scenario) { it?.mediaItemCount ?: 0 }
    private fun currentPosition(scenario: ActivityScenario<MainActivity>) = withController(scenario) { it?.currentPosition ?: -1L }
    private fun currentMediaUri(scenario: ActivityScenario<MainActivity>) = withController(scenario) { it?.currentMediaItem?.localConfiguration?.uri?.toString() }
    private fun coverVisibility(scenario: ActivityScenario<MainActivity>) = scenarioField<View>(scenario, "blackCover").visibility

    private fun <T> scenarioField(scenario: ActivityScenario<MainActivity>, name: String): T {
        var value: T? = null
        scenario.onActivity { activity ->
            @Suppress("UNCHECKED_CAST")
            value = MainActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(activity) as T?
        }
        @Suppress("UNCHECKED_CAST")
        return value as T
    }

    private fun <T> withController(scenario: ActivityScenario<MainActivity>, action: (MediaController?) -> T): T {
        var result: T? = null
        scenario.onActivity { result = action(controller(it)) }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun awaitController(scenario: ActivityScenario<MainActivity>) {
        await("MediaController connection", 12_000L) { withController(scenario) { it?.isConnected == true } }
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
}
