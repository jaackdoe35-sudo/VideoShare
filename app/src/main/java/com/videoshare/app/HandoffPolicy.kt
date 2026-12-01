package com.videoshare.app

/**
 * Pure timing policy for the WhatsApp single-app-sharing handoff.
 *
 * The app cannot identify WhatsApp as the activity that caused a foreground
 * transition, so the pending state is deliberately short-lived to avoid a
 * stale handoff starting playback much later.
 */
internal object HandoffPolicy {
    const val START_DELAY_MS = 3_000L
    const val MAX_PENDING_AGE_MS = 30 * 60 * 1_000L

    fun isPendingFresh(pendingAtMillis: Long, nowMillis: Long): Boolean {
        if (pendingAtMillis <= 0L || nowMillis < pendingAtMillis) return false
        return nowMillis - pendingAtMillis <= MAX_PENDING_AGE_MS
    }
}
