package com.videoshare.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HandoffPolicyTest {
    @Test fun acceptsSecondTapInsideWindow() {
        assertTrue(HandoffPolicy.isSecondTap(10_000L, 10_250L))
        assertTrue(HandoffPolicy.isSecondTap(10_000L, 10_500L))
    }

    @Test fun rejectsSecondTapAfterWindow() {
        assertFalse(HandoffPolicy.isSecondTap(10_000L, 10_501L))
    }

    @Test fun rejectsMissingOrInvalidFirstTap() {
        assertFalse(HandoffPolicy.isSecondTap(0L, 100L))
        assertFalse(HandoffPolicy.isSecondTap(-1L, 100L))
    }

    @Test fun rejectsClockMovingBackwards() {
        assertFalse(HandoffPolicy.isSecondTap(10_000L, 9_999L))
    }

    @Test fun rejectsTapOutsideActivityInteractionWindow() {
        assertFalse(HandoffPolicy.isSecondTap(10_000L, 10_000L + 2_000L))
    }

    @Test fun declaresThreeSecondPlaybackStartDelay() {
        assertTrue(HandoffPolicy.START_DELAY_MS == 3_000L)
    }
}
