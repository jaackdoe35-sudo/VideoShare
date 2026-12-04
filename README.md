# VideoShare

VideoShare is a minimal Android video player intended to be used as the selected app in WhatsApp's **Share one app** screen-sharing flow.

## Display orientation

VideoShare is locked to **portrait orientation**. Rotating the phone must not switch the app to landscape.

## Intended workflow

1. Open VideoShare and choose a local video.
2. VideoShare starts a full-screen local preview with no player controls.
3. When VideoShare leaves the foreground, it pauses the preview, detaches the video surface and arms a pending handoff behind a completely black cover.
4. Start or join a WhatsApp video call.
5. In WhatsApp, choose **Share screen → Share one app → VideoShare**.
6. WhatsApp brings VideoShare to the foreground. VideoShare waits three seconds, then restarts the selected video from the beginning.
7. The black cover remains visible during the delay and is removed only after Media3 reports that the new first video frame has rendered.
8. Playback continues full-screen and loops continuously.

**Important Android limitation:** Android does not provide a reliable callback identifying WhatsApp as the app that caused VideoShare to return to the foreground. VideoShare uses the foreground return as the handoff signal you requested. An unrelated return to VideoShare while a pending handoff is armed can therefore also start playback after three seconds.

To select another video, use Android Back to return to the single **Choose video** action.

## Playback architecture and interruption resistance

- `MainActivity` owns only the display surface and the video-selection/handoff flow.
- `PlaybackService` owns ExoPlayer and a Media3 `MediaSession`. Playback is therefore not tied to the Activity instance.
- Media3 promotes the service to a foreground media-playback service while playback is active and supplies the media-session notification.
- The current Activity lifecycle pauses playback in `onPause()`, including when the app is backgrounded or dismissed from Recents. The service owns the player, but this implementation does **not** promise continued playback after the Activity leaves the foreground.
- The service records the selected URI, playback position and play state approximately once per second.
- The service includes Media3's sticky-service recovery path for eligible crashes. CI verifies that the selected URI, read grant and boot-aware pending handoff survive a target-app force-stop, and that a fresh Activity launch waits three seconds before restarting the video from the beginning. This does not independently prove Android automatically restarts the foreground service after an arbitrary process crash.
- The Activity reconnects to the existing media session after recreation rather than creating a second player.
- Movie audio uses `USAGE_MEDIA` with playback capture explicitly allowed. The app applies an initial 20% player-volume cap to reduce excessive speaker output during calls. This is attenuation, not echo cancellation; the acoustic result still requires a two-device WhatsApp call test.

This improves resilience against Activity recreation, ordinary service/process interruption and accidental removal from Recents. It cannot prevent every Xiaomi/Android force-stop, explicit Stop action, severe resource-pressure kill, decoder failure, storage removal or OS shutdown. A recovery attempt may cause a short interruption.

## Xiaomi / HyperOS setup

Before a long sharing session, configure VideoShare using [the Xiaomi / HyperOS background settings guide](docs/XIAOMI_HYPEROS_SETUP.md).

## Android and WhatsApp boundaries

- The phone owner starts and manages the WhatsApp call and chooses VideoShare in WhatsApp's app-sharing picker.
- VideoShare does not call WhatsApp, operate WhatsApp's controls, or inspect WhatsApp's private sharing state.
- Android does not expose a reliable callback identifying the app that caused a foreground return. VideoShare uses the foreground return as the three-second playback trigger; unrelated foreground returns while a handoff is pending can also trigger playback.
- The receiving participant's view must be verified on a second device.
- VideoShare does not bypass Android screen-capture consent or privacy indicators.

## Verification

The current branch is under review in Draft PR #5. The latest PR validation, run [#537](https://github.com/jaackdoe35-sudo/VideoShare/actions/runs/47259883725), passed on head commit `2c0dd91a4829bf5b9c2e83b611a7244df3a90e55` on 2026-12-04. It completed the source/manifest verifier, unit tests, Android lint, debug and instrumentation APK builds, the API 35 emulator instrumentation suite (process-recovery phases `OK (1 test)` each and remaining suite `OK (18 tests)`), and APK package/manifest/signature verification. Earlier runs #525–#527 failed on the initial invalid-media test assertion; that test was corrected and the current-head run passed.

This is automated CI evidence only. It does not establish Redmi Note 14 4G / HyperOS compatibility, real WhatsApp screen sharing, recipient-side playback, echo behavior or long-duration stability.

The automated source checks run before the APK build:

```bash
python3 scripts/verify_videoshare.py
```

The Android APK is built with JDK 17, Android SDK 36, Build Tools 36.0.0 and Gradle 8.11.1.

## Release status

The implementation is under review in Draft PR #5. APK compilation, Xiaomi-specific lifecycle behavior, real WhatsApp sharing, remote recipient playback and long-duration stability must pass device testing before release.
