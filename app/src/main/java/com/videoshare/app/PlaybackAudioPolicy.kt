package com.videoshare.app

/**
 * The media volume cap is an initial attenuation measure, not echo cancellation.
 * Its real acoustic effect must be checked during a two-device WhatsApp call.
 */
internal object PlaybackAudioPolicy {
    const val DEFAULT_VOLUME = 0.20f
    const val HANDLE_AUDIO_FOCUS = false
}
