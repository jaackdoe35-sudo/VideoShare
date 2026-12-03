package com.videoshare.app

/**
 * Pure timing and lifecycle decisions for the WhatsApp app-sharing handoff.
 *
 * Android does not identify WhatsApp as the source of an Activity resume.
 * The Activity uses a foreground return as the requested handoff signal and
 * keeps the pending request durable across controller/service reconnections.
 */
internal object HandoffPolicy {
    const val START_DELAY_MS = 3_000L
    const val MAX_PENDING_AGE_MS = 30 * 60 * 1_000L

    private val CONTROLLER_RETRY_DELAYS_MS = longArrayOf(
        500L,
        1_500L,
        3_000L,
        5_000L
    )

    fun shouldArmPendingStart(
        videoPrepared: Boolean,
        playbackStarted: Boolean,
        startCommandIssued: Boolean,
        playbackRequested: Boolean
    ): Boolean = videoPrepared && !playbackStarted && !startCommandIssued && !playbackRequested

    fun shouldResumeAfterServiceRecovery(
        wasPlaying: Boolean,
        pendingHandoff: Boolean,
        hasPersistedReadGrant: Boolean
    ): Boolean = wasPlaying && !pendingHandoff && hasPersistedReadGrant

    fun remainingStartDelayMs(resumedAtElapsedMs: Long, nowElapsedMs: Long): Long {
        if (resumedAtElapsedMs <= 0L || nowElapsedMs < resumedAtElapsedMs) {
            return START_DELAY_MS
        }
        return (START_DELAY_MS - (nowElapsedMs - resumedAtElapsedMs)).coerceAtLeast(0L)
    }

    fun isPendingFresh(
        pendingAtElapsedMs: Long,
        pendingBootCount: Int,
        nowElapsedMs: Long,
        currentBootCount: Int
    ): Boolean {
        if (pendingAtElapsedMs <= 0L || pendingBootCount < 0 || currentBootCount < 0) return false
        if (pendingBootCount != currentBootCount || nowElapsedMs < pendingAtElapsedMs) return false
        return nowElapsedMs - pendingAtElapsedMs <= MAX_PENDING_AGE_MS
    }

    fun controllerRetryDelayMs(attempt: Int): Long? {
        if (attempt <= 0 || attempt > CONTROLLER_RETRY_DELAYS_MS.size) return null
        return CONTROLLER_RETRY_DELAYS_MS[attempt - 1]
    }

    /** A stale service item must never overwrite the Activity's newer selection. */
    fun shouldPersistPlayerState(selectedUri: String?, currentItemUri: String?): Boolean =
        !selectedUri.isNullOrBlank() && selectedUri == currentItemUri
}

/** Prevents retry when the selected document or its persisted read grant is unavailable. */
internal object PlaybackErrorPolicy {
    const val VIDEO_ACCESS_EXPIRED = "VIDEO_ACCESS_EXPIRED"

    fun canRetry(
        detail: String,
        hasSelectedUri: Boolean,
        hasPersistedReadPermission: Boolean
    ): Boolean = detail != VIDEO_ACCESS_EXPIRED &&
        hasSelectedUri &&
        hasPersistedReadPermission
}
