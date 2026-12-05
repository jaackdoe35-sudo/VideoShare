package com.videoshare.app

import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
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
    private const val TAG = "VideoSharePickerTest"

    fun selectVideoFixture(device: UiDevice) {
        val rootsDeadline = SystemClock.elapsedRealtime() + PICKER_TIMEOUT_MS
        var rootsButton: UiObject2? = null
        while (SystemClock.elapsedRealtime() < rootsDeadline && rootsButton == null) {
            recoverKnownLauncherAnr(device)
            rootsButton = device.findObject(By.desc(ROOT_DRAWER_ACCESSIBILITY_LABEL))
            if (rootsButton == null) SystemClock.sleep(200L)
        }
        if (rootsButton == null) {
            val hierarchyFile = File(
                InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
                "picker-roots-drawer-hierarchy.xml"
            )
            device.dumpWindowHierarchy(hierarchyFile)
            val snapshot = if (hierarchyFile.isFile) {
                hierarchyFile.readText(Charsets.UTF_8)
            } else {
                ""
            }
            throw AssertionError(
                "Android document picker did not expose its roots drawer. " +
                    "Current package=" + device.currentPackageName +
                    ". Current picker hierarchy:\\n" + snapshot
            )
        }
        rootsButton.click()

        assertTrue(
            "Test provider root row did not become stable and clickable",
            clickStableRow(
                device,
                TEST_PROVIDER_TITLE,
                PICKER_TIMEOUT_MS,
                rootsListOnly = true
            )
        )

        // Some DocumentsUI builds leave the roots navigation drawer open
        // after a provider root is selected. The provider content can then
        // appear behind that drawer: visibleBounds alone does not prove that
        // a row is unobstructed or that a click can reach it. Close the drawer
        // explicitly before searching for and selecting the fixture.
        closeRootsDrawer(device)

        // The hosted Pixel emulator can show a launcher ANR dialog after
        // DocumentsUI opens a provider root. Recover that exact transient
        // system dialog while waiting; a single blocking UiDevice.wait()
        // would otherwise time out behind the overlay without giving the
        // launcher a chance to recover.
        val fixtureDeadline = SystemClock.elapsedRealtime() + PICKER_TIMEOUT_MS
        var fixture: UiObject2? = null
        while (SystemClock.elapsedRealtime() < fixtureDeadline && fixture == null) {
            recoverKnownLauncherAnr(device)
            fixture = device.findObject(By.text(TestDocumentsProviderRuntime.FIXTURE_NAME))
            if (fixture == null) SystemClock.sleep(200L)
        }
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

        completeDocumentSelection(device)
    }

    /**
     * DocumentsUI may complete ACTION_OPEN_DOCUMENT as soon as a file row is
     * tapped, or it may leave the picker open and expose an explicit Open action.
     * Accept either real completion path, but never report success until the
     * target Activity is again the foreground package.
     */
    private fun completeDocumentSelection(device: UiDevice) {
        val targetPackage = InstrumentationRegistry.getInstrumentation().targetContext.packageName
        val deadline = SystemClock.elapsedRealtime() + PICKER_TIMEOUT_MS
        var openActionClicked = false
        var immersivePromptDismissed = false

        while (SystemClock.elapsedRealtime() < deadline) {
            recoverKnownLauncherAnr(device)
            if (device.currentPackageName == targetPackage) {
                Log.d(TAG, "DocumentsUI returned the selected document to $targetPackage")
                return
            }

            // First launch of an immersive Activity on Android 15 can display
            // a system-owned "Viewing full screen" confirmation above the
            // resumed app. In that state currentPackageName is "android",
            // even though the Activity underneath is already VideoShare.
            if (!immersivePromptDismissed && dismissFirstUseImmersivePrompt(device)) {
                immersivePromptDismissed = true
                SystemClock.sleep(100L)
                continue
            }

            if (!openActionClicked) {
                val openAction = device.findObject(By.text("Open"))
                if (openAction != null && openAction.isEnabled) {
                    Log.d(TAG, "DocumentsUI exposed an explicit Open action; clicking it")
                    openAction.click()
                    openActionClicked = true
                }
            }

            SystemClock.sleep(100L)
        }

        val hierarchyFile: File = File(
            InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
            "picker-selection-hierarchy.xml"
        )
        device.dumpWindowHierarchy(hierarchyFile)
        val snapshot: String = if (hierarchyFile.isFile) {
            hierarchyFile.readText(Charsets.UTF_8)
        } else {
            ""
        }
        throw AssertionError(
            "Document picker did not return to " + targetPackage +
                " after selecting the fixture. Current package=" + device.currentPackageName +
                ", explicit Open clicked=" + openActionClicked +
                ", immersive prompt dismissed=" + immersivePromptDismissed +
                ". Current picker hierarchy:\n" + snapshot
        )
    }

    /**
     * Dismiss Android's one-time immersive-mode confirmation when it overlays
     * the resumed app. This is a system-owned confirmation, not an app dialog.
     */
    fun dismissFirstUseImmersivePrompt(device: UiDevice): Boolean {
        val title = device.findObject(By.res("com.android.systemui:id/immersive_cling_title"))
            ?: device.findObject(By.res("android:id/immersive_cling_title"))
        if (title?.text != "Viewing full screen") return false

        val dismiss = device.findObject(By.res("com.android.systemui:id/ok"))
            ?: device.findObject(By.res("android:id/ok"))
        if (dismiss == null || !dismiss.isEnabled) return false

        Log.d(TAG, "Dismissing Android's first-use immersive-mode confirmation")
        dismiss.click()
        return true
    }

    /**
     * Close the DocumentsUI roots drawer when it remains open after selecting
     * a provider. Back closes the drawer without cancelling ACTION_OPEN_DOCUMENT.
     * Verify the drawer is actually gone before interacting with content behind it.
     */
    private fun closeRootsDrawer(device: UiDevice) {
        val rootsListSelector = By.res("com.google.android.documentsui:id/roots_list")
        fun drawerIsOpen(): Boolean? {
            val rootsList = try {
                device.findObject(rootsListSelector)
            } catch (_: StaleObjectException) {
                return null
            } ?: return false
            val bounds = try {
                rootsList.visibleBounds
            } catch (_: StaleObjectException) {
                // DocumentsUI rebuilt its accessibility tree between lookup
                // and bounds access. The state is unknown; reacquire a fresh
                // node on the next poll rather than treating it as closed.
                return null
            }
            return !bounds.isEmpty && bounds.width() > device.displayWidth / 2
        }

        val openDeadline = SystemClock.elapsedRealtime() + 3_000L
        var drawerKnownOpen = false
        while (SystemClock.elapsedRealtime() < openDeadline) {
            when (drawerIsOpen()) {
                false -> return
                true -> {
                    drawerKnownOpen = true
                    break
                }
                null -> SystemClock.sleep(100L)
            }
        }
        if (!drawerKnownOpen) {
            throw AssertionError(
                "Could not determine whether the DocumentsUI roots drawer was open; refusing to " +
                    "tap the potentially covered fixture. Current package=" + device.currentPackageName
            )
        }

        device.pressBack()
        val closeDeadline = SystemClock.elapsedRealtime() + 3_000L
        while (SystemClock.elapsedRealtime() < closeDeadline) {
            when (drawerIsOpen()) {
                false -> {
                    Log.d(TAG, "Closed the DocumentsUI roots drawer after provider selection")
                    return
                }
                true, null -> SystemClock.sleep(100L)
            }
        }

        val hierarchyFile = File(
            InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
            "picker-roots-drawer-still-open.xml"
        )
        device.dumpWindowHierarchy(hierarchyFile)
        val snapshot = if (hierarchyFile.isFile) hierarchyFile.readText(Charsets.UTF_8) else ""
        throw AssertionError(
            "DocumentsUI roots drawer remained open after Back; refusing to tap the covered fixture. " +
                "Current package=" + device.currentPackageName +
                ". Current picker hierarchy:\\n" + snapshot
        )
    }

    /**
     * The hosted Pixel emulator can surface a system-owned launcher ANR
     * dialog while ACTION_OPEN_DOCUMENT is opening. Wait only for this exact
     * transient system condition; never dismiss arbitrary dialogs or choose
     * "Close app". If the launcher does not recover, the picker test still
     * fails with its captured hierarchy.
     */
    private fun recoverKnownLauncherAnr(device: UiDevice) {
        val title = try {
            device.findObject(By.res("android:id/alertTitle"))?.text
        } catch (_: StaleObjectException) {
            null
        }
        if (title != "Pixel Launcher isn't responding") return

        val waitButton = try {
            device.findObject(By.res("android:id/aerr_wait"))
                ?: device.findObject(By.text("Wait"))
        } catch (_: StaleObjectException) {
            null
        }
        if (waitButton != null && waitButton.isEnabled) {
            Log.w(TAG, "Hosted emulator launcher is unresponsive; selecting Wait and retrying picker discovery")
            waitButton.click()
            SystemClock.sleep(500L)
        }
    }

    private fun clickStableRow(
        device: UiDevice,
        text: String,
        timeoutMs: Long,
        rootsListOnly: Boolean = false
    ): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        var previousBounds: Rect? = null
        var stableSamples = 0

        while (SystemClock.elapsedRealtime() < deadline) {
            try {
                val currentTitle = if (rootsListOnly) {
                    device.findObject(
                        By.res("com.google.android.documentsui:id/roots_list")
                    )?.findObject(By.text(text))
                } else {
                    device.findObject(By.text(text))
                }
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
                        val freshTitle = if (rootsListOnly) {
                            device.findObject(
                                By.res("com.google.android.documentsui:id/roots_list")
                            )?.findObject(By.text(text))
                        } else {
                            device.findObject(By.text(text))
                        }
                        val freshBounds = freshTitle?.visibleBounds
                        val clickableRow = freshTitle?.let(::findClickableAncestor)
                        if (freshTitle != null && freshTitle.isEnabled &&
                            freshBounds != null && freshBounds == currentBounds &&
                            clickableRow != null && clickableRow.isEnabled
                        ) {
                            Log.d(
                                TAG,
                                "Clicking row for '$text' through clickable ancestor " +
                                    "resource=${clickableRow.resourceName}, class=${clickableRow.className}"
                            )
                            clickableRow.click()
                            return true
                        }
                        previousBounds = null
                        stableSamples = 0
                    }
                } else {
                    previousBounds = null
                    stableSamples = 0
                }
            } catch (error: StaleObjectException) {
                // DocumentsUI may replace an accessibility node while updating
                // its provider roots. Only this documented stale-node condition
                // is recoverable; unexpected failures must fail the test.
                Log.w(TAG, "DocumentsUI replaced the '$text' node before it could be clicked", error)
                previousBounds = null
                stableSamples = 0
            }

            SystemClock.sleep(250L)
        }

        return false
    }

    private fun findClickableAncestor(node: UiObject2): UiObject2? {
        var candidate: UiObject2? = node
        while (candidate != null) {
            if (candidate.isClickable && candidate.isEnabled) {
                return candidate
            }
            candidate = candidate.parent
        }
        return null
    }
}
