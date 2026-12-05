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
 * Two-phase process-death test. Backgrounding pauses and rewinds the selected
 * video while retaining its URI and resume intent. CI force-stops the package
 * between phases, then verifies foreground return restarts playback at 0:00.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class PlaybackProcessDeathRecoveryTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val targetContext get() = instrumentation.targetContext
    private val preferences get() = PlaybackStateStore.preferences(targetContext)

    @Test
    fun preparePausedPlaybackForExternalProcessDeath() {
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

            await("preview advances before backgrounding", 8_000L) { currentPosition(scenario) > 500L }
            scenario.moveToState(Lifecycle.State.STARTED)
            await("background transition pauses and rewinds the player", 8_000L) {
                !isPlaying(scenario) && currentPosition(scenario) <= 100L &&
                    preferences.getBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, false)
            }
            assertFalse("Background pause must not arm delayed handoff",
                preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false))
            assertFalse("Paused playback must not be persisted as active",
                preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, true))
            scenario.onActivity { activity ->
                val playerView = MainActivity::class.java.getDeclaredField("playerView")
                    .apply { isAccessible = true }.get(activity) as androidx.media3.ui.PlayerView
                assertNotNull("TextureView must remain attached during background pause", playerView.player)
                assertEquals(View.GONE, MainActivity::class.java.getDeclaredField("blackCover")
                    .apply { isAccessible = true }.get(activity).let { (it as View).visibility })
            }
        }

        await("Activity close preserves paused resume intent", 8_000L) {
            !preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, true) &&
                preferences.getBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, false) &&
                !preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, true)
        }
        val uri = Uri.parse(requireNotNull(
            preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
        ))
        assertPersistedReadGrant(uri)
    }

    @Test
    fun verifyPlaybackAfterExternalProcessDeath() {
        val uriText = requireNotNull(preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)) {
            "Selected document URI was lost during process death"
        }
        val uri = Uri.parse(uriText)
        assertFalse("Background playback must remain paused after process death",
            preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, true))
        assertTrue("Resume intent must survive process death",
            preferences.getBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, false))
        assertFalse("No delayed handoff should be pending", preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, true))
        assertPersistedReadGrant(uri)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            awaitController(scenario)
            await("foreground return resumes the selected video from zero", 15_000L) {
                isPlaying(scenario) &&
                    currentMediaUri(scenario) == uriText &&
                    currentPosition(scenario) < 700L &&
                    scenarioField<Boolean>(scenario, "firstFrameRendered") &&
                    coverVisibility(scenario) == View.GONE
            }
            assertTrue("Recovered foreground playback must be persisted",
                preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false))
            assertFalse("Foreground resume must consume background resume intent",
                preferences.getBoolean(PlaybackStateStore.KEY_RESUME_AFTER_BACKGROUND, true))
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
