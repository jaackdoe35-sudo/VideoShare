package com.videoshare.app

import androidx.test.core.app.ActivityScenario
import android.view.WindowManager
import android.os.Build
import android.view.WindowInsets
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on an isolated Android emulator. This deliberately does not use the
 * owner's personal handset or require selecting a real media file.
 */
@RunWith(AndroidJUnit4::class)
class MainActivityLaunchTest {
    @Test
    fun launcherActivityStartsAndClosesWithoutCrashing() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PlaybackStateStore.preferences(context).edit().clear().commit()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertFalse(activity.isFinishing)
                assertEquals(
                    "VideoShare must remain locked to portrait orientation",
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
                    activity.requestedOrientation
                )
                assertNotNull(activity.window.decorView.rootView)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bars = requireNotNull(activity.window.decorView.rootWindowInsets)
                        .getInsets(WindowInsets.Type.systemBars())
                    assertFalse(
                        "Empty chooser should reserve space for visible system bars",
                        bars.top == 0 || bars.bottom == 0
                    )
                    val chooser = MainActivity::class.java
                        .getDeclaredField("choosePanel")
                        .apply { isAccessible = true }
                        .get(activity) as android.widget.LinearLayout
                    assertTrue(
                        "Chooser top padding must keep its action below the status bar",
                        chooser.paddingTop >= bars.top
                    )
                    assertTrue(
                        "Chooser bottom padding must keep its action above the navigation bar",
                        chooser.paddingBottom >= bars.bottom
                    )
                }
                assertEquals(
                    "The empty chooser must not keep the phone screen awake",
                    0,
                    activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                )
            }
        }
    }
}
