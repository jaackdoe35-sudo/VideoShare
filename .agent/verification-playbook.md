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

## Current starting point

**Verified in run 487:** the immersive-confirmation correction allowed `preparePlayingDocumentForExternalProcessDeath` to complete, including provider fixture selection, persisted read-grant checks, media preparation, actual playback and playback-checkpoint persistence.

**New failure diagnosed in run 487:** `verifyPlaybackRecoveryAfterExternalProcessDeath` could not find the saved URI. Logcat shows the first `gradle connectedDebugAndroidTest` invocation uninstalling `com.videoshare.app` (`deletePackageX`, `pkg removed`) during Gradle cleanup; the second invocation then installed it as a fresh package. This erased app data between phases. The defect is in the CI test harness, not evidence of an application persistence defect.

**Run 489 result:** the direct-instrumentation process-preparation test completed successfully. The raw runner output shows `OK (1 test)`, including the DocumentsUI provider selection, playback start and durable checkpoint assertions. The workflow still reported failure because the shell harness incorrectly required `INSTRUMENTATION_CODE=0`; Android's successful ActivityManager instrumentation completion result is `-1` (`Activity.RESULT_OK`). The earlier suspected root-drawer selector failure was not reproduced in run 489; the helper navigated through the provider and fixture successfully.

**Correction committed/pending verification:** the harness now validates the JUnit `OK (N test[s])` summary, rejects explicit JUnit failure markers, and requires a successful adb shell exit. It no longer treats Android's `INSTRUMENTATION_CODE=-1` as a failed test. Continue with the process-death second phase and remaining instrumentation suite only after this corrected runner gate passes.

At the time this playbook was created, PR #5 was verified **OPEN and DRAFT**. Preserve that state.
