package com.videoshare.app

import android.graphics.Rect
import android.os.SystemClock
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue

/**
 * Shared DocumentsUI navigation for tests that exercise ACTION_OPEN_DOCUMENT.
 *
 * The picker refreshes its roots asynchronously. Resolve each row from a
 * fresh accessibility hierarchy and retry stale-node races instead of tapping
 * coordinates captured before a provider refresh.
 */
internal object TestDocumentsPicker {
    private const val TEST_PROVIDER_TITLE = "VideoShare Test Provider"
    private const val ROOT_DRAWER_ACCESSIBILITY_LABEL = "Show roots"
    private const val PICKER_TIMEOUT_MS = 10_000L

    fun selectVideoFixture(device: UiDevice) {
        val rootsButton = device.wait(
            Until.findObject(By.desc(ROOT_DRAWER_ACCESSIBILITY_LABEL)),
            PICKER_TIMEOUT_MS
        )
        assertNotNull(
            "Android document picker did not expose its roots drawer",
            rootsButton
        )
        requireNotNull(rootsButton).click()

        assertTrue(
            "Test provider root row did not become stable and clickable",
            clickStableRow(device, TEST_PROVIDER_TITLE, PICKER_TIMEOUT_MS)
        )

        val fixture = device.wait(
            Until.findObject(By.text(TestDocumentsProviderRuntime.FIXTURE_NAME)),
            PICKER_TIMEOUT_MS
        )
        if (fixture == null) {
            val hierarchyFile: File = File(
                InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
                "picker-hierarchy.xml"
            )
            device.dumpWindowHierarchy(hierarchyFile)
            val snapshot: String = if (hierarchyFile.isFile) {
                hierarchyFile.readText(Charsets.UTF_8)
            } else {
                ""
            }
            throw AssertionError(
                "Test document was not listed after opening VideoShare Test Provider. " +
                    "Current picker hierarchy:\n" + snapshot
            )
        }

        assertTrue(
            "Test fixture row did not become stable and clickable",
            clickStableRow(device, TestDocumentsProviderRuntime.FIXTURE_NAME, PICKER_TIMEOUT_MS)
        )

        val openAction = device.wait(
            Until.findObject(By.text("Open")),
            5_000L
        )
        assertNotNull(
            "Document picker did not expose the Open action after selecting the fixture",
            openAction
        )
        requireNotNull(openAction).click()
    }

    private fun clickStableRow(device: UiDevice, text: String, timeoutMs: Long): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        var previousBounds: Rect? = null
        var stableSamples = 0

        while (SystemClock.elapsedRealtime() < deadline) {
            try {
                val currentTitle = device.findObject(By.text(text))
                val currentBounds = currentTitle?.visibleBounds

                if (currentTitle != null && currentTitle.isEnabled &&
                    currentBounds != null && !currentBounds.isEmpty
                ) {
                    if (currentBounds == previousBounds) {
                        stableSamples += 1
                    } else {
                        stableSamples = 0
                    }
                    previousBounds = currentBounds

                    // Re-read after two stable intervals. The click is sent to
                    // the current node, never to a cached screen coordinate.
                    if (stableSamples >= 2) {
                        val freshTitle = device.findObject(By.text(text))
                        val freshBounds = freshTitle?.visibleBounds
                        if (freshTitle != null && freshTitle.isEnabled &&
                            freshBounds != null && freshBounds == currentBounds
                        ) {
                            freshTitle.click()
                            return true
                        }
                        previousBounds = null
                        stableSamples = 0
                    }
                } else {
                    previousBounds = null
                    stableSamples = 0
                }
            } catch (_: Exception) {
                // DocumentsUI may replace nodes while refreshing provider roots.
                // Retry with a new hierarchy snapshot instead of failing on a
                // transient StaleObjectException.
                previousBounds = null
                stableSamples = 0
            }

            SystemClock.sleep(250L)
        }

        return false
    }
}
