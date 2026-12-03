# VideoShare — Evidence-Driven Verification Playbook

**Purpose:** Use this procedure to diagnose, fix, and verify VideoShare without speculative edits or treating a successful build as proof that the app works.

**Applies to:** `feature/blank-whatsapp-playback`, PR #5, and the current VideoShare verification effort.

## Operating rules

- Preserve PR #5 as **OPEN and DRAFT**. Never merge or close it without explicit authorization.
- Do not add features or perform unrelated refactoring while baseline verification is unresolved.
- Do not make speculative changes. Every code change must address a demonstrated root cause.
- Never claim a test, emulator run, device test, deployment, or fix succeeded without corresponding evidence.
- Distinguish **VERIFIED**, **UNVERIFIED**, and **UNKNOWN** in reports.
- Do not suppress tests, assertions, exceptions, lint findings, or CI gates to obtain a green result.
- Keep the fix journal append-only at `.agent/fix-journal.md`.
- If local emulator access is unavailable, say so. CI emulator execution is not independent local reproduction.

## The 10-step execution sequence

### 1. Preserve and inspect the current baseline
- Confirm the repository, working branch, current commit SHA, PR #5 state, and draft status.
- Record the current workflow runs and their exact commit SHAs.
- Inspect the working tree / branch state before modifying anything.
- Preserve all existing work and project data.

**Gate:** Baseline identity and PR state are recorded; no changes have been made.

### 2. Retrieve complete diagnostics for the failing workflow
- Retrieve the complete instrumentation test report, failing test name, stack trace, emulator logcat, and relevant UI hierarchy dumps.
- Download and inspect workflow artifacts where logs are incomplete.
- Identify the exact test method, assertion, and execution stage that failed.
- Do not infer the cause from a red workflow summary alone.

**Gate:** The failure is localized to a specific assertion or execution stage, with supporting evidence.

### 3. Inspect the failing test and application execution path
- Trace the test from setup through the failing action and expected state.
- Inspect the corresponding application components, Android services, providers, lifecycle callbacks, and permissions.
- Classify the failure as application code, test code, Android platform/UI behaviour, emulator configuration, or CI configuration.
- Check whether the failure is a symptom of an earlier failure.

**Gate:** The relevant execution path and plausible fault boundary are documented.

### 4. Reproduce and isolate the failure
- Reproduce the failure using the same Android API level, emulator image, screen configuration, provider setup, and test inputs wherever possible.
- Prefer a targeted reproducer before running the entire suite.
- Separate system-picker navigation from playback logic so a picker failure does not masquerade as a playback failure.
- If no local emulator is available, use CI artifacts and a controlled rerun; explicitly mark independent local reproduction as unavailable.

**Gate:** Reproduction is deterministic, or the limitation and available evidence are explicitly recorded. Do not claim reproduction if it did not occur.

### 5. Implement one evidence-supported, minimal fix
- State the root cause in one sentence before editing.
- Make the smallest change that directly addresses that cause.
- Avoid unrelated cleanup, broad exception handling, arbitrary waits, retries that mask deterministic defects, or weakened assertions.
- Preserve intended product behaviour and existing safety boundaries.

**Gate:** The diff is limited to the demonstrated cause and does not weaken verification.

### 6. Add regression coverage
- Add or improve a test that fails for the original defect and passes with the correction.
- Assert the observable expected state, not merely that an action was attempted.
- Keep test helpers honest: a helper must not report success before the expected state is observed.
- Ensure the regression test would detect recurrence of the same defect.

**Gate:** A specific regression test covers the original failure.

### 7. Run the complete verification sequence
Run the applicable checks in this order:
1. Targeted regression test.
2. Relevant unit tests.
3. Full unit-test suite.
4. Android lint and static/source verification.
5. Debug APK build.
6. Instrumentation APK build.
7. Full instrumentation suite on the configured emulator.
8. APK permission/signature and other workflow verification.
9. Review all workflow artifacts and test reports.

Record exact commands, workflow URLs/run IDs, commit SHAs, and outcomes. A successful build does not substitute for passing instrumentation or end-to-end tests.

**Gate:** All required checks pass, or every remaining failure is explicitly tracked as unresolved. Do not declare the gate passed on partial evidence.

### 8. Inspect remaining failures and repeat the evidence loop
- Review every failed, skipped, or inconclusive check.
- Determine whether it is a new root cause or a recurrence of an existing one.
- Repeat steps 2–7 for each distinct failure.
- After three distinct unsuccessful attempts on the same root cause, stop and escalate with the evidence and attempted fixes rather than making further speculative changes.

**Gate:** No unexplained failures remain hidden behind an overall workflow status.

### 9. Perform a fresh full audit after the suite passes
- Re-audit the source code, Android manifest, permissions, services, lifecycle handling, URI persistence, playback state, and process-death recovery.
- Run the complete test suite again from the final candidate commit.
- Review the diff for accidental scope changes and weakened tests.
- Perform real-device acceptance testing on the target device and relevant WhatsApp workflow when physical-device access is available.
- Record device model, Android/HyperOS version, app versions, test steps, and observed results. If device testing is not performed, leave it marked unverified.

**Gate:** The final candidate has fresh, complete evidence; outstanding device-only checks are clearly identified.

### 10. Produce an evidence-backed readiness report
Report:
- Exact repository, branch, commit SHA, and PR state.
- Checks passed, failed, skipped, or not run, with evidence links.
- Defects fixed and regression tests added.
- Files changed.
- Remaining risks, unverified device behaviour, and external blockers.
- Whether the app is **READY**, **NOT READY**, or **NOT YET VERIFIED**, with the acceptance criteria supporting that conclusion.

Never describe the app as bug-free. Readiness means the defined acceptance criteria passed with recorded evidence, not that all possible defects have been disproven.

## Required per-fix journal record

Append one entry to `.agent/fix-journal.md` for each investigated issue. Do not rewrite prior entries.

```text
[UTC timestamp] FILE:LINE | FAILURE: one line | ROOT CAUSE: one line | FIX: what changed | VERIFIED: exact repro + test command/workflow + result | STATUS: FIXED | SYMPTOM-ONLY | ESCALATED | LEAD
```

Use **FIXED** only when the regression and required surrounding checks pass. Use **LEAD** while evidence or verification is pending. Use **ESCALATED** when a defined escalation condition is met. Use **SYMPTOM-ONLY** only when the underlying cause remains unresolved.

## Current starting point — 2026-12-03 fresh audit

**Baseline identity:** repository `jaackdoe35-sudo/VideoShare`; branch `feature/blank-whatsapp-playback`; baseline commit `89293601fbf06b213d71f4badfe760a564e5ed3b`; PR #5 **OPEN / DRAFT / NOT MERGED**. GitHub reports PR #5 `mergeable=false` / `mergeable_state=dirty`; the feature branch is one commit behind main. Do not merge. The main-only commit modifies the predecessor version of `MainActivity.kt`, which the feature branch substantially rewrites. Resolve the conflict deliberately before any future merge.

**Run 493:** [workflow run](https://github.com/jaackdoe35-sudo/VideoShare/actions/runs/47095079565), commit `89293601fbf06b213d71f4badfe760a564e5ed3b`, completed successfully. Source/manifest verifier, `testDebugUnitTest`, `lintDebug`, `assembleDebug`, `assembleDebugAndroidTest`, all instrumentation tests and APK package/manifest/signature checks passed. Instrumentation summaries: process-recovery preparation `OK (1 test)`, process-recovery verification `OK (1 test)`, remaining suite `OK (16 tests)` — 18 tests total. APK package `com.videoshare.app`, version 2.2 / versionCode 22; APK Signature Scheme v2 verified; SHA-256 `536c71764f27a6ffda77e7a7dffa6e69abe5b9f12d6e05fa72b34bb1ff3181bc`. Both workflow artifacts uploaded.

**Fresh audit observations on the baseline:**
- Reviewed Activity, playback service, handoff/error policies, both manifests, test document provider, all unit/instrumentation tests, CI runner, static verifier, Gradle files, README and device acceptance guides.
- No confirmed exploitable defect established in the reviewed app paths. Production manifest declares foreground media playback permissions and does not request INTERNET. CI checks an exact merged permission allowlist.
- Exported MediaSessionService applies trusted-controller / exact Media3 fallback access policy, with unit tests. URI selection uses ACTION_OPEN_DOCUMENT, persistable read grant, permission verification and descriptor-open validation.
- Playback uses paused standby behind black cover, three-second foreground-return handoff, seek-to-zero, repeat-one, first-rendered-frame cover removal, playback/start watchdogs, persisted URI/position/state, stale callback guards and bounded controller reconnection.
- Static pattern review found no WebView, dynamic code execution/loading, runtime shell execution, unsafe deserialization, MD5/SHA-1, hard-coded credential literals or TODO/FIXME/HACK markers in reviewed source/test files. Reflection is limited to instrumentation tests. Production exception handlers were inspected; controller errors route to recovery, file access errors are surfaced, and release/cleanup catches are best-effort cleanup.
- The two-phase process-death test host force-stops the target package and then manually launches a new Activity. It verifies durable URI/grant/checkpoint and resumed playback, but does **not** directly prove Android independently restarts a crashed foreground service via sticky recovery.
- CI emulator is API 35 / Google APIs / x86_64, software-rendering fallback. It is not a Xiaomi HyperOS device.
- No Redmi Note 14 4G / HyperOS / WhatsApp share test or second-device recipient test has been performed.
- CI builds a debug APK only. No signed release build, minification, AAB, Play upload, or upgrade-install test has been run.
- Workflow actions use major-version tags, not immutable commit-SHA pins. No dependency SBOM/vulnerability scan or CodeQL workflow is configured. Branch has no protection or required checks. These are assurance gaps, not evidence of an exploitable app defect.
- No Gradle Wrapper is committed; reproducing CI locally requires a separately installed compatible Gradle/Android toolchain.

**Dependency refresh candidate:** Media3 modules update from 1.10.0 to stable 1.11.1; Kotlin Gradle plugin updates from 2.0.21 to 2.4.21. Published compatibility ranges support KGP 2.4.21 with Gradle 8.11.1 and AGP 8.10.1. Static verification is strengthened to enforce these pins. README recovery wording is corrected. All candidate changes require a fresh full CI run.

## Current gate status
- **Steps 1–6:** completed for previously investigated CI failures.
- **Step 7:** passed on baseline Run 493; pending on the dependency-refresh candidate.
- **Step 8:** no unexplained failures remain from Run 493; repeat after candidate run.
- **Step 9:** baseline source/security review completed; re-review candidate after CI. Automatic sticky-service crash restart remains unverified. Actual-device acceptance remains unverified.
- **Step 10:** not ready to declare. Overall status **NOT YET VERIFIED** until candidate CI and required device acceptance evidence are complete.

PR #5 must remain **OPEN and DRAFT**. Never merge or close it as part of this sequence.
