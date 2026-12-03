#!/usr/bin/env bash
# Run the process-death phases without Gradle's connected-test uninstall
# cleanup between them. Install both APKs once, then invoke AndroidJUnitRunner
# directly so app data and persistable URI grants survive the target force-stop.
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
    adb shell pm list instrumentation > "$DIAG_DIR/instrumentation.txt" 2>&1 || true
    adb shell dumpsys package com.videoshare.app.test > "$DIAG_DIR/test-package.txt" 2>&1 || true
    adb shell dumpsys package com.videoshare.app > "$DIAG_DIR/app-package.txt" 2>&1 || true
    adb shell dumpsys activity processes > "$DIAG_DIR/activity-processes.txt" 2>&1 || true
    adb shell dumpsys activity services com.videoshare.app > "$DIAG_DIR/app-services.txt" 2>&1 || true
    adb shell dumpsys dropbox --print > "$DIAG_DIR/dropbox.txt" 2>&1 || true
    adb shell ps -A > "$DIAG_DIR/processes.txt" 2>&1 || true
  fi
  exit "$status"
}
trap capture_diagnostics_on_failure EXIT

APP_PACKAGE="com.videoshare.app"
TEST_PACKAGE="com.videoshare.app.test"
PROCESS_TEST_CLASS="com.videoshare.app.PlaybackProcessDeathRecoveryTest"
APP_APK="$WORKSPACE/app/build/outputs/apk/debug/app-debug.apk"
TEST_APK="$WORKSPACE/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"

test -s "$APP_APK"
test -s "$TEST_APK"

echo "=== Install VideoShare and instrumentation APKs exactly once ==="
adb install -r "$APP_APK"
adb install -r -t "$TEST_APK"

INSTRUMENTATION_LINE="$(
  adb shell pm list instrumentation | tr -d '\r' |
    grep -F "$TEST_PACKAGE/" | head -n 1 || true
)"
if [[ -z "$INSTRUMENTATION_LINE" ]]; then
  echo "FAIL: Android did not register the VideoShare test instrumentation."
  adb shell pm list instrumentation
  exit 1
fi
INSTRUMENTATION_COMPONENT="${INSTRUMENTATION_LINE#instrumentation:}"
INSTRUMENTATION_COMPONENT="${INSTRUMENTATION_COMPONENT%% *}"
echo "Instrumentation component: $INSTRUMENTATION_COMPONENT"

APP_PACKAGE_PATH="$(adb shell pm path "$APP_PACKAGE" | tr -d '\r')"
TEST_PACKAGE_PATH="$(adb shell pm path "$TEST_PACKAGE" | tr -d '\r')"
if [[ -z "$APP_PACKAGE_PATH" || -z "$TEST_PACKAGE_PATH" ]]; then
  echo "FAIL: VideoShare APKs are not both installed."
  exit 1
fi

assert_installations_preserved() {
  local app_path test_path
  app_path="$(adb shell pm path "$APP_PACKAGE" | tr -d '\r')"
  test_path="$(adb shell pm path "$TEST_PACKAGE" | tr -d '\r')"
  if [[ "$app_path" != "$APP_PACKAGE_PATH" || "$test_path" != "$TEST_PACKAGE_PATH" ]]; then
    echo "FAIL: Android replaced or removed an installed APK between process-death phases."
    echo "Initial app path: $APP_PACKAGE_PATH"
    echo "Current app path: $app_path"
    echo "Initial test path: $TEST_PACKAGE_PATH"
    echo "Current test path: $test_path"
    return 1
  fi
}

run_instrumentation() {
  local label="$1"
  shift
  local log_file="$DIAG_DIR/$label-instrumentation.txt"
  local adb_status=0
  local normalized_log
  local test_summary
  local failure_summary

  echo "=== Instrumentation: $label ==="
  adb shell am instrument -w -r "$@" "$INSTRUMENTATION_COMPONENT" > "$log_file" 2>&1 || adb_status=$?
  cat "$log_file"

  # ActivityManager returns INSTRUMENTATION_CODE=-1 (Activity.RESULT_OK)
  # when AndroidJUnitRunner completes normally. The JUnit summary, not that
  # Android result code, is the authoritative assertion outcome.
  normalized_log="$(tr -d '\r' < "$log_file")"
  test_summary="$(
    printf '%s\n' "$normalized_log" |
      grep -E '^OK \([1-9][0-9]* tests?\)$' | tail -n 1 || true
  )"
  failure_summary="$(
    printf '%s\n' "$normalized_log" |
      grep -E '^(FAILURES!!!|INSTRUMENTATION_FAILED:)' | head -n 1 || true
  )"

  if (( adb_status != 0 )) || [[ -z "$test_summary" ]] || [[ -n "$failure_summary" ]]; then
    echo "FAIL: $label instrumentation returned adb_status=$adb_status."
    echo "JUnit success summary: $test_summary"
    echo "JUnit failure marker: $failure_summary"
    return 1
  fi
  echo "PASS: $label — $test_summary"
}
echo "=== Process recovery: phase 1, prepare persisted active playback ==="
run_instrumentation "process-recovery-prepare" \
  -e class "${PROCESS_TEST_CLASS}#preparePlayingDocumentForExternalProcessDeath"
assert_installations_preserved

echo "=== Process recovery: terminate only the target app process from CI host ==="
adb shell am force-stop "$APP_PACKAGE"
remaining_pid="$(adb shell pidof "$APP_PACKAGE" 2>/dev/null | tr -d '\r' || true)"
if [[ -n "$remaining_pid" ]]; then
  echo "FAIL: VideoShare process survived host force-stop: $remaining_pid"
  exit 1
fi
assert_installations_preserved

echo "=== Process recovery: phase 2, relaunch and verify persisted state ==="
run_instrumentation "process-recovery-verify" \
  -e class "${PROCESS_TEST_CLASS}#verifyPlaybackRecoveryAfterExternalProcessDeath"
assert_installations_preserved

echo "=== Remaining Android instrumentation suite ==="
run_instrumentation "remaining-instrumentation-suite" \
  -e notClass "$PROCESS_TEST_CLASS"

echo "=== Android instrumentation suite completed ==="
 | tail -n 1 || true
  )"
  failure_summary="$(
    printf '%s\n' "$normalized_log" |
      grep -E '^(FAILURES!!!|INSTRUMENTATION_FAILED:)' | head -n 1 || true
  )"

  if (( adb_status != 0 )) || [[ -z "$test_summary" ]] || [[ -n "$failure_summary" ]]; then
    echo "FAIL: $label instrumentation returned adb_status=$adb_status."
    echo "JUnit success summary: ${test_summary:-missing}"
    echo "JUnit failure marker: ${failure_summary:-none}"
    return 1
  fi
  echo "PASS: $label — $test_summary"
}

echo "=== Process recovery: phase 1, prepare persisted active playback ==="
run_instrumentation "process-recovery-prepare" \
  -e class "${PROCESS_TEST_CLASS}#preparePlayingDocumentForExternalProcessDeath"
assert_installations_preserved

echo "=== Process recovery: terminate only the target app process from CI host ==="
adb shell am force-stop "$APP_PACKAGE"
remaining_pid="$(adb shell pidof "$APP_PACKAGE" 2>/dev/null | tr -d '\r' || true)"
if [[ -n "$remaining_pid" ]]; then
  echo "FAIL: VideoShare process survived host force-stop: $remaining_pid"
  exit 1
fi
assert_installations_preserved

echo "=== Process recovery: phase 2, relaunch and verify persisted state ==="
run_instrumentation "process-recovery-verify" \
  -e class "${PROCESS_TEST_CLASS}#verifyPlaybackRecoveryAfterExternalProcessDeath"
assert_installations_preserved

echo "=== Remaining Android instrumentation suite ==="
run_instrumentation "remaining-instrumentation-suite" \
  -e notClass "$PROCESS_TEST_CLASS"

echo "=== Android instrumentation suite completed ==="
