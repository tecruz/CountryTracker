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
diagnostics_dir=${diagnostics_dir%/}
preserved_dir=${preserved_dir%/}

# The directories below are written and deleted, so each must look like a
# dedicated diagnostics output: absolute, without relative segments, named
# instrumented-diagnostics*, and inside the build or temporary directory.
# Anything else is refused before it is touched.
require_dedicated_dir() {
    local dir=$1
    case $dir in
        /*) ;;
        *)
            echo "Diagnostics path '$dir' is not absolute." >&2
            return 1
            ;;
    esac
    case $dir in
        */. | */.. | */./* | */../*)
            echo "Diagnostics path '$dir' contains a relative segment." >&2
            return 1
            ;;
    esac
    case ${dir##*/} in
        instrumented-diagnostics*) ;;
        *)
            echo "Diagnostics path '$dir' is not an instrumented-diagnostics directory." >&2
            return 1
            ;;
    esac
    local allowed
    for allowed in "$repo_root/app/build" "${TMPDIR:-/tmp}"; do
        allowed=${allowed%/}
        case $dir in
            "$allowed"/*) return 0 ;;
        esac
    done
    echo "Diagnostics path '$dir' is outside the build and temporary directories." >&2
    return 1
}

require_dedicated_dir "$diagnostics_dir" || exit 1
require_dedicated_dir "$preserved_dir" || exit 1
if [[ $diagnostics_dir == "$preserved_dir" || $diagnostics_dir == "$preserved_dir"/* \
    || $preserved_dir == "$diagnostics_dir"/* ]]; then
    echo "Diagnostics paths must not overlap: '$diagnostics_dir' and '$preserved_dir'." >&2
    exit 1
fi

# A previous invocation's archive would otherwise be uploaded as if it belonged
# to this run. The path is validated above, so this only removes a dedicated
# diagnostics directory.
rm -rf "$preserved_dir" || {
    echo "Could not clear the previous attempt archive; not retrying." >&2
    exit 1
}

# The diagnostics are reused by later attempts, so a summary from an earlier
# invocation could otherwise authorize a retry for a failure that wrote none.
# Only known generated entries are removed from the shared directory.
rm -f "$diagnostics_dir/failure.txt" "$diagnostics_dir/essential-evidence.txt" || {
    echo "Could not clear previous diagnostics; not retrying." >&2
    exit 1
}
rm -rf "$diagnostics_dir/attempt-1" || {
    echo "Could not clear previous attempt-1 diagnostics; not retrying." >&2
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
    # Move the first attempt aside instead of copying it, so a recovered run
    # does not leave a failure summary that looks like the retry's own. The
    # archive was cleared at startup, so nothing is deleted here.
    if ! mv "$diagnostics_dir" "$preserved_dir"; then
        echo "Could not preserve the first attempt's diagnostics; not retrying." >&2
        exit "$status"
    fi
    echo "Pre-test installation stall; retrying the instrumented run once on the warm emulator." >&2
    # The outer retry is the only one allowed, so the inner runner must not
    # retry again on its fresh diagnostics directory.
    INSTRUMENTED_DISABLE_RETRY=1 bash "$wrapper" "$@"
    exit $?
fi

exit "$status"
