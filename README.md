# VideoShare

VideoShare has one purpose: play a video full-screen so it can be shown during a WhatsApp screen-sharing session.

## Intended use

1. Open VideoShare and choose the video.
2. VideoShare prepares the video and displays a completely black, full-screen standby view. There are no playback controls or other interface elements.
3. Switch to WhatsApp and start the call.
4. Start WhatsApp's **Share screen** feature.
5. While screen sharing is active, switch back to VideoShare.
6. When VideoShare returns to the foreground, it waits three seconds, then starts the video automatically from the beginning.
7. The video loops continuously. The screen remains black until the first video frame is actually rendered.

To choose a different video, use Android's Back action to return to the single **Choose video** screen.

## Important Android behaviour

WhatsApp controls the screen-sharing session. VideoShare cannot directly observe the exact instant WhatsApp begins sharing, and Android/OEM behaviour can vary. This implementation uses VideoShare's foreground return as the playback trigger. The intended sequence is to start screen sharing in WhatsApp first, then switch back to VideoShare. If the device does not return VideoShare to the foreground during that sequence, the delayed playback trigger cannot fire.

The app does not overlay WhatsApp, alter WhatsApp, or bypass Android's screen-capture permissions.

## Build

The `VideoShare APK Build` GitHub Actions workflow builds a debug APK with JDK 17, Android SDK 36, Build Tools 36.0.0 and Gradle 8.11.1. CI verifies APK packaging and signature. Real-device WhatsApp screen-sharing behaviour still requires testing on the target phone.
