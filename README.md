# VideoShare

VideoShare is a minimal Android video player intended to be used as the selected app in WhatsApp's **Share one app** screen-sharing flow.

## Display orientation

The Activity is configured as **portrait-only** in the Android manifest. The device acceptance process does not require rotating the phone.

## Intended workflow

1. Open VideoShare and choose a local video.
2. VideoShare starts a full-screen local preview with no player controls.
3. When VideoShare leaves the foreground, it stops the preview, releases loaded decoder resources, detaches the video surface and arms a pending handoff behind a completely black cover.
4. Start or join a WhatsApp video call.
5. In WhatsApp, choose **Share screen → Share one app → VideoShare**.
6. WhatsApp brings VideoShare to the foreground. VideoShare waits three seconds, then restarts the selected video from the beginning.
7. The black cover remains visible during the delay and is removed only after Media3 reports that the new first video frame has rendered.
8. Playback continues full-screen and loops continuously.

**Important Android limitation:** Android does not provide a reliable callback identifying WhatsApp as the app that caused VideoShare to return to the foreground. VideoShare uses the foreground return as the handoff signal. An unrelated return to VideoShare while a pending handoff is armed can therefore also start playback after three seconds.

To select another video, use Android Back to return to the single **Choose video** action.

## Playback architecture and interruption resistance

- `MainActivity` owns the display surface and the video-selection/handoff flow.
- `PlaybackService` owns ExoPlayer and a Media3 `MediaSession`. Playback is therefore not tied to the Activity instance.
- Media3 promotes the service to a foreground media-playback service while playback is active and supplies the media-session notification.
- The Activity calls `stop()` on the player in `onPause()`, including when the app is backgrounded or dismissed from Recents. Media3 releases loaded playback/decoder resources while retaining the playlist; the foreground handoff explicitly calls `prepare()` again before starting playback. The service owns the player, but this implementation does **not** promise continued playback after the Activity leaves the foreground.
- The service records the selected URI, playback position and play state approximately once per second.
- The service includes Media3's sticky-service recovery path for eligible crashes. CI verifies that the selected URI, read grant and boot-aware pending handoff survive a target-app force-stop, and that a fresh Activity launch waits three seconds before restarting the video from the beginning. This does not independently prove Android automatically restarts the foreground service after an arbitrary process crash.
- The Activity reconnects to the existing media session after recreation rather than creating a second player.
- Movie audio uses `USAGE_MEDIA` with playback capture explicitly allowed. The app applies an initial 20% player-volume cap to reduce excessive speaker output during calls. This is attenuation, not echo cancellation.
- Audio capture is configured as `ALLOW_CAPTURE_BY_ALL` to permit the intended playback-capture path. This is not restricted to WhatsApp: other apps that obtain Android's required capture authorization may also be able to capture this playback audio.

This implementation improves recovery after Activity recreation and a later app relaunch. It cannot prevent every Xiaomi/Android force-stop, explicit Stop action, severe resource-pressure kill, decoder failure, storage removal or OS shutdown. A recovery attempt may cause a short interruption.

## Xiaomi / HyperOS setup

Before a long sharing session, configure VideoShare using the [Xiaomi / HyperOS background settings guide](docs/XIAOMI_HYPEROS_SETUP.md).

## Android and WhatsApp boundaries

- The phone owner starts and manages the WhatsApp call and chooses VideoShare in WhatsApp's app-sharing picker.
- VideoShare does not call WhatsApp, operate WhatsApp's controls, or inspect WhatsApp's private sharing state.
- Android does not expose a reliable callback identifying the app that caused a foreground return. Unrelated foreground returns while a handoff is pending can also trigger playback.
- The receiving participant's view must be verified on a second device.
- VideoShare does not bypass Android screen-capture consent or privacy indicators.

## Verification

The latest completed full validation before the decoder-lifecycle repair is [run #47325611230](https://github.com/jaackdoe35-sudo/VideoShare/actions/runs/47325611230), on commit `eae3ee31a4f88c705a1891bd00d8506ac8b2a6e6` (2026-12-04). It passed source/manifest checks, unit tests, lint, APK builds, API 35 emulator instrumentation and APK verification. The API 36 run [#47340089905](https://github.com/jaackdoe35-sudo/VideoShare/actions/runs/47340089905) then exposed a process-recovery failure associated with codec errors after the Activity was backgrounded. A targeted stop/re-prepare fix and regression assertions are now in commit `e6c3dce09800396384a8a7214fd7aeafd3c6c294`; its fresh CI run is pending. Do not treat the older passing run as verification of this repair.

This is automated CI evidence only. It does not establish Redmi Note 14 4G / HyperOS compatibility, real WhatsApp screen sharing, recipient-side playback, echo behavior or long-duration stability. The detailed review and outstanding gates are recorded in [the 2026-12-04 audit](docs/VERIFICATION_AUDIT_2026-12-04.md).

The automated source checks run before the APK build:

```bash
python3 scripts/verify_videoshare.py
```

The Android APK is built with JDK 17, Android SDK 36, Build Tools 36.0.0 and Gradle 8.14.4.

## Release status

The implementation remains under review in Draft PR #5. Xiaomi-specific lifecycle behavior, real WhatsApp sharing, remote recipient playback, audio/echo behavior, long-duration stability and release-build validation remain outstanding.
