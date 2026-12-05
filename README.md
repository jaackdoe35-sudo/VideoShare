# VideoShare

VideoShare is a minimal Android video player intended to be used as the selected app in WhatsApp's **Share one app** screen-sharing flow.

## Display orientation

The Activity is configured as **portrait-only** in the Android manifest. The device acceptance process does not require rotating the phone.

## Intended workflow

1. Open VideoShare and choose a local video.
2. VideoShare starts a full-screen local preview with no player controls.
3. When VideoShare loses the foreground, it pauses playback and rewinds the selected video to 0:00. The Media3 player and TextureView remain attached; the paused frame is retained for app-window capture rather than replacing the shared window with a black screen.
4. Start or join a WhatsApp video call.
5. In WhatsApp, choose **Share screen → Share one app → VideoShare**.
6. When Android brings VideoShare to the foreground as the selected app, VideoShare resumes the selected video from 0:00.
7. Playback continues full-screen and loops continuously.

**Important Android limitation:** Android does not provide a reliable callback identifying WhatsApp as the app that caused VideoShare to return to the foreground. VideoShare uses the Activity foreground return as the available signal. Returning to VideoShare for another reason while the background-resume flag is armed can also restart playback from 0:00.

To select another video, use Android Back to return to the single **Choose video** action.

## Playback architecture and interruption resistance

- `MainActivity` owns the display surface and the video-selection/handoff flow.
- `PlaybackService` owns ExoPlayer and a Media3 `MediaSession`. Playback is therefore not tied to the Activity instance.
- Media3 promotes the service to a foreground media-playback service while playback is active and supplies the media-session notification.
- When the Activity loses the foreground, it pauses and seeks the selected item to 0:00. It retains the Media3 player, prepared decoder, MediaSession and TextureView output so the selected app's window remains renderable for Android screen capture. On foreground return, the Activity resumes the same item from 0:00. A durable background-resume flag prevents service recovery from starting the video while the Activity is still backgrounded.
- The service records the selected URI, playback position and play state approximately once per second.
- The service includes Media3's sticky-service recovery path for eligible crashes. The CI process-recovery test verifies that the selected URI and persisted read grant survive a target-app force-stop, and that a manually relaunched Activity resumes playback from 0:00. The test harness manually launches the Activity after force-stop; it does **not** independently prove that Android automatically restarts the foreground service after an arbitrary process crash.
- A separate boot-aware, expiring delayed-start policy is covered by unit tests. It is not the normal app-sharing resume path; the current background-resume path does not intentionally wait three seconds.
- The Activity reconnects to the existing media session after recreation rather than creating a second player.
- Movie audio uses `USAGE_MEDIA` with playback capture explicitly allowed. The app applies an initial 20% player-volume cap to reduce excessive speaker output during calls. This is attenuation, not echo cancellation.
- Audio capture is configured as `ALLOW_CAPTURE_BY_ALL` to permit the intended playback-capture path. This is not restricted to WhatsApp: other apps that obtain Android's required capture authorization may also be able to capture this playback audio.

This implementation improves recovery after Activity recreation and a later app relaunch. It cannot prevent every Xiaomi/Android force-stop, explicit Stop action, severe resource-pressure kill, decoder failure, storage removal or OS shutdown. A recovery attempt may cause a short interruption.

## Xiaomi / HyperOS setup

Before a long sharing session, configure VideoShare using the [Xiaomi / HyperOS background settings guide](docs/XIAOMI_HYPEROS_SETUP.md).

## Android and WhatsApp boundaries

- The phone owner starts and manages the WhatsApp call and chooses VideoShare in WhatsApp's app-sharing picker.
- VideoShare does not call WhatsApp, operate WhatsApp's controls, or inspect WhatsApp's private sharing state.
- Android does not expose a reliable callback identifying the app that caused a foreground return. Unrelated foreground returns while a background-resume request is armed can also trigger playback.
- The receiving participant's view must be verified on a second device.
- VideoShare does not bypass Android screen-capture consent or privacy indicators.

## Verification

[GitHub Actions run #692](https://github.com/jaackdoe35-sudo/VideoShare/actions/runs/47483965110) completed successfully on 2026-12-05 for commit `13146e906b9f08a009f524d35078c4ee461ebcf4`. It passed source/manifest verification, `testDebugUnitTest`, `lintDebug`, debug and instrumentation APK builds, API 36 emulator instrumentation, and APK package/manifest/signature verification. The instrumentation run reports two process-recovery tests plus 22 tests in the remaining suite (24 test cases total).

The verified debug APK is package `com.videoshare.app`, versionCode 22, versionName 2.2. APK Signature Scheme v2 verification passed. Extracted APK SHA-256:

```text
5a2372f34cf7e345772a4054706f37d51ff3a42d5a6e0069c371e7266339d5fc
```

This is automated API 36 emulator evidence only. It does not establish Redmi Note 14 4G / HyperOS compatibility, the real WhatsApp **Share one app** flow, recipient-side playback, echo behavior, long-duration stability or automatic sticky-service restart after an arbitrary process crash. Those checks remain in [the device acceptance checklist](docs/DEVICE_ACCEPTANCE_TESTS.md) and are summarized in [the 2026-12-05 audit](docs/VERIFICATION_AUDIT_2026-12-05.md).

The automated source checks run before the APK build:

```bash
python3 scripts/verify_videoshare.py
```

The Android APK is built with JDK 17, Android SDK 36, Build Tools 36.0.0 and Gradle 8.14.4.

## Release status

The implementation remains under review in Draft PR #5. Physical-device and actual WhatsApp sharing acceptance, recipient playback, audio/echo behavior, long-duration stability, automatic sticky-service crash recovery and release-build validation remain outstanding.
