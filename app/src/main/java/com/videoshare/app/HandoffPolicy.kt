package com.videoshare.app

/**
 * Timing policy for the WhatsApp app-sharing foreground handoff.
 *
 * Android does not identify WhatsApp as the source of an Activity resume.
 * The app therefore uses its return to the foreground as the requested
 * handoff signal, while bounding how long a pending handoff remains valid.
 */
internal object HandoffPolicy {
    const val START_DELAY_MS = 3_000L
    const val MAX_PENDING_AGE_MS = 30 * 60 * 1_000L

    fun remainingStartDelayMs(resumedAtElapsedMs: Long, nowElapsedMs: Long): Long {
        if (resumedAtElapsedMs <= 0L || nowElapsedMs < resumedAtElapsedMs) {
            return START_DELAY_MS
        }
        return (START_DELAY_MS - (nowElapsedMs - resumedAtElapsedMs)).coerceAtLeast(0L)
    }

    fun isPendingFresh(pendingAtWallClockMs: Long, nowWallClockMs: Long): Boolean {
        if (pendingAtWallClockMs <= 0L || nowWallClockMs < pendingAtWallClockMs) return false
        return nowWallClockMs - pendingAtWallClockMs <= MAX_PENDING_AGE_MS
    }
}
