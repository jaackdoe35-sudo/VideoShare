# VideoShare 2.1

VideoShare is a local Android video player designed to present selected videos full-screen while a user uses Android's own screen-sharing feature.

## Features

- Select one or multiple videos through Android's document picker.
- Keep document access across restarts when the selected document provider grants persistable read access.
- Maintain a local library of videos with persistent access.
- Play a selected playlist with repeat and shuffle controls.
- Mute or unmute the video's audio.
- Choose fit, stretch, or crop display modes.
- Use an optional call-style overlay that is clearly marked as a local preview.
- Keep the display awake only while presentation is active.
- Apply an optional reduced-screen-brightness mode during presentation.

## Use

1. Open VideoShare and choose one or more videos.
2. Tap Present to start full-screen playback.
3. Start screen or app sharing from the calling application and select VideoShare when that application and device support app sharing.
4. Use End preview to return to the VideoShare controls.

VideoShare does not control or modify WhatsApp or another calling application. Screen-sharing availability and app-selection behavior depend on the Android version, device, and calling application. The app does not bypass Android screen-capture consent or privacy indicators.

## Build

The Android project uses JDK 17, Gradle 8.11.1, Android SDK 36, and Android Build Tools 36.0.0.

The GitHub Actions workflow runs unit-test and Android lint tasks, builds the debug APK, checks the APK signature and package metadata, and uploads the APK as a workflow artifact.

## Project configuration

- Application ID: com.videoshare.app
- Minimum Android SDK: 26
- Target Android SDK: 35
- Compile SDK: 36
- Version: 2.1 (version code 21)
