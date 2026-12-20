#!/usr/bin/env bash
# Runs the instrumented wrapper, retrying once only after a documented pre-test stall.
#
# Exit 124 alone is not enough: the wrapper also uses it for a watchdog that
# expires after tests started, and for a timeout while verifying results. A
# retry is allowed only when the first attempt left evidence of a pre-test,
# install-phase stall, so a slow or hung test is never silently rerun. The first
# attempt's diagnostics are preserved before the second attempt starts.
set -u

script_dir="$(cd "$(dirname "$0")" && pwd)"
repo_root="$(cd "$script_dir/../.." && pwd)"
wrapper=${INSTRUMENTED_WRAPPER:-"$script_dir/run-instrumented.sh"}
diagnostics_dir=${INSTRUMENTED_DIAGNOSTICS_DIR:-"$repo_root/app/build/reports/instrumented-diagnostics"}
preserved_dir=${INSTRUMENTED_DIAGNOSTICS_ATTEMPT_ONE_DIR:-"$repo_root/app/build/reports/instrumented-diagnostics-attempt-1"}

# The diagnostics are reused by later attempts, so a summary from an earlier
# invocation could otherwise authorize a retry for a failure that wrote none.
# They are build outputs and are cleared before every invocation.
rm -rf "$preserved_dir" "$diagnostics_dir" || {
    echo "Could not clear previous diagnostics; not retrying." >&2
    exit 1
}

# The wrapper records the attempt's phase and test evidence in failure.txt.
# Only a watchdog expiry before any test evidence, classified as the known
# installation stall, is retried. A capture that was not healthy or XML that
# could not be inspected confidently also vetoes the retry, because the
# absence of test evidence cannot be concluded from them.
retry_is_justified() {
    local summary="$diagnostics_dir/failure.txt"
    if [[ ! -f $summary ]]; then
        echo "No attempt diagnostics at $summary; not retrying." >&2
        return 1
    fi
    local required
    for required in \
        "phase: gradle" \
        "attempt: 1" \
        "last_started_test: none" \
        "test_start_detected: false" \
        "testcase_xml_present: false" \
        "failed_xml_tests: none" \
        "execution_evidence: false" \
        "logcat_capture_healthy: true" \
        "classification: suspected pre-test installation stall"; do
        if ! grep -qxF "$required" "$summary"; then
            echo "Attempt evidence '$required' is missing; not retrying." >&2
            return 1
        fi
    done
    local xml_state
    xml_state=$(sed -n 's/^connected_xml: //p' "$summary")
    case $xml_state in
        none | empty) ;;
        *)
            echo "Result XML state '$xml_state' is not clearly empty; not retrying." >&2
            return 1
            ;;
    esac
    # The inner runner already retries once; a second outer retry would exceed
    # the intended limit. Failed preservation means the evidence is incomplete.
    if [[ $(cat "$diagnostics_dir/essential-evidence.txt" 2> /dev/null) != ok ]]; then
        echo "Essential diagnostics were not preserved; not retrying." >&2
        return 1
    fi
    return 0
}

status=0
bash "$wrapper" "$@" || status=$?

if ((status == 124)) && retry_is_justified; then
    # The second attempt reuses the diagnostics directory, so keep the first one.
    if ! rm -rf "$preserved_dir" || ! cp -a "$diagnostics_dir" "$preserved_dir"; then
        echo "Could not preserve the first attempt's diagnostics; not retrying." >&2
        exit "$status"
    fi
    echo "Pre-test installation stall; retrying the instrumented run once on the warm emulator." >&2
    bash "$wrapper" "$@"
    exit $?
fi

exit "$status"
