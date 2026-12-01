# VideoShare

Android video player and presentation utility designed to keep local video playback available while switching to WhatsApp.

## WhatsApp workflow

1. Open VideoShare and choose a video.
2. Start playback or use **Open WhatsApp** to launch WhatsApp from VideoShare.
3. If Picture-in-Picture is supported and permitted by the device, VideoShare can remain in a floating window while WhatsApp is opened.
4. In the WhatsApp call, use Android's screen-sharing controls. Choose the screen or app-sharing option that WhatsApp and the device expose.
5. Select VideoShare when it is available in the app-sharing picker, or share the screen if that is the only supported option.

VideoShare does not control WhatsApp, create a WhatsApp call, or bypass Android screen-capture consent. Android and WhatsApp decide which sharing modes and windows are available. Picture-in-Picture may be unavailable or excluded from capture on some devices.

## Playback behaviour

Playback is owned by a media foreground service so it is not released merely because the player activity is backgrounded. The persistent playback notification includes a shortcut back to VideoShare.

## Build

The `VideoShare V2 Build` GitHub Actions workflow builds a debug APK with JDK 17, Android SDK 36, Build Tools 36.0.0, and Gradle 8.11.1. It runs on pushes to `main` and the WhatsApp handoff fix branch, or manually through workflow dispatch.

## Known verification boundary

A successful CI build proves compilation and APK packaging only. Actual WhatsApp screen sharing, Picture-in-Picture behaviour, and background playback still require testing on the target Android device.
