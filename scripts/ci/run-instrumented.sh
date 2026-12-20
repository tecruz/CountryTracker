#!/usr/bin/env bash
# Run an instrumented Gradle task under a shared watchdog and collect
# diagnostics on failure while the emulator is still available.
#
# The emulator runner executes a single-line script through `sh -c`, so the
# multi-step setup lives here instead of in the workflow YAML.
#
# One bounded Gradle deadline covers every attempt. A single retry is allowed
# only for an explicit connected-test APK installer failure observed before any
# test execution marker (see classify_attempt/decide_retry below). Watchdog
# expiry, started/finished/failed markers, testcase XML, transport failures and
# missing capture or preservation evidence are never retried.
#
# Gradle writes directly to its attempt log instead of piping through `tee`:
# a descendant that keeps the write end of a pipe open can otherwise outlive
# the watchdog and keep the pipeline alive.
#
# Environment overrides used by offline tests:
#   INSTRUMENTED_GRADLE_TIMEOUT  shared GNU timeout duration for all attempts (default: 20m)
#   INSTRUMENTED_GRADLE_KILL_AFTER  forced-termination grace period (default: 30s)
#   INSTRUMENTED_DIAGNOSTICS_TIMEOUT  outer diagnostics timeout (default: 75s)
#   INSTRUMENTED_API_LEVEL  API level passed to the result verifier (default: 24)
#   INSTRUMENTED_INSTALL_APK_TIMEOUT  per-APK installer timeout in seconds (default: 120)
#   INSTRUMENTED_RETRY_MIN_REMAINING  minimum remaining seconds to authorize a retry
#                                    (default: 360; the offline harness overrides it)
#   INSTRUMENTED_XML_INSPECT_TIMEOUT  bound for one connected XML inspection (default: 30s)
#   INSTRUMENTED_VERIFY_TIMEOUT  bound for one result-verification invocation (default: 60s)
#   INSTRUMENTED_STALL_SECONDS  no TestRunner progress before a stall dump (default: 300)
#   INSTRUMENTED_STALL_POLL_SECONDS  stall monitor poll interval (default: 30)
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
RETRY_DISABLED="${INSTRUMENTED_DISABLE_RETRY:-0}"
XML_INSPECT_TIMEOUT="${INSTRUMENTED_XML_INSPECT_TIMEOUT:-30}"
VERIFY_TIMEOUT="${INSTRUMENTED_VERIFY_TIMEOUT:-60s}"

# A zero, negative or non-numeric override falls back to the production value
# instead of disabling the monitor or making it spin.
positive_int_or() {
  local value=$1 default=$2
  if [[ $value =~ ^[0-9]+$ ]] && ((10#$value > 0)); then
    echo "$((10#$value))"
  else
    echo "$default"
  fi
}

STALL_SECONDS=$(positive_int_or "${INSTRUMENTED_STALL_SECONDS:-300}" 300)
STALL_POLL_SECONDS=$(positive_int_or "${INSTRUMENTED_STALL_POLL_SECONDS:-30}" 30)
STALL_ADB_TIMEOUT=10

RUNNER_TEMP="${RUNNER_TEMP:-${TMPDIR:-/tmp}}"
mkdir -p "$RUNNER_TEMP"
diagnostics_dir="$REPO_ROOT/app/build/reports/instrumented-diagnostics"
connected_results_dir="$REPO_ROOT/app/build/outputs/androidTest-results/connected"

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
failure_status=0

logcat_stream=""
logcat_pid=""
logcat_capture_healthy=false
logcat_capture_note=""

stall_monitor_pid=""

classification=unknown
installer_failure_detected=false
testcase_xml_present=false
xml_state=none
test_start_detected=false
test_marker_detected=false
execution_evidence=false
last_started_test=""
unmatched_start=false
adb_transport_failure=false
deterministic_rejection=false
conflicting_failure=false
foreign_anr_observed=false
failed_xml_tests=""
build_failure_evidence=false
retry_allowed=0
retry_label=no
retry_reason=""

temp_files=()

# --- general helpers ------------------------------------------------------

# Return 0 when the pattern is present in the file, 1 when it is absent.
# A grep error is treated as evidence (fail closed) instead of a clean miss.
# grep always consumes the whole file: `grep -q` at the end of a pipeline can
# terminate the upstream writer with SIGPIPE under pipefail and hide evidence
# that appears later in the stream.
file_match() {
  local pattern=$1
  local file=$2
  local status=0
  [[ -f $file ]] || return 1
  grep -aE "$pattern" "$file" > /dev/null 2>&1 || status=$?
  if ((status == 1)); then
    return 1
  fi
  return 0
}

read_marker() {
  local file=$1
  if [[ -f $file ]]; then
    head -n 1 "$file"
  else
    echo missing
  fi
}

# --- logcat capture -------------------------------------------------------

# Start one attempt-local capture. The device buffer is cleared first so every
# captured line belongs to this attempt; a failed clear is a veto because
# historical markers could otherwise be mistaken for current execution.
start_logcat_capture() {
  local attempt_number=$1
  logcat_stream=$(mktemp "$RUNNER_TEMP/instrumented-logcat.${attempt_number}.XXXXXX.log")
  temp_files+=("$logcat_stream")
  logcat_capture_healthy=false
  logcat_capture_note=""

  local clear_status=0
  timeout --signal=TERM --kill-after=2s 10s adb logcat -c > /dev/null 2>&1 || clear_status=$?
  if ((clear_status != 0)); then
    logcat_capture_note="could not clear logcat (adb logcat -c exited $clear_status)"
  fi

  adb logcat -v threadtime > "$logcat_stream" 2>&1 &
  logcat_pid=$!
  start_stall_monitor "$attempt_number"
  if ((clear_status == 0)); then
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
  stop_stall_monitor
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

# --- stall monitor --------------------------------------------------------

# Best-effort thread dump for a test that started and then made no progress.
# The monitor runs in the background beside the logcat capture and is stopped
# and reaped with it. It never influences the wrapper's exit status: every
# device call is bounded, every failure is recorded, and the dump is attempted
# at most once per attempt.

# Record the status fields in the stall status file. Values are single-line.
write_stall_status() {
  local status_file=$1 dump_state=$2 stalled_test=$3 attempt_number=$4 note=$5
  {
    echo "stall_dump: $dump_state"
    echo "stalled_test: $stalled_test"
    echo "attempt: $attempt_number"
    echo "timestamp_utc: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "note: ${note:-none}"
  } > "$status_file" 2> /dev/null || true
}

# Read one status field; missing files or fields report "none".
stall_field() {
  local key=$1 file=$2 value
  if [[ ! -f $file ]]; then
    echo none
    return 0
  fi
  value=$(grep -a "^$key: " "$file" | tail -n 1 || true)
  if [[ -z $value ]]; then
    echo none
  else
    echo "${value#"$key": }"
  fi
}

# Normalize a remote /data/anr listing and return the newest basename, or an
# empty string when the listing is empty or contains an unsafe name.
newest_anr_basename() {
  local listing=${1//$'\r'/}
  local newest=${listing%%$'\n'*}
  if [[ $newest =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]]; then
    echo "$newest"
  fi
}

# Copy one ANR trace through run-as or su. The trace is published only when the
# read succeeded and produced content; stderr and partial output never become
# the trace.
copy_anr_trace() {
  local privilege=$1 newest=$2 dump_dir=$3
  local destination="$dump_dir/anr-$newest"
  local partial="$destination.tmp"
  local stderr_file="$dump_dir/anr-read.stderr"
  if [[ $privilege == su ]]; then
    if ! timeout --foreground --signal=TERM --kill-after=2s "${STALL_ADB_TIMEOUT}s" \
      adb shell su 0 cat "/data/anr/$newest" > "$partial" 2>> "$stderr_file"; then
      rm -f "$partial"
      return 1
    fi
  elif ! timeout --foreground --signal=TERM --kill-after=2s "${STALL_ADB_TIMEOUT}s" \
    adb shell run-as com.tecruz.countrytracker cat "/data/anr/$newest" \
    > "$partial" 2>> "$stderr_file"; then
    rm -f "$partial"
    return 1
  fi
  if [[ ! -s $partial ]]; then
    rm -f "$partial"
    return 1
  fi
  mv "$partial" "$destination"
}

take_stall_dump() {
  local attempt_number=$1
  local stalled_test=$2
  local dump_dir="$diagnostics_dir/stall-dump"
  local status_file="$dump_dir/status.txt"
  mkdir -p "$dump_dir" 2> /dev/null || return 0

  write_stall_status "$status_file" attempted "$stalled_test" "$attempt_number" "collecting"
  {
    echo "Stall thread dump"
    echo "================="
    if [[ $stalled_test == "no test started" ]]; then
      echo "No TestRunner test started and neither the Gradle log nor logcat moved"
      echo "for at least ${STALL_SECONDS}s (poll ${STALL_POLL_SECONDS}s, attempt $attempt_number)."
    else
      echo "TestRunner reported 'started: $stalled_test' with no matching"
      echo "finished/failed marker and no new TestRunner line for at least"
      echo "${STALL_SECONDS}s (poll ${STALL_POLL_SECONDS}s, attempt $attempt_number)."
    fi
    echo "Best effort: every adb call is bounded and failures are recorded."
    echo
  } > "$dump_dir/README.txt" 2> /dev/null || true

  # The monitor's TERM trap sets this once the attempt is being stopped. Stop
  # issuing probes at that point and record the partial dump exactly once.
  cancelled() {
    (( ${stall_monitor_stopping:-0} != 0 )) || return 1
    write_stall_status "$status_file" failed "$stalled_test" "$attempt_number" \
      "${note:+$note; }monitor terminated"
    return 0
  }

  local note=""
  local raw="" pid=""
  # --foreground keeps timeout and its adb child in the monitor's process group,
  # so stopping the monitor terminates an in-progress probe as well.
  raw=$(timeout --foreground --signal=TERM --kill-after=2s "${STALL_ADB_TIMEOUT}s" \
    adb shell pidof com.tecruz.countrytracker 2> /dev/null || true)
  read -r pid _ <<< "${raw//$'\r'/}" || true
  if [[ -z $pid ]]; then
    note="app process not found"
  elif [[ ! $pid =~ ^[0-9]+$ ]]; then
    note="unexpected pid '$pid'"
    pid=""
  fi
  cancelled && return 0

  local sigquit_sent=false
  if [[ -n $pid ]]; then
    local run_as_status=0 shell_sigquit_status=0
    # The instrumented app is debuggable: run-as switches to its UID, which may
    # signal its own process even when the adb shell UID may not.
    timeout --foreground --signal=TERM --kill-after=2s "${STALL_ADB_TIMEOUT}s" \
      adb shell run-as com.tecruz.countrytracker kill -3 "$pid" \
      > "$dump_dir/sigquit.txt" 2>&1 || run_as_status=$?
    if ((run_as_status == 0)); then
      sigquit_sent=true
      note="SIGQUIT sent to $pid via run-as"
    else
      # Keep a shell fallback for images that do permit signaling.
      timeout --foreground --signal=TERM --kill-after=2s "${STALL_ADB_TIMEOUT}s" \
        adb shell kill -3 "$pid" >> "$dump_dir/sigquit.txt" 2>&1 || shell_sigquit_status=$?
      if ((shell_sigquit_status == 0)); then
        sigquit_sent=true
        note="SIGQUIT sent to $pid via shell"
      else
        note="SIGQUIT failed for $pid (run-as exit $run_as_status, shell exit $shell_sigquit_status)"
      fi
    fi
  fi
  cancelled && return 0

  if [[ $sigquit_sent == true ]]; then
    # Give the runtime a moment to write the ANR trace.
    sleep 3
    cancelled && return 0

    # Prefer retrieving the trace without restarting adbd: for a debuggable app
    # run-as can read /data/anr while instrumentation is still active.
    local newest="" trace_copied=false
    newest=$(timeout --foreground --signal=TERM --kill-after=2s "${STALL_ADB_TIMEOUT}s" \
      adb shell run-as com.tecruz.countrytracker ls -t /data/anr 2> /dev/null || true)
    newest=$(newest_anr_basename "$newest")
    if [[ -n $newest ]]; then
      if copy_anr_trace run-as "$newest" "$dump_dir"; then
        trace_copied=true
        note="$note; ANR trace copied via run-as ($newest)"
      else
        note="$note; run-as ANR copy failed"
      fi
    else
      note="$note; run-as /data/anr unavailable"
    fi
    cancelled && return 0

    # Never restart adbd from the monitor: adb root would kill the stalled
    # Gradle run and replace the real failure with an adb transport error. On a
    # debuggable image su can read /data/anr without touching the daemon.
    if [[ $trace_copied != true ]]; then
      local debuggable=""
      raw=$(timeout --foreground --signal=TERM --kill-after=2s "${STALL_ADB_TIMEOUT}s" \
        adb shell getprop ro.debuggable 2> /dev/null || true)
      read -r debuggable _ <<< "${raw//$'\r'/}" || true
      if [[ $debuggable == 1 ]]; then
        newest=$(timeout --foreground --signal=TERM --kill-after=2s "${STALL_ADB_TIMEOUT}s" \
          adb shell su 0 ls -t /data/anr 2> /dev/null || true)
        newest=$(newest_anr_basename "$newest")
        if [[ -n $newest ]]; then
          if copy_anr_trace su "$newest" "$dump_dir"; then
            trace_copied=true
            note="$note; ANR trace copied via su ($newest)"
          else
            note="$note; su ANR copy failed"
          fi
        else
          note="$note; su /data/anr unavailable"
        fi
      else
        note="$note; ro.debuggable=${debuggable:-unknown}, su ANR retrieval skipped"
      fi
    fi
    cancelled && return 0
  fi

  # Window/activity state is independent evidence and is collected regardless
  # of whether SIGQUIT was available.
  local dumpsys_status=0
  timeout --foreground --signal=TERM --kill-after=2s "${STALL_ADB_TIMEOUT}s" \
    adb shell dumpsys activity activities > "$dump_dir/activities-full.txt" 2>&1 \
    || dumpsys_status=$?
  if ((dumpsys_status != 0)); then
    note="$note; dumpsys activity failed (exit $dumpsys_status)"
  fi
  head -n 80 "$dump_dir/activities-full.txt" > "$dump_dir/activities.txt" 2> /dev/null || true
  rm -f "$dump_dir/activities-full.txt"
  cancelled && return 0

  dumpsys_status=0
  timeout --foreground --signal=TERM --kill-after=2s "${STALL_ADB_TIMEOUT}s" \
    adb shell dumpsys window > "$dump_dir/window-full.txt" 2>&1 \
    || dumpsys_status=$?
  grep -aE 'mCurrentFocus|mFocusedApp|mFocusedWindow|mLastFocus' \
    "$dump_dir/window-full.txt" 2> /dev/null \
    | head -n 20 > "$dump_dir/window-focus.txt" 2> /dev/null || true
  if ((dumpsys_status != 0)); then
    note="$note; dumpsys window failed (exit $dumpsys_status)"
  fi
  rm -f "$dump_dir/window-full.txt"

  local dump_state=failed
  if [[ $sigquit_sent == true ]]; then
    dump_state=taken
  fi
  write_stall_status "$status_file" "$dump_state" "$stalled_test" "$attempt_number" "$note"
  {
    echo "stall_dump: $dump_state"
    echo "stalled_test: $stalled_test"
    echo "note: ${note:-none}"
  } >> "$dump_dir/README.txt" 2> /dev/null || true
}

# Poll the attempt-local logcat stream and the Gradle log. A dump is attempted
# once when neither has moved for STALL_SECONDS: after a started test without a
# matching completion, or before any test started (the pre-test installer
# stall). The dump is best effort and never changes the run's exit status.
stall_monitor_loop() {
  local stream=$1 attempt_number=$2 gradle_log=$3
  local last_count=-1 last_size=-1 last_change now count size
  local dumped=0 sleep_pid="" stop=0 stalled_label
  # Set by the TERM trap so an in-progress dump stops issuing probes once the
  # monitor's process group is being terminated.
  stall_monitor_stopping=0
  trap 'stop=1; stall_monitor_stopping=1; kill "$sleep_pid" 2> /dev/null || true' TERM
  last_change=$(date +%s)

  while ((stop == 0)); do
    sleep "$STALL_POLL_SECONDS" &
    sleep_pid=$!
    wait "$sleep_pid" 2> /dev/null || true
    sleep_pid=""
    ((stop == 0)) || break

    count=0
    if [[ -f $stream ]]; then
      count=$(grep -ac 'TestRunner:' "$stream" || true)
      count=${count:-0}
    fi
    size=0
    if [[ -f $gradle_log ]]; then
      size=$(stat -c %s "$gradle_log" 2> /dev/null || echo 0)
    fi
    now=$(date +%s)
    if [[ $count != "$last_count" || $size != "$last_size" ]]; then
      last_count=$count
      last_size=$size
      last_change=$now
      continue
    fi
    ((now - last_change >= STALL_SECONDS)) || continue
    ((dumped == 0)) || continue

    analyze_marker_stream "$stream"
    if [[ $marker_unmatched_start == true ]]; then
      stalled_label=${marker_last_started:-unknown test}
    elif [[ -z $marker_last_started ]]; then
      # No test ever started: this is the pre-test installation/startup stall.
      stalled_label="no test started"
    else
      continue
    fi

    dumped=1
    take_stall_dump "$attempt_number" "$stalled_label"
  done
}

start_stall_monitor() {
  local attempt_number=$1
  local monitor_log
  # A best-effort monitor must never abort the run. If its log cannot be
  # allocated, disable the monitor for this attempt and let Gradle continue.
  if ! monitor_log=$(mktemp "$RUNNER_TEMP/instrumented-stall-monitor.${attempt_number}.XXXXXX.log"); then
    echo "stall monitor disabled for attempt $attempt_number: cannot allocate monitor log" >&2
    stall_monitor_pid=""
    return 0
  fi
  temp_files+=("$monitor_log")
  # Run the monitor and every adb/timeout child in a dedicated process group
  # (setsid), so stopping it terminates an in-progress dump as well as the
  # monitor shell. The child receives the helper functions and their inputs.
  diagnostics_dir="$diagnostics_dir" \
    STALL_SECONDS="$STALL_SECONDS" \
    STALL_POLL_SECONDS="$STALL_POLL_SECONDS" \
    STALL_ADB_TIMEOUT="$STALL_ADB_TIMEOUT" \
    setsid bash -c "$(declare -f analyze_marker_stream newest_anr_basename copy_anr_trace stall_monitor_loop take_stall_dump write_stall_status); stall_monitor_loop \"\$1\" \"\$2\" \"\$3\"" \
    _ "$logcat_stream" "$attempt_number" "$gradle_log" > "$monitor_log" 2>&1 &
  stall_monitor_pid=$!
  # Kept outside the temp cleanup so a completed run can be audited for
  # leftover monitor processes.
  echo "$stall_monitor_pid" > "$RUNNER_TEMP/instrumented-stall-monitor.${attempt_number}.pid" \
    2> /dev/null || true
}

# Bounded stop: TERM the monitor's process group, a short grace period, then
# KILL the group and reap the monitor. Signalling the group (rather than only
# the monitor shell) guarantees that an active adb/timeout dump child cannot
# outlive the attempt.
stop_stall_monitor() {
  local pid=${stall_monitor_pid:-}
  stall_monitor_pid=""
  [[ -n $pid ]] || return 0
  local i
  # The monitor may not have completed setsid yet, so the group may not exist
  # in the first moments after launch; fall back to the monitor process itself.
  if kill -0 -- "-$pid" 2> /dev/null; then
    kill -TERM -- "-$pid" 2> /dev/null || true
  else
    kill -TERM "$pid" 2> /dev/null || true
  fi
  for i in 1 2 3 4 5; do
    kill -0 "$pid" 2> /dev/null || break
    sleep 0.2
  done
  if kill -0 -- "-$pid" 2> /dev/null; then
    kill -KILL -- "-$pid" 2> /dev/null || true
  else
    kill -KILL "$pid" 2> /dev/null || true
  fi
  wait "$pid" 2> /dev/null || true
}

# --- evidence inspection --------------------------------------------------

# Inspect every connected result XML. Parsed element local names are matched,
# so namespace prefixes do not hide a <testcase>. A truncated report that
# already contains a testcase is execution evidence; any other parse/read/
# traversal error, non-regular file, contradictory or nonzero suite count is
# inconclusive and fails closed. The same bounded pass lists failed testcase
# identities, so the diagnosis does not need a second process. The inspector
# itself is bounded by INSTRUMENTED_XML_INSPECT_TIMEOUT so a blocking file
# cannot consume the job.
inspect_connected_xml() {
  local output state rest
  output=$(timeout --signal=TERM --kill-after=2s "${XML_INSPECT_TIMEOUT}s" \
    python3 - "$connected_results_dir" <<'PY' || echo ambiguous
import os
import re
import stat
import sys
import xml.etree.ElementTree as ET

root = sys.argv[1]
TESTCASE = re.compile(rb"<([A-Za-z_][\w.-]*:)?testcase\b")
LIMIT = 20
failed = []


def report(value):
    print(value)
    print("; ".join(failed[:LIMIT]))
    raise SystemExit(0)


def local_name(tag):
    return tag.rsplit("}", 1)[-1]


def counter(element, name):
    raw = element.get(name)
    if raw is None:
        return 0
    try:
        return int(raw)
    except ValueError:
        report("ambiguous")


try:
    if not os.path.isdir(root):
        report("none")

    def fail(error):
        raise error

    files = []
    for dirpath, _dirnames, filenames in os.walk(root, onerror=fail):
        for name in filenames:
            if name.endswith(".xml"):
                files.append(os.path.join(dirpath, name))

    if not files:
        report("none")

    for path in files:
        try:
            if not stat.S_ISREG(os.stat(path).st_mode):
                report("ambiguous")
            with open(path, "rb") as handle:
                data = handle.read()
        except OSError:
            report("ambiguous")
        try:
            document = ET.fromstring(data)
        except ET.ParseError:
            report("testcase" if TESTCASE.search(data) else "ambiguous")
        for element in document.iter():
            if local_name(element.tag) != "testcase":
                continue
            if not any(local_name(child.tag) in ("failure", "error") for child in element):
                continue
            identity = f"{element.get('classname') or 'unknown'}#{element.get('name') or 'unknown'}"
            if identity not in failed:
                failed.append(identity)
        if any(local_name(element.tag) == "testcase" for element in document.iter()):
            report("testcase")
        for element in document.iter():
            name = local_name(element.tag)
            if name not in ("testsuite", "testsuites"):
                continue
            actual_count = sum(
                1 for child in element.iter() if local_name(child.tag) == "testcase"
            )
            declared = element.get("tests")
            if declared is not None:
                try:
                    declared_count = int(declared)
                except ValueError:
                    report("ambiguous")
                if declared_count != actual_count:
                    report("ambiguous")
            if counter(element, "failures") != 0 or counter(element, "errors") != 0:
                report("ambiguous")
    report("empty")
except SystemExit:
    raise
except Exception:
    report("ambiguous")
PY
)
  state=${output%%$'\n'*}
  rest=${output#*$'\n'}
  if [[ $rest == "$output" ]]; then rest=""; fi
  failed_xml_tests=${rest%%$'\n'*}
  case $state in
    none | empty | testcase | ambiguous) ;;
    *) state=ambiguous ;;
  esac
  xml_state=$state
  if [[ $state == testcase ]]; then
    testcase_xml_present=true
  else
    testcase_xml_present=false
  fi
}

# Analyze the individual TestRunner lifecycle markers in one stream.
# Suite-level "run started/finished" lines are ignored. A test is completed by
# either its failed: or finished: line (AndroidX emits both for a failure), so a
# failed test is never counted twice. Sets marker_last_started to the most recent
# started test and marker_unmatched_start when a started test has no matching
# completion.
analyze_marker_stream() {
  local file=$1
  marker_last_started=""
  marker_unmatched_start=false
  [[ -f $file ]] || return 0
  local line kind name key
  local -A active=()
  while IFS= read -r line; do
    if [[ $line =~ TestRunner:\ (started|finished|failed):\ (.*)$ ]]; then
      kind=${BASH_REMATCH[1]}
      name=${BASH_REMATCH[2]}
      # An empty test name must never index the associative array (bash reports
      # "bad array subscript", which would replace the original exit status).
      # The broader marker scan still treats the line as a retry veto.
      [[ -n $name ]] || continue
      case $kind in
        started)
          active[$name]=1
          marker_last_started=$name
          ;;
        finished | failed)
          if [[ -n ${active[$name]+present} ]]; then
            unset 'active[$name]'
          fi
          ;;
      esac
    fi
  done < "$file"
  for key in "${!active[@]}"; do
    marker_unmatched_start=true
    break
  done
}

# Scan one log source for execution markers. started/finished/failed all prove
# that the runner executed something and therefore veto a retry, as do
# instrumentation progress/result lines, completed-test summaries, failing-test
# summaries and assertion exceptions.
scan_marker_file() {
  local file=$1
  [[ -f $file ]] || return 0

  if file_match 'TestRunner.*(started|finished|failed):' "$file"; then
    test_marker_detected=true
  fi
  if file_match 'INSTRUMENTATION_STATUS|INSTRUMENTATION_RESULT|tests completed|There were failing tests|AssertionError|junit\.framework\.AssertionFailedError|[^[:space:]]+ > [^[:space:]]+\[[^]]+\] (PASSED|FAILED)[[:space:]]*$' "$file"; then
    execution_evidence=true
  fi
  analyze_marker_stream "$file"
  if [[ -n $marker_last_started ]]; then
    test_start_detected=true
    last_started_test=$marker_last_started
  fi
  if [[ $marker_unmatched_start == true ]]; then
    unmatched_start=true
  fi
}

scan_evidence() {
  test_marker_detected=false
  test_start_detected=false
  execution_evidence=false
    last_started_test=""
  unmatched_start=false
  local file
  for file in "$@"; do
    if [[ -n $file ]]; then
      scan_marker_file "$file"
    fi
  done
}

has_installation_evidence() {
  local snapshot=${1:-}
  local file
  if file_match 'Installing APK|PackageManager|dexopt|INSTALL_' "$gradle_log"; then
    return 0
  fi
  for file in "$logcat_stream" "$snapshot"; do
    if [[ -n $file ]] && file_match 'PackageManager|dexopt|Installing APK|INSTALL_' "$file"; then
      return 0
    fi
  done
  return 1
}

classify_attempt() {
  local snapshot=${1:-}
  inspect_connected_xml
  scan_evidence "$gradle_log" "$logcat_stream" "$snapshot"

  installer_failure_detected=false
  adb_transport_failure=false
  deterministic_rejection=false
  conflicting_failure=false
  foreign_anr_observed=false
  build_failure_evidence=false
  classification=unknown

  # Explicit connected-test installer exception with the verified engine
  # message structure and real installer/engine provenance. A Gradle task
  # banner such as "> Task :app:connectedDebugAndroidTest FAILED" identifies
  # the task, not the origin of the exception, so it is not provenance.
  if file_match 'Failed to install APK [^:[:space:]]+\.apk: |Failed to install APKs [^:[:space:]]+\.apk(, [^:[:space:]]+\.apk)*: ' "$gradle_log" \
    && file_match 'AndroidTestRunner failed on|AdbApkInstaller|com\.android\.tools\.androidtest|com\.android\.tools\.idea\.testing' "$gradle_log"; then
    installer_failure_detected=true
  fi

  local file
  for file in "$gradle_log" "$logcat_stream" "$snapshot"; do
    [[ -n $file ]] || continue
    if file_match 'device offline|device[^:]* not found|device[^:]*disconnected|no devices/emulators found|device unauthorized|unauthorized adb|TransportException|transport error|failed to connect to device|cannot connect to daemon|adb: error:.*(closed|reset)' "$file"; then
      adb_transport_failure=true
    fi
    if file_match 'FATAL EXCEPTION' "$file"; then
      conflicting_failure=true
    fi
    # An ANR is only runtime evidence for this application. Other processes
    # (for example Google Play services) can log ANRs while a JUnit assertion
    # is the actual failure, so foreign ANRs are recorded but not classified.
    if file_match 'ANR in ' "$file"; then
      if file_match 'ANR in com\.tecruz\.countrytracker([ :(]|$)' "$file"; then
        conflicting_failure=true
      else
        foreign_anr_observed=true
      fi
    fi
    if file_match 'INSTALL_FAILED_[A-Z_]+|INSTALL_PARSE_FAILED_[A-Z_]+|signatures do not match|no space left on device|version downgrade' "$file"; then
      deterministic_rejection=true
    fi
  done

  if file_match 'INSTRUMENTATION_FAILED|Process crashed|AssertionError|junit\.framework\.AssertionFailedError' "$gradle_log"; then
    conflicting_failure=true
  fi

  if file_match 'Could not resolve|Could not compile|Compilation error|A problem occurred configuring|Could not determine the dependencies|Could not download|No cached version of' "$gradle_log"; then
    build_failure_evidence=true
  fi

  if [[ $phase == readiness ]]; then
    classification="boot/readiness failure"
  elif ((gradle_status == 124 || gradle_status == 137)); then
    if [[ $test_start_detected == true || $test_marker_detected == true \
      || $testcase_xml_present == true || $execution_evidence == true ]]; then
      classification="runtime/test hang"
    elif has_installation_evidence "$snapshot"; then
      classification="suspected pre-test installation stall"
    fi
  elif [[ $installer_failure_detected == true ]]; then
    classification="confirmed installer failure"
  elif [[ $conflicting_failure == true ]]; then
    classification="runtime crash"
  elif [[ $build_failure_evidence == true ]]; then
    classification="build/configuration failure"
  elif [[ -n $failed_xml_tests ]]; then
    classification="test failure"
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
  elif [[ $RETRY_DISABLED == 1 ]]; then
    retry_reason="retry disabled by caller"
  elif ((gradle_status == 124 || gradle_status == 137)); then
    retry_reason="watchdog expired"
  elif ((gradle_status == 130 || gradle_status == 143)); then
    retry_reason="interrupted"
  elif ((gradle_status != 1)); then
    retry_reason="Gradle status $gradle_status is not an ordinary failure"
  elif [[ ! -f $gradle_log ]]; then
    retry_reason="gradle output unavailable"
  elif [[ $adb_transport_failure == true ]]; then
    retry_reason="adb transport failure"
  elif [[ $deterministic_rejection == true ]]; then
    retry_reason="deterministic APK rejection"
  elif [[ $test_start_detected == true ]]; then
    retry_reason="TestRunner start marker observed"
  elif [[ $test_marker_detected == true ]]; then
    retry_reason="TestRunner execution marker observed"
  elif [[ $execution_evidence == true ]]; then
    retry_reason="test execution evidence observed"
  elif [[ $testcase_xml_present == true ]]; then
    retry_reason="testcase XML present"
  elif [[ $xml_state == ambiguous ]]; then
    retry_reason="ambiguous result evidence"
  elif [[ $conflicting_failure == true ]]; then
    retry_reason="conflicting failure evidence"
  elif [[ $build_failure_evidence == true ]]; then
    retry_reason="build/dependency failure evidence"
  elif [[ $logcat_capture_healthy != true ]]; then
    retry_reason="capture unavailable"
  elif [[ $(read_marker "$diagnostics_dir/essential-evidence.txt") != ok ]]; then
    retry_reason="diagnostics preservation failed"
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

reset_attempt_state() {
  classification=unknown
  installer_failure_detected=false
  testcase_xml_present=false
  xml_state=none
  test_start_detected=false
  test_marker_detected=false
  execution_evidence=false
    last_started_test=""
  unmatched_start=false
  adb_transport_failure=false
  deterministic_rejection=false
  conflicting_failure=false
  foreign_anr_observed=false
  failed_xml_tests=""
  build_failure_evidence=false
  retry_allowed=0
  retry_label=no
  retry_reason=""
  timeout_details=""
}

write_failure_summary() {
  local out_dir=$1
  local status=$2
  local elapsed=$3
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
    echo "connected_xml: $xml_state"
    echo "testcase_xml_present: $testcase_xml_present"
    echo "test_start_detected: $test_start_detected"
    echo "execution_evidence: $execution_evidence"
    echo "last_started_test: ${last_started_test:-none}"
    echo "failed_xml_tests: ${failed_xml_tests:-none}"
    echo "foreign_anr_observed: $foreign_anr_observed"
    echo "unmatched_start: $unmatched_start"
    echo "stall_dump: $(stall_field stall_dump "$out_dir/stall-dump/status.txt")"
    echo "stall_dump_test: $(stall_field stalled_test "$out_dir/stall-dump/status.txt")"
    echo "stall_dump_note: $(stall_field note "$out_dir/stall-dump/status.txt")"
    echo "classification: $classification"
    echo "installer_failure_detected: $installer_failure_detected"
    echo "retry: $retry_label"
    echo "retry_reason: ${retry_reason:-none}"
  } > "$out_dir/failure.txt"
}

# --- diagnostics ----------------------------------------------------------

# Collect diagnostics without letting them change the original exit status.
# Essential attempt evidence (Gradle log, logcat stream and every XML report)
# is preserved before any optional device probe, and the outcome is recorded in
# essential-evidence.txt so a retry can require it. Individual commands are
# bounded, and the whole collector is bounded by the caller.
collect_diagnostics() {
  local status=$1
  local elapsed=$2
  local out_dir=$3
  local diag_deadline
  diag_deadline=$(($(date +%s) + 60))
  local essential=0

  mkdir -p "$out_dir" || return 1

  # --- essential evidence first ---
  if [[ -f $gradle_log && ! -L $gradle_log ]]; then
    cp "$gradle_log" "$out_dir/gradle.log" 2> /dev/null || essential=1
  else
    essential=1
  fi
  if [[ -n ${logcat_stream:-} && -f $logcat_stream ]]; then
    cp "$logcat_stream" "$out_dir/logcat-stream.txt" 2> /dev/null || essential=1
  else
    essential=1
  fi

  mkdir -p "$out_dir/partial-results" || essential=1
  if [[ -d $connected_results_dir ]]; then
    if find "$connected_results_dir" -type f -name '*.xml' -print0 \
      > "$out_dir/.xml-files" 2> /dev/null; then
      local file relative
      while IFS= read -r -d '' file; do
        relative=${file#"$connected_results_dir"/}
        mkdir -p "$out_dir/partial-results/$(dirname "$relative")" || essential=1
        cp "$file" "$out_dir/partial-results/$relative" 2> /dev/null || essential=1
      done < "$out_dir/.xml-files"
      rm -f "$out_dir/.xml-files"
    else
      essential=1
    fi
  fi

  # Recent test markers from the attempt-local stream, Gradle output and XML.
  {
    echo "=== streamed logcat ==="
    if [[ -n ${logcat_stream:-} && -f $logcat_stream ]]; then
      grep -aE 'TestRunner|AndroidJUnitRunner|INSTRUMENTATION_|START OF|Test failed' \
        "$logcat_stream" | tail -n 80 || true
    fi
    echo "=== gradle ==="
    if [[ -f $gradle_log ]]; then
      grep -aE '^> Task|FAILED|tests completed|Starting [0-9]+ tests|Test .* (FAILED|PASSED)' \
        "$gradle_log" | tail -n 80 || true
    fi
    echo "=== xml reports ==="
    if [[ -d $connected_results_dir ]]; then
      grep -arhoE '<[A-Za-z_][^>]*:?testcase[^>]*' "$connected_results_dir" \
        2> /dev/null | tail -n 80 || true
    fi
  } > "$out_dir/last-tests.txt" 2> /dev/null || true

  if ((essential == 0)); then
    echo ok > "$out_dir/essential-evidence.txt" || true
  else
    echo failed > "$out_dir/essential-evidence.txt" || true
  fi

  # --- optional device and host probes ---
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

  echo "Diagnostics written to $out_dir"
}

# Bound the whole collector. The caller's exit status is preserved and the
# essential-evidence marker records whether preservation completed.
collect_diagnostics_bounded() {
  local status=$1
  local elapsed=$2
  local out_dir=$3
  export phase timeout_details gradle_log gradle_task connected_results_dir
  export GRADLE_TIMEOUT GRADLE_KILL_AFTER API_LEVEL INSTALL_APK_TIMEOUT
  export attempt remaining_budget
  export logcat_stream logcat_capture_healthy logcat_capture_note
  export xml_state testcase_xml_present test_start_detected last_started_test unmatched_start
  export failed_xml_tests foreign_anr_observed
  export classification installer_failure_detected retry_label retry_reason
  if [[ -n ${ANDROID_HOME:-} ]]; then
    export ANDROID_HOME
  fi
  if [[ -n ${ANDROID_SDK_ROOT:-} ]]; then
    export ANDROID_SDK_ROOT
  fi
  timeout --signal=TERM --kill-after=5s "$DIAGNOSTICS_TIMEOUT" \
    bash -c "$(declare -f collect_diagnostics); collect_diagnostics \"\$1\" \"\$2\" \"\$3\"" \
    _ "$status" "$elapsed" "$out_dir" || true
  diagnostics_finalized=1
}

# Move the current diagnostics aside so a retry cannot overwrite them.
# Explicit failure propagation is required because this function runs in an
# `if !` condition, where Bash suppresses errexit. The destination is verified
# before retry preparation continues.
preserve_attempt_one_diagnostics() {
  local target="$diagnostics_dir/attempt-1"
  rm -rf "$target" || return 1
  mkdir -p "$target" || return 1
  local entry
  for entry in "$diagnostics_dir"/*; do
    [[ -e $entry ]] || continue
    [[ $entry == "$target" ]] && continue
    mv "$entry" "$target/" || return 1
  done
  [[ -f $target/gradle.log ]] || return 1
  [[ -f $target/logcat-stream.txt ]] || return 1
  [[ -d $target/partial-results ]] || return 1
  [[ $(read_marker "$target/essential-evidence.txt") == ok ]] || return 1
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
      retry_label=no
      retry_reason="boot/readiness failure"
    elif [[ $phase == verify ]]; then
      # Inspect the current attempt's evidence so the summary does not claim
      # "none"/false while XML, markers or other execution evidence exist. The
      # verification-failure classification itself is retained.
      classify_attempt
      classification="result-verification failure"
      retry_label=no
      retry_reason="result-verification failure"
      timeout_details=""
    fi
    if ((shared_deadline > 0)); then
      remaining_budget=$((shared_deadline - $(date +%s)))
    fi
    write_failure_summary "$diagnostics_dir" "$status" "$elapsed" || true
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
  local now remaining
  now=$(date +%s)
  remaining=$((shared_deadline - now))
  remaining_budget=$remaining

  # Retry preparation (result deletion, temporary log creation) runs after the
  # earlier authorization check, so enforce the minimum again immediately
  # before launching attempt 2. This must precede the generic expired-deadline
  # branch, including when no time (or negative time) remains: the first failure
  # status is returned unchanged.
  if ((attempt_number > 1 && remaining < RETRY_MIN_REMAINING)); then
    echo "Insufficient remaining budget for attempt $attempt_number (${remaining}s < ${RETRY_MIN_REMAINING}s)" >&2
    retry_label=no
    retry_reason="insufficient remaining budget"
    gradle_status=$failure_status
    return 2
  fi

  if ((remaining <= 0)); then
    echo "Gradle watchdog expired before attempt $attempt_number" >&2
    gradle_status=124
    return 0
  fi

  echo "=== Gradle attempt $attempt_number: task=$gradle_task remaining=${remaining}s ==="
  # AGP 9.5.3 accepts android.experimental.testOptions.installApkTimeout in
  # SECONDS and converts it to milliseconds for the Android test engine. It
  # bounds individual APK installer commands where supported; the process
  # watchdog remains necessary for everything else.
  #
  # Output goes straight to the attempt log. No tee (and no pipe) means a
  # descendant that survives the watchdog cannot keep the wrapper waiting.
  set +e
  timeout --signal=TERM --kill-after="$GRADLE_KILL_AFTER" "${remaining}s" \
    ./gradlew "$gradle_task" \
    -Pandroid.experimental.testOptions.installApkTimeout="$INSTALL_APK_TIMEOUT" \
    --no-daemon > "$log_file" 2>&1
  gradle_status=$?
  set -e
}

# Bound result verification. Expiry is a terminal verification failure: it
# returns nonzero in phase=verify, so on_exit classifies it as a
# result-verification failure and never retries.
run_result_verification() {
  local status=0
  timeout --signal=TERM --kill-after=2s "$VERIFY_TIMEOUT" \
    python3 "$REPO_ROOT/scripts/ci/verify-instrumented-results.py" "$API_LEVEL" || status=$?
  if ((status == 124)); then
    echo "result verification timed out after $VERIFY_TIMEOUT" >&2
  fi
  return "$status"
}

# --- attempt 1 ------------------------------------------------------------

phase=gradle
attempt=1
gradle_log=$(mktemp "$RUNNER_TEMP/instrumented-gradle.1.XXXXXX.log")
temp_files+=("$gradle_log")
start_logcat_capture 1
run_gradle_attempt 1 "$gradle_log"
check_logcat_capture
stop_logcat_capture

if ((gradle_status == 0)); then
  phase=verify
  run_result_verification
  phase=done
  exit 0
fi

failure_status=$gradle_status
timeout_details="Gradle/watchdog exited ${gradle_status} (watchdog ${GRADLE_TIMEOUT}, kill-after ${GRADLE_KILL_AFTER})"

# Initial scan from the live evidence, then collect diagnostics (essential
# evidence first), then rescan including the diagnostic logcat snapshot.
classify_attempt
# Diagnostic/summary write failures must never replace the Gradle status.
write_failure_summary "$diagnostics_dir" "$failure_status" "$(($(date +%s) - script_start))" || true
collect_diagnostics_bounded "$failure_status" "$(($(date +%s) - script_start))" "$diagnostics_dir"
classify_attempt "$diagnostics_dir/logcat.txt"
remaining_budget=$((shared_deadline - $(date +%s)))
decide_retry "$remaining_budget"
write_failure_summary "$diagnostics_dir" "$failure_status" "$(($(date +%s) - script_start))" || true
cat "$diagnostics_dir/failure.txt" 2> /dev/null || true

if ((retry_allowed == 0)); then
  exit "$failure_status"
fi

# The first attempt is preserved before anything from attempt 2 can overwrite
# it. The second capture is initialized before the final budget check so the
# check reflects all retry preparation.
if ! preserve_attempt_one_diagnostics; then
  retry_label=no
  retry_reason="diagnostics preservation failed"
  write_failure_summary "$diagnostics_dir" "$failure_status" "$(($(date +%s) - script_start))" || true
  echo "Retry cancelled before attempt 2: $retry_reason" >&2
  exit "$failure_status"
fi
diagnostics_finalized=0
start_logcat_capture 2
remaining_budget=$((shared_deadline - $(date +%s)))
if [[ $logcat_capture_healthy != true ]] || ((remaining_budget < RETRY_MIN_REMAINING)); then
  if [[ $logcat_capture_healthy != true ]]; then
    retry_reason="capture unavailable"
  else
    retry_reason="insufficient remaining budget"
  fi
  retry_label=no
  stop_logcat_capture
  write_failure_summary "$diagnostics_dir" "$failure_status" "$(($(date +%s) - script_start))" || true
  echo "Retry cancelled before attempt 2: $retry_reason" >&2
  exit "$failure_status"
fi

if ! rm -rf "$connected_results_dir"; then
  retry_label=no
  retry_reason="connected results could not be cleared"
  stop_logcat_capture
  write_failure_summary "$diagnostics_dir" "$failure_status" "$(($(date +%s) - script_start))" || true
  echo "Retry cancelled before attempt 2: $retry_reason" >&2
  exit "$failure_status"
fi

# --- attempt 2 ------------------------------------------------------------

attempt=2
reset_attempt_state
gradle_log=$(mktemp "$RUNNER_TEMP/instrumented-gradle.2.XXXXXX.log")
temp_files+=("$gradle_log")
attempt_launch_status=0
run_gradle_attempt 2 "$gradle_log" || attempt_launch_status=$?
if ((attempt_launch_status == 2)); then
  stop_logcat_capture
  write_failure_summary "$diagnostics_dir" "$failure_status" "$(($(date +%s) - script_start))" || true
  echo "Retry cancelled before attempt 2: $retry_reason" >&2
  exit "$failure_status"
fi
check_logcat_capture
stop_logcat_capture

if ((gradle_status == 0)); then
  phase=verify
  run_result_verification
  echo "Recovered on attempt 2; attempt-1 diagnostics remain under $diagnostics_dir/attempt-1" >&2
  phase=done
  exit 0
fi

failure_status=$gradle_status
timeout_details="Gradle/watchdog exited ${gradle_status} (watchdog ${GRADLE_TIMEOUT}, kill-after ${GRADLE_KILL_AFTER})"
classify_attempt
remaining_budget=$((shared_deadline - $(date +%s)))
decide_retry "$remaining_budget"
write_failure_summary "$diagnostics_dir" "$failure_status" "$(($(date +%s) - script_start))" || true
cat "$diagnostics_dir/failure.txt" 2> /dev/null || true
collect_diagnostics_bounded "$failure_status" "$(($(date +%s) - script_start))" "$diagnostics_dir"
exit "$failure_status"
