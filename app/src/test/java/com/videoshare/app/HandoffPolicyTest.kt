package com.videoshare.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandoffPolicyTest {
    @Test fun startsWithThreeSecondDelayOnForegroundReturn() {
        assertEquals(3_000L, HandoffPolicy.remainingStartDelayMs(10_000L, 10_000L))
    }

    @Test fun countsDownFromForegroundResumeTime() {
        assertEquals(2_000L, HandoffPolicy.remainingStartDelayMs(10_000L, 11_000L))
        assertEquals(500L, HandoffPolicy.remainingStartDelayMs(10_000L, 12_500L))
    }

    @Test fun doesNotReturnNegativeDelay() {
        assertEquals(0L, HandoffPolicy.remainingStartDelayMs(10_000L, 14_000L))
    }

    @Test fun invalidElapsedClockUsesFullDelay() {
        assertEquals(3_000L, HandoffPolicy.remainingStartDelayMs(0L, 10_000L))
        assertEquals(3_000L, HandoffPolicy.remainingStartDelayMs(10_000L, 9_000L))
    }

    @Test fun acceptsFreshPendingHandoff() {
        assertTrue(HandoffPolicy.isPendingFresh(10_000L, 10_000L))
        assertTrue(HandoffPolicy.isPendingFresh(10_000L, 10_000L + HandoffPolicy.MAX_PENDING_AGE_MS))
    }

    @Test fun rejectsExpiredOrInvalidPendingHandoff() {
        assertFalse(HandoffPolicy.isPendingFresh(10_000L, 10_001L + HandoffPolicy.MAX_PENDING_AGE_MS))
        assertFalse(HandoffPolicy.isPendingFresh(0L, 10_000L))
        assertFalse(HandoffPolicy.isPendingFresh(10_000L, 9_999L))
    }
}
