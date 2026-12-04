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
 * Two-phase process-death test. onPause persists a pending handoff and stops
 * the player so loaded decoder resources are released before the app is frozen.
 * CI force-stops the target package between the two instrumentation invocations.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class PlaybackProcessDeathRecoveryTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val targetContext get() = instrumentation.targetContext
    private val preferences get() = PlaybackStateStore.preferences(targetContext)

    @Test
    fun preparePendingHandoffForExternalProcessDeath() {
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

            scenario.moveToState(Lifecycle.State.STARTED)
            await("background stop releases decoder resources but retains the playlist", 8_000L) {
                !isPlaying(scenario) &&
                    playbackState(scenario) == Player.STATE_IDLE &&
                    mediaItemCount(scenario) == 1
            }
            assertTrue(
                "Intentional background stop must preserve the pending handoff",
                preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false)
            )
            assertTrue(
                "Intentional background stop must not persist a decoder error",
                preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null).isNullOrBlank()
            )
        }

        await("Activity close persists a paused pending handoff", 8_000L) {
            preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false) &&
                !preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, true)
        }
        val uri = Uri.parse(requireNotNull(
            preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)
        ))
        assertPersistedReadGrant(uri)
        val pendingAt = preferences.getLong(PlaybackStateStore.KEY_PENDING_START_ELAPSED_MS, 0L)
        val pendingBoot = preferences.getInt(PlaybackStateStore.KEY_PENDING_START_BOOT_COUNT, -1)
        assertTrue("Pending handoff timestamp must be saved", pendingAt > 0L)
        assertTrue("Pending handoff must belong to this boot", pendingBoot >= 0 && pendingBoot == currentBootCount())
        assertTrue("Pending handoff must remain fresh", HandoffPolicy.isPendingFresh(
            pendingAt, pendingBoot, SystemClock.elapsedRealtime(), currentBootCount()
        ))
    }

    @Test
    fun verifyPendingHandoffAfterExternalProcessDeath() {
        val uriText = requireNotNull(preferences.getString(PlaybackStateStore.KEY_VIDEO_URI, null)) {
            "Selected document URI was lost during process death"
        }
        val uri = Uri.parse(uriText)
        assertTrue("Pending handoff flag was lost", preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false))
        assertFalse("Backgrounded preview must not be restored as playing", preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false))
        assertTrue(
            "Intentional background resource release must not leave a stale decoder error",
            preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null).isNullOrBlank()
        )
        assertPersistedReadGrant(uri)

        val pendingAt = preferences.getLong(PlaybackStateStore.KEY_PENDING_START_ELAPSED_MS, 0L)
        val pendingBoot = preferences.getInt(PlaybackStateStore.KEY_PENDING_START_BOOT_COUNT, -1)
        assertTrue("Pending handoff did not survive force-stop", HandoffPolicy.isPendingFresh(
            pendingAt, pendingBoot, SystemClock.elapsedRealtime(), currentBootCount()
        ))

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            // ActivityScenario.launch() can return while the newly created
            // Activity's resume callback is still being dispatched on the
            // main thread. Wait for the app's durable handoff timer rather
            // than sampling this lifecycle-owned field only once.
            var resumedAt: Long? = null
            await("Foreground handoff timer", 5_000L) {
                resumedAt = scenarioField(scenario, "handoffResumeElapsedMs")
                resumedAt != null
            }
            val handoffResumedAt = requireNotNull(resumedAt) {
                "Foreground handoff timer was not armed after Activity resume"
            }
            awaitController(scenario)
            await("service restores the selected playlist without preparing a background decoder", 15_000L) {
                mediaItemCount(scenario) == 1 &&
                    playbackState(scenario) == Player.STATE_IDLE &&
                    currentMediaUri(scenario) == uriText
            }

            val earlyCheckAt = handoffResumedAt + HandoffPolicy.START_DELAY_MS / 2L
            val waitMs = (earlyCheckAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            if (waitMs > 0L) {
                SystemClock.sleep(waitMs)
                assertFalse("Playback started before the three-second delay", isPlaying(scenario))
                assertTrue("Pending handoff cleared before playback", preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false))
            }

            val handoffResult = runCatching {
                await("handoff starts from the beginning after the delay", 5_000L) {
                    isPlaying(scenario) && currentPosition(scenario) in 0L..1_200L &&
                        !preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, true)
                }
            }
            if (handoffResult.isFailure) {
                var controllerState = "missing"
                var activityState = "unavailable"
                scenario.onActivity { activity ->
                    val active = controller(activity)
                    controllerState = if (active == null) "missing" else
                        "connected=${active.isConnected}, playing=${active.isPlaying}, " +
                            "playWhenReady=${active.playWhenReady}, state=${active.playbackState}, " +
                            "items=${active.mediaItemCount}, position=${active.currentPosition}, " +
                            "uri=${active.currentMediaItem?.localConfiguration?.uri}"
                    activityState =
                        "playbackStarted=${scenarioField<Boolean>(scenario, "playbackStarted")}, " +
                            "startCommandIssued=${scenarioField<Boolean>(scenario, "startCommandIssued")}, " +
                            "handoffResumeElapsedMs=${scenarioField<Long?>(scenario, "handoffResumeElapsedMs")}"
                }
                assertTrue(
                    "Handoff failed. controller={$controllerState}; activity={$activityState}; " +
                        "pending=${preferences.getBoolean(PlaybackStateStore.KEY_PENDING_START, false)}; " +
                        "wasPlaying=${preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false)}; " +
                        "error=${preferences.getString(PlaybackStateStore.KEY_PLAYBACK_ERROR, null)}",
                    handoffResult.isSuccess
                )
            }
            assertTrue("Recovered video must render visibly",
                scenarioField<Boolean>(scenario, "firstFrameRendered") &&
                    coverVisibility(scenario) == View.GONE)
            assertTrue("Confirmed playback must be persisted",
                preferences.getBoolean(PlaybackStateStore.KEY_WAS_PLAYING, false))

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
