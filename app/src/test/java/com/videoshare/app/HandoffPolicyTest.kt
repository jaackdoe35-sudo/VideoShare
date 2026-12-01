package com.videoshare.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandoffPolicyTest {
    @Test
    fun acceptsFreshPendingHandoff() {
        val now = 1_000_000L
        assertTrue(HandoffPolicy.isPendingFresh(now, now))
        assertTrue(HandoffPolicy.isPendingFresh(now, now + 3_000L))
    }

    @Test
    fun acceptsHandoffAtMaximumAgeBoundary() {
        val startedAt = 1_000_000L
        assertTrue(
            HandoffPolicy.isPendingFresh(
                startedAt,
                startedAt + HandoffPolicy.MAX_PENDING_AGE_MS
            )
        )
    }

    @Test
    fun rejectsExpiredPendingHandoff() {
        val startedAt = 1_000_000L
        assertFalse(
            HandoffPolicy.isPendingFresh(
                startedAt,
                startedAt + HandoffPolicy.MAX_PENDING_AGE_MS + 1L
            )
        )
    }

    @Test
    fun rejectsMissingOrInvalidTimestamp() {
        assertFalse(HandoffPolicy.isPendingFresh(0L, 1_000L))
        assertFalse(HandoffPolicy.isPendingFresh(-1L, 1_000L))
    }

    @Test
    fun rejectsFutureTimestamp() {
        assertFalse(HandoffPolicy.isPendingFresh(2_000L, 1_000L))
    }

    @Test
    fun declaresThreeSecondPlaybackDelay() {
        assertTrue(HandoffPolicy.START_DELAY_MS == 3_000L)
    }
}
