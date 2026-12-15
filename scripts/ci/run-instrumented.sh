#!/usr/bin/env bash
# Run an instrumented Gradle task under a shared watchdog and collect
# diagnostics on failure while the emulator is still available.
#
# The emulator runner executes a single-line script through `sh -c`, so the
# multi-step setup lives here instead of in the workflow YAML.
#
# One bounded Gradle deadline covers every attempt. A single retry is allowed
# only for an explicit connected-test APK installer failure observed before any
# test started (see classify_attempt/decide_retry below). Watchdog expiry,
# started tests, testcase XML, transport failures and missing capture evidence
# are never retried.
#
# Environment overrides used by offline tests:
#   INSTRUMENTED_GRADLE_TIMEOUT  shared GNU timeout duration for all attempts (default: 20m)
#   INSTRUMENTED_GRADLE_KILL_AFTER  forced-termination grace period (default: 30s)
#   INSTRUMENTED_DIAGNOSTICS_TIMEOUT  outer diagnostics timeout (default: 75s)
#   INSTRUMENTED_API_LEVEL  API level passed to the result verifier (default: 24)
#   INSTRUMENTED_INSTALL_APK_TIMEOUT  per-APK installer timeout in seconds (default: 120)
#   INSTRUMENTED_RETRY_MIN_REMAINING  minimum remaining seconds to authorize a retry
#                                    (default: 360; the offline harness overrides it)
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
INSTALL_APK_TIMEOUT="${INSTRUMENTED_INSTALL_APK_TIMEOUT:-120}"
RETRY_MIN_REMAINING="${INSTRUMENTED_RETRY_MIN_REMAINING:-360}"

RUNNER_TEMP="${RUNNER_TEMP:-${TMPDIR:-/tmp}}"
mkdir -p "$RUNNER_TEMP"
diagnostics_dir="$REPO_ROOT/app/build/reports/instrumented-diagnostics"
connected_results_dir="$REPO_ROOT/app/build/outputs/androidTest-results/connected"
connected_reports_dir="$REPO_ROOT/app/build/reports/androidTests/connected"

duration_to_seconds() {
  local value=$1
  if [[ $value =~ ^([0-9]+)$ ]]; then
    echo "$((10#${BASH_REMATCH[1]}))"
    return 0
  fi
  if [[ $value =~ ^([0-9]+)([smh])$ ]]; then
    local amount=$((10#${BASH_REMATCH[1]}))
    case ${BASH_REMATCH[2]} in
      s) echo "$amount" ;;
      m) echo "$((amount * 60))" ;;
      h) echo "$((amount * 3600))" ;;
    esac
    return 0
  fi
  echo "error: invalid duration '$value' (expected N, Ns, Nm or Nh)" >&2
  exit 2
}

GRADLE_TIMEOUT_SECONDS=$(duration_to_seconds "$GRADLE_TIMEOUT")

script_start=$(date +%s)
shared_deadline=0
phase=setup
timeout_details=""
diagnostics_finalized=0
attempt=0
remaining_budget=""

gradle_log=""
gradle_status=0
tee_status=0
failure_status=0

logcat_stream=""
logcat_pid=""
logcat_boundary=""
logcat_capture_healthy=false
logcat_capture_note=""

classification=unknown
installer_failure_detected=false
testcase_xml_present=false
test_start_detected=false
last_started_test=""
unmatched_start=false
xml_state=none
adb_transport_failure=false
deterministic_rejection=false
conflicting_failure=false
retry_allowed=0
retry_label=no
retry_reason=""

temp_files=()

# --- logcat capture -------------------------------------------------------

# Return the attempt-local portion of a streamed logcat file. The boundary is
# the device clock captured before the stream started, so historical markers
# from earlier runs are excluded without clearing unrelated device evidence.
filtered_logcat() {
  local file=$1
  if [[ -z ${logcat_boundary:-} ]]; then
    cat "$file"
    return 0
  fi
  awk -v boundary="$logcat_boundary" '
    match($0, /^[0-9][0-9]-[0-9][0-9] [0-9][0-9]:[0-9][0-9]:[0-9][0-9]\.[0-9][0-9][0-9]/) {
      timestamp = substr($0, RSTART, RLENGTH)
      if (timestamp >= boundary) {
        print
      }
      next
    }
    { print }
  ' "$file"
}

start_logcat_capture() {
  local attempt_number=$1
  logcat_stream=$(mktemp "$RUNNER_TEMP/instrumented-logcat.${attempt_number}.XXXXXX.log")
  temp_files+=("$logcat_stream")
  logcat_boundary=""
  logcat_capture_healthy=false
  logcat_capture_note=""

  # Attempt-local boundary from the device clock. Supported by both API 24
  # and API 37; it does not destroy evidence from earlier invocations.
  local device_time=""
  device_time=$(timeout --signal=TERM --kill-after=2s 10s \
    adb shell date '+%m-%d %H:%M:%S.000' 2>/dev/null || true)
  device_time=${device_time//$'\r'/}
  if [[ $device_time =~ ^[0-9]{2}-[0-9]{2}\ [0-9]{2}:[0-9]{2}:[0-9]{2}\.[0-9]{3}$ ]]; then
    logcat_boundary=$device_time
  else
    logcat_capture_note="could not establish a logcat boundary"
  fi

  adb logcat -v threadtime > "$logcat_stream" 2>&1 &
  logcat_pid=$!
  if [[ -n $logcat_boundary ]]; then
    logcat_capture_healthy=true
  fi
}

check_logcat_capture() {
  if [[ -z ${logcat_pid:-} ]]; then
    logcat_capture_healthy=false
    logcat_capture_note=${logcat_capture_note:-"capture was not started"}
  elif ! kill -0 "$logcat_pid" 2> /dev/null; then
    logcat_capture_healthy=false
    logcat_capture_note="capture terminated unexpectedly"
  elif [[ ! -s $logcat_stream ]]; then
    logcat_capture_healthy=false
    logcat_capture_note="capture produced no output"
  fi
}

# Bounded so a stalled capture cannot consume the job timeout.
stop_logcat_capture() {
  local pid=${logcat_pid:-}
  logcat_pid=""
  [[ -n $pid ]] || return 0
  if kill -0 "$pid" 2> /dev/null; then
    kill -TERM "$pid" 2> /dev/null || true
    local i
    for i in 1 2 3 4 5; do
      kill -0 "$pid" 2> /dev/null || break
      sleep 0.2
    done
    kill -KILL "$pid" 2> /dev/null || true
  fi
  wait "$pid" 2> /dev/null || true
}

# --- evidence inspection --------------------------------------------------

# Inspect every connected result XML. Any <testcase> (passing, failed, errored
# or skipped) counts as execution evidence. Unreadable or malformed documents
# are inconclusive and fail closed.
inspect_connected_xml() {
  xml_state=none
  testcase_xml_present=false
  [[ -d $connected_results_dir ]] || return 0

  local files=()
  local file
  while IFS= read -r -d '' file; do
    files+=("$file")
  done < <(find "$connected_results_dir" -type f -name '*.xml' -print0 2> /dev/null)

  ((${#files[@]})) || return 0
  xml_state=empty

  for file in "${files[@]}"; do
    if grep -aq '<testcase' "$file"; then
      testcase_xml_present=true
      xml_state=testcase
      return 0
    fi
    if ! python3 -c 'import sys, xml.etree.ElementTree as ET; ET.parse(sys.argv[1])' \
      "$file" > /dev/null 2>&1; then
      xml_state=ambiguous
      return 0
    fi
  done
}

scan_logcat_evidence() {
  test_start_detected=false
  last_started_test=""
  unmatched_start=false
  [[ -n ${logcat_stream:-} && -f $logcat_stream ]] || return 0

  local markers started finished
  markers=$(filtered_logcat "$logcat_stream" | grep -aE 'TestRunner.*(started|finished|failed):' || true)
  started=$(printf '%s\n' "$markers" | grep -aE 'TestRunner.*started:' | tail -n 1 || true)
  if [[ -n $started ]]; then
    test_start_detected=true
    last_started_test=${started#*started: }
  fi

  local started_count finished_count
  started_count=$(printf '%s\n' "$markers" | grep -acE 'TestRunner.*started:' || true)
  finished_count=$(printf '%s\n' "$markers" | grep -acE 'TestRunner.*(finished|failed):' || true)
  if ((started_count > finished_count)); then
    unmatched_start=true
  fi
}

classify_attempt() {
  inspect_connected_xml
  scan_logcat_evidence

  installer_failure_detected=false
  adb_transport_failure=false
  deterministic_rejection=false
  conflicting_failure=false
  classification=unknown

  # Explicit connected-test installer exception. The verified engine renders
  # either the RuntimeException form or the same message without the class.
  if grep -aqE 'java\.lang\.RuntimeException: Failed to install APKs? .*\.apk' "$gradle_log"; then
    installer_failure_detected=true
  elif grep -aqE 'Failed to install APKs? .*\.apk: ' "$gradle_log" \
    && grep -aqE 'AndroidTestRunner failed on|connected.*AndroidTest' "$gradle_log"; then
    installer_failure_detected=true
  fi

  if grep -aqEi 'device offline|device .* not found|no devices/emulators found|device unauthorized|unauthorized adb|TransportException|transport error|failed to connect to device|cannot connect to daemon' \
    "$gradle_log"; then
    adb_transport_failure=true
  fi

  if grep -aqE 'INSTALL_FAILED_[A-Z_]+|INSTALL_PARSE_FAILED_[A-Z_]+|signatures do not match|no space left on device|version downgrade' \
    "$gradle_log"; then
    deterministic_rejection=true
  fi

  if grep -aqE 'TestRunner: failed:|INSTRUMENTATION_FAILED|Process crashed|FATAL EXCEPTION|ANR in |AssertionError|junit\.framework\.AssertionFailedError' \
    "$gradle_log"; then
    conflicting_failure=true
  fi
  if [[ -n ${logcat_stream:-} && -f $logcat_stream ]] \
    && filtered_logcat "$logcat_stream" | grep -aqE 'TestRunner: failed:|FATAL EXCEPTION|ANR in '; then
    conflicting_failure=true
  fi

  if [[ $phase == readiness ]]; then
    classification="boot/readiness failure"
  elif ((gradle_status == 124 || gradle_status == 137)); then
    if [[ $test_start_detected == true ]]; then
      classification="runtime/test hang"
    elif grep -aqE 'Running tests on devices|Installing APK|PackageManager|dexopt' "$gradle_log" \
      || { [[ -f $logcat_stream ]] && grep -aqE 'PackageManager|dexopt|install' "$logcat_stream"; }; then
      classification="suspected pre-test installation stall"
    fi
  elif [[ $installer_failure_detected == true ]]; then
    classification="confirmed installer failure"
  elif [[ $conflicting_failure == true ]]; then
    classification="runtime crash"
  elif grep -aqE 'Could not resolve|Could not compile|Compilation error|> Task .* FAILED' "$gradle_log" \
    && ! grep -aqE 'connectedDebugAndroidTest|jacocoAndroidTestReport' "$gradle_log"; then
    classification="build/configuration failure"
  fi
}

# --- retry policy ---------------------------------------------------------

decide_retry() {
  local remaining=$1
  retry_allowed=0
  retry_label=no
  retry_reason=""

  if ((attempt != 1)); then
    retry_reason="retry already consumed"
  elif ((gradle_status == 124 || gradle_status == 137)); then
    retry_reason="watchdog expired"
  elif ((gradle_status == 130 || gradle_status == 143)); then
    retry_reason="interrupted"
  elif ((tee_status != 0)); then
    retry_reason="capture unavailable"
  elif [[ ! -f $gradle_log ]]; then
    retry_reason="gradle output unavailable"
  elif [[ $adb_transport_failure == true ]]; then
    retry_reason="adb transport failure"
  elif [[ $deterministic_rejection == true ]]; then
    retry_reason="deterministic APK rejection"
  elif [[ $test_start_detected == true ]]; then
    retry_reason="TestRunner start marker observed"
  elif [[ $testcase_xml_present == true ]]; then
    retry_reason="testcase XML present"
  elif [[ $xml_state == ambiguous ]]; then
    retry_reason="ambiguous result evidence"
  elif [[ $conflicting_failure == true ]]; then
    retry_reason="conflicting failure evidence"
  elif [[ $logcat_capture_healthy != true ]]; then
    retry_reason="capture unavailable"
  elif [[ $installer_failure_detected != true ]]; then
    retry_reason="no explicit installer exception"
  elif ((remaining < RETRY_MIN_REMAINING)); then
    retry_reason="insufficient remaining budget"
  else
    retry_allowed=1
    retry_label=yes
    retry_reason="explicit pre-instrumentation installer failure"
  fi
}

print_attempt_summary() {
  {
    echo "attempt: $attempt"
    echo "classification: $classification"
    echo "installer_failure_detected: $installer_failure_detected"
    echo "testcase_xml_present: $testcase_xml_present"
    echo "test_start_detected: $test_start_detected"
    echo "logcat_capture_healthy: $logcat_capture_healthy"
    echo "remaining_budget_seconds: ${remaining_budget:-unknown}"
    echo "retry: $retry_label"
    echo "retry_reason: ${retry_reason:-none}"
  } | tee -a "$diagnostics_dir/decision.txt"
}

# --- diagnostics ----------------------------------------------------------

# Collect best-effort diagnostics without letting them change the original
# exit status. Individual commands are bounded, and the overall collection is
# capped by the caller's outer timeout.
collect_diagnostics() {
  local status=$1
  local elapsed=$2
  local out_dir=$3
  local diag_deadline
  diag_deadline=$(($(date +%s) + 60))

  mkdir -p "$out_dir"

  {
    echo "phase: $phase"
    echo "timestamp_utc: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "api_level: $API_LEVEL"
    echo "gradle_task: $gradle_task"
    echo "attempt: $attempt"
    echo "elapsed_seconds: $elapsed"
    echo "exit_code: $status"
    echo "gradle_watchdog: $GRADLE_TIMEOUT"
    echo "gradle_kill_after: $GRADLE_KILL_AFTER"
    echo "install_apk_timeout_seconds: $INSTALL_APK_TIMEOUT"
    echo "remaining_budget_seconds: ${remaining_budget:-unknown}"
    echo "timeout_details: ${timeout_details:-none}"
    echo "logcat_capture_healthy: $logcat_capture_healthy"
    echo "logcat_capture_note: ${logcat_capture_note:-none}"
    echo "logcat_boundary: ${logcat_boundary:-unknown}"
    echo "connected_xml: $xml_state"
    echo "testcase_xml_present: $testcase_xml_present"
    echo "test_start_detected: $test_start_detected"
    echo "last_started_test: ${last_started_test:-none}"
    echo "unmatched_start: $unmatched_start"
    echo "classification: $classification"
    echo "installer_failure_detected: $installer_failure_detected"
    echo "retry: $retry_label"
    echo "retry_reason: ${retry_reason:-none}"
  } > "$out_dir/failure.txt"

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
  } > "$out_dir/emulator-version.txt"
  emulator_bin=""
  if [[ -n ${ANDROID_HOME:-} && -x $ANDROID_HOME/emulator/emulator ]]; then
    emulator_bin="$ANDROID_HOME/emulator/emulator"
  elif [[ -n ${ANDROID_SDK_ROOT:-} && -x $ANDROID_SDK_ROOT/emulator/emulator ]]; then
    emulator_bin="$ANDROID_SDK_ROOT/emulator/emulator"
  elif command -v emulator > /dev/null 2>&1; then
    emulator_bin=$(command -v emulator)
  fi
  if [[ -n $emulator_bin ]]; then
    echo "using: $emulator_bin" >> "$out_dir/emulator-version.txt"
    timeout --signal=TERM --kill-after=2s 10s "$emulator_bin" -version \
      >> "$out_dir/emulator-version.txt" 2>&1 || true
  else
    echo "emulator binary not found" >> "$out_dir/emulator-version.txt"
  fi

  run_diag "$out_dir/adb-devices.txt" adb devices -l
  run_diag "$out_dir/getprop.txt" adb shell getprop
  run_diag "$out_dir/package-manager.txt" adb shell pm path android
  run_diag "$out_dir/logcat.txt" adb logcat -d -v threadtime
  run_diag "$out_dir/dmesg.txt" dmesg
  run_diag "$out_dir/disk.txt" df -h
  run_diag "$out_dir/memory.txt" free -h

  if [[ -f $gradle_log && ! -L $gradle_log ]]; then
    cp "$gradle_log" "$out_dir/gradle.log" 2> /dev/null || true
  fi
  if [[ -n ${logcat_stream:-} && -f $logcat_stream ]]; then
    cp "$logcat_stream" "$out_dir/logcat-stream.txt" 2> /dev/null || true
    echo "boundary: ${logcat_boundary:-unknown}" > "$out_dir/logcat-stream.boundary.txt"
  fi

  # Recent test markers from the attempt-local logcat stream, Gradle output
  # and available XML reports.
  {
    echo "=== streamed logcat ==="
    if [[ -n ${logcat_stream:-} && -f $logcat_stream ]]; then
      filtered_logcat "$logcat_stream" \
        | grep -aE 'TestRunner|AndroidJUnitRunner|INSTRUMENTATION_|START OF|Test failed' \
        | tail -n 80 || true
    fi
    echo "=== gradle ==="
    if [[ -f $gradle_log ]]; then
      grep -aE '^> Task|FAILED|tests completed|Starting [0-9]+ tests|Test .* (FAILED|PASSED)' \
        "$gradle_log" 2> /dev/null | tail -n 80 || true
    fi
    echo "=== xml reports ==="
    if [[ -d $connected_results_dir ]]; then
      grep -arhoE '<testcase[^>]*' "$connected_results_dir" \
        2> /dev/null | tail -n 80 || true
    fi
  } > "$out_dir/last-tests.txt" 2> /dev/null || true

  # Preserve connected-test XML that survived a partial run.
  mkdir -p "$out_dir/partial-results"
  if [[ -d $connected_results_dir ]]; then
    while IFS= read -r -d '' file; do
      relative=${file#"$connected_results_dir"/}
      mkdir -p "$out_dir/partial-results/$(dirname "$relative")"
      cp "$file" "$out_dir/partial-results/$relative" 2> /dev/null || true
    done < <(find "$connected_results_dir" -type f -name '*.xml' -print0 2> /dev/null)
  fi

  echo "Diagnostics written to $out_dir"
}

# The per-command deadline inside collect_diagnostics does not cover plain
# file operations, so bound the whole collector. The caller's exit status is
# preserved.
collect_diagnostics_bounded() {
  local status=$1
  local elapsed=$2
  local out_dir=$3
  export phase timeout_details gradle_log gradle_task
  export connected_results_dir
  export GRADLE_TIMEOUT GRADLE_KILL_AFTER API_LEVEL INSTALL_APK_TIMEOUT
  export attempt remaining_budget
  export logcat_stream logcat_boundary logcat_capture_healthy logcat_capture_note
  export xml_state testcase_xml_present test_start_detected last_started_test unmatched_start
  export classification installer_failure_detected retry_label retry_reason
  if [[ -n ${ANDROID_HOME:-} ]]; then
    export ANDROID_HOME
  fi
  if [[ -n ${ANDROID_SDK_ROOT:-} ]]; then
    export ANDROID_SDK_ROOT
  fi
  timeout --signal=TERM --kill-after=5s "$DIAGNOSTICS_TIMEOUT" \
    bash -c "$(declare -f filtered_logcat collect_diagnostics); collect_diagnostics \"\$1\" \"\$2\" \"\$3\"" \
    _ "$status" "$elapsed" "$out_dir" || true
  diagnostics_finalized=1
}

# Move the current diagnostics aside so a retry cannot overwrite them.
preserve_attempt_one_diagnostics() {
  local target="$diagnostics_dir/attempt-1"
  rm -rf "$target"
  mkdir -p "$target"
  local entry
  for entry in "$diagnostics_dir"/*; do
    [[ -e $entry ]] || continue
    [[ $entry == "$target" ]] && continue
    mv "$entry" "$target/"
  done
}

# --- lifecycle ------------------------------------------------------------

on_exit() {
  local status=$?
  trap - EXIT
  set +e
  stop_logcat_capture
  local elapsed
  elapsed=$(($(date +%s) - script_start))
  if ((status != 0 && diagnostics_finalized == 0)); then
    if [[ $phase == readiness ]]; then
      classification="boot/readiness failure"
    elif [[ $phase == verify ]]; then
      classification="result-verification failure"
    fi
    collect_diagnostics_bounded "$status" "$elapsed" "$diagnostics_dir"
  fi
  local file
  for file in "${temp_files[@]}"; do
    rm -f "$file"
  done
  exit "$status"
}
trap on_exit EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

# --- readiness and shared deadline ----------------------------------------

phase=readiness
bash "$REPO_ROOT/scripts/ci/wait-for-emulator.sh"

# One absolute deadline covers every Gradle attempt. Elapsed time, diagnostics,
# logcat cleanup and retry preparation all consume the same budget.
shared_deadline=$(($(date +%s) + GRADLE_TIMEOUT_SECONDS))

run_gradle_attempt() {
  local attempt_number=$1
  local log_file=$2
  local now remaining pipeline_status
  now=$(date +%s)
  remaining=$((shared_deadline - now))
  remaining_budget=$remaining

  if ((remaining <= 0)); then
    echo "Gradle watchdog expired before attempt $attempt_number" >&2
    gradle_status=124
    tee_status=0
    return 0
  fi

  echo "=== Gradle attempt $attempt_number: task=$gradle_task remaining=${remaining}s ==="
  set +e
  # AGP 9.5.3 accepts android.experimental.testOptions.installApkTimeout in
  # SECONDS and converts it to milliseconds for the Android test engine. It
  # bounds individual APK installer commands where supported; the process
  # watchdog above remains necessary for everything else.
  timeout --signal=TERM --kill-after="$GRADLE_KILL_AFTER" "${remaining}s" \
    ./gradlew "$gradle_task" \
    -Pandroid.experimental.testOptions.installApkTimeout="$INSTALL_APK_TIMEOUT" \
    --no-daemon 2>&1 | tee "$log_file"
  pipeline_status=("${PIPESTATUS[@]}")
  set -e
  gradle_status=${pipeline_status[0]:-1}
  tee_status=${pipeline_status[1]:-1}
}

phase=gradle
attempt=1
gradle_log=$(mktemp "$RUNNER_TEMP/instrumented-gradle.1.XXXXXX.log")
temp_files+=("$gradle_log")
start_logcat_capture 1
run_gradle_attempt 1 "$gradle_log"
check_logcat_capture
stop_logcat_capture

if ((gradle_status == 0 && tee_status == 0)); then
  phase=verify
  python3 "$REPO_ROOT/scripts/ci/verify-instrumented-results.py" "$API_LEVEL"
  phase=done
  exit 0
fi

if ((gradle_status != 0)); then
  failure_status=$gradle_status
  timeout_details="Gradle/watchdog exited ${gradle_status} (watchdog ${GRADLE_TIMEOUT}, kill-after ${GRADLE_KILL_AFTER})"
else
  failure_status=$tee_status
  timeout_details="failed to write the Gradle log (tee exited ${tee_status})"
fi

classify_attempt
remaining_budget=$((shared_deadline - $(date +%s)))
decide_retry "$remaining_budget"
mkdir -p "$diagnostics_dir"
print_attempt_summary
collect_diagnostics_bounded "$failure_status" "$(($(date +%s) - script_start))" "$diagnostics_dir"

if ((retry_allowed == 0)); then
  exit "$failure_status"
fi

# Recheck execution evidence after diagnostics collection and before
# authorizing the second invocation. Fail closed if it changed.
inspect_connected_xml
scan_logcat_evidence
if [[ $testcase_xml_present == true || $test_start_detected == true || $xml_state == ambiguous ]]; then
  retry_allowed=0
  retry_label=no
  if [[ $test_start_detected == true ]]; then
    retry_reason="TestRunner start marker observed"
  elif [[ $testcase_xml_present == true ]]; then
    retry_reason="testcase XML present"
  else
    retry_reason="ambiguous result evidence"
  fi
  {
    echo "recheck: retry vetoed"
    echo "retry: $retry_label"
    echo "retry_reason: $retry_reason"
  } >> "$diagnostics_dir/failure.txt"
  echo "Retry vetoed after recheck: $retry_reason" >&2
  exit "$failure_status"
fi

remaining_budget=$((shared_deadline - $(date +%s)))
if ((remaining_budget < RETRY_MIN_REMAINING)); then
  retry_allowed=0
  retry_label=no
  retry_reason="insufficient remaining budget"
  {
    echo "recheck: retry vetoed"
    echo "retry: $retry_label"
    echo "retry_reason: $retry_reason"
  } >> "$diagnostics_dir/failure.txt"
  echo "Retry vetoed after recheck: $retry_reason" >&2
  exit "$failure_status"
fi

preserve_attempt_one_diagnostics
# The next attempt must collect its own diagnostics if it is interrupted.
diagnostics_finalized=0
# First-attempt results were preserved above; they must not satisfy the
# verifier for the second attempt.
rm -rf "$connected_results_dir"

echo "Retrying once after an explicit installer failure; attempt-1 diagnostics are preserved." >&2
attempt=2
gradle_log=$(mktemp "$RUNNER_TEMP/instrumented-gradle.2.XXXXXX.log")
temp_files+=("$gradle_log")
start_logcat_capture 2
run_gradle_attempt 2 "$gradle_log"
check_logcat_capture
stop_logcat_capture

if ((gradle_status == 0 && tee_status == 0)); then
  echo "Recovered on attempt 2; attempt-1 diagnostics remain under $diagnostics_dir/attempt-1" >&2
  phase=verify
  python3 "$REPO_ROOT/scripts/ci/verify-instrumented-results.py" "$API_LEVEL"
  phase=done
  exit 0
fi

if ((gradle_status != 0)); then
  failure_status=$gradle_status
  timeout_details="Gradle/watchdog exited ${gradle_status} (watchdog ${GRADLE_TIMEOUT}, kill-after ${GRADLE_KILL_AFTER})"
else
  failure_status=$tee_status
  timeout_details="failed to write the Gradle log (tee exited ${tee_status})"
fi
classify_attempt
remaining_budget=$((shared_deadline - $(date +%s)))
decide_retry "$remaining_budget"
mkdir -p "$diagnostics_dir"
print_attempt_summary
collect_diagnostics_bounded "$failure_status" "$(($(date +%s) - script_start))" "$diagnostics_dir"
exit "$failure_status"
