# VideoShare 2.1

VideoShare is a completed native Android video-presentation application developed for a school. Teachers used it to share recorded lessons with students during teaching sessions while preserving the videos' original visual quality.

The application is designed to play selected recorded videos full-screen on the Android device so that a teacher can share the VideoShare app through the screen-sharing feature of a calling or teaching application. It does not need to re-encode or recompress the source video for presentation.

## Real-world use

- Developed for a school and used by teachers as part of lesson delivery.
- Teachers selected recorded educational videos and presented them to students through screen sharing.
- The presentation workflow was intended to retain the source video's quality rather than degrade it through unnecessary conversion or compression.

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

1. Open VideoShare and choose one or more recorded lessons.
2. Tap Present to start full-screen playback.
3. Start screen or app sharing from the teaching/calling application and select VideoShare when that application and device support app sharing.
4. Use End preview to return to the VideoShare controls.

VideoShare does not control or modify WhatsApp or another calling/teaching application. Screen-sharing availability and app-selection behavior depend on the Android version, device, and calling application. The app does not bypass Android screen-capture consent or privacy indicators.

## Build

The Android project uses JDK 17, Gradle 8.11.1, Android SDK 36, and Android Build Tools 36.0.0.

The GitHub Actions workflow runs unit-test and Android lint tasks, builds the debug APK, checks the APK signature and package metadata, and uploads the APK as a workflow artifact.

## Project configuration

- Application ID: com.videoshare.app
- Minimum Android SDK: 26
- Target Android SDK: 35
- Compile SDK: 36
- Version: 2.1 (version code 21)
