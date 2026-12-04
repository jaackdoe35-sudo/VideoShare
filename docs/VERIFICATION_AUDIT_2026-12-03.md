> **Historical report — superseded.** This report records the 2026-12-03 baseline commit only. Its branch-conflict and workflow details are not the current state. Use [the 2026-12-04 audit](VERIFICATION_AUDIT_2026-12-04.md) for the current player implementation, PR state, verification evidence and release gates.

# VideoShare — Fresh Source, Security and Release Audit

**Audit date:** 2026-12-03  
**Repository:** `jaackdoe35-sudo/VideoShare`  
**Branch:** `feature/blank-whatsapp-playback`  
**Reviewed baseline:** `89293601fbf06b213d71f4badfe760a564e5ed3b`  
**PR:** [#5 — Make VideoShare a blank delayed-playback screen for WhatsApp](https://github.com/jaackdoe35-sudo/VideoShare/pull/5) — OPEN, DRAFT, not merged.

## Executive result

The baseline passed its configured CI workflow, including 18 emulator instrumentation tests. The audit did not establish a confirmed exploitable defect in the inspected application paths. One maintenance issue was identified: the app pinned Media3 1.10.0 despite stable 1.11.1 being available. A dependency refresh is staged in the candidate: Media3 1.11.1 and Kotlin Gradle plugin 2.4.21. The candidate requires its own complete CI run before its build/test state can be marked verified.

**Release decision: NOT YET VERIFIED.** Passing emulator tests do not prove operation on Redmi Note 14 4G / HyperOS or during a real WhatsApp call with a receiving participant.

## Evidence examined

- CI run [#493](https://github.com/jaackdoe35-sudo/VideoShare/actions/runs/47095079565), baseline SHA `89293601fbf06b213d71f4badfe760a564e5ed3b`.
- Unit tests, Android lint, debug and instrumentation APK assembly passed.
- Instrumentation: process recovery phase 1 `OK (1 test)`; phase 2 `OK (1 test)`; remaining suite `OK (16 tests)`. Total **18 passing instrumented tests**.
- APK package `com.videoshare.app`; versionName `2.2`, versionCode `22`; compile SDK 36; launcher `MainActivity`.
- APK signature: one signer, APK Signature Scheme v2 verified. CI-computed and independently recomputed SHA-256: `536c71764f27a6ffda77e7a7dffa6e69abe5b9f12d6e05fa72b34bb1ff3181bc`.
- Exact merged APK permission set:
  - `android.permission.FOREGROUND_SERVICE`
  - `android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK`
  - `android.permission.ACCESS_NETWORK_STATE`
  - `android.permission.WAKE_LOCK`
  - `com.videoshare.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`
- Emulator: API 35 / Google APIs / x86_64, software-rendering fallback. It is not a Xiaomi/HyperOS device.

## Source and lifecycle review

Reviewed production Activity and service, handoff/error policies, production and test manifests, document URI acquisition and persistable-grant validation, player surface/black-cover lifecycle, controller disconnect/reconnect path, retry/watchdog handling, service state checkpointing, process-recovery tests, test document provider, CI runner, static verifier, Gradle files, README and device guides.

The reviewed implementation:
- requests `video/*` via `ACTION_OPEN_DOCUMENT`, takes a persistable read grant, verifies the grant and attempts to open the descriptor before accepting selection;
- keeps the selected video paused behind a black cover before handoff, uses a three-second foreground-return delay, seeks to the beginning, loops the item, and reveals video only after the active player reports its first rendered frame;
- persists URI, play state and position, and rejects stale service callbacks whose URI does not match the selected URI;
- uses MediaSessionService and handles controller disconnection, bounded reconnection, first-frame timeout, playback-start timeout and expired URI grants;
- restricts untrusted MediaSession controllers except for exact Media3 media-button and crash-recovery fallback identities.

No confirmed app-source use of WebView, network client code, dynamic code evaluation/loading, runtime shell execution, unsafe object deserialization, MD5/SHA-1, or hard-coded credential literals was found in the reviewed source and test paths. Reflection is used by instrumentation tests to reach private Activity members. Production exception handlers were inspected individually; controller errors route to recovery handling, document grant/descriptor errors are surfaced, and release/cleanup exceptions are best-effort cleanup paths.

The production manifest does not request INTERNET. CI checks an exact merged permission allowlist, so new dependency-injected permissions fail unless deliberately reviewed.

## Findings and residual risks

### 1. Media3 dependency behind stable release — update staged

The baseline used Media3 1.10.0. Android's stable release channel lists Media3 1.11.1 (September 10, 2026). Release notes include an ExoPlayer playback-stall fix, a video-surface hand-back fix after seek/reset, stale-frame handling, and a MediaSession controller-release NPE fix. These changes are relevant to this app's playback and controller lifecycle. The candidate updates all three Media3 modules together to 1.11.1.

Kotlin Gradle plugin 2.4.21 is selected with existing Gradle 8.11.1 and AGP 8.10.1. JetBrains' compatibility table lists KGP 2.4.20–2.4.21 as compatible with Gradle 7.6.3–9.7.0 and AGP 8.5.2–9.3.1, which includes the pinned project versions. No AGP or Gradle upgrade is included.

Sources: [Media3 release notes](https://developer.android.com/jetpack/androidx/releases/media3), [Kotlin Gradle compatibility](https://kotlinlang.org/docs/gradle-configure-project.html), [Kotlin plugin 2.4.21](https://plugins.gradle.org/plugin/org.jetbrains.kotlin.android/2.4.21), [AGP 8.10 release notes](https://developer.android.com/build/releases/agp-8-10-0-release-notes).

**Candidate verification:** pending a fresh full CI run.

### 2. Automatic sticky-service restart not directly exercised

The two-phase CI test prepares playback, then the host force-stops the target app. The second phase reads the persisted URI/grant before manually launching `MainActivity`, after which the Activity binds the service and verifies restoration. This proves persistence across target force-stop and a manual cold relaunch, but not Android automatically restarting a crashed foreground media service without a user/app relaunch.

The implementation has a Media3 crash-recovery fallback in `onGetSession`; that automatic restart path remains **UNVERIFIED by a direct test**. README wording has been corrected to state this limitation.

### 3. Physical device and WhatsApp acceptance not run

Not verified:
- Redmi Note 14 4G exact Android/HyperOS build;
- installed WhatsApp version and actual **Share screen → Share one app → VideoShare** behavior;
- automatic foreground return and measured three-second delay on that device;
- recipient-side video, loop and black-screen behavior on a second device;
- 30-minute and 60-minute sharing sessions;
- Xiaomi battery/autostart/Recents handling;
- actual-device behavior under screen lock, process pressure, task removal and service recovery.

See [DEVICE_ACCEPTANCE_TESTS.md](DEVICE_ACCEPTANCE_TESTS.md) and [XIAOMI_HYPEROS_SETUP.md](XIAOMI_HYPEROS_SETUP.md).

### 4. Debug build only

Run 493 verifies a debug APK signed with the CI debug key. No release variant, production signing key, minified build, Android App Bundle, Play upload, install/update acceptance, or release-channel validation was performed. Release minification is currently disabled.

### 5. PR integration state

GitHub reports PR #5 as `mergeable=false` / `mergeable_state=dirty`, with the feature branch one commit behind `main`. The main-only commit modifies the predecessor `MainActivity.kt`, while the feature branch rewrites that file. Resolve the conflict deliberately before any future merge. PR #5 remains OPEN and DRAFT; no merge was performed.

### 6. CI and supply-chain assurance gaps

- Feature branch is unprotected and has no required status checks.
- Actions use major-version tags (for example `actions/checkout@v4`, `setup-java@v5`, `upload-artifact@v4`) rather than immutable full commit SHAs.
- No dependency SBOM/vulnerability scan or CodeQL workflow is configured in the reviewed workflow.
- No Gradle Wrapper is committed; CI installs Gradle 8.11.1 externally.
- Workflow exercises one API 35 x86_64 emulator profile, not Xiaomi OEM behavior.

These are assurance/reproducibility gaps, not evidence of an exploitable app defect.

## Final gate status

| Area | Status |
|---|---|
| Baseline Run 493 source/static, unit, lint, APK build and instrumentation | **VERIFIED PASS** |
| Baseline APK signature, package, manifest and permission allowlist | **VERIFIED PASS** |
| Baseline APK SHA-256 | **VERIFIED** |
| Media3/Kotlin dependency-refresh candidate | **PENDING CI** |
| Baseline source/lifecycle/security review | **COMPLETED; no confirmed exploitable defect found** |
| Automatic Android sticky-service crash restart | **UNVERIFIED** |
| Redmi Note 14 4G / HyperOS acceptance | **UNVERIFIED** |
| Real WhatsApp sharing and recipient playback | **UNVERIFIED** |
| Release signing / minified release / AAB | **NOT RUN** |
| PR mergeability | **BLOCKED by GitHub dirty/conflict state** |

**Overall: NOT YET VERIFIED.** Do not close or merge PR #5. A new full CI run is required for the dependency-refresh candidate, and physical-device/WhatsApp acceptance remains necessary for the requested live workflow.
