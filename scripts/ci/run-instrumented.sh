#!/usr/bin/env bash
# Run an instrumented Gradle task under a watchdog and collect diagnostics on
# failure while the emulator is still available.
#
# The emulator runner executes a single-line script through `sh -c`, so the
# multi-step setup lives here instead of in the workflow YAML.
#
# Environment overrides used by offline tests:
#   INSTRUMENTED_GRADLE_TIMEOUT  GNU timeout duration (default: 20m)
#   INSTRUMENTED_GRADLE_KILL_AFTER  forced-termination grace period (default: 30s)
#   INSTRUMENTED_DIAGNOSTICS_TIMEOUT  outer diagnostics timeout (default: 75s)
#   INSTRUMENTED_API_LEVEL  API level passed to the result verifier (default: 24)
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$REPO_ROOT"

if (($# != 1)) || [[ -z ${1:-} ]]; then
  echo "usage: $0 <gradle-task>" >&2
  exit 2
fi
gradle_task=$1

GRADLE_TIMEOUT="${INSTRUMENTED_GRADLE_TIMEOUT:-20m}"
GRADLE_KILL_AFTER="${INSTRUMENTED_GRADLE_KILL_AFTER:-30s}"
DIAGNOSTICS_TIMEOUT="${INSTRUMENTED_DIAGNOSTICS_TIMEOUT:-75s}"
API_LEVEL="${INSTRUMENTED_API_LEVEL:-24}"

RUNNER_TEMP="${RUNNER_TEMP:-${TMPDIR:-/tmp}}"
mkdir -p "$RUNNER_TEMP"
gradle_log=$(mktemp "$RUNNER_TEMP/instrumented-gradle.XXXXXX.log")
diagnostics_dir="$REPO_ROOT/app/build/reports/instrumented-diagnostics"

script_start=$(date +%s)
phase=setup
timeout_details=""

# Collect best-effort diagnostics without letting them change the original
# exit status. Individual commands are bounded, and the overall collection is
# capped at roughly 60 seconds.
collect_diagnostics() {
  local status=$1
  local elapsed=$2
  local diag_deadline
  diag_deadline=$(( $(date +%s) + 60 ))

  mkdir -p "$diagnostics_dir"

  {
    echo "phase: $phase"
    echo "timestamp_utc: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "elapsed_seconds: $elapsed"
    echo "exit_code: $status"
    echo "gradle_task: $gradle_task"
    echo "gradle_watchdog: $GRADLE_TIMEOUT"
    echo "gradle_kill_after: $GRADLE_KILL_AFTER"
    echo "timeout_details: ${timeout_details:-none}"
  } > "$diagnostics_dir/failure.txt"

  run_diag() {
    local output=$1
    shift
    local remaining limit rc
    remaining=$((diag_deadline - $(date +%s)))
    : > "$output"
    if ((remaining <= 0)); then
      echo "skipped: diagnostics deadline exceeded" >> "$output"
      return 0
    fi
    limit=10
    if ((remaining < limit)); then
      limit=$remaining
    fi
    timeout --signal=TERM --kill-after=2s "${limit}s" "$@" >> "$output" 2>&1
    rc=$?
    if ((rc != 0)); then
      echo "[diagnostic command exited $rc: $*]" >> "$output"
    fi
    return 0
  }

  # Emulator version, with SDK-path fallback.
  {
    echo "ANDROID_HOME=${ANDROID_HOME:-<unset>}"
    echo "ANDROID_SDK_ROOT=${ANDROID_SDK_ROOT:-<unset>}"
  } > "$diagnostics_dir/emulator-version.txt"
  emulator_bin=""
  if [[ -n ${ANDROID_HOME:-} && -x $ANDROID_HOME/emulator/emulator ]]; then
    emulator_bin="$ANDROID_HOME/emulator/emulator"
  elif [[ -n ${ANDROID_SDK_ROOT:-} && -x $ANDROID_SDK_ROOT/emulator/emulator ]]; then
    emulator_bin="$ANDROID_SDK_ROOT/emulator/emulator"
  elif command -v emulator > /dev/null 2>&1; then
    emulator_bin=$(command -v emulator)
  fi
  if [[ -n $emulator_bin ]]; then
    echo "using: $emulator_bin" >> "$diagnostics_dir/emulator-version.txt"
    timeout --signal=TERM --kill-after=2s 10s "$emulator_bin" -version \
      >> "$diagnostics_dir/emulator-version.txt" 2>&1 || true
  else
    echo "emulator binary not found" >> "$diagnostics_dir/emulator-version.txt"
  fi

  run_diag "$diagnostics_dir/adb-devices.txt" adb devices -l
  run_diag "$diagnostics_dir/getprop.txt" adb shell getprop
  run_diag "$diagnostics_dir/package-manager.txt" adb shell pm path android
  run_diag "$diagnostics_dir/logcat.txt" adb logcat -d -v threadtime
  run_diag "$diagnostics_dir/dmesg.txt" dmesg
  run_diag "$diagnostics_dir/disk.txt" df -h
  run_diag "$diagnostics_dir/memory.txt" free -h

  if [[ -f $gradle_log && ! -L $gradle_log ]]; then
    cp "$gradle_log" "$diagnostics_dir/gradle.log" 2> /dev/null || true
  fi

  # Recent test markers from logcat, Gradle output and available XML reports.
  {
    echo "=== logcat ==="
    if [[ -f $diagnostics_dir/logcat.txt ]]; then
      grep -aE 'TestRunner|AndroidJUnitRunner|INSTRUMENTATION_|START OF|Test failed' \
        "$diagnostics_dir/logcat.txt" 2> /dev/null | tail -n 80 || true
    fi
    echo "=== gradle ==="
    if [[ -f $gradle_log ]]; then
      grep -aE '^> Task|FAILED|tests completed|Starting [0-9]+ tests|Test .* (FAILED|PASSED)' \
        "$gradle_log" 2> /dev/null | tail -n 80 || true
    fi
    echo "=== xml reports ==="
    if [[ -d app/build/outputs/androidTest-results/connected ]]; then
      grep -arhoE '<testcase[^>]*' app/build/outputs/androidTest-results/connected \
        2> /dev/null | tail -n 80 || true
    fi
  } > "$diagnostics_dir/last-tests.txt" 2> /dev/null || true

  # Preserve connected-test XML that survived a partial run.
  mkdir -p "$diagnostics_dir/partial-results"
  results_dir=app/build/outputs/androidTest-results/connected
  if [[ -d $results_dir ]]; then
    while IFS= read -r -d '' file; do
      relative=${file#"$results_dir"/}
      mkdir -p "$diagnostics_dir/partial-results/$(dirname "$relative")"
      cp "$file" "$diagnostics_dir/partial-results/$relative" 2> /dev/null || true
    done < <(find "$results_dir" -type f -name '*.xml' -print0 2> /dev/null)
  fi

  echo "Diagnostics written to $diagnostics_dir"
}

# The per-command deadline inside collect_diagnostics does not cover plain
# file operations (Gradle log copying, marker extraction, XML copying), so
# bound the whole collector. The caller's exit status is preserved.
collect_diagnostics_bounded() {
  local status=$1
  local elapsed=$2
  export phase timeout_details gradle_log diagnostics_dir gradle_task
  export GRADLE_TIMEOUT GRADLE_KILL_AFTER
  if [[ -n ${ANDROID_HOME:-} ]]; then
    export ANDROID_HOME
  fi
  if [[ -n ${ANDROID_SDK_ROOT:-} ]]; then
    export ANDROID_SDK_ROOT
  fi
  timeout --signal=TERM --kill-after=5s "$DIAGNOSTICS_TIMEOUT" \
    bash -c "$(declare -f collect_diagnostics); collect_diagnostics \"\$1\" \"\$2\"" \
    _ "$status" "$elapsed" || true
}

on_exit() {
  local status=$?
  trap - EXIT
  local elapsed
  elapsed=$(( $(date +%s) - script_start ))
  if ((status != 0)); then
    set +e
    collect_diagnostics_bounded "$status" "$elapsed"
  fi
  rm -f "$gradle_log"
  exit "$status"
}
trap on_exit EXIT

phase=readiness
bash "$REPO_ROOT/scripts/ci/wait-for-emulator.sh"

phase=gradle
set +e
timeout --signal=TERM --kill-after="$GRADLE_KILL_AFTER" "$GRADLE_TIMEOUT" \
  ./gradlew "$gradle_task" --no-daemon 2>&1 | tee "$gradle_log"
pipeline_status=("${PIPESTATUS[@]}")
gradle_status=${pipeline_status[0]:-1}
tee_status=${pipeline_status[1]:-1}
set -e

if ((gradle_status != 0)); then
  timeout_details="Gradle/watchdog exited ${gradle_status} (watchdog ${GRADLE_TIMEOUT}, kill-after ${GRADLE_KILL_AFTER})"
  exit "$gradle_status"
fi
if ((tee_status != 0)); then
  timeout_details="failed to write the Gradle log (tee exited ${tee_status})"
  exit "$tee_status"
fi

phase=verify
python3 "$REPO_ROOT/scripts/ci/verify-instrumented-results.py" "$API_LEVEL"

phase=done
exit 0
