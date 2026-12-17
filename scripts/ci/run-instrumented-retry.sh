#!/usr/bin/env bash
# Runs the instrumented wrapper, retrying once only after a watchdog expiry.
#
# A watchdog expiry (exit 124) means the emulator stalled before the run could
# finish; the emulator is already warm, so one more bounded invocation is
# usually enough. A test failure (exit 1), an installer failure, an interrupted
# run or any other status is returned unchanged and never retried.
set -u

wrapper=${INSTRUMENTED_WRAPPER:-"$(dirname "$0")/run-instrumented.sh"}

status=0
bash "$wrapper" "$@" || status=$?

if ((status == 124)); then
  echo "Watchdog expired; retrying the instrumented run once on the warm emulator." >&2
  bash "$wrapper" "$@"
  exit $?
fi

exit "$status"
