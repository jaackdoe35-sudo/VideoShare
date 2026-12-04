package com.videoshare.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandoffPolicyTest {
    @Test fun audioPolicyUsesInitialAttenuationAndAvoidsAudioFocusRequests() {
        assertEquals(0.20f, PlaybackAudioPolicy.DEFAULT_VOLUME, 0.0001f)
        assertFalse(PlaybackAudioPolicy.HANDLE_AUDIO_FOCUS)
    }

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

    @Test fun acceptsFreshPendingHandoffOnlyWithinTheSameBoot() {
        assertTrue(HandoffPolicy.isPendingFresh(10_000L, 42, 10_000L, 42))
        assertTrue(
            HandoffPolicy.isPendingFresh(
                10_000L, 42, 10_000L + HandoffPolicy.MAX_PENDING_AGE_MS, 42
            )
        )
    }

    @Test fun rejectsExpiredOrInvalidPendingHandoff() {
        assertFalse(
            HandoffPolicy.isPendingFresh(
                10_000L, 42, 10_001L + HandoffPolicy.MAX_PENDING_AGE_MS, 42
            )
        )
        assertFalse(HandoffPolicy.isPendingFresh(0L, 42, 10_000L, 42))
        assertFalse(HandoffPolicy.isPendingFresh(10_000L, 42, 9_999L, 42))
    }

    @Test fun rejectsPendingHandoffFromAnotherBoot() {
        assertFalse(HandoffPolicy.isPendingFresh(10_000L, 42, 10_500L, 43))
    }

    @Test fun rejectsUnknownBootIdentity() {
        assertFalse(HandoffPolicy.isPendingFresh(10_000L, -1, 10_500L, 42))
        assertFalse(HandoffPolicy.isPendingFresh(10_000L, 42, 10_500L, -1))
    }

    @Test fun everyPreparedVideoArmsHandoffUnlessPlaybackHasAnError() {
        assertTrue(HandoffPolicy.shouldArmPendingStart(true, false))
        assertFalse(HandoffPolicy.shouldArmPendingStart(false, false))
        assertFalse(HandoffPolicy.shouldArmPendingStart(true, true))
    }

    @Test fun serviceRecoveryRequiresPlayingStateValidGrantAndNoPendingHandoff() {
        assertTrue(HandoffPolicy.shouldResumeAfterServiceRecovery(true, false, true))
        assertFalse(HandoffPolicy.shouldResumeAfterServiceRecovery(false, false, true))
        assertFalse(HandoffPolicy.shouldResumeAfterServiceRecovery(true, true, true))
        assertFalse(HandoffPolicy.shouldResumeAfterServiceRecovery(true, false, false))
    }

    @Test fun serviceRecoveryDoesNotAutoResumeAfterPersistedPlaybackError() {
        assertFalse(
            HandoffPolicy.shouldResumeAfterServiceRecovery(
                wasPlaying = true,
                pendingHandoff = false,
                hasPersistedReadGrant = true,
                playbackErrorPresent = true
            )
        )
        assertTrue(
            HandoffPolicy.shouldResumeAfterServiceRecovery(
                wasPlaying = true,
                pendingHandoff = false,
                hasPersistedReadGrant = true,
                playbackErrorPresent = false
            )
        )
    }

    @Test fun controllerRetriesUseBoundedBackoff() {
        assertEquals(500L, HandoffPolicy.controllerRetryDelayMs(1))
        assertEquals(1_500L, HandoffPolicy.controllerRetryDelayMs(2))
        assertEquals(3_000L, HandoffPolicy.controllerRetryDelayMs(3))
        assertEquals(5_000L, HandoffPolicy.controllerRetryDelayMs(4))
    }

    @Test fun controllerRetryStopsAfterConfiguredAttempts() {
        assertNull(HandoffPolicy.controllerRetryDelayMs(0))
        assertNull(HandoffPolicy.controllerRetryDelayMs(5))
    }

    @Test fun serviceOnlyPersistsStateForTheCurrentlySelectedUri() {
        val selected = "content://videos/selected"
        assertTrue(HandoffPolicy.shouldPersistPlayerState(selected, selected))
        assertFalse(HandoffPolicy.shouldPersistPlayerState(selected, "content://videos/previous"))
        assertFalse(HandoffPolicy.shouldPersistPlayerState(null, selected))
        assertFalse(HandoffPolicy.shouldPersistPlayerState(selected, null))
        assertFalse(HandoffPolicy.shouldPersistPlayerState("", selected))
    }

    @Test fun staleCallbacksCannotPersistAfterASelectionChanges() {
        val previous = "content://videos/previous"
        val selected = "content://videos/new-selection"
        assertFalse(HandoffPolicy.shouldPersistPlayerState(selected, previous))
        assertTrue(HandoffPolicy.shouldPersistPlayerState(selected, selected))
    }

    @Test fun allowsRetryWhenTheSelectedDocumentGrantIsStillValid() {
        assertTrue(PlaybackErrorPolicy.canRetry("DECODER_ERROR", true, true))
    }

    @Test fun rejectsRetryWhenDocumentAccessHasExpired() {
        assertFalse(
            PlaybackErrorPolicy.canRetry(
                PlaybackErrorPolicy.VIDEO_ACCESS_EXPIRED,
                hasSelectedUri = true,
                hasPersistedReadPermission = true
            )
        )
    }

    @Test fun rejectsRetryWhenSelectionOrPersistedGrantIsMissing() {
        assertFalse(PlaybackErrorPolicy.canRetry("DECODER_ERROR", false, true))
        assertFalse(PlaybackErrorPolicy.canRetry("DECODER_ERROR", true, false))
    }

}
