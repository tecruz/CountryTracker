#!/usr/bin/env bash
# Wait until the connected emulator is ready for instrumented tests.
#
# Readiness requires adb to report the device, Android to report boot
# completion and the package manager to answer. Every probe is bounded by the
# remaining readiness budget so an offline or wedged emulator cannot hang.
set -euo pipefail

EMULATOR_READY_TIMEOUT_SECONDS="${EMULATOR_READY_TIMEOUT_SECONDS:-180}"
EMULATOR_POLL_SECONDS="${EMULATOR_POLL_SECONDS:-3}"
ADB_TIMEOUT_SECONDS="${ADB_TIMEOUT_SECONDS:-10}"

validate_positive_integer() {
  local name=$1 value=$2
  if ! [[ $value =~ ^[1-9][0-9]*$ ]]; then
    echo "error: $name must be a positive integer (got '$value')" >&2
    exit 2
  fi
}

validate_positive_integer EMULATOR_READY_TIMEOUT_SECONDS "$EMULATOR_READY_TIMEOUT_SECONDS"
validate_positive_integer EMULATOR_POLL_SECONDS "$EMULATOR_POLL_SECONDS"
validate_positive_integer ADB_TIMEOUT_SECONDS "$ADB_TIMEOUT_SECONDS"

now() {
  date +%s
}

start=$(now)
deadline=$((start + EMULATOR_READY_TIMEOUT_SECONDS))

state=unknown
state_ready=0
boot=unknown
boot_ready=0
pm=not-checked
pm_ready=0
last_failed_probe=""
last_error=""

probe_output=""
probe_status=0
probe_error=""

# Run one adb command under GNU timeout, capped by the shared readiness
# deadline. Results are stored in probe_output/probe_status/probe_error.
run_adb_probe() {
  local remaining limit err_file
  remaining=$((deadline - $(now)))
  if ((remaining <= 0)); then
    probe_status=124
    probe_output=""
    probe_error="readiness deadline exceeded"
    return
  fi

  limit=$ADB_TIMEOUT_SECONDS
  if ((remaining < limit)); then
    limit=$remaining
  fi

  err_file=$(mktemp)
  if probe_output=$(timeout --signal=TERM --kill-after=2s "${limit}s" adb "$@" 2>"$err_file"); then
    probe_status=0
  else
    probe_status=$?
  fi
  probe_error=$(cat "$err_file" 2>/dev/null || true)
  rm -f "$err_file"

  # adb on Windows hosts may emit CRLF; normalise before comparing.
  probe_output=${probe_output//$'\r'/}
  probe_error=${probe_error//$'\r'/}
}

record_failure() {
  last_failed_probe=$1
  last_error=$2
  if [[ -z $last_error ]]; then
    if ((probe_status != 0)); then
      last_error="adb probe exited ${probe_status}"
    else
      last_error="unexpected probe result"
    fi
  fi
}

first_line() {
  local value=$1
  value=${value%%$'\n'*}
  if [[ -z $value ]]; then
    echo unknown
  else
    echo "$value"
  fi
}

while :; do
  current=$(now)
  if ((current >= deadline)); then
    break
  fi
  elapsed=$((current - start))

  run_adb_probe get-state
  if ((probe_status == 0)) && [[ $probe_output == device ]]; then
    state=device
    state_ready=1
  else
    state=$(first_line "$probe_output")
    state_ready=0
    record_failure "adb get-state" "$probe_error"
  fi

  run_adb_probe shell getprop sys.boot_completed
  if ((probe_status == 0)); then
    boot=$(first_line "$probe_output")
    if [[ $probe_output == 1 ]]; then
      boot_ready=1
    else
      boot_ready=0
      record_failure "adb shell getprop sys.boot_completed" \
        "unexpected output: $(first_line "$probe_output")"
    fi
  else
    boot=unknown
    boot_ready=0
    record_failure "adb shell getprop sys.boot_completed" "$probe_error"
  fi

  run_adb_probe shell pm path android
  if ((probe_status == 0)) && [[ $probe_output =~ package:/[^[:space:]]+ ]]; then
    pm=available
    pm_ready=1
  else
    pm=unavailable
    pm_ready=0
    if ((probe_status != 0)); then
      record_failure "adb shell pm path android" "$probe_error"
    else
      record_failure "adb shell pm path android" "unexpected output: $(first_line "$probe_output")"
    fi
  fi

  if ((state_ready == 1 && boot_ready == 1 && pm_ready == 1)); then
    echo "Emulator ready after ${elapsed}s: state=device boot=1 pm=available"
    exit 0
  fi

  echo "Waiting for emulator: elapsed=${elapsed}s state=${state} boot=${boot} pm=${pm}"

  sleep_for=$EMULATOR_POLL_SECONDS
  remaining=$((deadline - $(now)))
  if ((sleep_for > remaining)); then
    sleep_for=$remaining
  fi
  if ((sleep_for > 0)); then
    sleep "$sleep_for"
  fi
done

elapsed=$(( $(now) - start ))
{
  echo "Emulator not ready after ${elapsed}s: state=${state} boot=${boot} pm=${pm}"
  if [[ -n $last_failed_probe ]]; then
    echo "Last failed probe: ${last_failed_probe}"
  fi
  if [[ -n $last_error ]]; then
    echo "Probe error: ${last_error}"
  fi
} >&2
exit 1
