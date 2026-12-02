package com.videoshare.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionAccessPolicyTest {
    @Test
    fun allowsTrustedControllers() {
        assertTrue(
            SessionAccessPolicy.isAllowed(
                isTrusted = true,
                packageName = "com.example.controller",
                controllerInfoType = null
            )
        )
    }

    @Test
    fun rejectsUntrustedOrdinaryControllers() {
        assertFalse(
            SessionAccessPolicy.isAllowed(
                isTrusted = false,
                packageName = "com.example.controller",
                controllerInfoType = null
            )
        )
    }

    @Test
    fun allowsOnlyMedia3MediaButtonFallback() {
        assertTrue(
            SessionAccessPolicy.isAllowed(
                isTrusted = false,
                packageName = "androidx.media3.session.MediaSessionService",
                controllerInfoType = "android.intent.action.MEDIA_BUTTON"
            )
        )
        assertFalse(
            SessionAccessPolicy.isAllowed(
                isTrusted = false,
                packageName = "androidx.media3.session.MediaSessionService",
                controllerInfoType = null
            )
        )
        assertFalse(
            SessionAccessPolicy.isAllowed(
                isTrusted = false,
                packageName = "androidx.media3.session.MediaSessionService",
                controllerInfoType = "android.intent.action.UNRELATED"
            )
        )
        assertFalse(
            SessionAccessPolicy.isAllowed(
                isTrusted = false,
                packageName = "com.example.controller",
                controllerInfoType = "android.intent.action.MEDIA_BUTTON"
            )
        )
    }

    @Test
    fun allowsOnlyMedia3CrashRecoveryFallback() {
        assertTrue(
            SessionAccessPolicy.isAllowed(
                isTrusted = false,
                packageName = "androidx.media3.session.MediaSessionService",
                controllerInfoType = "androidx.media3.session.sticky.crash"
            )
        )
        assertFalse(
            SessionAccessPolicy.isAllowed(
                isTrusted = false,
                packageName = "androidx.media3.session.MediaSessionService",
                controllerInfoType = "androidx.media3.session.sticky.UNRELATED"
            )
        )
        assertFalse(
            SessionAccessPolicy.isAllowed(
                isTrusted = false,
                packageName = "com.example.controller",
                controllerInfoType = "androidx.media3.session.sticky.crash"
            )
        )
    }
}
