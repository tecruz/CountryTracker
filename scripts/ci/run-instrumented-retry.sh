#!/usr/bin/env bash
# Runs the instrumented wrapper, retrying once only after a documented pre-test stall.
#
# Exit 124 alone is not enough: the inner classifier publishes an explicit
# outer-retry authorization, and only a watchdog expiry before any test
# evidence, with connected installation evidence and no conflicting transport,
# APK-rejection, runtime or build failure, is authorized. A slow or hung test is
# never silently rerun. The first attempt's diagnostics and connected results
# are preserved before the second attempt starts.
set -u

script_dir="$(cd "$(dirname "$0")" && pwd)"
repo_root="$(cd "$script_dir/../.." && pwd)"
# shellcheck source=scripts/ci/instrumented-diagnostics.sh
source "$repo_root/scripts/ci/instrumented-diagnostics.sh"

# Serialize invocations that share this build workspace before touching any
# shared diagnostics or connected-results state.
diag_acquire_lock "$repo_root" || exit 1
# The inner runner must not clear this layer's sibling archive.
export INSTRUMENTED_DIAGNOSTICS_OUTER_ACTIVE=1

wrapper=${INSTRUMENTED_WRAPPER:-"$script_dir/run-instrumented.sh"}
raw_diagnostics=${INSTRUMENTED_DIAGNOSTICS_DIR:-"$repo_root/app/build/reports/instrumented-diagnostics"}
raw_preserved=${INSTRUMENTED_DIAGNOSTICS_ATTEMPT_ONE_DIR:-"$repo_root/app/build/reports/instrumented-diagnostics-attempt-1"}

trusted_build="$repo_root/app/build"
trusted_temp="${TMPDIR:-/tmp}"

# Both directories are written and deleted, so each must resolve to a distinct,
# symlink-free instrumented-diagnostics directory under a trusted root. The
# canonical paths are compared, not their spellings: repeated separators and
# nested aliases cannot hide an overlap.
diagnostics_dir=$(diag_resolve_directory "$raw_diagnostics" "Diagnostics" "$trusted_build" "$trusted_temp") \
    || exit 1
preserved_dir=$(diag_resolve_directory "$raw_preserved" "Preserved diagnostics" "$trusted_build" "$trusted_temp") \
    || exit 1
if diag_paths_overlap "$diagnostics_dir" "$preserved_dir"; then
    echo "Diagnostics paths must not overlap: '$diagnostics_dir' and '$preserved_dir'." >&2
    exit 1
fi

# Connected test results are copied and then cleared for the retry, so the path
# must be confined to the build tree (rejecting intermediate symlinks) and must
# not overlap either diagnostics directory.
raw_connected="$repo_root/app/build/outputs/androidTest-results/connected"
connected_results_dir=$(diag_resolve_confined_path "$raw_connected" "Connected results" "$trusted_build") \
    || exit 1
if diag_paths_overlap "$connected_results_dir" "$diagnostics_dir" \
    || diag_paths_overlap "$connected_results_dir" "$preserved_dir"; then
    echo "Diagnostics paths must not overlap connected results: '$connected_results_dir'." >&2
    exit 1
fi

# A previous invocation's archive would otherwise be uploaded as if it belonged
# to this run. Only generated entries are cleared: the archive may previously
# have been a live directory containing unrelated files, which are preserved.
diag_clear_archive "$preserved_dir" || {
    echo "Could not clear the previous attempt archive; not retrying." >&2
    exit 1
}

# The diagnostics directory is reused by later attempts. Remove every entry a
# previous invocation could have generated (including its logcat snapshot and
# partial results) so this invocation can never classify stale evidence.
diag_clean_generated_entries "$diagnostics_dir" || {
    echo "Could not clear previous diagnostics; not retrying." >&2
    exit 1
}
diag_prepare_directory "$diagnostics_dir" || {
    echo "Could not prepare diagnostics; not retrying." >&2
    exit 1
}

# The inner classifier records the attempt's phase, test evidence and an
# explicit outer-retry authorization. A retry additionally requires the fields
# that prove the authorization was not produced from conflicting evidence:
# connected installation evidence, no transport failure, no deterministic APK
# rejection, no runtime crash/ANR, no build or dependency failure. A capture
# that was not healthy or XML that could not be inspected confidently also
# vetoes the retry, because absence of test evidence cannot be concluded from
# them.
#
# The summary is parsed once. Every field must occur exactly once: a duplicate
# key (even with the same value) makes the summary contradictory and is
# rejected, so a second `outer_retry_authorized: false` line cannot be hidden
# behind a matching `true` line.
retry_is_justified() {
    local summary="$diagnostics_dir/failure.txt"
    if [[ ! -f $summary || -L $summary ]]; then
        echo "No attempt diagnostics at $summary; not retrying." >&2
        return 1
    fi
    local -A fields=()
    local -A seen=()
    local line key value
    while IFS= read -r line || [[ -n $line ]]; do
        [[ $line =~ ^([a-z_]+)[[:space:]]*:[[:space:]]*(.*)$ ]] || continue
        key=${BASH_REMATCH[1]}
        value=${BASH_REMATCH[2]}
        if [[ -n ${seen[$key]+present} ]]; then
            echo "Attempt evidence '$key' appears more than once; not retrying." >&2
            return 1
        fi
        seen[$key]=1
        fields[$key]=$value
    done < "$summary"

    local required expected
    for required in \
        "phase=gradle" \
        "attempt=1" \
        "last_started_test=none" \
        "test_start_detected=false" \
        "testcase_xml_present=false" \
        "failed_xml_tests=none" \
        "execution_evidence=false" \
        "logcat_capture_healthy=true" \
        "classification=suspected pre-test installation stall" \
        "installation_evidence=true" \
        "transport_failure_evidence=false" \
        "deterministic_rejection_evidence=false" \
        "runtime_conflict_evidence=false" \
        "build_failure_evidence=false" \
        "outer_retry_authorized=true"; do
        key=${required%%=*}
        expected=${required#*=}
        if [[ ${fields[$key]-} != "$expected" ]]; then
            echo "Attempt evidence '$key: $expected' is missing or contradicted; not retrying." >&2
            return 1
        fi
    done
    case ${fields[connected_xml]-} in
        none | empty) ;;
        *)
            echo "Result XML state '${fields[connected_xml]-missing}' is not clearly empty; not retrying." >&2
            return 1
            ;;
    esac
    # Defense in depth: a terminal Gradle footer contradicts a watchdog retry
    # even if an older or malformed summary still claims authorization.
    if [[ ${fields[terminal_build_failed]-false} == true ]]; then
        echo "A terminal Gradle failure was observed; not retrying." >&2
        return 1
    fi
    # The inner runner already retries once; a second outer retry would exceed
    # the intended limit. Failed preservation means the evidence is incomplete.
    if [[ $(cat "$diagnostics_dir/essential-evidence.txt" 2> /dev/null) != ok ]]; then
        echo "Essential diagnostics were not preserved; not retrying." >&2
        return 1
    fi
    return 0
}

# Keep the first attempt's connected results next to its diagnostics before
# clearing the output directory. The second invocation must not inspect XML
# from the failed attempt.
preserve_connected_results() {
    local results=$connected_results_dir
    [[ -n $results ]] || return 0
    [[ -e $results || -L $results ]] || return 0
    # Revalidate immediately before copying and removing: the path was resolved
    # at startup, but no operation may ever follow a symlink component.
    results=$(diag_resolve_confined_path "$results" "Connected results" "$trusted_build") || return 1
    if [[ -L $results || ! -d $results ]]; then
        echo "Connected results path '$results' is not a directory; not retrying." >&2
        return 1
    fi
    diag_prepare_generated_directory "$preserved_dir/connected-results" || return 1
    cp -a "$results/." "$preserved_dir/connected-results/" || return 1
    diag_remove_confined_tree "$results" "Connected results" "$trusted_build"
}

status=0
bash "$wrapper" "$@" || status=$?

if ((status == 124)) && retry_is_justified; then
    # Move only generated entries aside instead of the whole directory, so an
    # unrelated file in the diagnostics directory is never archived and later
    # deleted. The archive was cleared at startup, so nothing is deleted here.
    if ! diag_move_generated_entries "$diagnostics_dir" "$preserved_dir"; then
        echo "Could not preserve the first attempt's diagnostics; not retrying." >&2
        exit "$status"
    fi
    if ! preserve_connected_results; then
        echo "Could not preserve or clear connected results; not retrying." >&2
        exit "$status"
    fi
    echo "Pre-test installation stall; retrying the instrumented run once on the warm emulator." >&2
    # The outer retry is the only one allowed, so the inner runner must not
    # retry again on its fresh diagnostics directory.
    INSTRUMENTED_DISABLE_RETRY=1 bash "$wrapper" "$@"
    exit $?
fi

exit "$status"
