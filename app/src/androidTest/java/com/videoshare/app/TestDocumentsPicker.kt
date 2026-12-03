package com.videoshare.app

import android.graphics.Rect
import android.os.SystemClock
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue

/**
 * Shared DocumentsUI navigation for tests that exercise ACTION_OPEN_DOCUMENT.
 *
 * DocumentsUI can reorder root rows asynchronously while refreshing providers.
 * Never retain a TextView's coordinates across that refresh: resolve the title,
 * walk to its clickable row, and require stable row bounds before clicking.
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
            Until.findObject(By.text(TestDocumentsProvider.FIXTURE_NAME)),
            PICKER_TIMEOUT_MS
        )
        assertNotNull(
            "Test document was not listed after opening VideoShare Test Provider",
            fixture
        )

        assertTrue(
            "Test fixture row did not become stable and clickable",
            clickStableRow(device, TestDocumentsProvider.FIXTURE_NAME, PICKER_TIMEOUT_MS)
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
            val currentTitle = try {
                device.findObject(By.text(text))
            } catch (_: Exception) {
                null
            }
            val currentRow = currentTitle?.let(::findClickableAncestor)
            val currentBounds = try {
                currentRow?.visibleBounds
            } catch (_: Exception) {
                null
            }

            if (currentRow != null && currentBounds != null && !currentBounds.isEmpty) {
                if (currentBounds == previousBounds) {
                    stableSamples += 1
                } else {
                    stableSamples = 0
                }
                previousBounds = currentBounds

                // Three independent hierarchy reads prevent using a row's old
                // position while DocumentsUI is still reordering its root list.
                if (stableSamples >= 2) {
                    val freshTitle = try {
                        device.findObject(By.text(text))
                    } catch (_: Exception) {
                        null
                    }
                    val freshRow = freshTitle?.let(::findClickableAncestor)
                    val freshBounds = try {
                        freshRow?.visibleBounds
                    } catch (_: Exception) {
                        null
                    }
                    if (freshRow != null && freshRow.isEnabled &&
                        freshBounds != null && freshBounds == currentBounds
                    ) {
                        freshRow.click()
                        return true
                    }
                    previousBounds = null
                    stableSamples = 0
                }
            } else {
                previousBounds = null
                stableSamples = 0
            }

            SystemClock.sleep(250L)
        }

        return false
    }

    private fun findClickableAncestor(element: UiObject2): UiObject2? {
        var current: UiObject2? = element
        repeat(8) {
            val candidate = current ?: return null
            if (candidate.isClickable && candidate.isEnabled) return candidate
            current = try {
                candidate.parent
            } catch (_: Exception) {
                null
            }
        }
        return null
    }
}
