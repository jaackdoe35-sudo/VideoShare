#!/usr/bin/env bash
# Runs the emulator tests in one Bash process so variables, functions and EXIT
# traps are preserved. Invoked as one command by android-emulator-runner.
set -Eeuo pipefail

WORKSPACE="$(git rev-parse --show-toplevel)"
cd "$WORKSPACE"
DIAG_DIR="$WORKSPACE/test-diagnostics"
mkdir -p "$DIAG_DIR"

capture_diagnostics_on_failure() {
  local status=$?
  trap - EXIT
  if (( status != 0 )); then
    {
      echo "VideoShare instrumentation script failed."
      echo "Exit status: $status"
      echo "UTC: $(date -u --iso-8601=seconds)"
    } > "$DIAG_DIR/instrumentation-failure.txt"

    adb logcat -b all -d -v threadtime > "$DIAG_DIR/logcat-all.txt" 2>&1 || true
    adb shell dumpsys activity instrumentation > "$DIAG_DIR/instrumentation.txt" 2>&1 || true
    adb shell dumpsys activity processes > "$DIAG_DIR/activity-processes.txt" 2>&1 || true
    adb shell dumpsys activity services com.videoshare.app > "$DIAG_DIR/app-services.txt" 2>&1 || true
    adb shell dumpsys dropbox --print > "$DIAG_DIR/dropbox.txt" 2>&1 || true
    adb shell ps -A > "$DIAG_DIR/processes.txt" 2>&1 || true
  fi
  exit "$status"
}
trap capture_diagnostics_on_failure EXIT

PROCESS_TEST_CLASS="com.videoshare.app.PlaybackProcessDeathRecoveryTest"

echo "=== Process recovery: prepare, force-stop, and verify in one instrumentation invocation ==="
gradle --no-daemon connectedDebugAndroidTest \
  "-Pandroid.testInstrumentationRunnerArguments.class=${PROCESS_TEST_CLASS}"

echo "=== Remaining Android instrumentation suite ==="
gradle --no-daemon connectedDebugAndroidTest \
  "-Pandroid.testInstrumentationRunnerArguments.notClass=${PROCESS_TEST_CLASS}"

echo "=== Android instrumentation suite completed ==="
