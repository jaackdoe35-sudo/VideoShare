# VideoShare — Verification and source audit

**Audit date:** 2026-12-05  
**Repository:** `jaackdoe35-sudo/VideoShare`  
**Branch:** `feature/blank-whatsapp-playback`  
**Audited source baseline:** `13146e906b9f08a009f524d35078c4ee461ebcf4`  
**PR:** [#5](https://github.com/jaackdoe35-sudo/VideoShare/pull/5) — OPEN / DRAFT / not merged  
**CI evidence:** [run #692](https://github.com/jaackdoe35-sudo/VideoShare/actions/runs/47483965110)

## Result

**Application-code finding:** No confirmed defect was identified in the selected-video playback and Activity foreground/background handoff paths reviewed against the passing API 36 emulator suite.

**Readiness decision:** **NOT YET VERIFIED for physical-device / real WhatsApp acceptance.** The debug APK is a verified CI build candidate and is suitable for the requested handset test, but real Redmi Note 14 / HyperOS behavior and the recipient's view in a WhatsApp call have not been tested. This report does not claim the app is bug-free or release-ready.

## 1. Repository and change control

- Current reviewed source baseline: `13146e906b9f08a009f524d35078c4ee461ebcf4`.
- PR #5 remains OPEN and DRAFT. No merge or release promotion was performed.
- The only code change in that baseline's final commit was the logging tag correction in `PlaybackService.kt`: using the class-owned `LOG_TAG` avoids resolving the private inherited `MediaSessionService.TAG`.
- The final candidate documentation was corrected separately to describe the current runtime behavior rather than older black-standby / delayed-start behavior.

## 2. Full CI verification

Run #692 completed successfully on 2026-12-05 for the audited source baseline.

| Verification | Result |
|---|---|
| Source and manifest verifier | PASS |
| Gradle unit tests | PASS |
| Android lint | PASS |
| Debug app APK assembly | PASS |
| Instrumentation APK assembly | PASS |
| API 36 Android emulator instrumentation | PASS |
| Debug APK package and manifest checks | PASS |
| APK signature verification | PASS |
| Artifact uploads | PASS |

Instrumentation results in the workflow job log:

- Process recovery preparation: `OK (1 test)`.
- Process recovery verification after the harness force-stop: `OK (1 test)`.
- Remaining instrumentation suite: `OK (22 tests)`.
- Total: 24 instrumentation test cases across the three invocations.

The main instrumentation suite included preview and first-frame rendering, system document-picker selection and persistable URI grants, loop playback, background pause/rewind, foreground restart, repeated lifecycle transitions, controller disconnect/reconnect, invalid media and URI recovery, playback watchdogs, audio configuration and system Back behavior.

### Verified APK identity

- Package: `com.videoshare.app`
- Version: `2.2` (`versionCode 22`)
- Compile / target platform configured by the project: Android API 36.
- Debug APK signature: APK Signature Scheme v2 verification passed.
- Extracted APK SHA-256:

```text
5a2372f34cf7e345772a4054706f37d51ff3a42d5a6e0069c371e7266339d5fc
```

This is a debug-signed APK, not a production-signed release artifact.

## 3. Playback lifecycle findings

### Verified from source and emulator instrumentation

1. Video selection uses Android's document picker and requests read plus persistable URI permission. The app checks that the read grant was persisted and that the selected document can be opened before accepting it.
2. The selected local video is played in a full-screen `PlayerView` with player controls disabled and a `TextureView` video surface.
3. When `MainActivity.onPause()` runs, `pausePlaybackForBackground()` persists the background-resume intent, pauses the MediaController and seeks to 0:00.
4. The background path deliberately retains the prepared media item, playback service and PlayerView / TextureView attachment. It does not intentionally detach the surface, set the player to IDLE, or place a black cover over the shared app window.
5. When the Activity returns to `onResume()`, `resumePlaybackAfterBackgroundIfNeeded()` re-prepares if necessary or seeks the selected item to zero, clears the background-resume flag and starts playback.
6. Media3 is configured with `REPEAT_MODE_ONE`; the emulator loop test passed.
7. The cover used for a fresh surface / first-frame transition is removed only after the expected rendered-frame callback; startup and first-frame watchdogs record failure instead of claiming playback succeeded.
8. Controller disconnects have bounded reconnect attempts. URI access errors and playback failures are persisted and surfaced instead of blindly retrying an inaccessible file.
9. The exported MediaSession service applies a controller access policy. Unit tests cover trusted clients and narrowly scoped Media3 fallback identities.
10. Audio is configured for media/movie playback capture, with a 20% player-volume cap and no audio-focus request. This is an initial attenuation policy, not echo cancellation.

### App-sharing signal limitation

Android does not give VideoShare a reliable API callback that says WhatsApp specifically selected it in the **Share one app** flow. The implementation uses the Activity foreground return as the signal to resume. Therefore, another foreground return while the background-resume intent remains armed can also resume playback. This platform limitation is documented in the README.

### Delayed-start distinction

A separate boot-aware, expiring delayed-start policy remains in the code and has unit-test coverage. It is not the normal `KEY_RESUME_AFTER_BACKGROUND` app-sharing path. The current app-sharing path resumes on Activity foreground return; it does not intentionally wait three seconds. Older PR and device-test wording that described a black standby screen and fixed three-second delay was stale and has been corrected.

## 4. Source and configuration review scope

Reviewed the 37-entry Git tree at the audited baseline, with detailed source review of:

- `MainActivity.kt` and its Activity lifecycle, controller, surface, URI picker, state persistence, recovery and error handling.
- `PlaybackService.kt`, its ExoPlayer/MediaSession ownership, persistence, access policy and lifecycle enforcement.
- `HandoffPolicy.kt`, `PlaybackAudioPolicy.kt` and `DocumentProjection.java`.
- All unit-test classes and Android instrumentation test classes, including the process-recovery tests, UiAutomator document picker helper and Java test DocumentsProvider.
- Production and instrumentation manifests, Gradle configuration, player layout and app resources.
- The GitHub Actions workflow, emulator shell runner and static source/manifest verifier.
- README, device acceptance instructions, HyperOS setup notes and prior audit/fix-journal context.

The production app source reviewed here does not request Internet permission. The CI APK verification checks an exact merged permission allowlist. The test harness uses `adb shell` for installation and instrumentation; that is CI test tooling, not a runtime shell feature in the installed app.

No production source change was justified by the current successful emulator results. The confirmed issue in this audit cycle was documentation drift: device instructions and the PR description still described a black standby surface, surface detachment and a fixed three-second handoff delay, contrary to the implementation and passing tests. Those instructions are corrected in the accompanying documentation update.

## 5. What the emulator tests do not prove

The lifecycle tests use `ActivityScenario` to move the Activity between STARTED and RESUMED states. They verify application behavior under those lifecycle transitions, but they do not launch WhatsApp's actual **Share screen → Share one app** picker or observe Android's real screen-capture pipeline.

The process-recovery harness runs a two-phase test: it backgrounds the selected video, closes the first test Activity, force-stops the target app package from the CI host, and then manually launches a new Activity for the second phase. That verifies durable URI/grant/resume-state recovery across the tested sequence. It does **not** directly prove Android independently restarts a crashed foreground media service by its sticky-service mechanism.

The emulator is a hosted Android API 36 / x86_64 environment, not a Xiaomi device.

## 6. Remaining acceptance gates

| Area | Status |
|---|---|
| Source/manifest verification, unit tests and lint on run #692 | VERIFIED PASS |
| Debug and instrumentation APK build | VERIFIED PASS |
| API 36 emulator instrumentation (24 test cases) | VERIFIED PASS |
| APK package, manifest and v2 signature verification | VERIFIED PASS |
| Redmi Note 14 4G / installed HyperOS build | NOT TESTED |
| Real WhatsApp Share screen → Share one app workflow | NOT TESTED |
| Second-device recipient video and audio | NOT TESTED |
| Physical-device crop/rendering and retained capture surface | NOT TESTED |
| Speaker echo/acoustic behavior during a real call | NOT TESTED |
| 30-minute / 60-minute sharing stability | NOT TESTED |
| Automatic sticky-service restart after an actual process crash, without manually reopening the app | NOT VERIFIED |
| Signed/minified release APK or Android App Bundle | NOT RUN |
| Install/update and release-channel acceptance | NOT RUN |

The next acceptance run must use the actual Redmi Note 14 4G and a second WhatsApp participant/device. Follow [DEVICE_ACCEPTANCE_TESTS.md](DEVICE_ACCEPTANCE_TESTS.md) and record the model, HyperOS build, WhatsApp version, APK version, date and observable results. Until then the correct status is **NOT YET VERIFIED**, even though CI is green.
