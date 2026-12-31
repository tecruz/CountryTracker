#!/usr/bin/env bash
# Runs the instrumented wrapper, retrying once only after a documented pre-test stall.
#
# Exit 124 alone is not enough: the inner classifier publishes an explicit
# outer-retry authorization, and only a watchdog expiry before any test
# evidence, with either connected installation evidence or the API 24
# connected-setup signature and a positively online device, is authorized;
# conflicting transport, APK-rejection, runtime or build failure always veto.
# A slow or hung test is never silently rerun. The first attempt's diagnostics
# and connected results are preserved, then the application and test packages
# are removed from the single online emulator, before the second attempt starts.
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
        "exit_code=124" \
        "last_started_test=none" \
        "test_start_detected=false" \
        "test_marker_detected=false" \
        "testcase_xml_present=false" \
        "failed_xml_tests=none" \
        "execution_evidence=false" \
        "terminal_build_failed=false" \
        "logcat_capture_healthy=true" \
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

    local classification=${fields[classification]-}
    local installation_evidence=${fields[installation_evidence]-}
    case $classification in
        "suspected pre-test installation stall")
            if [[ $installation_evidence != true ]]; then
                echo "Attempt evidence 'installation_evidence: true' is missing or contradicted; not retrying." >&2
                return 1
            fi
            if [[ ${fields[device_online_at_failure]-} != true ]]; then
                echo "Attempt evidence 'device_online_at_failure: true' is missing or contradicted; not retrying." >&2
                return 1
            fi
            ;;
        "suspected pre-test connected stall")
            if [[ $installation_evidence != false ]]; then
                echo "Attempt evidence 'installation_evidence: false' is missing or contradicted; not retrying." >&2
                return 1
            fi
            for required in \
                "api_level=24" \
                "gradle_task=connectedDebugAndroidTest" \
                "connected_phase_reached=true" \
                "device_online_at_failure=true"; do
                key=${required%%=*}
                expected=${required#*=}
                if [[ ${fields[$key]-} != "$expected" ]]; then
                    echo "Attempt evidence '$key: $expected' is missing or contradicted; not retrying." >&2
                    return 1
                fi
            done
            ;;
        "")
            echo "Attempt evidence 'classification' is missing; not retrying." >&2
            return 1
            ;;
        *)
            echo "Attempt evidence 'classification: $classification' is unsupported; not retrying." >&2
            return 1
            ;;
    esac

    case ${fields[connected_xml]-} in
        none | empty) ;;
        *)
            echo "Result XML state '${fields[connected_xml]-missing}' is not clearly empty; not retrying." >&2
            return 1
            ;;
    esac
    # Defense in depth: a terminal Gradle footer contradicts a watchdog retry
    # even if an older or malformed summary still claims authorization. The
    # field is also required false above.
    if [[ ${fields[terminal_build_failed]-} != false ]]; then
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

cleanup_command_timeout="${INSTRUMENTED_CLEANUP_COMMAND_TIMEOUT:-15}"
if [[ ! $cleanup_command_timeout =~ ^[1-9][0-9]*$ ]]; then
    cleanup_command_timeout=15
fi
cleanup_total_timeout="${INSTRUMENTED_CLEANUP_TOTAL_TIMEOUT:-45}"
if [[ ! $cleanup_total_timeout =~ ^[1-9][0-9]*$ ]]; then
    cleanup_total_timeout=45
fi

# Remove only this application's test and application packages from the single
# positively identified online emulator. Every adb call is individually bounded
# and the whole preparation is capped. Failure to establish package absence is
# a failed preparation: the caller keeps the original watchdog status and never
# launches a second Gradle execution.
prepare_emulator_for_outer_retry() {
    local deadline=$(( $(date +%s) + cleanup_total_timeout ))
    local started_utc finished_utc serial="" selected_state=""
    local requested_serial="${ANDROID_SERIAL:-}"
    local cleanup_ok=false failure_reason=""
    local before_app=unknown before_test=unknown
    local after_app=unknown after_test=unknown
    local test_uninstall_status="not-run" test_uninstall_output=""
    local app_uninstall_status="not-run" app_uninstall_output=""
    local query_app=false query_test=false
    local cleanup_output="" cleanup_status=0 cleanup_file="$preserved_dir/retry-cleanup.txt"
    local active_cleanup_pid="" active_capture_file=""
    local defer_cancellation=false pending_cancellation_status=""
    started_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)

    terminate_cleanup_group() {
        local pid=$1
        [[ -n $pid ]] || return 0
        if kill -0 -- "-$pid" 2> /dev/null; then
            kill -TERM -- "-$pid" 2> /dev/null || true
            local i
            for i in 1 2 3 4 5; do
                kill -0 -- "-$pid" 2> /dev/null || break
                sleep 0.1
            done
            kill -KILL -- "-$pid" 2> /dev/null || true
        else
            kill -TERM "$pid" 2> /dev/null || true
        fi
    }

    # Preserve any enclosing TERM/INT behavior while this cleanup layer owns
    # a process group, and restore it as soon as cleanup finishes or cancels.
    local previous_term_trap previous_int_trap
    previous_term_trap=$(trap -p TERM)
    previous_int_trap=$(trap -p INT)

    restore_cleanup_traps() {
        if [[ -n $previous_term_trap ]]; then
            eval "$previous_term_trap"
        else
            trap - TERM
        fi
        if [[ -n $previous_int_trap ]]; then
            eval "$previous_int_trap"
        else
            trap - INT
        fi
    }

    terminate_active_cleanup_probe() {
        local pid=${active_cleanup_pid:-}
        terminate_cleanup_group "$pid"
        active_cleanup_pid=""
    }

    remove_active_capture_file() {
        if [[ -n ${active_capture_file:-} ]]; then
            rm -f -- "$active_capture_file"
            active_capture_file=""
        fi
    }

    # Cancellation (TERM/INT) from the outer job must terminate the separate
    # cleanup probe group too, including TERM-resistant descendants that could
    # otherwise keep the workspace lock descriptor open. Exit with the
    # cancellation status instead of the watchdog status 124.
    handle_cleanup_cancellation() {
        local cancellation_status=$1
        if [[ $defer_cancellation == true ]]; then
            if [[ -z $pending_cancellation_status ]]; then
                pending_cancellation_status=$cancellation_status
            fi
            return 0
        fi
        if [[ -n $pending_cancellation_status ]]; then
            cancellation_status=$pending_cancellation_status
            pending_cancellation_status=""
        fi
        # Ignore further TERM/INT until teardown completes. Re-entering this
        # handler would abandon the forced-kill step and could leak the probe
        # group and its workspace lock descriptor.
        trap '' TERM INT
        terminate_active_cleanup_probe
        remove_active_capture_file
        restore_cleanup_traps
        exit "$cancellation_status"
    }

    # Defer cancellation across the short launch/bookkeeping windows where the
    # probe group PID or capture file is not yet visible to the handler.
    finish_deferred_cleanup_setup() {
        defer_cancellation=false
        if [[ -n $pending_cancellation_status ]]; then
            handle_cleanup_cancellation "$pending_cancellation_status"
        fi
    }
    trap 'handle_cleanup_cancellation 143' TERM
    trap 'handle_cleanup_cancellation 130' INT

    run_bounded_adb() {
        local limit=$1
        shift
        local remaining
        remaining=$((deadline - $(date +%s)))
        cleanup_output=""
        if ((remaining <= 0)); then
            cleanup_output="cleanup deadline exceeded"
            cleanup_status=124
            return 124
        fi
        if ((remaining < limit)); then
            limit=$remaining
        fi
        local rc=0 probe_pid
        defer_cancellation=true
        if ! active_capture_file=$(mktemp "$preserved_dir/.control.retry-cleanup.XXXXXX"); then
            active_capture_file=""
            finish_deferred_cleanup_setup
            cleanup_output="could not create cleanup output capture"
            cleanup_status=1
            return 1
        fi
        finish_deferred_cleanup_setup
        # Run in its own process group and capture output in a file rather than
        # a command-substitution pipe: timeout can exit while TERM-resistant
        # descendants still hold inherited descriptors, and Bash would wait for
        # EOF past the shared cleanup deadline. After the direct probe exits or
        # times out, terminate every surviving member of its process group.
        defer_cancellation=true
        timeout --signal=TERM --kill-after=2s "${limit}s" adb "$@" \
            > "$active_capture_file" 2>&1 &
        probe_pid=$!
        active_cleanup_pid=$probe_pid
        finish_deferred_cleanup_setup
        wait "$probe_pid" || rc=$?
        terminate_cleanup_group "$probe_pid"
        active_cleanup_pid=""
        cleanup_output=$(< "$active_capture_file")
        rm -f -- "$active_capture_file"
        active_capture_file=""
        cleanup_status=$rc
        return "$rc"
    }

    cleanup_one_line() {
        local value=${1//$'\r'/}
        value=${value//$'\n'/ | }
        if ((${#value} > 400)); then
            value="${value:0:400}..."
        fi
        printf '%s' "$value"
    }

    uninstall_outcome() {
        local status=$1 after=$2
        if [[ $status == not-run ]]; then
            echo not-run
        elif ((status == 0)); then
            echo success
        elif ((status == 124 || status == 137)); then
            echo timed-out
        elif [[ $after == false ]]; then
            echo "already absent"
        else
            echo failed
        fi
    }

    write_cleanup_report() {
        finished_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)
        local test_outcome app_outcome content
        test_outcome=$(uninstall_outcome "$test_uninstall_status" "$after_test")
        app_outcome=$(uninstall_outcome "$app_uninstall_status" "$after_app")
        content=$(printf 'started_utc: %s\nfinished_utc: %s\ndevice: %s\nrequested_serial: %s\nbefore_app_installed: %s\nbefore_test_installed: %s\ntest_uninstall: %s\napp_uninstall: %s\ntest_uninstall_status: %s\ntest_uninstall_output: %s\napp_uninstall_status: %s\napp_uninstall_output: %s\nafter_app_installed: %s\nafter_test_installed: %s\ncleanup: %s\ncleanup_reason: %s\n' \
            "$started_utc" "$finished_utc" "${serial:-none}" "${requested_serial:-none}" \
            "$before_app" "$before_test" "$test_outcome" "$app_outcome" \
            "$test_uninstall_status" "$test_uninstall_output" \
            "$app_uninstall_status" "$app_uninstall_output" "$after_app" "$after_test" \
            "$( [[ $cleanup_ok == true ]] && echo successful || echo failed )" \
            "${failure_reason:-none}")
        diag_publish_control_file "$cleanup_file" "$content"
    }

    query_package_state() {
        local label=$1
        query_app=false
        query_test=false
        if ! run_bounded_adb "$cleanup_command_timeout" -s "$serial" \
            shell pm list packages com.tecruz.countrytracker; then
            failure_reason="$label package query failed (exit $cleanup_status)"
            return 1
        fi
        local raw=${cleanup_output//$'\r'/}
        local line package
        while IFS= read -r line; do
            [[ -n $line ]] || continue
            if [[ $line =~ ^package:([A-Za-z0-9_.]+)$ ]]; then
                package=${BASH_REMATCH[1]}
                case $package in
                    com.tecruz.countrytracker) query_app=true ;;
                    com.tecruz.countrytracker.test) query_test=true ;;
                esac
            else
                failure_reason="$label package query returned unexpected output"
                return 1
            fi
        done <<< "$raw"
        return 0
    }

    uninstall_package() {
        local label=$1 package=$2 status=0 output=""
        if ! run_bounded_adb "$cleanup_command_timeout" -s "$serial" uninstall "$package"; then
            status=$cleanup_status
        fi
        output=$(cleanup_one_line "$cleanup_output")
        if [[ $label == test ]]; then
            test_uninstall_status=$status
            test_uninstall_output=$output
        else
            app_uninstall_status=$status
            app_uninstall_output=$output
        fi
        if ((status == 124 || status == 137)); then
            [[ -n $failure_reason ]] || failure_reason="$label package uninstall timed out"
        fi
    }

    if ! run_bounded_adb "$cleanup_command_timeout" devices -l; then
        failure_reason="device list probe failed (exit $cleanup_status)"
    else
        local -a device_serials=() device_states=() device_rests=()
        local line dserial dstate rest matching i
        local selected_rest=""
        while IFS= read -r line; do
            line=${line%$'\r'}
            [[ -n ${line//[[:space:]]/} ]] || continue
            if [[ $line =~ ^[[:space:]]*List[[:space:]]+of[[:space:]]+devices[[:space:]]+attached[[:space:]]*$ ]]; then
                continue
            fi
            read -r dserial dstate rest <<< "$line"
            case ${dstate:-} in
                device | offline | unauthorized | bootloader | recovery | sideload)
                    device_serials+=("$dserial")
                    device_states+=("$dstate")
                    device_rests+=("${rest:-}")
                    ;;
                *)
                    # The implicit target is chosen from this list: a line that
                    # does not parse as a known device state could hide another
                    # attached device, so fail closed instead of ignoring it.
                    failure_reason="unexpected device-list entry: $(cleanup_one_line "$line")"
                    break
                    ;;
            esac
        done <<< "$cleanup_output"
        if [[ -z $failure_reason ]]; then
            if [[ -n $requested_serial ]]; then
                matching=0
                for i in "${!device_serials[@]}"; do
                    if [[ ${device_serials[$i]} == "$requested_serial" ]]; then
                        matching=$((matching + 1))
                        selected_state=${device_states[$i]}
                        selected_rest=${device_rests[$i]}
                    fi
                done
                if ((matching != 1)); then
                    failure_reason="configured device '$requested_serial' is not uniquely present"
                else
                    serial=$requested_serial
                fi
            elif ((${#device_serials[@]} != 1)); then
                failure_reason="expected exactly one connected device, found ${#device_serials[@]}"
            else
                serial=${device_serials[0]}
                selected_state=${device_states[0]}
                selected_rest=${device_rests[0]}
            fi
            if [[ -z $failure_reason && -n $serial ]]; then
                if [[ $selected_state != device ]]; then
                    failure_reason="device '$serial' is not online (state: ${selected_state:-unknown})"
                elif [[ ! $serial =~ ^emulator-[0-9]+$ ]]; then
                    failure_reason="refusing destructive cleanup on non-emulator device '$serial'"
                elif [[ $selected_rest =~ (^|[[:space:]])usb:[^[:space:]]* ]]; then
                    failure_reason="refusing destructive cleanup on device '$serial' with contradictory usb transport evidence"
                fi
            fi
        fi
    fi

    if [[ -z $failure_reason ]]; then
        if query_package_state before; then
            before_app=$query_app
            before_test=$query_test
            uninstall_package test com.tecruz.countrytracker.test
            uninstall_package app com.tecruz.countrytracker
            if [[ -z $failure_reason ]]; then
                if query_package_state after; then
                    after_app=$query_app
                    after_test=$query_test
                    if [[ $after_app == true || $after_test == true ]]; then
                        failure_reason="packages remain installed after cleanup"
                    else
                        cleanup_ok=true
                    fi
                fi
            fi
        fi
    fi

    restore_cleanup_traps
    if ! write_cleanup_report; then
        cleanup_ok=false
        echo "Could not publish retry cleanup diagnostics." >&2
        return 1
    fi
    if [[ $cleanup_ok == true ]]; then
        echo "Emulator package cleanup completed for '$serial'." >&2
        return 0
    fi
    echo "Could not prepare the emulator for the outer retry: ${failure_reason:-cleanup failed}." >&2
    return 1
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
    if ! prepare_emulator_for_outer_retry; then
        echo "Could not establish a clean emulator state; preserving the original watchdog failure." >&2
        exit "$status"
    fi
    attempt_classification=$(sed -n 's/^classification: //p' "$preserved_dir/failure.txt" 2> /dev/null | head -n 1)
    if [[ $attempt_classification == "suspected pre-test connected stall" ]]; then
        echo "Pre-test connected stall; retrying the instrumented run once on the warm emulator." >&2
    else
        echo "Pre-test installation stall; retrying the instrumented run once on the warm emulator." >&2
    fi
    # The outer retry is the only one allowed, so the inner runner must not
    # retry again on its fresh diagnostics directory.
    INSTRUMENTED_DISABLE_RETRY=1 bash "$wrapper" "$@"
    exit $?
fi

exit "$status"
