package com.videoshare.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandoffPolicyTest {
    @Test fun acceptsFreshPendingHandoff() {
        val now = 1_000_000L
        assertTrue(HandoffPolicy.isPendingFresh(now, now))
        assertTrue(HandoffPolicy.isPendingFresh(now, now + 3_000L))
    }

    @Test fun acceptsHandoffAtMaximumAgeBoundary() {
        val start = 1_000_000L
        assertTrue(HandoffPolicy.isPendingFresh(start, start + HandoffPolicy.MAX_PENDING_AGE_MS))
    }

    @Test fun rejectsExpiredPendingHandoff() {
        val start = 1_000_000L
        assertFalse(HandoffPolicy.isPendingFresh(start, start + HandoffPolicy.MAX_PENDING_AGE_MS + 1L))
    }

    @Test fun rejectsMissingOrInvalidTimestamp() {
        assertFalse(HandoffPolicy.isPendingFresh(0L, 1_000L))
        assertFalse(HandoffPolicy.isPendingFresh(-1L, 1_000L))
    }

    @Test fun rejectsFutureTimestamp() {
        assertFalse(HandoffPolicy.isPendingFresh(2_000L, 1_000L))
    }

    @Test fun declaresThreeSecondPlaybackDelay() {
        assertEquals(3_000L, HandoffPolicy.START_DELAY_MS)
    }

    @Test fun returnsFullDelayOnForegroundReturn() {
        assertEquals(3_000L, HandoffPolicy.remainingStartDelayMs(10_000L, 10_000L))
    }

    @Test fun subtractsServiceConnectionTimeFromDelay() {
        assertEquals(1_250L, HandoffPolicy.remainingStartDelayMs(10_000L, 11_750L))
    }

    @Test fun startsImmediatelyWhenDelayHasElapsed() {
        assertEquals(0L, HandoffPolicy.remainingStartDelayMs(10_000L, 13_500L))
    }

    @Test fun invalidElapsedTimestampsUseFullDelay() {
        assertEquals(3_000L, HandoffPolicy.remainingStartDelayMs(0L, 10_000L))
        assertEquals(3_000L, HandoffPolicy.remainingStartDelayMs(11_000L, 10_000L))
    }
}
