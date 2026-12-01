package com.videoshare.app

/**
 * Explicit standby interaction policy.
 *
 * Android does not identify which app initiated a foreground return, so
 * foreground lifecycle events must never be treated as proof of WhatsApp
 * single-app selection.
 */
internal object HandoffPolicy {
    const val START_DELAY_MS = 3_000L
    const val DOUBLE_TAP_WINDOW_MS = 500L

    fun isSecondTap(previousTapElapsedMs: Long, nowElapsedMs: Long): Boolean {
        if (previousTapElapsedMs <= 0L || nowElapsedMs < previousTapElapsedMs) return false
        return nowElapsedMs - previousTapElapsedMs <= DOUBLE_TAP_WINDOW_MS
    }
}
