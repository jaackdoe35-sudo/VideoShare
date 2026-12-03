package com.videoshare.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionAccessPolicyTest {
    private fun policyAllows(
        packageName: String,
        controllerInfoType: String?
    ): Boolean = SessionAccessPolicy.isAllowed(
        isTrusted = false,
        packageName = packageName,
        controllerInfoType = controllerInfoType,
        servicePackageName = APP_PACKAGE_NAME
    )

    @Test
    fun allowsTrustedControllers() {
        assertTrue(
            SessionAccessPolicy.isAllowed(
                isTrusted = true,
                packageName = "com.example.controller",
                controllerInfoType = null,
                servicePackageName = APP_PACKAGE_NAME
            )
        )
    }

    @Test
    fun rejectsUntrustedOrdinaryControllers() {
        assertFalse(policyAllows("com.example.controller", null))
    }

    @Test
    fun allowsComponentTargetedMediaButtonFallbackForThisServicePackage() {
        assertTrue(policyAllows(APP_PACKAGE_NAME, MEDIA_BUTTON_TYPE))
    }

    @Test
    fun rejectsMediaButtonFallbackForAnyOtherPackageOrHint() {
        assertFalse(policyAllows(FALLBACK_PACKAGE_NAME, MEDIA_BUTTON_TYPE))
        assertFalse(policyAllows("com.example.controller", MEDIA_BUTTON_TYPE))
        assertFalse(policyAllows(APP_PACKAGE_NAME, null))
        assertFalse(policyAllows(APP_PACKAGE_NAME, "android.intent.action.UNRELATED"))
    }

    @Test
    fun allowsOnlyMedia3CrashRecoveryFallback() {
        assertTrue(policyAllows(FALLBACK_PACKAGE_NAME, CRASH_RECOVERY_TYPE))
        assertFalse(policyAllows(APP_PACKAGE_NAME, CRASH_RECOVERY_TYPE))
        assertFalse(policyAllows("com.example.controller", CRASH_RECOVERY_TYPE))
        assertFalse(policyAllows(FALLBACK_PACKAGE_NAME, "androidx.media3.session.sticky.UNRELATED"))
    }

    private companion object {
        const val APP_PACKAGE_NAME = "com.videoshare.app"
        const val FALLBACK_PACKAGE_NAME = "androidx.media3.session.MediaSessionService"
        const val MEDIA_BUTTON_TYPE = "android.intent.action.MEDIA_BUTTON"
        const val CRASH_RECOVERY_TYPE = "androidx.media3.session.sticky.crash"
    }
}
