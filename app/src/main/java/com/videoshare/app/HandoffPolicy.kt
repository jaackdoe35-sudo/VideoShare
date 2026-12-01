package com.videoshare.app

/**
 * Timing policy for the foreground-return handoff proxy.
 * Android does not identify the app responsible for a foreground return.
 */
internal object HandoffPolicy {
    const val START_DELAY_MS = 3_000L
    const val MAX_PENDING_AGE_MS = 30 * 60 * 1_000L

    fun isPendingFresh(pendingAtMillis: Long, nowMillis: Long): Boolean {
        if (pendingAtMillis <= 0L || nowMillis < pendingAtMillis) return false
        return nowMillis - pendingAtMillis <= MAX_PENDING_AGE_MS
    }

    fun remainingStartDelayMs(resumedAtElapsedMs: Long, nowElapsedMs: Long): Long {
        if (resumedAtElapsedMs <= 0L || nowElapsedMs < resumedAtElapsedMs) return START_DELAY_MS
        return (START_DELAY_MS - (nowElapsedMs - resumedAtElapsedMs)).coerceAtLeast(0L)
    }
}
