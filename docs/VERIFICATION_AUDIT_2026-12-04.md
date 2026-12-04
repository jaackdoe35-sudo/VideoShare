# VideoShare — Source-code, lifecycle and security audit

**Audit date:** 2026-12-04  
**Repository:** `jaackdoe35-sudo/VideoShare`  
**Branch:** `feature/blank-whatsapp-playback`  
**Reviewed application-code and test commit:** `eae3ee31a4f88c705a1891bd00d8506ac8b2a6e6`  
**Documentation snapshot:** `8a103e49dfb0167a35899d8ffcd42fa83d9fc5b3`  
**PR:** [#5 — Make VideoShare a blank delayed-playback screen for WhatsApp](https://github.com/jaackdoe35-sudo/VideoShare/pull/5) — OPEN, DRAFT, not merged.

## Executive result

The player implementation, its test harness, manifests, Gradle configuration, CI workflow, static verifier, resources and user-facing documentation were reviewed. The current commit passed its complete configured CI workflow. **No confirmed defect in the selected-video playback and foreground-handoff path was established by this review.** That is not proof that the app is bug-free or release-ready.

**Release decision: NOT READY.** Physical Redmi Note 14 4G / HyperOS tests, actual WhatsApp one-app sharing, second-device recipient checks, long-duration tests, direct automatic sticky-service restart verification and a release build remain outstanding.

## 1. Repository and PR identity

- Reviewed application/test commit: `eae3ee31a4f88c705a1891bd00d8506ac8b2a6e6`; documentation snapshot: `8a103e49dfb0167a35899d8ffcd42fa83d9fc5b3`.
- Current comparison: 307 commits ahead and zero behind `main` at the previously inspected snapshot.
- Base `main`: `ceaa7b5625b6eab76732829c8b20311307dbbbe1`.
- PR #5: OPEN / DRAFT / not merged.
- PR changed-file summary: 86 paths — 27 added, 6 modified, 53 removed.
- Current branch tree: 37 tracked files.

The review covered the current Activity, playback service, handoff and audio policies, production and instrumentation manifests, unit and instrumentation test classes, test DocumentsProvider and picker harness, Gradle settings, CI workflow and scripts, resources, README, device guide and audit notes. The removed legacy application entry points and AI Studio/backend/workflow files were inspected to understand the scope of the deletions.

## 2. CI evidence on the reviewed code

[GitHub Actions run #47325611230](https://github.com/jaackdoe35-sudo/VideoShare/actions/runs/47325611230) completed **success** on application/test commit `eae3ee31a4f88c705a1891bd00d8506ac8b2a6e6`. It includes the corrected DocumentsUI drawer helper and the process-recovery test's lifecycle-timer wait.

Verified steps:
- VideoShare source and manifest verifier passed.
- Unit tests and Android lint passed.
- Debug app and instrumentation APK builds passed.
- API 35 Google APIs / x86_64 emulator instrumentation passed:
  - process-recovery preparation: `OK (1 test)`;
  - post-force-stop verification: `OK (1 test)`;
  - remaining instrumentation suite: `OK (18 tests)`.
- Debug APK package, manifest and signature verification passed.
- APK package: `com.videoshare.app`; versionCode 22; versionName 2.2; compile SDK 36; target SDK 35.
- APK Signature Scheme v2 verified; one signer.
- Verified debug APK artifact: ID `15835029749` in run #47325611230.
- Emulator reports artifact: ID `15835529327` in run #47325611230.
- APK artifact ZIP SHA-256 independently recomputed: `80619377e5dc5998373ecced4d511721fd9c485778b11ea03a8adb504e389fb6`.
- Extracted APK SHA-256, matching the CI checksum file: `173ccde0112b793ee926ead2f43149037738b93f803cb9016a252f8141859fd8`.

The emulator used a software-rendering fallback. It is not a Redmi Note 14 4G / HyperOS device. The CI result therefore does not establish device-specific behavior.

### Build warnings

The successful run emitted maintenance warnings:
- Kotlin Gradle Plugin reported Gradle 8.11.1 as deprecated for future plugin support.
- `MainActivity.onBackPressed()` is deprecated.
- GitHub Actions reported Node.js 20 deprecation for some major-tagged actions, which were run under Node.js 24.

These warnings did not fail the build. They should be resolved in a separate verified maintenance change; this audit did not change the build toolchain or Actions versions.


### Follow-up CI failure and verified harness correction

Run [#47319630570](https://github.com/jaackdoe35-sudo/VideoShare/actions/runs/47319630570) failed one of the 18 remaining instrumentation tests: `systemDocumentPickerGrantsPersistableReadAccessAndPreparesVideo`. The captured UiAutomator hierarchy showed the test provider root had loaded and the fixture was present in the directory grid, but the DocumentsUI roots drawer remained open over the directory. The test tapped a row that was visually present but obstructed by the drawer. This was a test-harness navigation failure; the run did not establish a production document-picker defect.

The test helper was corrected to detect the still-open roots drawer after provider selection, close it with Back, and verify the drawer is gone before tapping the fixture. The fix is in `TestDocumentsPicker.kt` commit `280353a4eaa1a3e94e29d49dff54d41c4ac1b5ad`.

Run [#47321993532](https://github.com/jaackdoe35-sudo/VideoShare/actions/runs/47321993532) passed the corrected picker helper. A later run [#47323400632](https://github.com/jaackdoe35-sudo/VideoShare/actions/runs/47323400632) exposed a second test-only race: `ActivityScenario.launch()` returned before the resumed Activity's `handoffResumeElapsedMs` had been observed. The test sampled the field once and failed. The test was corrected in commit `eae3ee31a4f88c705a1891bd00d8506ac8b2a6e6` to wait up to five seconds for the lifecycle-owned value, while preserving the early-start and playback assertions.

The latest completed full run [#47325611230](https://github.com/jaackdoe35-sudo/VideoShare/actions/runs/47325611230) passed on that corrected application/test commit: source checks, unit tests, lint, app/instrumentation builds, process-recovery preparation `OK (1 test)`, recovery verification `OK (1 test)`, remaining instrumentation `OK (18 tests)`, APK verification and artifact uploads. Raw test reports were downloaded and inspected; the three JUnit summaries match the workflow log. APK ZIP and extracted APK hashes were independently recomputed and matched the uploaded checksum. The latest journal-only commit records the verified correction. A fresh run on that documentation-only journal commit is still required before calling the exact current HEAD fully CI-verified.

## 3. Playback and lifecycle review

The reviewed implementation has the following behavior, confirmed by code and passing emulator tests where noted:

- The manifest exposes `MainActivity` as the launcher Activity, locks it to portrait and declares `PlaybackService` as a media-playback foreground service.
- Video selection uses `ACTION_OPEN_DOCUMENT`, requests read and persistable URI grants, verifies the persisted read permission and attempts to open the file descriptor before accepting the selection.
- The Activity displays a single **Choose video** action before selection. Player controls are disabled.
- The selected video previews while VideoShare is foregrounded. On Activity pause, the implementation pauses the controller when connected, detaches the player surface, shows the black cover and stores a pending handoff.
- On a fresh foreground return, the app waits three seconds, seeks to zero and starts the selected item. The player is configured to repeat one item.
- The black cover remains until Media3 reports a first rendered frame. Playback-start and first-frame watchdogs convert stalled startup/rendering into an error state rather than indefinite false success.
- The service persists the selected URI, current position and actual playing state. It compares the current media URI with the saved selection to prevent old player callbacks overwriting a newer selection.
- The Activity has bounded controller reconnection and handles controller disconnection, expired URI grants and playback failures.
- Portrait orientation is asserted by an instrumentation test through the Activity's requested orientation. Physical rotation testing is not part of acceptance.

### MediaSession access policy

The exported MediaSessionService rejects ordinary untrusted controller connections and permits trusted controllers plus narrowly identified Media3 media-button and crash-recovery fallback cases. Unit tests cover these policy branches. A separate adversarial cross-app binder test was not run.

### Audio-capture policy

The service uses `USAGE_MEDIA`, movie content type, a 20% ExoPlayer volume cap and `ALLOW_CAPTURE_BY_ALL`; the manifest also opts into playback capture. This supports the intended audio-capture path but is not WhatsApp-specific: another app that obtains Android's required capture authorization may also capture this playback audio. The 20% setting is attenuation, not echo cancellation. Two-device call testing is still required.

## 4. Static source and security review

The production manifest does not declare `INTERNET`; video selection relies on user-granted URI access rather than broad storage permissions. CI enforces an exact merged-permission allowlist.

The reviewed application and test source did not reveal use of dynamic evaluation, runtime code loading, WebView HTML injection, unsafe deserialization, weak MD5/SHA-1 hashes, hard-coded credential literals or application-side shell execution. The emulator CI script intentionally invokes `adb shell` to install, force-stop and instrument the test app; that is confined to the test harness, not the installed app's runtime path.

Defensive broad exception handling exists around binder/controller operations, URI permission acquisition, file opening and best-effort cleanup. These catches merit ongoing review because they can conceal provider-specific failures, but no confirmed playback-path defect was established from them.

One low-priority maintainability item remains: `DocumentProjection.java` is tested by `DocumentProjectionTest.java`, but no current production code calls that helper. Its test is isolated and does not exercise a live production document-provider path.

## 5. PR scope consequence

This PR removes the old `FrontendActivity` launcher, the registered `StudioActivity`, and the legacy AI Studio server/backend and associated workflows. The old manifest declared FrontendActivity as launcher and StudioActivity as an internal Activity; the current manifest installs the player-only Activity and PlaybackService.

This is a significant product-scope reduction: Voice Studio and Motion Studio functionality no longer ships in this branch. It is consistent with the current player-only README and PR title, but remains a material loss of previous app functionality. Do not merge this PR on the assumption that the old AI Studio features remain available.

## 6. Unverified release gates

| Area | Status |
|---|---|
| Current source/manifest checks, unit tests and Android lint | **VERIFIED PASS** |
| Debug and instrumentation APK assembly | **VERIFIED PASS** |
| API 35 emulator instrumentation (20 tests across three invocations) | **VERIFIED PASS** |
| Debug APK package and v2 signature verification | **VERIFIED PASS** |
| Redmi Note 14 4G / installed HyperOS build | **NOT TESTED** |
| Real WhatsApp Share screen → Share one app flow | **NOT TESTED** |
| Second-device recipient video and audio | **NOT TESTED** |
| Full-screen crop/rendering on the physical phone | **NOT TESTED** |
| Speaker echo/acoustic behavior during a real call | **NOT TESTED** |
| 30-minute / 60-minute stability | **NOT TESTED** |
| Automatic Android sticky-service restart after an actual service crash, without manually reopening the app | **NOT VERIFIED** |
| Signed/minified release APK or Android App Bundle | **NOT RUN** |
| Install/update and release-channel acceptance | **NOT RUN** |

The two-phase CI recovery test force-stops the target package and then manually launches MainActivity from the instrumentation test. It verifies persisted URI/grant/pending-state recovery across that sequence. It does **not** directly prove Android independently restarts the foreground media service after an arbitrary process crash.

## 7. CI and supply-chain assurance gaps

- No Gradle Wrapper is committed; CI installs Gradle 8.11.1 externally.
- The workflow uses major-version GitHub Action tags rather than immutable commit-SHA pins.
- No dependency SBOM, dependency vulnerability scan or CodeQL workflow is configured in the current player workflow.
- Only a debug APK is built; release minification is disabled and no production signing configuration is verified.
- One emulator profile is used; Xiaomi OEM behavior is outside this CI environment.

These are reproducibility and assurance gaps, not confirmed exploitable application defects.

## Exact latest documentation HEAD

The later documentation-only commits update the README and audit records. PR run [#47328310258](https://github.com/jaackdoe35-sudo/VideoShare/actions/runs/47328310258) was still reported as in progress at the last status check, with the unit-test/lint step active and no completed final result available. Thus the latest **application/test code** has a complete passing run, but the exact latest documentation HEAD is not yet fully CI-verified.

## Final assessment

**Source review:** completed for the current player branch's application code, tests, build/workflow configuration, resources and relevant documentation.

**Confirmed player-code defects:** none established during this review. One test-harness picker-navigation defect was confirmed and corrected; the full CI rerun passed on the corrected application/test code.

**Release readiness:** **NOT READY** until the device and WhatsApp acceptance gates, automatic service-restart behavior and release-build gates are verified.

PR #5 remains OPEN and DRAFT. No merge was performed.

## 8. Follow-up: API 36 process-recovery failure and decoder lifecycle repair

The audit snapshot above predates the API 36 regression and must not be treated as the current verification result.

- Run [#47340089905](https://github.com/jaackdoe35-sudo/VideoShare/actions/runs/47340089905) failed `PlaybackProcessDeathRecoveryTest.verifyPendingHandoffAfterExternalProcessDeath` at the foreground-handoff timer assertion.
- The attached emulator log shows the app was frozen while a MediaCodec H.264 decoder was active. Binder calls then failed against the frozen process, Media3 emitted a video codec error, and the persisted error state prevented the next foreground handoff. The trace establishes this sequence on the API 36 emulator; it does not prove the same failure occurs on a Redmi device.
- The production Activity previously called `pause()` in `onPause()`, leaving loaded media/decoder resources allocated while the process was backgrounded.
- Commit [e6c3dce](https://github.com/jaackdoe35-sudo/VideoShare/commit/e6c3dce09800396384a8a7214fd7aeafd3c6c294) changes the background transition to call Media3 `stop()`, retaining the playlist while releasing loaded playback resources. The delayed foreground handoff now calls `prepare()` when the controller is in `Player.STATE_IDLE`, before seeking and starting playback.
- Instrumentation now asserts that backgrounding moves the player to `STATE_IDLE`, retains the one selected media item, leaves the handoff pending, does not persist a playback error, and successfully starts after foreground return. The two-phase process-death test includes the same resource-release assertions.
- The workflow's Gradle version was raised to 8.14.4 and GitHub Actions dependencies were pinned to immutable commit SHAs. This is a maintenance/supply-chain improvement, not evidence that the app's security posture is otherwise complete.

**Verification status of the repair:** CI is pending for commit `e6c3dce09800396384a8a7214fd7aeafd3c6c294`. No successful build or emulator result for this commit is claimed here. The local execution environment does not have Gradle or an Android SDK installed, so no local Android compilation or emulator run was possible.

The current branch is not release-ready until the new CI run passes and the physical-device / WhatsApp acceptance tests are completed. PR #5 must remain OPEN and DRAFT.
### Current branch configuration after the decoder-lifecycle repair

The current app module declares `targetSdk = 36`, `compileSdk = 36`, `versionCode = 22`, and `versionName = 2.2`. The API 35 package metadata recorded earlier in this historical audit belongs to the older verified APK and must not be used to describe the current source tree. The current CI toolchain is Gradle 8.14.4; the earlier Gradle 8.11.1 references above describe the previous workflow.

The current README and device-acceptance procedure now describe the `onPause()` transition as a player stop/resource release rather than a pause. The repaired code has not yet completed CI, so these source/configuration facts do not imply a successful build.