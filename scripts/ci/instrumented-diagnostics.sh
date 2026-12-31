#!/usr/bin/env bash
# Shared path handling for instrumented diagnostics directories.
#
# Sourced by run-instrumented.sh and run-instrumented-retry.sh so both wrappers
# resolve, validate and clean the same directory identically.
#
# A diagnostics path is accepted only when it is absolute, free of `.`/`..`
# segments, named instrumented-diagnostics*, inside a trusted root, and free of
# symlinks (intermediate or leaf) at or below that root. Existing ancestors are
# resolved physically, so repeated separators and equivalent spellings compare
# equal.
#
# Ownership is exclusive: an existing directory is only reused when it carries
# a valid ownership marker written by this wrapper. A directory that already
# exists without that marker is never claimed. Archives are cleared entry by
# entry: only known generated entries (and generated subdirectories carrying
# their own marker) are removed, so unrelated files survive even when a
# previously live directory is later reused as an archive. Generated
# subdirectories carry their own marker so an unrelated subtree that merely
# shares a generated name is kept.

INSTRUMENTED_DIAGNOSTICS_MARKER=.instrumented-diagnostics-owner
INSTRUMENTED_DIAGNOSTICS_MARKER_TEXT="Wrapper-owned instrumented diagnostics; safe to delete."
INSTRUMENTED_GENERATED_MARKER=.instrumented-diagnostics-generated
INSTRUMENTED_GENERATED_MARKER_TEXT="Wrapper-generated instrumented diagnostics entry."

# Collapse repeated separators and drop trailing ones (except for `/`).
diag_normalize_spelling() {
    local path=$1
    while [[ $path == *//* ]]; do
        path=${path//\/\//\/}
    done
    while [[ $path == */ && $path != / ]]; do
        path=${path%/}
    done
    printf '%s\n' "$path"
}

diag_has_relative_segment() {
    case "/$1/" in
        */./* | */../*) return 0 ;;
    esac
    return 1
}

# Print the canonical path without requiring the final component to exist:
# resolve the deepest existing ancestor physically and append the rest.
diag_canonical_path() {
    local path=$1
    local existing=$path suffix=""
    while [[ ! -e $existing && ! -L $existing && $existing != / ]]; do
        suffix="/${existing##*/}$suffix"
        existing=${existing%/*}
        [[ -n $existing ]] || existing=/
    done
    local resolved
    resolved=$(cd -P -- "$existing" 2> /dev/null && pwd -P) || return 1
    printf '%s%s\n' "${resolved%/}" "$suffix"
}

# Refuse a path whose existing components below the trusted root are symlinks
# or non-directories. A symlink above the root is part of the root's own
# identity and is handled by canonicalizing the root.
#
# Components are split with parameter expansion rather than an unquoted `for`
# over `$relative`: with only IFS set, a component containing a glob character
# would still undergo pathname expansion against the current directory.
diag_has_unsafe_component() {
    local path=$1 root=$2
    local relative=${path#"$root"}
    relative=${relative#/}
    local current=$root component rest=$relative
    while [[ -n $rest ]]; do
        component=${rest%%/*}
        if [[ $component == "$rest" ]]; then
            rest=""
        else
            rest=${rest#*/}
        fi
        [[ -n $component ]] || continue
        current="$current/$component"
        if [[ -L $current ]]; then
            return 0
        fi
        if [[ -e $current && ! -d $current ]]; then
            return 0
        fi
    done
    return 1
}

# Resolve a path confined to one of the trusted roots, without requiring a
# diagnostics-style basename. Prints the canonical path.
# Arguments: raw path, label, then one or more trusted roots.
diag_resolve_confined_path() {
    local raw=$1 label=$2
    shift 2
    local path
    path=$(diag_normalize_spelling "$raw")
    case $path in
        /*) ;;
        *)
            echo "$label path '$raw' is not absolute." >&2
            return 1
            ;;
    esac
    if diag_has_relative_segment "$path"; then
        echo "$label path '$raw' contains a relative segment." >&2
        return 1
    fi
    local root matched_root="" root_canonical candidate_canonical
    for root in "$@"; do
        root=$(diag_normalize_spelling "$root")
        case $path in
            "$root" | "$root"/*)
                matched_root=$root
                break
                ;;
        esac
    done
    if [[ -z $matched_root ]]; then
        echo "$label path '$raw' is outside the trusted build and temporary directories." >&2
        return 1
    fi
    if diag_has_unsafe_component "$path" "$matched_root"; then
        echo "$label path '$raw' traverses a symlink or non-directory below '$matched_root'." >&2
        return 1
    fi
    root_canonical=$(diag_canonical_path "$matched_root") || {
        echo "$label path '$raw' cannot be resolved." >&2
        return 1
    }
    candidate_canonical=$(diag_canonical_path "$path") || {
        echo "$label path '$raw' cannot be resolved." >&2
        return 1
    }
    case $candidate_canonical in
        "$root_canonical" | "$root_canonical"/*) ;;
        *)
            echo "$label path '$raw' resolves outside '$matched_root'." >&2
            return 1
            ;;
    esac
    printf '%s\n' "$candidate_canonical"
}

# Resolve and validate one diagnostics directory. Prints the canonical path.
# Arguments: raw path, label, then one or more trusted roots.
diag_resolve_directory() {
    local raw=$1 label=$2
    shift 2
    local path
    path=$(diag_normalize_spelling "$raw")
    case ${path##*/} in
        instrumented-diagnostics*) ;;
        *)
            echo "$label path '$raw' is not an instrumented-diagnostics directory." >&2
            return 1
            ;;
    esac
    diag_resolve_confined_path "$raw" "$label" "$@"
}

# True when two canonical paths are equal or one contains the other.
diag_paths_overlap() {
    local first=$1 second=$2
    [[ $first == "$second" || $first == "$second"/* || $second == "$first"/* ]]
}

# Validate a control marker. It must be a regular file (never a symlink) whose
# first line is exactly the expected text.
diag_marker_is_valid() {
    local dir=$1 marker=$2 text=$3
    local path="$dir/$marker"
    [[ -f $path && ! -L $path ]] || return 1
    [[ $(head -n 1 "$path" 2> /dev/null) == "$text" ]]
}

diag_has_owned_marker() {
    diag_marker_is_valid "$1" "$INSTRUMENTED_DIAGNOSTICS_MARKER" "$INSTRUMENTED_DIAGNOSTICS_MARKER_TEXT"
}

diag_has_generated_marker() {
    diag_marker_is_valid "$1" "$INSTRUMENTED_GENERATED_MARKER" "$INSTRUMENTED_GENERATED_MARKER_TEXT"
}

# Write one marker without ever following or replacing an existing entry.
# A temporary regular file is created in the same directory and moved into
# place with `mv -nT`, which treats the destination as a file and refuses to
# overwrite an existing file or symlink.
diag_write_marker() {
    local dir=$1 marker=$2 text=$3
    local path="$dir/$marker" temp
    if [[ -L $dir || ( -e $dir && ! -d $dir ) ]]; then
        echo "Refusing to write marker in unsafe directory '$dir'." >&2
        return 1
    fi
    if [[ -L $path ]]; then
        echo "Refusing to write marker '$path': it is a symlink." >&2
        return 1
    fi
    if [[ -e $path ]]; then
        if diag_marker_is_valid "$dir" "$marker" "$text"; then
            return 0
        fi
        echo "Refusing to replace marker '$path': its content is not recognized." >&2
        return 1
    fi
    mkdir -p -- "$dir" || return 1
    temp=$(mktemp "$dir/.marker.XXXXXX") || return 1
    if ! printf '%s\n' "$text" > "$temp"; then
        rm -f -- "$temp"
        return 1
    fi
    if ! mv -nT -- "$temp" "$path"; then
        rm -f -- "$temp"
        return 1
    fi
    if [[ -e $temp ]]; then
        # The destination appeared concurrently; never replace it.
        rm -f -- "$temp"
        diag_marker_is_valid "$dir" "$marker" "$text" || {
            echo "Marker '$path' appeared concurrently and is not recognized." >&2
            return 1
        }
    fi
    return 0
}

diag_mark_owned() {
    diag_write_marker "$1" "$INSTRUMENTED_DIAGNOSTICS_MARKER" "$INSTRUMENTED_DIAGNOSTICS_MARKER_TEXT"
}

diag_mark_generated() {
    diag_write_marker "$1" "$INSTRUMENTED_GENERATED_MARKER" "$INSTRUMENTED_GENERATED_MARKER_TEXT"
}

# Publish a small control file atomically. The content is written to a private
# temporary file in the destination directory and renamed over the destination,
# so a preexisting symlink is replaced rather than followed and a reader never
# observes a partially written file.
diag_publish_control_file() {
    local destination=$1 content=$2
    local dir=${destination%/*}
    [[ $dir != "$destination" ]] || dir=.
    [[ -L $destination || ! -d $destination ]] || {
        echo "Refusing to publish control file '$destination': it is a directory." >&2
        return 1
    }
    mkdir -p -- "$dir" || return 1
    local temp
    temp=$(mktemp "$dir/.control.XXXXXX") || return 1
    if ! printf '%s' "$content" > "$temp"; then
        rm -f -- "$temp"
        return 1
    fi
    if ! mv -fT -- "$temp" "$destination"; then
        rm -f -- "$temp"
        return 1
    fi
}

# Create a generated subdirectory, or reuse one that already carries this
# wrapper's generated marker. An existing unmarked directory is never claimed:
# it may hold unrelated data that a later recursive cleanup would delete.
diag_prepare_generated_directory() {
    local dir=$1
    if [[ -L $dir ]]; then
        echo "Generated diagnostics path '$dir' is a symlink." >&2
        return 1
    fi
    if [[ -e $dir ]]; then
        if [[ ! -d $dir ]]; then
            echo "Generated diagnostics path '$dir' is not a directory." >&2
            return 1
        fi
        if ! diag_has_generated_marker "$dir"; then
            echo "Refusing to claim '$dir': it was not generated by this wrapper." >&2
            return 1
        fi
        return 0
    fi
    mkdir -p -- "$dir" || return 1
    diag_mark_generated "$dir"
}

# Create the directory when absent; otherwise only reuse a directory that is
# already wrapper-owned. An unmarked preexisting directory is never claimed.
diag_prepare_directory() {
    local dir=$1
    if [[ -L $dir ]]; then
        echo "Diagnostics path '$dir' is a symlink." >&2
        return 1
    fi
    if [[ -e $dir ]]; then
        if [[ ! -d $dir ]]; then
            echo "Diagnostics path '$dir' is not a directory." >&2
            return 1
        fi
        if ! diag_has_owned_marker "$dir"; then
            echo "Refusing to claim '$dir': it has no valid wrapper ownership marker." >&2
            return 1
        fi
        return 0
    fi
    mkdir -p -- "$dir" || return 1
    diag_mark_owned "$dir"
}

diag_is_generated_entry() {
    case $1 in
        failure.txt | essential-evidence.txt | gradle.log | logcat.txt \
            | logcat-stream.txt | last-tests.txt | .xml-files | .xml-files.* \
            | .marker.* | .control.* | partial-results | stall-dump | attempt-1 \
            | connected-results | emulator-version.txt | adb-devices.txt \
            | getprop.txt | package-manager.txt | package-state.txt \
            | installer-state.txt | device-state.txt | device-storage.txt \
            | retry-cleanup.txt | dmesg.txt | disk.txt | memory.txt)
            return 0
            ;;
    esac
    return 1
}

# Remove only entries this wrapper generates from an owned directory, so an
# unrelated file in a reused directory is never deleted. Generated
# subdirectories are removed only when they carry their own generated marker;
# a symlink entry is removed itself, never followed.
diag_clean_generated_entries() {
    local dir=$1 entry name
    [[ -e $dir || -L $dir ]] || return 0
    if [[ -L $dir || ! -d $dir ]]; then
        return 0
    fi
    # Never clean a directory that this wrapper does not own.
    diag_has_owned_marker "$dir" || return 0
    for entry in "$dir"/* "$dir"/.[!.]* "$dir"/..?*; do
        [[ -e $entry || -L $entry ]] || continue
        name=${entry##*/}
        [[ $name == "$INSTRUMENTED_DIAGNOSTICS_MARKER" ]] && continue
        diag_is_generated_entry "$name" || continue
        if [[ -L $entry ]]; then
            rm -f -- "$entry" || return 1
        elif [[ -d $entry ]]; then
            if diag_has_generated_marker "$entry"; then
                rm -rf -- "$entry" || return 1
            else
                echo "Keeping '$entry': it was not generated by this wrapper." >&2
            fi
        else
            rm -f -- "$entry" || return 1
        fi
    done
}

# Move only generated entries from an owned source into an owned destination.
# Unrelated files stay in the source. A generated-name directory is moved only
# when it carries its own generated marker, so an unrelated subtree that merely
# shares a generated name is never archived (and later removed with the
# archive). Both directories must already be owned or creatable; the destination
# is prepared exclusively.
diag_move_generated_entries() {
    local source=$1 destination=$2 entry name
    diag_has_owned_marker "$source" || {
        echo "Refusing to archive from unowned '$source'." >&2
        return 1
    }
    if [[ -L $destination || ( -e $destination && ! -d $destination ) ]]; then
        echo "Refusing to archive into unsafe '$destination'." >&2
        return 1
    fi
    if [[ -e $destination ]]; then
        if ! diag_has_owned_marker "$destination" \
            && ! diag_has_generated_marker "$destination"; then
            echo "Refusing to archive into unowned '$destination'." >&2
            return 1
        fi
    else
        mkdir -p -- "$destination" || return 1
        diag_mark_owned "$destination" || return 1
    fi
    for entry in "$source"/* "$source"/.[!.]* "$source"/..?*; do
        [[ -e $entry || -L $entry ]] || continue
        name=${entry##*/}
        [[ $name == "$INSTRUMENTED_DIAGNOSTICS_MARKER" ]] && continue
        diag_is_generated_entry "$name" || continue
        # Incomplete marker/control temporaries and symlinks are cleanup
        # material, not evidence; never move them into an archive.
        [[ $name == .marker.* || $name == .control.* ]] && continue
        if [[ -L $entry ]]; then
            continue
        elif [[ -d $entry ]]; then
            if ! diag_has_generated_marker "$entry"; then
                echo "Keeping '$entry': it was not generated by this wrapper." >&2
                continue
            fi
        fi
        [[ $entry == "$destination" ]] && continue
        if [[ -e $destination/$name || -L $destination/$name ]]; then
            echo "Refusing to overwrite '$destination/$name' while archiving." >&2
            return 1
        fi
        mv -- "$entry" "$destination/" || return 1
    done
}

# Clear a previous archive without ever deleting unrelated data. Only known
# generated entries are removed (generated subdirectories only when they carry
# their own marker), and the directory itself is removed only when nothing but
# its ownership marker remains. A directory that was previously a live
# diagnostics directory may contain unrelated files; those are preserved.
diag_clear_archive() {
    local dir=$1
    [[ -e $dir || -L $dir ]] || return 0
    if [[ -L $dir || ! -d $dir ]]; then
        echo "Refusing to clear '$dir': it is not a directory." >&2
        return 1
    fi
    if ! diag_has_owned_marker "$dir"; then
        echo "Refusing to clear '$dir': it was not created by the instrumented wrapper." >&2
        return 1
    fi
    diag_clean_generated_entries "$dir" || return 1
    local entry remaining=0
    for entry in "$dir"/* "$dir"/.[!.]* "$dir"/..?*; do
        [[ -e $entry || -L $entry ]] || continue
        [[ ${entry##*/} == "$INSTRUMENTED_DIAGNOSTICS_MARKER" ]] && continue
        remaining=1
        break
    done
    if ((remaining == 0)); then
        rm -rf -- "$dir" || return 1
    fi
    return 0
}

# Validate a non-diagnostics tree (for example connected test results) before
# removing it. Rejects symlink components below the trusted root and refuses an
# empty path.
diag_remove_confined_tree() {
    local path=$1 label=$2
    shift 2
    [[ -n $path ]] || return 0
    [[ -e $path || -L $path ]] || return 0
    local resolved
    resolved=$(diag_resolve_confined_path "$path" "$label" "$@") || return 1
    if [[ -L $resolved || ! -d $resolved ]]; then
        echo "Refusing to remove '$resolved': it is not a directory." >&2
        return 1
    fi
    rm -rf -- "$resolved"
}

# Serialize wrappers that share a build workspace. The outer wrapper exports
# the held marker and descriptor so its inner child can verify that it really
# inherited the lock instead of trusting the marker alone.
diag_lock_fd=""

# True when the inherited descriptor is open on the expected lock file and
# already carries (or immediately acquires) the lock. A forged marker without a
# matching descriptor is ignored.
diag_inherited_lock_is_valid() {
    local lock_file=$1 fd=$2
    [[ $fd =~ ^[0-9]+$ ]] || return 1
    [[ -e /proc/self/fd/$fd ]] || return 1
    local descriptor_target lock_target
    descriptor_target=$(readlink -f "/proc/self/fd/$fd" 2> /dev/null) || return 1
    lock_target=$(readlink -f "$lock_file" 2> /dev/null) || return 1
    [[ $descriptor_target == "$lock_target" ]] || return 1
    # The descriptor shares the parent's open file description. A nonblocking
    # probe succeeds when that description already owns the lock (or acquires
    # it now); it fails only when another process still holds it.
    flock -n "$fd" 2> /dev/null
}

diag_acquire_lock() {
    local repo_root=$1
    local lock_dir="$repo_root/app/build"
    local lock_file="$lock_dir/instrumented-diagnostics.lock"
    if [[ ${INSTRUMENTED_DIAGNOSTICS_LOCK_HELD:-0} == 1 ]]; then
        if diag_inherited_lock_is_valid "$lock_file" "${INSTRUMENTED_DIAGNOSTICS_LOCK_FD:-}"; then
            diag_lock_fd=${INSTRUMENTED_DIAGNOSTICS_LOCK_FD}
            return 0
        fi
        echo "Ignoring an inherited lock marker without a matching held descriptor." >&2
    fi
    if ! command -v flock > /dev/null 2>&1; then
        echo "flock is unavailable; refusing to run without diagnostics serialization" >&2
        return 1
    fi
    mkdir -p -- "$lock_dir" || return 1
    if [[ -L $lock_file || ( -e $lock_file && ! -f $lock_file ) ]]; then
        echo "Refusing unsafe diagnostics lock '$lock_file'." >&2
        return 1
    fi
    # Append rather than truncate: the lock file's content is never evidence,
    # and opening it must not destroy a concurrent holder's file.
    exec {diag_lock_fd}>> "$lock_file" || return 1
    if ! flock -w 900 "$diag_lock_fd"; then
        echo "Could not acquire the instrumented diagnostics lock under '$lock_dir'." >&2
        return 1
    fi
    export INSTRUMENTED_DIAGNOSTICS_LOCK_HELD=1
    export INSTRUMENTED_DIAGNOSTICS_LOCK_FD=$diag_lock_fd
}
