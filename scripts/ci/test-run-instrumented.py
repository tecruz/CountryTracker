#!/usr/bin/env python3
"""Offline regression tests for ``scripts/ci/run-instrumented.sh``.

The real wrapper, readiness probe and result verifier are copied into a
throwaway repository layout together with fake ``gradlew`` and ``adb``
executables. No Android tooling, emulator or network access is needed.

Run with ``--self-test`` (used by CI) or without arguments.
"""

from __future__ import annotations

import argparse
import os
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import time
from contextlib import contextmanager
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
WRAPPER = REPO_ROOT / "scripts" / "ci" / "run-instrumented.sh"
DIAGNOSTICS_LIBRARY = REPO_ROOT / "scripts" / "ci" / "instrumented-diagnostics.sh"
READINESS = REPO_ROOT / "scripts" / "ci" / "wait-for-emulator.sh"
VERIFIER = REPO_ROOT / "scripts" / "ci" / "verify-instrumented-results.py"

INSTALL_PROPERTY = "-Pandroid.experimental.testOptions.installApkTimeout=120"

OWNER_MARKER = ".instrumented-diagnostics-owner"
OWNER_MARKER_TEXT = "Wrapper-owned instrumented diagnostics; safe to delete."
GENERATED_MARKER = ".instrumented-diagnostics-generated"
GENERATED_MARKER_TEXT = "Wrapper-generated instrumented diagnostics entry."


def own_directory(path: Path) -> None:
    path.mkdir(parents=True, exist_ok=True)
    (path / OWNER_MARKER).write_text(OWNER_MARKER_TEXT + "\n", encoding="utf-8")


def generated_directory(path: Path) -> None:
    path.mkdir(parents=True, exist_ok=True)
    (path / GENERATED_MARKER).write_text(GENERATED_MARKER_TEXT + "\n", encoding="utf-8")

FAKE_GRADLEW = r"""#!/usr/bin/env bash
set -u
state_dir="${FAKE_STATE_DIR:?}"
count_file="$state_dir/gradle-count"
count=0
[[ -f $count_file ]] && count=$(cat "$count_file")
count=$((count + 1))
echo "$count" > "$count_file"
printf '%s\n' "$*" >> "$state_dir/gradle-args.log"
date +%s > "$state_dir/gradle-start-$count"
# Publish the PID atomically so a test can never observe a half-written file.
echo "$$" > "$state_dir/gradle-pid-$count.tmp"
mv "$state_dir/gradle-pid-$count.tmp" "$state_dir/gradle-pid-$count"

plan="$state_dir/gradle-plan"
action=""
if [[ -f $plan ]]; then
  action=$(sed -n "${count}p" "$plan")
fi
[[ -n $action ]] || action=success

# Wait (bounded) until the matching capture has published its first line, so a
# fast action cannot race fake-adb startup. One ready line is appended per
# capture, and this invocation's index is the Gradle invocation count.
ready_deadline=$((SECONDS + 5))
while :; do
  ready_lines=0
  if [[ -f $state_dir/capture-ready.log ]]; then
    ready_lines=$(wc -l < "$state_dir/capture-ready.log")
  fi
  (( ready_lines >= count )) && break
  (( SECONDS >= ready_deadline )) && break
  sleep 0.02
done

installer_exception() {
  cat >&2 <<'EOF'
ConnectedDevice > Installing APK [emulator-5554]
java.lang.RuntimeException: Failed to install APK /tmp/sandbox/app/build/outputs/apk/debug/app-debug.apk: Error: Unable to install the application
	at com.android.tools.idea.testing.AdbApkInstaller.installApk(AdbApkInstaller.kt:41)
AndroidTestRunner failed on emulator-5554
EOF
}

write_result() {
  local kind=$1
  mkdir -p app/build/reports/androidTests/connected
  mkdir -p app/build/outputs/androidTest-results/connected
  case $kind in
    valid)
      cat > app/build/outputs/androidTest-results/connected/TEST-example.SampleTest.xml <<'XML'
<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="example.SampleTest" tests="1" failures="0" errors="0">
  <testcase classname="example.SampleTest" name="passes" time="0.01"/>
</testsuite>
XML
      ;;
    empty)
      cat > app/build/outputs/androidTest-results/connected/TEST-empty.xml <<'XML'
<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="example.SampleTest" tests="0" failures="0" errors="0"/>
XML
      ;;
    testcase)
      cat > app/build/outputs/androidTest-results/connected/TEST-example.SampleTest.xml <<'XML'
<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="example.SampleTest" tests="1" failures="0" errors="0">
  <testcase classname="example.SampleTest" name="passes" time="0.01"/>
</testsuite>
XML
      ;;
    namespaced)
      cat > app/build/outputs/androidTest-results/connected/TEST-namespaced.xml <<'XML'
<?xml version="1.0" encoding="UTF-8"?>
<testsuite xmlns:j="urn:junit" name="example.SampleTest" tests="1" failures="0" errors="0">
  <j:testcase classname="example.SampleTest" name="passes" time="0.01"/>
</testsuite>
XML
      ;;
    contradictory)
      cat > app/build/outputs/androidTest-results/connected/TEST-contradictory.xml <<'XML'
<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="example.SampleTest" tests="1" failures="0" errors="0"/>
XML
      ;;
    truncated)
      printf '%s\n' '<testsuite><testcase classname="example.SampleTest" name="passes"' \
        > app/build/outputs/androidTest-results/connected/TEST-truncated.xml
      ;;
    truncated-namespaced)
      printf '%s\n' '<j:testsuite xmlns:j="urn:junit"><j:testcase classname="example.SampleTest" name="passes"' \
        > app/build/outputs/androidTest-results/connected/TEST-truncated.xml
      ;;
  esac
}

case "$action" in
  success)
    write_result valid
    echo "BUILD SUCCESSFUL"
    exit 0
    ;;
  success-empty)
    write_result empty
    echo "BUILD SUCCESSFUL"
    exit 0
    ;;
  success-no-results | success-without-results)
    echo "BUILD SUCCESSFUL"
    exit 0
    ;;
  installer-failure)
    installer_exception
    # Real Gradle output ends with its terminal footer; it describes the
    # overall outcome and must not veto the explicit installer retry.
    echo "BUILD FAILED in 1m" >&2
    exit 1
    ;;
  installer-failure-no-space-after-colon)
    cat >&2 <<'EOF'
ConnectedDevice > Installing APK [emulator-5554]
java.lang.RuntimeException: Failed to install APK /tmp/sandbox/app/build/outputs/apk/debug/app-debug.apk:Error: Unable to install the application
	at com.android.tools.idea.testing.AdbApkInstaller.installApk(AdbApkInstaller.kt:41)
AndroidTestRunner failed on emulator-5554
EOF
    echo "BUILD FAILED in 1m" >&2
    exit 1
    ;;
  installer-failure-space-path)
    cat >&2 <<'EOF'
ConnectedDevice > Installing APK [emulator-5554]
java.lang.RuntimeException: Failed to install APK /tmp/sandbox/my sandbox/app/build/outputs/apk/debug/app-debug.apk: Error: Unable to install the application
	at com.android.tools.idea.testing.AdbApkInstaller.installApk(AdbApkInstaller.kt:41)
AndroidTestRunner failed on emulator-5554
EOF
    echo "BUILD FAILED in 1m" >&2
    exit 1
    ;;
  installer-failure-space-path-no-provenance)
    echo "> Task :app:connectedDebugAndroidTest FAILED" >&2
    echo "java.lang.RuntimeException: Failed to install APK /tmp/sandbox/my sandbox/app-debug.apk: Error" >&2
    exit 1
    ;;
  installer-failure-second)
    installer_exception
    exit 7
    ;;
  installer-failure-empty-xml)
    write_result empty
    installer_exception
    echo "BUILD FAILED in 1m" >&2
    exit 1
    ;;
  installer-failure-blocked-partial-results)
    # A file where diagnostics wants its partial-results directory makes
    # essential preservation fail during the run (not before it).
    write_result empty
    mkdir -p app/build/reports/instrumented-diagnostics
    echo "not a directory" > app/build/reports/instrumented-diagnostics/partial-results
    installer_exception
    exit 1
    ;;
  installer-failure-testcase-xml)
    write_result testcase
    installer_exception
    exit 1
    ;;
  installer-failure-namespaced-xml)
    write_result namespaced
    installer_exception
    exit 1
    ;;
  installer-failure-contradictory-xml)
    write_result contradictory
    installer_exception
    exit 1
    ;;
  installer-failure-truncated-xml)
    write_result truncated
    installer_exception
    exit 1
    ;;
  installer-failure-truncated-namespaced-xml)
    write_result truncated-namespaced
    installer_exception
    exit 1
    ;;
  installer-failure-transport)
    echo "adb: device offline" >&2
    installer_exception
    exit 1
    ;;
  installer-failure-disconnected)
    echo "adb: error: device 'emulator-5554' disconnected" >&2
    installer_exception
    exit 1
    ;;
  installer-failure-dependency)
    echo "Could not resolve com.example:missing:1.0" >&2
    installer_exception
    exit 1
    ;;
  installer-failure-no-provenance)
    echo "> Task :app:connectedDebugAndroidTest FAILED" >&2
    echo "java.lang.RuntimeException: Failed to install APK /tmp/sandbox/app-debug.apk: Error" >&2
    exit 1
    ;;
  installer-failure-tests-completed)
    echo "1 tests completed, 1 failed" >&2
    installer_exception
    exit 1
    ;;
  installer-failure-instrumentation-status)
    echo "INSTRUMENTATION_STATUS: test=passes" >&2
    echo "INSTRUMENTATION_RESULT: stream=" >&2
    installer_exception
    exit 1
    ;;
  installer-failure-failing-tests)
    echo "There were failing tests." >&2
    installer_exception
    exit 1
    ;;
  installer-failure-individual-result)
    echo "${FAKE_TEST_RESULT_LINE:-example.SampleTest > passes[emulator-5554 - 24] FAILED}" >&2
    installer_exception
    exit 1
    ;;
  installer-failure-testsuites-xml)
    mkdir -p app/build/outputs/androidTest-results/connected
    printf '%s\n' '<testsuites tests="1" failures="1"/>' \
      > app/build/outputs/androidTest-results/connected/TEST-aggregate.xml
    installer_exception
    exit 1
    ;;
  installer-lookalike)
    echo "java.lang.RuntimeException: Failed to install APK foo.apk.bak" >&2
    exit 1
    ;;
  installer-failure-gradle-start-marker)
    echo "12-15 00:00:05.000  100  200 I TestRunner: started: passes(example.SampleTest)" >&2
    installer_exception
    exit 1
    ;;
  installer-failure-big-fatal)
    installer_exception
    echo "FATAL EXCEPTION: main"
    seq 1 5000
    exit 1
    ;;
  installer-failure-exit-127)
    installer_exception
    exit 127
    ;;
  installer-failure-exit-139)
    installer_exception
    exit 139
    ;;
  installer-failure-slow-clear)
    : > "$state_dir/clear-sleep"
    installer_exception
    exit 1
    ;;
  installer-failure-install-failed)
    echo "java.lang.RuntimeException: Failed to install APK /tmp/app.apk: Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]" >&2
    exit 1
    ;;
  transport-failure)
    echo "adb: device offline" >&2
    exit 1
    ;;
  generic-install-activity)
    echo "Running tests on devices"
    echo "Installing APK app-debug.apk"
    exit 1
    ;;
  assertion-failure)
    echo "TestRunner: failed: passes(example.SampleTest)" >&2
    echo "There were failing tests."
    exit 1
    ;;
  failure-with-failed-xml)
    mkdir -p app/build/outputs/androidTest-results/connected
    cat > app/build/outputs/androidTest-results/connected/TEST-example.SampleTest.xml <<'XML'
<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="example.SampleTest" tests="2" failures="1" errors="0">
  <testcase classname="example.SampleTest" name="passes" time="0.01"/>
  <testcase classname="example.SearchTest" name="timesOut" time="10.0">
    <failure>java.util.concurrent.TimeoutException: search timed out</failure>
  </testcase>
</testsuite>
XML
    echo "12-15 00:00:05.000  100  200 I TestRunner: started: preview(example.PreviewTest)"
    echo "12-15 00:00:06.000  100  200 I TestRunner: failed: timesOut(example.SearchTest)"
    echo "There were failing tests."
    exit 1
    ;;
  build-failure)
    echo "Could not resolve com.example:missing:1.0" >&2
    exit 1
    ;;
  hang)
    exec sleep 60
    ;;
  hang-with-api24-connected-setup)
    echo "> Task :app:connectedDebugAndroidTest"
    echo "additionalTestOutput is not supported on this device running API level 24 because the additional test output directory could not be found"
    echo "Running tests on devices: test(AVD) - 7.0"
    exec sleep 60
    ;;
  hang-with-api24-connected-setup-offline)
    : > "$state_dir/device-offline"
    echo "> Task :app:connectedDebugAndroidTest"
    echo "Running tests on devices: test(AVD) - 7.0"
    exec sleep 60
    ;;
  hang-with-api24-connected-setup-state-hang)
    : > "$state_dir/device-state-hang"
    echo "> Task :app:connectedDebugAndroidTest"
    echo "Running tests on devices: test(AVD) - 7.0"
    exec sleep 60
    ;;
  hang-with-api24-connected-setup-state-malformed)
    : > "$state_dir/device-state-malformed"
    echo "> Task :app:connectedDebugAndroidTest"
    echo "Running tests on devices: test(AVD) - 7.0"
    exec sleep 60
    ;;
  hang-with-api24-connected-setup-state-fail)
    : > "$state_dir/device-state-fail"
    echo "> Task :app:connectedDebugAndroidTest"
    echo "Running tests on devices: test(AVD) - 7.0"
    exec sleep 60
    ;;
  hang-with-api24-connected-setup-multiple-devices)
    : > "$state_dir/devices-multiple"
    echo "> Task :app:connectedDebugAndroidTest"
    echo "Running tests on devices: test(AVD) - 7.0"
    exec sleep 60
    ;;
  hang-with-api24-connected-setup-connected-failed)
    echo "> Task :app:connectedDebugAndroidTest"
    echo "Running tests on devices: test(AVD) - 7.0"
    echo "> Task :app:connectedDebugAndroidTest FAILED" >&2
    exec sleep 60
    ;;
  hang-with-api24-connected-setup-gradle-failure)
    echo "> Task :app:connectedDebugAndroidTest"
    echo "Running tests on devices: test(AVD) - 7.0"
    echo "FAILURE: Build failed with an exception." >&2
    exec sleep 60
    ;;
  hang-with-api24-connected-setup-installer-exception)
    echo "> Task :app:connectedDebugAndroidTest"
    echo "Running tests on devices: test(AVD) - 7.0"
    installer_exception
    exec sleep 60
    ;;
  hang-with-api24-connected-setup-build-failure)
    echo "> Task :app:connectedDebugAndroidTest"
    echo "Running tests on devices: test(AVD) - 7.0"
    echo "Could not resolve com.example:missing:1.0" >&2
    exec sleep 60
    ;;
  hang-with-install-and-gradle-multiple-failures)
    echo "Installing APK app-debug.apk"
    echo "> Task :app:connectedDebugAndroidTest"
    echo "Running tests on devices: test(AVD) - 7.0"
    echo "FAILURE: Build completed with 2 failures." >&2
    exec sleep 60
    ;;
  hang-with-install-and-installer-exception-no-space)
    echo "Installing APK app-debug.apk"
    echo "ConnectedDevice > Installing APK [emulator-5554]" >&2
    echo "java.lang.RuntimeException: Failed to install APK /tmp/sandbox/app/build/outputs/apk/debug/app-debug.apk:Error: Unable to install the application" >&2
    echo "	at com.android.tools.idea.testing.AdbApkInstaller.installApk(AdbApkInstaller.kt:41)" >&2
    echo "AndroidTestRunner failed on emulator-5554" >&2
    exec sleep 60
    ;;
  hang-with-install-and-installer-exception-space)
    echo "Installing APK app-debug.apk"
    echo "ConnectedDevice > Installing APK [emulator-5554]" >&2
    echo "java.lang.RuntimeException: Failed to install APK /tmp/sandbox/my sandbox/app/build/outputs/apk/debug/app-debug.apk:Error: Unable to install the application" >&2
    echo "	at com.android.tools.idea.testing.AdbApkInstaller.installApk(AdbApkInstaller.kt:41)" >&2
    echo "AndroidTestRunner failed on emulator-5554" >&2
    exec sleep 60
    ;;
  hang-with-running-tests-qualified)
    echo "Running tests on devices: test(AVD) - 7.0"
    exec sleep 60
    ;;
  hang-with-api24-connected-setup-exit-*)
    echo "> Task :app:connectedDebugAndroidTest"
    echo "Running tests on devices: test(AVD) - 7.0"
    exit "${action##*-}"
    ;;
  hang-with-api24-connected-setup-linked-installed)
    : > "$state_dir/app-installed"
    echo "> Task :app:connectedDebugAndroidTest"
    echo "Running tests on devices: test(AVD) - 7.0"
    exec sleep 60
    ;;
  hang-with-api24-connected-setup-already-exists)
    : > "$state_dir/app-installed"
    echo "> Task :app:connectedDebugAndroidTest"
    echo "Running tests on devices: test(AVD) - 7.0"
    echo "Failure [INSTALL_FAILED_ALREADY_EXISTS: Attempt to re-install com.tecruz.countrytracker without first uninstalling.]" >&2
    exec sleep 60
    ;;
  hang-with-api24-connected-setup-empty-xml)
    write_result empty
    echo "> Task :app:connectedDebugAndroidTest"
    echo "Running tests on devices: test(AVD) - 7.0"
    exec sleep 60
    ;;
  hang-with-api24-connected-setup-blocked-partial-results)
    write_result empty
    mkdir -p app/build/reports/instrumented-diagnostics
    echo "not a directory" > app/build/reports/instrumented-diagnostics/partial-results
    echo "> Task :app:connectedDebugAndroidTest"
    echo "Running tests on devices: test(AVD) - 7.0"
    exec sleep 60
    ;;
  success-requires-clean-install)
    if [[ -f $state_dir/app-installed || -f $state_dir/test-installed ]]; then
      echo "java.lang.RuntimeException: Failed to install APK /tmp/app-debug.apk: Failure [INSTALL_FAILED_ALREADY_EXISTS: Attempt to re-install com.tecruz.countrytracker without first uninstalling.]" >&2
      echo "BUILD FAILED in 1m" >&2
      exit 1
    fi
    write_result valid
    echo "BUILD SUCCESSFUL"
    exit 0
    ;;
  success-after-clean-install-then-fail-xml)
    if [[ -f $state_dir/app-installed || -f $state_dir/test-installed ]]; then
      echo "java.lang.RuntimeException: Failed to install APK /tmp/app-debug.apk: Failure [INSTALL_FAILED_ALREADY_EXISTS: Attempt to re-install com.tecruz.countrytracker without first uninstalling.]" >&2
      echo "BUILD FAILED in 1m" >&2
      exit 1
    fi
    mkdir -p app/build/outputs/androidTest-results/connected
    cat > app/build/outputs/androidTest-results/connected/TEST-example.SampleTest.xml <<'XML'
<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="example.SampleTest" tests="2" failures="1" errors="0">
  <testcase classname="example.SampleTest" name="passes" time="0.01"/>
  <testcase classname="example.SearchTest" name="timesOut" time="10.0">
    <failure>java.util.concurrent.TimeoutException: search timed out</failure>
  </testcase>
</testsuite>
XML
    echo "There were failing tests."
    echo "BUILD FAILED in 1m" >&2
    exit 1
    ;;
  hang-with-installer-text)
    installer_exception
    exec sleep 60
    ;;
  hang-with-transport-text)
    echo "adb: device offline" >&2
    exec sleep 60
    ;;
  hang-with-running-tests)
    echo "Running tests on devices"
    exec sleep 60
    ;;
  hang-with-install-evidence)
    echo "Running tests on devices"
    echo "Installing APK app-debug.apk"
    exec sleep 60
    ;;
  hang-with-install-and-xml)
    write_result empty
    echo "Installing APK app-debug.apk"
    exec sleep 60
    ;;
  hang-with-install-and-transport)
    echo "Installing APK app-debug.apk"
    echo "adb: device offline" >&2
    exec sleep 60
    ;;
  hang-with-install-and-rejection)
    echo "Installing APK app-debug.apk"
    echo "Failure [INSTALL_FAILED_INVALID_APK: Package couldn't be installed]" >&2
    exec sleep 60
    ;;
  hang-with-install-and-fatal)
    echo "Installing APK app-debug.apk"
    echo "FATAL EXCEPTION: main" >&2
    exec sleep 60
    ;;
  hang-with-install-and-anr)
    echo "Installing APK app-debug.apk"
    echo "ANR in com.tecruz.countrytracker (pid 42)" >&2
    exec sleep 60
    ;;
  hang-with-install-and-build-failure)
    echo "Installing APK app-debug.apk"
    echo "Could not resolve com.example:missing:1.0" >&2
    exec sleep 60
    ;;
  hang-with-install-and-build-footer)
    echo "Installing APK app-debug.apk"
    echo "BUILD FAILED in 1m" >&2
    exec sleep 60
    ;;
  hang-with-install-and-ambiguous-xml)
    write_result contradictory
    echo "Installing APK app-debug.apk"
    exec sleep 60
    ;;
  hang-with-package-manager-only)
    echo "PackageManager: unrelated package bookkeeping"
    exec sleep 60
    ;;
  hang-with-other-package-not-installed)
    echo "PackageManager: No package com.example.other installed"
    exec sleep 60
    ;;
  hang-with-other-package-uninstall)
    echo "PackageManager: uninstall com.example.other"
    exec sleep 60
    ;;
  hang-with-other-package-dexopt)
    echo "dexopt BEGIN com.example.other.apk"
    exec sleep 60
    ;;
  hang-with-task-banner-and-other-apk)
    echo "> Task :app:connectedDebugAndroidTest"
    echo "Installing APK com.example.other.apk"
    exec sleep 60
    ;;
  hang-with-target-package-manager-install)
    echo "PackageManager: install com.tecruz.countrytracker"
    exec sleep 60
    ;;
  hang-with-install-and-test-progress)
    echo "Installing APK app-debug.apk"
    echo "Starting 72 tests on Pixel"
    echo "BUILD FAILED in 1m" >&2
    exec sleep 60
    ;;
  hang-with-install-and-fatal-signal)
    echo "Installing APK app-debug.apk"
    echo "Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0 in tid 42 (main)" >&2
    exec sleep 60
    ;;
  hang-with-install-and-adb-closed)
    echo "Installing APK app-debug.apk"
    echo "adb: error: closed" >&2
    exec sleep 60
    ;;
  hang-with-resistant-descendant)
    # A descendant in its own session ignores TERM and keeps the log file
    # descriptor. With a tee pipeline this would keep the wrapper waiting.
    setsid bash -c 'echo $$ > "$FAKE_STATE_DIR/resistant-pid"; trap "" TERM; sleep 30' &
    exec sleep 60
    ;;
  hang-with-testcase-xml-and-install)
    write_result testcase
    echo "Installing APK app-debug.apk"
    exec sleep 60
    ;;
  success-mismatched-xml)
    mkdir -p app/build/reports/androidTests/connected
    mkdir -p app/build/outputs/androidTest-results/connected
    cat > app/build/outputs/androidTest-results/connected/TEST-example.OtherTest.xml <<'XML'
<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="example.OtherTest" tests="1" failures="0" errors="0">
  <testcase classname="example.OtherTest" name="nope" time="0.01"/>
</testsuite>
XML
    echo "BUILD SUCCESSFUL"
    exit 0
    ;;
  sleep-then-installer-failure)
    sleep "${FAKE_GRADLE_SLEEP:-3}"
    installer_exception
    exit 1
    ;;
  *)
    echo "unknown fake gradle action: $action" >&2
    exit 1
    ;;
esac
"""

FAKE_ADB = r"""#!/usr/bin/env bash
set -u
state_dir="${FAKE_STATE_DIR:?}"
printf '%s\n' "$*" >> "$state_dir/adb-args.log"

# Outer-wrapper cleanup binds later destructive commands to a serial.
serial=""
if [[ ${1:-} == -s && $# -ge 3 ]]; then
  serial=$2
  shift 2
fi

spawn_hanging_descendants() {
  echo "$$" >> "$state_dir/diag-descendant-pids.log"
  # The child ignores TERM and can only be reaped by a group KILL.
  bash -c 'trap "" TERM; exec sleep 30' &
  local child=$!
  echo "$child" >> "$state_dir/diag-descendant-pids.log"
  echo "$child" >> "$state_dir/diag-resistant-pids.log"
  wait
}

case "${1:-}" in
  get-state)
    if [[ -f $state_dir/device-state-hang ]]; then
      spawn_hanging_descendants
    elif [[ -f $state_dir/diag-hang-early && -f $state_dir/gradle-count ]]; then
      # Hang a diagnostics-only probe that precedes the logcat snapshot. The
      # gradle-count guard keeps readiness probing unaffected.
      spawn_hanging_descendants
    elif [[ -f $state_dir/device-state-malformed ]]; then
      echo "banana"
    elif [[ -f $state_dir/device-state-fail ]]; then
      echo "error: device offline" >&2
      exit 1
    elif [[ -f $state_dir/devices-multiple ]]; then
      echo "error: more than one device/emulator" >&2
      exit 1
    elif [[ -f $state_dir/device-offline ]]; then
      echo offline
    else
      echo device
    fi
    ;;
  devices)
    echo "List of devices attached"
    if [[ -f $state_dir/devices-multiple ]]; then
      echo "emulator-5554 device"
      echo "emulator-5556 device"
    elif [[ -f $state_dir/device-offline ]]; then
      echo "emulator-5554 offline"
    else
      echo "emulator-5554 device"
    fi
    ;;
  uninstall)
    package=${2:-}
    case $package in
      com.tecruz.countrytracker.test)
        if [[ -f $state_dir/test-uninstall-hang ]]; then
          sleep 30
        fi
        if [[ -f $state_dir/test-installed ]]; then
          if [[ -f $state_dir/test-uninstall-fails ]]; then
            echo "Failure [DELETE_FAILED_INTERNAL_ERROR]" >&2
            exit 1
          fi
          rm -f "$state_dir/test-installed"
          echo "Success"
          exit 0
        fi
        echo "Failure [DELETE_FAILED_INTERNAL_ERROR]" >&2
        exit 1
        ;;
      com.tecruz.countrytracker)
        if [[ -f $state_dir/app-uninstall-hang ]]; then
          sleep 30
        fi
        if [[ -f $state_dir/app-installed ]]; then
          if [[ -f $state_dir/app-uninstall-fails ]]; then
            echo "Failure [DELETE_FAILED_INTERNAL_ERROR]" >&2
            exit 1
          fi
          rm -f "$state_dir/app-installed"
          echo "Success"
          exit 0
        fi
        echo "Failure [DELETE_FAILED_INTERNAL_ERROR]" >&2
        exit 1
        ;;
      *)
        echo "Failure [DELETE_FAILED_INTERNAL_ERROR]" >&2
        exit 1
        ;;
    esac
    ;;
  shell)
    shift
    case "$*" in
      "getprop sys.boot_completed")
        if [[ -f $state_dir/device-offline ]]; then
          echo 0
        else
          echo 1
        fi
        ;;
      "getprop ro.debuggable")
        if [[ -f $state_dir/not-debuggable ]]; then
          echo 0
        else
          echo 1
        fi
        ;;
      getprop)
        echo "[ro.build.version.sdk]: [24]"
        ;;
      "pm path android")
        echo "package:/system/framework/framework-res.apk"
        ;;
      "pm path com.tecruz.countrytracker")
        if [[ -f $state_dir/app-installed ]]; then
          echo "package:/data/app/~~x/com.tecruz.countrytracker-x/base.apk"
        fi
        ;;
      "pm path com.tecruz.countrytracker.test")
        if [[ -f $state_dir/test-installed ]]; then
          echo "package:/data/app/~~x/com.tecruz.countrytracker.test-x/base.apk"
        fi
        ;;
      "pm path android; pm path com.tecruz.countrytracker")
        echo "package:/system/framework/framework-res.apk"
        if [[ -f $state_dir/app-installed ]]; then
          echo "package:/data/app/~~x/com.tecruz.countrytracker-x/base.apk"
        fi
        ;;
      "pm list packages com.tecruz.countrytracker")
        if [[ -f $state_dir/package-query-hang ]]; then
          spawn_hanging_descendants
        elif [[ -f $state_dir/package-query-fails ]]; then
          echo "Error: Could not access the Package Manager" >&2
          exit 1
        elif [[ -f $state_dir/package-query-malformed ]]; then
          echo "unexpected package output"
        else
          if [[ -f $state_dir/app-installed ]]; then
            echo "package:com.tecruz.countrytracker"
          fi
          if [[ -f $state_dir/test-installed ]]; then
            echo "package:com.tecruz.countrytracker.test"
          fi
        fi
        ;;
      "pidof installd")
        echo 321
        ;;
      "df /data")
        echo "Filesystem     1K-blocks    Used Available Use% Mounted on"
        echo "/dev/block/vda  6000000 1000000   5000000  17% /data"
        ;;
      "dumpsys package")
        if [[ -f $state_dir/dumpsys-package-fails ]]; then
          echo "Unknown dumpsys package command" >&2
          exit 1
        fi
        echo "Packages:"
        if [[ -f $state_dir/app-installed ]]; then
          echo "  Package [com.tecruz.countrytracker] (abc):"
        fi
        echo "  installs=0"
        ;;
      "pidof com.tecruz.countrytracker")
        if [[ -f $state_dir/stall-pid-missing ]]; then
          exit 1
        fi
        if [[ -f $state_dir/pidof-sleep ]]; then
          # Model a dump child that is still running when the monitor is
          # stopped; the test checks that the whole process group dies.
          echo "$$" >> "$state_dir/dump-descendant-pids.log"
          sleep 30 &
          echo "$!" >> "$state_dir/dump-descendant-pids.log"
          wait
          exit 0
        fi
        echo 4242
        ;;
      "run-as com.tecruz.countrytracker kill -3 "*)
        if [[ -f $state_dir/run-as-denied ]]; then
          echo "run-as: package not debuggable" >&2
          exit 1
        fi
        echo "SIGQUIT via run-as $*"
        ;;
      kill\ -3\ *)
        # adbd drops to the shell UID, which cannot signal the app process.
        echo "kill: Operation not permitted" >&2
        exit 1
        ;;
      "run-as com.tecruz.countrytracker ls -t /data/anr")
        if [[ -f $state_dir/run-as-denied || -f $state_dir/run-as-read-denied ]]; then
          echo "ls: /data/anr: Permission denied" >&2
          exit 1
        fi
        if [[ -f $state_dir/anr-unsafe-name ]]; then
          echo "../data/local/tmp/evil"
        else
          echo anr_0
        fi
        ;;
      "run-as com.tecruz.countrytracker cat /data/anr/anr_0")
        if [[ -f $state_dir/run-as-denied || -f $state_dir/run-as-read-denied ]]; then
          echo "cat: /data/anr/anr_0: Permission denied" >&2
          exit 1
        fi
        echo "ANR trace for com.tecruz.countrytracker"
        ;;
      "su 0 ls -t /data/anr")
        if [[ -f $state_dir/su-denied ]]; then
          echo "su: permission denied" >&2
          exit 1
        fi
        if [[ -f $state_dir/anr-unsafe-name ]]; then
          echo "../data/local/tmp/evil"
        else
          echo trace_00
        fi
        ;;
      "su 0 cat /data/anr/"*)
        if [[ -f $state_dir/su-denied ]]; then
          echo "su: permission denied" >&2
          exit 1
        fi
        echo "ANR trace via su for com.tecruz.countrytracker"
        ;;
      "dumpsys activity activities")
        echo "ACTIVITY MANAGER ACTIVITIES"
        echo "  mResumedActivity: ActivityRecord{1 u0 com.tecruz.countrytracker/.MainActivity}"
        ;;
      "dumpsys window")
        echo "WINDOW MANAGER WINDOWS"
        echo "  mCurrentFocus=Window{1 u0 com.tecruz.countrytracker/com.tecruz.countrytracker.MainActivity}"
        echo "  mFocusedApp=ActivityRecord{1 u0 com.tecruz.countrytracker/.MainActivity}"
        ;;
      *)
        echo ""
        ;;
    esac
    ;;
  root)
    echo "adbd is already running as root"
    ;;
  wait-for-device)
    echo "waiting for device"
    ;;
  pull)
    source_path=${2:-}
    destination=${3:-}
    if [[ -n $destination ]]; then
      mkdir -p "$destination"
      echo "ANR trace placeholder for $source_path" > "$destination/anr_0"
    fi
    echo "1 file pulled"
    ;;
  logcat)
    if [[ " $* " == *" -c "* ]]; then
      echo clear >> "$state_dir/logcat-clears.log"
      if [[ -f $state_dir/clear-sleep ]]; then
        sleep "${FAKE_CLEAR_SLEEP:-6}"
      fi
      if [[ -f $state_dir/logcat-clear-fails ]]; then
        exit 1
      fi
      exit 0
    fi
    if [[ " $* " == *" -d "* ]]; then
      if [[ -f $state_dir/diag-hang ]]; then
        spawn_hanging_descendants
      fi
      if [[ -f $state_dir/diag-sleep ]]; then
        sleep 1
      fi
      if [[ -f $state_dir/logcat-snapshot ]]; then
        cat "$state_dir/logcat-snapshot"
      else
        echo "12-15 00:00:02.000  100  200 I ActivityManager: Start proc com.tecruz.countrytracker"
      fi
      exit 0
    fi
    if [[ -n ${FAKE_LOGCAT_START_DELAY:-} ]]; then
      sleep "$FAKE_LOGCAT_START_DELAY"
    fi
    echo "$$" >> "$state_dir/logcat-pids.log"
    echo "12-15 00:00:05.000  100  200 I ActivityManager: start proc com.tecruz.countrytracker"
    if [[ -f $state_dir/logcat-plan ]]; then
      cat "$state_dir/logcat-plan"
    fi
    # Publish readiness only after the initial output (and planned lines) are
    # on disk, so fake Gradle can wait instead of racing capture startup.
    echo ready >> "$state_dir/capture-ready.log"
    if [[ -f $state_dir/logcat-exit-immediately ]]; then
      exit 1
    fi
    trap 'exit 0' TERM
    while :; do
      if [[ -f $state_dir/logcat-tick ]]; then
        sleep "$(cat "$state_dir/logcat-tick")"
        echo "12-15 00:00:06.000  100  200 I TestRunner: finished: tick(example.SampleTest)"
      else
        sleep 0.1
      fi
    done
    ;;
  *)
    exit 0
    ;;
esac
"""
FAKE_RM = r"""#!/usr/bin/env bash
set -u
if [[ -n ${FAKE_RM_SLEEP:-} ]]; then
  for arg in "$@"; do
    if [[ $arg == *androidTest-results/connected* ]]; then
      sleep "$FAKE_RM_SLEEP"
      break
    fi
  done
fi
exec /bin/rm "$@"
"""

SAMPLE_TEST = """package example

class SampleTest {
    @Test
    fun passes() {}
}
"""


def read(path: Path, default: str = "") -> str:
    try:
        return path.read_text(encoding="utf-8")
    except OSError:
        return default


class Sandbox:
    """Isolated repository layout exercising the real wrapper."""

    def __init__(
        self,
        *,
        api: str = "24",
        task: str = "connectedDebugAndroidTest",
        plan: tuple[str, ...] = ("success",),
        logcat_plan: tuple[str, ...] = (),
        timeout: str = "10s",
        retry_min: int | None = None,
        diagnostics_timeout: str = "5s",
        flags: tuple[str, ...] = (),
        env_extra: dict[str, str] | None = None,
    ) -> None:
        self._tmp = tempfile.TemporaryDirectory(prefix="n09-wrapper-")
        self.root = Path(self._tmp.name)
        self.state = self.root / "state"
        self.state.mkdir()
        self.api = api
        self.task = task
        self.timeout = timeout
        self.retry_min = retry_min
        self.diagnostics_timeout = diagnostics_timeout
        self.env_extra = env_extra or {}
        self._restore_modes: list[tuple[Path, int]] = []

        ci_dir = self.root / "scripts" / "ci"
        ci_dir.mkdir(parents=True)
        shutil.copy2(WRAPPER, ci_dir / "run-instrumented.sh")
        shutil.copy2(DIAGNOSTICS_LIBRARY, ci_dir / "instrumented-diagnostics.sh")
        shutil.copy2(READINESS, ci_dir / "wait-for-emulator.sh")
        shutil.copy2(VERIFIER, ci_dir / "verify-instrumented-results.py")

        bin_dir = self.root / "bin"
        bin_dir.mkdir()
        self._write_executable(bin_dir / "adb", FAKE_ADB)
        self._write_executable(bin_dir / "rm", FAKE_RM)
        self._write_executable(self.root / "gradlew", FAKE_GRADLEW)

        source = self.root / "app" / "src" / "androidTest" / "kotlin" / "example" / "SampleTest.kt"
        source.parent.mkdir(parents=True)
        source.write_text(SAMPLE_TEST, encoding="utf-8")

        (self.state / "gradle-plan").write_text("\n".join(plan) + "\n", encoding="utf-8")
        if logcat_plan:
            (self.state / "logcat-plan").write_text(
                "\n".join(logcat_plan) + "\n", encoding="utf-8"
            )
        for flag in flags:
            (self.state / flag).write_text("", encoding="utf-8")

    @staticmethod
    def _write_executable(path: Path, content: str) -> None:
        path.write_text(content, encoding="utf-8")
        path.chmod(0o755)

    def environment(self) -> dict[str, str]:
        env = os.environ.copy()
        # Inherited instrumentation overrides must never redirect this sandbox
        # into another checkout or reuse a parent invocation's lock marker.
        for key in [key for key in env if key.startswith("INSTRUMENTED_")]:
            del env[key]
        env["PATH"] = str(self.root / "bin") + os.pathsep + env["PATH"]
        env["RUNNER_TEMP"] = str(self.root / "runner-temp")
        env["FAKE_STATE_DIR"] = str(self.state)
        env["INSTRUMENTED_GRADLE_TIMEOUT"] = self.timeout
        env["INSTRUMENTED_GRADLE_KILL_AFTER"] = "2s"
        env["INSTRUMENTED_DIAGNOSTICS_TIMEOUT"] = self.diagnostics_timeout
        env["INSTRUMENTED_API_LEVEL"] = self.api
        if self.retry_min is not None:
            env["INSTRUMENTED_RETRY_MIN_REMAINING"] = str(self.retry_min)
        env.pop("ANDROID_HOME", None)
        env.pop("ANDROID_SDK_ROOT", None)
        env.update(self.env_extra)
        return env

    def command(self) -> list[str]:
        return ["bash", str(self.root / "scripts" / "ci" / "run-instrumented.sh"), self.task]

    def run(self, timeout: int = 120) -> subprocess.CompletedProcess[str]:
        return subprocess.run(
            self.command(),
            cwd=self.root,
            env=self.environment(),
            capture_output=True,
            text=True,
            timeout=timeout,
        )

    def start(self) -> subprocess.Popen[str]:
        return subprocess.Popen(
            self.command(),
            cwd=self.root,
            env=self.environment(),
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            start_new_session=True,
        )

    def invocations(self) -> int:
        return int(read(self.state / "gradle-count", "0") or "0")

    def gradle_args(self) -> list[str]:
        return [line for line in read(self.state / "gradle-args.log").splitlines() if line]

    def diagnostics(self) -> Path:
        return self.root / "app" / "build" / "reports" / "instrumented-diagnostics"

    def connected_results(self) -> Path:
        return self.root / "app" / "build" / "outputs" / "androidTest-results" / "connected"

    def failure_text(self, relative: str = "failure.txt") -> str:
        return read(self.diagnostics() / relative)

    def logcat_pids(self) -> list[int]:
        return [
            int(line)
            for line in read(self.state / "logcat-pids.log").splitlines()
            if line.strip().isdigit()
        ]

    def chmod(self, path: Path, mode: int) -> None:
        self._restore_modes.append((path, path.stat().st_mode & 0o7777))
        path.chmod(mode)

    def close(self) -> None:
        for path, mode in reversed(self._restore_modes):
            try:
                path.chmod(mode)
            except OSError:
                pass
        try:
            self._tmp.cleanup()
        except PermissionError:
            # Windows can keep handles briefly after child processes exit. The
            # sandbox is disposable, so teardown never fails a scenario there.
            if os.name != "nt":
                raise
            shutil.rmtree(self._tmp.name, ignore_errors=True)


@contextmanager
def sandbox(**kwargs):
    box = Sandbox(**kwargs)
    try:
        yield box
    finally:
        box.close()


def require(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)


def require_field(text: str, field: str, value: str) -> None:
    require(
        re.search(rf"^{re.escape(field)}: {re.escape(value)}$", text, re.MULTILINE) is not None,
        f"expected '{field}: {value}' in:\n{text}",
    )


def require_no_more_than_two_invocations(box: Sandbox) -> None:
    require(box.invocations() <= 2, f"Gradle invoked {box.invocations()} times")


def require_install_properties(box: Sandbox, task: str) -> None:
    args = box.gradle_args()
    for invocation in args:
        require(task in invocation, f"missing task {task!r} in {invocation!r}")
        require(INSTALL_PROPERTY in invocation, f"missing install property in {invocation!r}")
        require("timeout_msec" not in invocation, f"unexpected timeout_msec in {invocation!r}")


def require_dead_logcat(box: Sandbox) -> None:
    for pid in box.logcat_pids():
        try:
            os.kill(pid, 0)
        except ProcessLookupError:
            continue
        except PermissionError:
            continue
        raise AssertionError(f"logcat capture process {pid} survived")


def adb_calls(box: Sandbox) -> list[str]:
    return [line for line in read(box.state / "adb-args.log").splitlines() if line]


def count_adb_calls(box: Sandbox, prefix: str) -> int:
    return sum(1 for call in adb_calls(box) if call.startswith(prefix))


def require_no_adbd_restart(box: Sandbox) -> None:
    calls = adb_calls(box)
    for prefix in ("root", "wait-for-device", "pull /data/anr"):
        require(
            count_adb_calls(box, prefix) == 0,
            f"stall diagnostics must not restart adbd ({prefix}): {calls}",
        )


def require_dead_stall_monitors(box: Sandbox) -> None:
    pid_files = sorted((box.root / "runner-temp").glob("instrumented-stall-monitor.*.pid"))
    require(pid_files, "the stall monitor never started")
    for path in pid_files:
        pid = int(read(path).strip() or "0")
        require(pid > 0, f"invalid monitor pid in {path}")
        # The monitor runs as `bash -c ...`, so its command line does not name
        # run-instrumented.sh; liveness itself is the only reliable check.
        require(not process_is_alive(pid), f"stall monitor process {pid} survived")


def process_is_alive(pid: int) -> bool:
    try:
        stat = Path(f"/proc/{pid}/stat").read_text(encoding="utf-8")
    except OSError:
        return False
    # State is the first field after the parenthesized command name.
    return stat.rsplit(")", 1)[1].split()[0] != "Z"


def require_processes_dead(pids: list[int]) -> None:
    # No grace period: wrapper completion must already mean group termination.
    remaining = [pid for pid in pids if process_is_alive(pid)]
    require(not remaining, f"dump descendants survived: {remaining}")


# --- scenarios ------------------------------------------------------------

SCENARIOS: list[tuple[str, callable]] = []


def scenario(function):
    SCENARIOS.append((function.__name__.replace("_", " "), function))
    return function


def fifo_scenario(function):
    """Like [scenario], but only where POSIX FIFOs exist (not on Windows)."""
    if hasattr(os, "mkfifo"):
        SCENARIOS.append((function.__name__.replace("_", " "), function))
    return function


@scenario
def successful_api24_fixture() -> None:
    with sandbox(api="24", task="connectedDebugAndroidTest") as box:
        result = box.run()
        require(result.returncode == 0, f"expected success, got {result.returncode}\n{result.stdout}")
        require(box.invocations() == 1, f"expected one invocation, got {box.invocations()}")
        require_install_properties(box, "connectedDebugAndroidTest")
        require("API 24 inventory complete: 1 eligible tests" in result.stdout, result.stdout)
        require_dead_logcat(box)


@scenario
def successful_api37_fixture() -> None:
    with sandbox(api="37.0", task="jacocoAndroidTestReport") as box:
        result = box.run()
        require(result.returncode == 0, f"expected success, got {result.returncode}\n{result.stdout}")
        require(box.invocations() == 1, f"expected one invocation, got {box.invocations()}")
        require_install_properties(box, "jacocoAndroidTestReport")
        require("1 instrumented tests executed" in result.stdout, result.stdout)
        require("inventory complete" not in result.stdout, "API 37 must not enforce the API 24 inventory")


@scenario
def explicit_installer_failure_followed_by_success() -> None:
    with sandbox(
        plan=("installer-failure", "success"),
        retry_min=1,
        timeout="60s",
        flags=("diag-sleep",),
    ) as box:
        result = box.run()
        output = result.stdout + result.stderr
        require(result.returncode == 0, f"expected recovery, got {result.returncode}\n{output}")
        require(box.invocations() == 2, f"expected two invocations, got {box.invocations()}")
        require_install_properties(box, "connectedDebugAndroidTest")
        require(box.failure_text("attempt-1/failure.txt") != "", "attempt-1 diagnostics missing")
        require_field(box.failure_text("attempt-1/failure.txt"), "retry", "yes")
        require_field(box.failure_text("attempt-1/failure.txt"), "attempt", "1")
        # The fixture ends with Gradle's ordinary terminal footer: it is
        # recorded as a watchdog contradiction but must not veto this retry.
        require_field(box.failure_text("attempt-1/failure.txt"), "terminal_build_failed", "true")
        require_field(box.failure_text("attempt-1/failure.txt"), "build_failure_evidence", "false")
        require_field(
            box.failure_text("attempt-1/failure.txt"),
            "classification",
            "confirmed installer failure",
        )
        require_field(
            box.failure_text("attempt-1/failure.txt"),
            "retry_reason",
            "explicit pre-instrumentation installer failure",
        )
        require("Recovered on attempt 2" in output, output)
        require("classification: confirmed installer failure" in output, output)
        require("retry: yes" in output, output)
        require(
            "retry_reason: explicit pre-instrumentation installer failure" in output, output
        )
        require(output.count("instrumented tests executed") == 1, output)

        # The second watchdog comes from the first deadline and is reduced by
        # Gradle execution plus diagnostics collection.
        remaining = [
            int(match.group(1))
            for match in re.finditer(r"Gradle attempt \d+: task=\S+ remaining=(\d+)s", output)
        ]
        require(len(remaining) == 2, f"expected two watchdog values: {remaining}")
        require(remaining[1] < remaining[0], f"second watchdog not reduced: {remaining}")
        require_dead_logcat(box)


@scenario
def caller_can_disable_the_inner_retry() -> None:
    with sandbox(
        plan=("installer-failure", "success"),
        retry_min=1,
        timeout="60s",
        env_extra={"INSTRUMENTED_DISABLE_RETRY": "1"},
    ) as box:
        result = box.run()
        require(result.returncode == 1, f"expected the installer failure, got {result.returncode}")
        require(box.invocations() == 1, f"retry must be disabled, got {box.invocations()}")
        require_field(box.failure_text(), "retry", "no")
        require_field(box.failure_text(), "retry_reason", "retry disabled by caller")


@scenario
def explicit_installer_failure_with_valid_empty_suite_xml() -> None:
    with sandbox(plan=("installer-failure-empty-xml", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 0, f"expected recovery, got {result.returncode}\n{result.stdout}")
        require(box.invocations() == 2, f"expected two invocations, got {box.invocations()}")
        require_field(box.failure_text("attempt-1/failure.txt"), "connected_xml", "empty")
        require_field(box.failure_text("attempt-1/failure.txt"), "retry", "yes")


@scenario
def explicit_installer_failure_on_both_attempts_propagates_second_status() -> None:
    with sandbox(plan=("installer-failure", "installer-failure-second"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 7, f"expected second failure status 7, got {result.returncode}")
        require(box.invocations() == 2, f"expected two invocations, got {box.invocations()}")
        require(box.failure_text() != "", "final diagnostics missing")
        require_field(box.failure_text(), "attempt", "2")
        require_field(box.failure_text(), "retry", "no")
        require_field(box.failure_text(), "retry_reason", "retry already consumed")
        require_field(box.failure_text(), "exit_code", "7")
        require(box.failure_text("attempt-1/failure.txt") != "", "attempt-1 diagnostics lost")


@scenario
def installer_failure_followed_by_different_failure() -> None:
    with sandbox(plan=("installer-failure", "assertion-failure"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected second failure, got {result.returncode}")
        require(box.invocations() == 2, f"expected two invocations, got {box.invocations()}")
        require_field(box.failure_text(), "attempt", "2")
        require_field(box.failure_text(), "retry", "no")
        require("failing tests" in box.failure_text("gradle.log").lower()
                or "TestRunner" in box.failure_text("gradle.log"), "second failure evidence missing")


@scenario
def watchdog_expiry_without_xml() -> None:
    with sandbox(plan=("hang",), timeout="2s") as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require(box.invocations() == 1, f"watchdog must not retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry", "no")
        require_field(box.failure_text(), "retry_reason", "watchdog expired")
        require(not (box.diagnostics() / "attempt-1").exists(), "unexpected attempt-1")
        require_dead_logcat(box)


@scenario
def watchdog_expiry_after_device_loss_is_classified_but_not_retried() -> None:
    with sandbox(plan=("hang-with-transport-text",), timeout="2s") as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require(box.invocations() == 1, f"device loss must not retry, got {box.invocations()}")
        require_field(box.failure_text(), "classification", "device lost before test start")
        require_field(box.failure_text(), "outer_retry_authorized", "false")
        require_field(box.failure_text(), "retry", "no")


@scenario
def installer_exception_before_watchdog_expiry() -> None:
    with sandbox(plan=("hang-with-installer-text",), timeout="2s") as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require(box.invocations() == 1, f"watchdog must not retry, got {box.invocations()}")
        require_field(box.failure_text(), "installer_failure_detected", "true")
        require_field(box.failure_text(), "retry", "no")
        require_field(box.failure_text(), "retry_reason", "watchdog expired")


@scenario
def installer_exception_after_test_start_marker_without_xml() -> None:
    marker = "12-15 00:00:05.000  100  200 I TestRunner: started: passes(example.SampleTest)"
    with sandbox(
        plan=("installer-failure", "success"),
        logcat_plan=(marker,),
        retry_min=1,
        timeout="60s",
    ) as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"start marker must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "test_start_detected", "true")
        require_field(box.failure_text(), "retry_reason", "TestRunner start marker observed")
        require("passes(example.SampleTest)" in box.failure_text(), "started test not retained")


@scenario
def installer_exception_with_start_marker_in_gradle_output() -> None:
    with sandbox(plan=("installer-failure-gradle-start-marker", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"start marker must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry_reason", "TestRunner start marker observed")


@scenario
def installer_exception_with_finished_marker_in_streamed_logcat() -> None:
    marker = "12-15 00:00:05.000  100  200 I TestRunner: finished: passes(example.SampleTest)"
    with sandbox(
        plan=("installer-failure", "success"),
        logcat_plan=(marker,),
        retry_min=1,
        timeout="60s",
    ) as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"finished marker must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry_reason", "TestRunner execution marker observed")


@scenario
def installer_exception_with_start_marker_in_diagnostic_snapshot() -> None:
    with sandbox(plan=("installer-failure", "success"), retry_min=1, timeout="60s") as box:
        (box.state / "logcat-snapshot").write_text(
            "12-15 00:00:05.000  100  200 I TestRunner: started: passes(example.SampleTest)\n",
            encoding="utf-8",
        )
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"snapshot start marker must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry_reason", "TestRunner start marker observed")


@scenario
def installer_exception_with_testcase_xml_without_marker() -> None:
    with sandbox(plan=("installer-failure-testcase-xml", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"testcase XML must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "testcase_xml_present", "true")
        require_field(box.failure_text(), "retry_reason", "testcase XML present")
        require(
            (box.diagnostics() / "partial-results" / "TEST-example.SampleTest.xml").exists(),
            "partial XML was not preserved",
        )


@scenario
def installer_exception_with_namespaced_testcase_xml() -> None:
    with sandbox(plan=("installer-failure-namespaced-xml", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"namespaced testcase must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "testcase_xml_present", "true")
        require_field(box.failure_text(), "retry_reason", "testcase XML present")


@scenario
def installer_exception_with_contradictory_suite_counts() -> None:
    with sandbox(plan=("installer-failure-contradictory-xml", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"contradictory XML must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry_reason", "ambiguous result evidence")


@scenario
def installer_exception_with_unreadable_xml_file() -> None:
    with sandbox(plan=("installer-failure-empty-xml", "success"), retry_min=1, timeout="60s") as box:
        results = box.connected_results()
        results.mkdir(parents=True)
        unreadable = results / "TEST-unreadable.xml"
        unreadable.write_text("<testsuite tests='0'/>", encoding="utf-8")
        box.chmod(unreadable, 0o000)
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"unreadable XML must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry_reason", "ambiguous result evidence")


@scenario
def installer_exception_with_unreadable_results_directory() -> None:
    with sandbox(plan=("installer-failure", "success"), retry_min=1, timeout="60s") as box:
        results = box.connected_results()
        blocked = results / "blocked"
        blocked.mkdir(parents=True)
        box.chmod(blocked, 0o000)
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"traversal error must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry_reason", "ambiguous result evidence")


@scenario
def installer_exception_with_truncated_testcase_xml() -> None:
    with sandbox(plan=("installer-failure-truncated-xml", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"truncated XML must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "testcase_xml_present", "true")
        require_field(box.failure_text(), "retry_reason", "testcase XML present")


@scenario
def installer_exception_with_truncated_namespaced_testcase_xml() -> None:
    with sandbox(plan=("installer-failure-truncated-namespaced-xml", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"truncated XML must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "testcase_xml_present", "true")


@scenario
def retry_is_cancelled_when_budget_crosses_during_second_capture_setup() -> None:
    with sandbox(
        plan=("installer-failure-slow-clear", "success"),
        timeout="10s",
        retry_min=5,
        env_extra={"FAKE_CLEAR_SLEEP": "7"},
    ) as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"second attempt must not start, got {box.invocations()}")
        require_field(box.failure_text("attempt-1/failure.txt"), "retry", "yes")
        require_field(box.failure_text(), "retry", "no")
        require_field(box.failure_text(), "retry_reason", "insufficient remaining budget")


@scenario
def installer_exception_with_missing_or_interrupted_capture() -> None:
    with sandbox(
        plan=("installer-failure", "success"),
        retry_min=1,
        timeout="60s",
        flags=("logcat-exit-immediately",),
    ) as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"capture veto expected, got {box.invocations()}")
        require_field(box.failure_text(), "logcat_capture_healthy", "false")
        require_field(box.failure_text(), "retry_reason", "capture unavailable")


@scenario
def logcat_clear_failure_vetoes_retry() -> None:
    with sandbox(
        plan=("installer-failure", "success"),
        retry_min=1,
        timeout="60s",
        flags=("logcat-clear-fails",),
    ) as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"clear failure must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "logcat_capture_healthy", "false")
        require_field(box.failure_text(), "retry_reason", "capture unavailable")
        require("could not clear logcat" in box.failure_text(), box.failure_text())


@scenario
def explicit_adb_transport_failure() -> None:
    with sandbox(plan=("transport-failure",), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"transport failure must not retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry", "no")


@scenario
def installer_failure_containing_explicit_transport_error() -> None:
    with sandbox(plan=("installer-failure-transport", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"transport veto expected, got {box.invocations()}")
        require_field(box.failure_text(), "retry_reason", "adb transport failure")


@scenario
def installer_failure_with_disconnected_device() -> None:
    with sandbox(plan=("installer-failure-disconnected", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"disconnect veto expected, got {box.invocations()}")
        require_field(box.failure_text(), "retry_reason", "adb transport failure")


@scenario
def installer_failure_with_dependency_failure() -> None:
    with sandbox(plan=("installer-failure-dependency", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"dependency veto expected, got {box.invocations()}")
        require_field(box.failure_text(), "retry_reason", "build/dependency failure evidence")


@scenario
def installer_lookalike_message_is_not_authorization() -> None:
    with sandbox(plan=("installer-lookalike", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"lookalike must not retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry_reason", "no explicit installer exception")


@scenario
def installer_message_without_connected_provenance_is_not_authorization() -> None:
    with sandbox(plan=("installer-failure-no-provenance", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"missing provenance must not retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry_reason", "no explicit installer exception")
        require(
            "> Task :app:connectedDebugAndroidTest FAILED" in box.failure_text("gradle.log"),
            "the negative fixture must contain the ordinary task banner",
        )


@scenario
def large_log_with_fatal_exception_vetoes_retry() -> None:
    with sandbox(plan=("installer-failure-big-fatal", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"fatal exception must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry_reason", "conflicting failure evidence")


@scenario
def gradle_status_127_is_not_retried() -> None:
    with sandbox(plan=("installer-failure-exit-127", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 127, f"expected status 127, got {result.returncode}")
        require(box.invocations() == 1, f"status 127 must not retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry", "no")
        require_field(box.failure_text(), "retry_reason", "Gradle status 127 is not an ordinary failure")


@scenario
def gradle_status_139_is_not_retried() -> None:
    with sandbox(plan=("installer-failure-exit-139", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 139, f"expected status 139, got {result.returncode}")
        require(box.invocations() == 1, f"status 139 must not retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry", "no")
        require_field(box.failure_text(), "retry_reason", "Gradle status 139 is not an ordinary failure")


@scenario
def deterministic_apk_rejection() -> None:
    with sandbox(plan=("installer-failure-install-failed", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"rejection must not retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry_reason", "deterministic APK rejection")


@scenario
def generic_timeout_or_unrelated_installation_message() -> None:
    with sandbox(plan=("generic-install-activity", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"activity alone must not retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry_reason", "no explicit installer exception")


@scenario
def assertion_failure_or_runtime_crash() -> None:
    with sandbox(plan=("assertion-failure", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"assertion failure must not retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry", "no")


@scenario
def build_or_dependency_failure() -> None:
    with sandbox(plan=("build-failure", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"build failure must not retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry", "no")


@scenario
def readiness_failure() -> None:
    with sandbox(flags=("device-offline",), env_extra={
        "EMULATOR_READY_TIMEOUT_SECONDS": "2",
        "EMULATOR_POLL_SECONDS": "1",
        "ADB_TIMEOUT_SECONDS": "2",
    }) as box:
        result = box.run()
        require(result.returncode != 0, f"expected readiness failure, got {result.returncode}")
        require(box.invocations() == 0, f"Gradle must not run, got {box.invocations()}")
        require_field(box.failure_text(), "classification", "boot/readiness failure")


@scenario
def failed_result_verification() -> None:
    with sandbox(plan=("success-no-results",), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode != 0, f"expected verification failure, got {result.returncode}")
        require(box.invocations() == 1, f"verification failure must not retry, got {box.invocations()}")
        require_field(box.failure_text(), "classification", "result-verification failure")


@scenario
def successful_second_invocation_without_fresh_valid_results() -> None:
    with sandbox(
        plan=("installer-failure-empty-xml", "success-no-results"),
        retry_min=1,
        timeout="60s",
    ) as box:
        result = box.run()
        output = result.stdout + result.stderr
        require(result.returncode != 0, f"expected verification failure, got {result.returncode}")
        require(box.invocations() == 2, f"expected two invocations, got {box.invocations()}")
        require(box.failure_text("attempt-1/failure.txt") != "", "attempt-1 diagnostics lost")
        require_field(box.failure_text(), "attempt", "2")
        require_field(box.failure_text(), "retry", "no")
        require_field(box.failure_text(), "retry_reason", "result-verification failure")
        require_field(box.failure_text(), "classification", "result-verification failure")
        require_field(box.failure_text(), "installer_failure_detected", "false")
        require_field(box.failure_text(), "timeout_details", "none")
        require("Recovered on attempt 2" not in output, output)
        require("no executed instrumented tests" in output
                or "connected test report directory not found" in output, output)


@scenario
def hanging_diagnostic_command_remains_bounded_and_preserves_evidence() -> None:
    started = time.monotonic()
    with sandbox(
        plan=("installer-failure-empty-xml", "success"),
        timeout="20s",
        retry_min=1,
        diagnostics_timeout="3s",
        flags=("diag-hang",),
    ) as box:
        result = box.run()
        elapsed = time.monotonic() - started
        require(result.returncode == 0, f"expected recovery, got {result.returncode}\n{result.stdout}")
        require(elapsed < 30, f"diagnostics were not bounded: {elapsed:.1f}s")
        require(box.invocations() == 2, f"expected retry, got {box.invocations()}")
        attempt_one = box.diagnostics() / "attempt-1"
        for name in ("gradle.log", "logcat-stream.txt", "last-tests.txt"):
            require((attempt_one / name).exists(), f"attempt-1/{name} was not preserved")
        require(
            (attempt_one / "partial-results" / "TEST-empty.xml").exists(),
            "attempt-1 partial XML was not preserved",
        )


@scenario
def failed_essential_preservation_vetoes_retry() -> None:
    with sandbox(plan=("installer-failure-blocked-partial-results", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"preservation failure must not retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry", "no")
        require_field(box.failure_text(), "retry_reason", "diagnostics preservation failed")
        require(
            (box.connected_results() / "TEST-empty.xml").exists(),
            "original results were removed without preservation",
        )


@scenario
def resistant_descendant_does_not_extend_the_watchdog() -> None:
    started = time.monotonic()
    with sandbox(plan=("hang-with-resistant-descendant",), timeout="2s") as box:
        try:
            result = box.run()
            elapsed = time.monotonic() - started
            require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
            require(elapsed < 20, f"descendant extended the watchdog: {elapsed:.1f}s")
        finally:
            resistant = read(box.state / "resistant-pid").strip()
            if resistant.isdigit():
                try:
                    os.killpg(int(resistant), signal.SIGKILL)
                except ProcessLookupError:
                    pass


@scenario
def watchdog_without_installation_evidence_is_not_an_installation_stall() -> None:
    with sandbox(plan=("hang-with-running-tests",), timeout="2s") as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "retry", "no")
        require(
            "classification: suspected pre-test installation stall" not in box.failure_text(),
            box.failure_text(),
        )


@scenario
def watchdog_with_installation_evidence_is_an_installation_stall() -> None:
    with sandbox(plan=("hang-with-install-evidence",), timeout="2s") as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "retry", "no")
        require_field(
            box.failure_text(),
            "classification",
            "suspected pre-test installation stall",
        )
        require_field(box.failure_text(), "installation_evidence", "true")
        require_field(box.failure_text(), "outer_retry_authorized", "true")
        require_field(
            box.failure_text(),
            "outer_retry_reason",
            "watchdog expired during connected installation",
        )


@scenario
def watchdog_with_transport_conflict_is_not_authorized() -> None:
    with sandbox(plan=("hang-with-install-and-transport",), timeout="2s") as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "transport_failure_evidence", "true")
        require_field(box.failure_text(), "outer_retry_authorized", "false")
        require(
            "classification: suspected pre-test installation stall" not in box.failure_text(),
            box.failure_text(),
        )


@scenario
def watchdog_with_deterministic_rejection_is_not_authorized() -> None:
    with sandbox(plan=("hang-with-install-and-rejection",), timeout="2s") as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "deterministic_rejection_evidence", "true")
        require_field(box.failure_text(), "outer_retry_authorized", "false")
        require(
            "classification: suspected pre-test installation stall" not in box.failure_text(),
            box.failure_text(),
        )


@scenario
def watchdog_with_runtime_crash_is_not_authorized() -> None:
    for action in ("hang-with-install-and-fatal", "hang-with-install-and-anr"):
        with sandbox(plan=(action,), timeout="2s") as box:
            result = box.run()
            require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
            require_field(box.failure_text(), "runtime_conflict_evidence", "true")
            require_field(box.failure_text(), "outer_retry_authorized", "false")
            require(
                "classification: suspected pre-test installation stall" not in box.failure_text(),
                box.failure_text(),
            )


@scenario
def watchdog_with_build_failure_is_not_authorized() -> None:
    with sandbox(plan=("hang-with-install-and-build-failure",), timeout="2s") as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "build_failure_evidence", "true")
        require_field(box.failure_text(), "outer_retry_authorized", "false")
        require(
            "classification: suspected pre-test installation stall" not in box.failure_text(),
            box.failure_text(),
        )


@scenario
def terminal_build_failed_vetoes_watchdog_authorization() -> None:
    with sandbox(plan=("hang-with-install-and-build-footer",), timeout="2s") as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "terminal_build_failed", "true")
        require_field(box.failure_text(), "outer_retry_authorized", "false")
        require(
            "classification: suspected pre-test installation stall" not in box.failure_text(),
            box.failure_text(),
        )


@scenario
def watchdog_without_positive_installation_evidence_is_not_authorized() -> None:
    with sandbox(plan=("hang-with-package-manager-only",), timeout="2s") as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "installation_evidence", "false")
        require_field(box.failure_text(), "outer_retry_authorized", "false")


@scenario
def unrelated_package_activity_is_not_installation_evidence() -> None:
    # Each line contains an "install"-looking substring, but none is a
    # connected installation of CountryTracker or its test APK.
    for action in (
        "hang-with-package-manager-only",
        "hang-with-other-package-not-installed",
        "hang-with-other-package-uninstall",
        "hang-with-other-package-dexopt",
    ):
        with sandbox(plan=(action,), timeout="2s") as box:
            result = box.run()
            require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
            require_field(box.failure_text(), "installation_evidence", "false")
            require_field(box.failure_text(), "outer_retry_authorized", "false")
            require(
                "classification: suspected pre-test installation stall" not in box.failure_text(),
                f"{action}: {box.failure_text()}",
            )


@scenario
def installation_provenance_must_be_exact() -> None:
    # A connected task banner cannot authorize an unrelated APK install, and a
    # bare PackageManager package line is not an installation action.
    for action in (
        "hang-with-task-banner-and-other-apk",
        "hang-with-target-package-manager-install",
    ):
        with sandbox(plan=(action,), timeout="2s") as box:
            result = box.run()
            require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
            require_field(box.failure_text(), "installation_evidence", "false")
            require_field(box.failure_text(), "outer_retry_authorized", "false")
            require(
                "classification: suspected pre-test installation stall" not in box.failure_text(),
                f"{action}: {box.failure_text()}",
            )


@scenario
def runtime_conflicts_in_streamed_logcat_veto_installation_stall_authorization() -> None:
    # The test process's ANR and a streamed process crash are runtime evidence
    # even though the app package installed successfully.
    for line in (
        "12-15 00:00:02.000  500  600 E ActivityManager: ANR in com.tecruz.countrytracker.test (pid 42)",
        "12-15 00:00:03.000  500  600 E AndroidRuntime: Process crashed",
    ):
        with sandbox(
            plan=("hang-with-install-evidence",),
            timeout="2s",
            logcat_plan=(line,),
        ) as box:
            result = box.run()
            require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
            require_field(box.failure_text(), "runtime_conflict_evidence", "true")
            require_field(box.failure_text(), "outer_retry_authorized", "false")
            require(
                "classification: suspected pre-test installation stall" not in box.failure_text(),
                f"{line}: {box.failure_text()}",
            )


@scenario
def test_progress_and_build_failure_veto_installation_stall() -> None:
    with sandbox(plan=("hang-with-install-and-test-progress",), timeout="2s") as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "execution_evidence", "true")
        require_field(box.failure_text(), "terminal_build_failed", "true")
        require_field(box.failure_text(), "build_failure_evidence", "false")
        require_field(box.failure_text(), "outer_retry_authorized", "false")
        require(
            "classification: suspected pre-test installation stall" not in box.failure_text(),
            box.failure_text(),
        )


@scenario
def ambiguous_xml_vetoes_installation_stall_authorization() -> None:
    with sandbox(plan=("hang-with-install-and-ambiguous-xml",), timeout="2s") as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "connected_xml", "ambiguous")
        require_field(box.failure_text(), "outer_retry_authorized", "false")
        require(
            "classification: suspected pre-test installation stall" not in box.failure_text(),
            box.failure_text(),
        )


@scenario
def native_fatal_signal_vetoes_installation_stall() -> None:
    with sandbox(plan=("hang-with-install-and-fatal-signal",), timeout="2s") as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "runtime_conflict_evidence", "true")
        require_field(box.failure_text(), "outer_retry_authorized", "false")
        require(
            "classification: suspected pre-test installation stall" not in box.failure_text(),
            box.failure_text(),
        )


@scenario
def closed_adb_connection_vetoes_installation_stall() -> None:
    with sandbox(plan=("hang-with-install-and-adb-closed",), timeout="2s") as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "transport_failure_evidence", "true")
        require_field(box.failure_text(), "outer_retry_authorized", "false")
        require(
            "classification: suspected pre-test installation stall" not in box.failure_text(),
            box.failure_text(),
        )


@scenario
def installation_evidence_in_streamed_logcat_authorizes() -> None:
    with sandbox(
        plan=("hang",),
        timeout="2s",
        logcat_plan=("Installing APK app-debug.apk",),
    ) as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "installation_evidence", "true")
        require_field(box.failure_text(), "outer_retry_authorized", "true")


@scenario
def installation_evidence_in_diagnostic_snapshot_authorizes() -> None:
    with sandbox(plan=("hang",), timeout="2s") as box:
        (box.state / "logcat-snapshot").write_text(
            "Installing APK app-debug.apk\n", encoding="utf-8"
        )
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "installation_evidence", "true")
        require_field(box.failure_text(), "outer_retry_authorized", "true")


@scenario
def conflicting_evidence_in_streamed_logcat_vetoes_installation_stall() -> None:
    with sandbox(
        plan=("hang-with-install-evidence",),
        timeout="2s",
        logcat_plan=("Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR)",),
    ) as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "runtime_conflict_evidence", "true")
        require_field(box.failure_text(), "outer_retry_authorized", "false")


@scenario
def conflicting_evidence_in_diagnostic_snapshot_vetoes_installation_stall() -> None:
    with sandbox(plan=("hang-with-install-evidence",), timeout="2s") as box:
        (box.state / "logcat-snapshot").write_text(
            "Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR)\n", encoding="utf-8"
        )
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "runtime_conflict_evidence", "true")
        require_field(box.failure_text(), "outer_retry_authorized", "false")



@scenario
def installation_evidence_never_overrides_terminal_failure_evidence() -> None:
    cases = (
        ("hang-with-api24-connected-setup-connected-failed", True),
        ("hang-with-api24-connected-setup-gradle-failure", True),
        ("hang-with-api24-connected-setup-installer-exception", True),
        ("hang-with-install-and-gradle-multiple-failures", False),
        ("hang-with-install-and-installer-exception-no-space", False),
        ("hang-with-install-and-installer-exception-space", True),
    )
    for action, streamed_install in cases:
        logcat_plan = ("Installing APK app-debug.apk",) if streamed_install else ()
        with sandbox(
            plan=(action,),
            timeout="2s",
            logcat_plan=logcat_plan,
        ) as box:
            result = box.run()
            require(result.returncode == 124, f"{action}: got {result.returncode}")
            text = box.failure_text()
            require_field(text, "installation_evidence", "true")
            require_field(text, "outer_retry_authorized", "false")
            require_field(text, "outer_retry_reason", "terminal Gradle failure")
            require(
                "classification: suspected pre-test installation stall" not in text,
                f"{action}: {text}",
            )
            require(
                "classification: suspected pre-test connected stall" not in text,
                f"{action}: {text}",
            )


@scenario
def installer_exception_without_space_after_apk_colon_recovers_on_status_one() -> None:
    with sandbox(
        plan=("installer-failure-no-space-after-colon", "success"),
        retry_min=1,
        timeout="60s",
    ) as box:
        result = box.run()
        require(result.returncode == 0, f"expected recovery, got {result.returncode}\n{result.stdout}")
        require(box.invocations() == 2, f"expected two invocations, got {box.invocations()}")
        summary = box.failure_text("attempt-1/failure.txt")
        require_field(summary, "classification", "confirmed installer failure")
        require_field(summary, "retry", "yes")


@scenario
def installer_exception_with_space_in_apk_path_recovers_on_status_one() -> None:
    with sandbox(
        plan=("installer-failure-space-path", "success"),
        retry_min=1,
        timeout="60s",
    ) as box:
        result = box.run()
        require(result.returncode == 0, f"expected recovery, got {result.returncode}\n{result.stdout}")
        require(box.invocations() == 2, f"expected two invocations, got {box.invocations()}")
        summary = box.failure_text("attempt-1/failure.txt")
        require_field(summary, "classification", "confirmed installer failure")
        require_field(summary, "retry", "yes")


@scenario
def installer_exception_with_space_in_apk_path_still_requires_provenance_on_status_one() -> None:
    with sandbox(
        plan=("installer-failure-space-path-no-provenance", "success"),
        retry_min=1,
        timeout="60s",
    ) as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"missing provenance must not retry, got {box.invocations()}")
        require_field(box.failure_text(), "retry_reason", "no explicit installer exception")


@scenario
def stale_diagnostics_do_not_authorize_a_watchdog_retry() -> None:
    # A previous invocation left an installation marker and a retryable
    # summary. Startup must clear them, and this invocation has no installation
    # evidence of its own.
    with sandbox(plan=("hang",), timeout="2s") as box:
        stale = box.diagnostics()
        own_directory(stale)
        (stale / "logcat.txt").write_text("Installing APK app-debug.apk\n", encoding="utf-8")
        (stale / ".xml-files").write_text("stale\n", encoding="utf-8")
        (stale / "failure.txt").write_text(
            "classification: suspected pre-test installation stall\nretry: yes\n",
            encoding="utf-8",
        )
        generated_directory(stale / "partial-results")
        (stale / "partial-results" / "TEST-stale.xml").write_text("<testsuite/>", encoding="utf-8")
        generated_directory(stale / "stall-dump")
        (stale / "stall-dump" / "status.txt").write_text("stall_dump: taken\n", encoding="utf-8")
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "outer_retry_authorized", "false")
        require(
            "classification: suspected pre-test installation stall" not in box.failure_text(),
            box.failure_text(),
        )
        require(
            "Installing APK app-debug.apk" not in read(stale / "logcat.txt"),
            "the stale logcat snapshot was not replaced by this invocation",
        )
        require(not (stale / ".xml-files").exists(), "a stale XML listing survived startup")
        require(
            not (stale / "partial-results" / "TEST-stale.xml").exists(),
            "a stale partial result survived startup",
        )
        require(not (stale / "stall-dump").exists(), "a stale stall dump survived startup")


@scenario
def stale_test_marker_does_not_veto_a_current_installation_stall() -> None:
    # The reverse direction: an old logcat snapshot with a TestRunner marker
    # must not be read when this invocation timed out during installation.
    with sandbox(plan=("hang-with-install-evidence",), timeout="2s") as box:
        stale = box.diagnostics()
        own_directory(stale)
        (stale / "logcat.txt").write_text(
            "12-15 00:00:05.000  100  200 I TestRunner: started: stale(example.StaleTest)\n",
            encoding="utf-8",
        )
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "test_start_detected", "false")
        require_field(box.failure_text(), "outer_retry_authorized", "true")


@scenario
def timed_out_diagnostics_never_classify_from_stale_files() -> None:
    started = time.monotonic()
    with sandbox(
        plan=("hang",),
        timeout="2s",
        diagnostics_timeout="1s",
        flags=("diag-hang-early",),
    ) as box:
        stale = box.diagnostics()
        own_directory(stale)
        (stale / "logcat.txt").write_text("Installing APK app-debug.apk\n", encoding="utf-8")
        (stale / ".xml-files").write_text("stale\n", encoding="utf-8")
        generated_directory(stale / "partial-results")
        (stale / "partial-results" / "TEST-stale.xml").write_text("<testsuite/>", encoding="utf-8")
        result = box.run()
        elapsed = time.monotonic() - started
        require(elapsed < 20, f"the timed-out collector was not bounded: {elapsed:.1f}s")
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "outer_retry_authorized", "false")
        require(
            "classification: suspected pre-test installation stall" not in box.failure_text(),
            box.failure_text(),
        )
        # The hang happens during a diagnostics-only probe before the snapshot
        # probe, so the snapshot command is never reached and a stale snapshot
        # would survive untruncated if startup cleanup or the collector were
        # wrong.
        require(
            all(not call.startswith("logcat -d") for call in adb_calls(box)),
            f"the logcat snapshot probe was reached despite the early hang: {adb_calls(box)}",
        )
        require(
            "Installing APK app-debug.apk" not in read(stale / "logcat.txt"),
            "a stale logcat snapshot survived into the timed-out attempt",
        )
        require(not (stale / ".xml-files").exists(), "a stale XML listing survived")
        require(
            not (stale / "partial-results" / "TEST-stale.xml").exists(),
            "a stale partial result survived into the current attempt",
        )


@scenario
def unmarked_existing_diagnostics_are_not_claimed() -> None:
    with sandbox(plan=("success",)) as box:
        stale = box.diagnostics()
        stale.mkdir(parents=True)
        sentinel = stale / "owner-notes.txt"
        sentinel.write_text("keep", encoding="utf-8")

        result = box.run()

        require(result.returncode == 0, f"expected success, got {result.returncode}\n{result.stdout}")
        require(sentinel.exists(), "an unrelated diagnostics directory was removed")
        require(not (stale / OWNER_MARKER).exists(), "an unrelated directory was claimed")


@scenario
def marker_symlink_is_rejected_without_overwriting_its_target() -> None:
    with sandbox(plan=("success",)) as box:
        stale = box.diagnostics()
        stale.mkdir(parents=True)
        external = box.root / "external.txt"
        external.write_text("do not overwrite", encoding="utf-8")
        (stale / OWNER_MARKER).symlink_to(external)

        result = box.run()

        require(result.returncode == 0, f"expected success, got {result.returncode}\n{result.stdout}")
        require(
            external.read_text(encoding="utf-8") == "do not overwrite",
            "the marker symlink target was overwritten",
        )


@scenario
def unrelated_sentinel_survives_inner_retry_and_next_invocation() -> None:
    with sandbox(
        plan=("installer-failure", "success", "success"),
        retry_min=1,
        timeout="60s",
    ) as box:
        # Establish the unrelated file in a valid owned directory *before* the
        # retrying invocation, so the archival step actually sees it.
        own_directory(box.diagnostics())
        sentinel = box.diagnostics() / "owner-notes.txt"
        sentinel.write_text("keep", encoding="utf-8")

        first = box.run()
        require(first.returncode == 0, f"expected recovery, got {first.returncode}\n{first.stdout}")
        require(box.invocations() == 2, f"expected an inner retry, got {box.invocations()}")
        require(
            not (box.diagnostics() / "attempt-1" / "owner-notes.txt").exists(),
            "an unrelated file was archived with the first attempt",
        )

        second = box.run()

        require(second.returncode == 0, f"expected success, got {second.returncode}\n{second.stdout}")
        require(sentinel.exists(), "a later invocation deleted an unrelated file")
        require(not (box.diagnostics() / "attempt-1").exists(), "the old archive survived")


@scenario
def unmarked_generated_name_subtree_is_preserved() -> None:
    with sandbox(plan=("success",)) as box:
        own_directory(box.diagnostics())
        unrelated = box.diagnostics() / "partial-results" / "owner-data.txt"
        unrelated.parent.mkdir()
        unrelated.write_text("keep", encoding="utf-8")

        result = box.run()

        require(result.returncode == 0, f"expected success, got {result.returncode}\n{result.stdout}")
        require(unrelated.exists(), "an unmarked generated-name subtree was deleted")
        require(
            not (unrelated.parent / GENERATED_MARKER).exists(),
            "an unrelated subtree was claimed as generated",
        )


@scenario
def direct_inner_invocation_clears_a_previous_outer_archive() -> None:
    with sandbox(plan=("success",)) as box:
        sibling = box.root / "app" / "build" / "reports" / "instrumented-diagnostics-attempt-1"
        own_directory(sibling)
        (sibling / "failure.txt").write_text("stale outer archive\n", encoding="utf-8")

        result = box.run()

        require(result.returncode == 0, f"expected success, got {result.returncode}\n{result.stdout}")
        require(not sibling.exists(), "a stale outer archive survived a direct inner invocation")


@scenario
def direct_inner_invocation_uses_outer_archive_defaults_for_custom_diagnostics() -> None:
    with sandbox(plan=("success",)) as box:
        custom = box.root / "app" / "build" / "reports" / "instrumented-diagnostics-custom"
        box.env_extra["INSTRUMENTED_DIAGNOSTICS_DIR"] = str(custom)
        default_archive = box.root / "app" / "build" / "reports" / "instrumented-diagnostics-attempt-1"
        own_directory(default_archive)
        (default_archive / "failure.txt").write_text("stale outer archive\n", encoding="utf-8")

        result = box.run()

        require(result.returncode == 0, f"expected success, got {result.returncode}\n{result.stdout}")
        require(
            not default_archive.exists(),
            "a direct inner invocation with custom diagnostics left the default outer archive",
        )


@scenario
def direct_inner_invocation_clears_a_custom_archive_override() -> None:
    with sandbox(plan=("success",)) as box:
        custom_archive = box.root / "app" / "build" / "reports" / "instrumented-diagnostics-archive-custom"
        box.env_extra["INSTRUMENTED_DIAGNOSTICS_ATTEMPT_ONE_DIR"] = str(custom_archive)
        own_directory(custom_archive)
        (custom_archive / "failure.txt").write_text("stale outer archive\n", encoding="utf-8")

        result = box.run()

        require(result.returncode == 0, f"expected success, got {result.returncode}\n{result.stdout}")
        require(not custom_archive.exists(), "a custom archive override was not cleared")


@scenario
def an_unowned_sibling_archive_is_not_removed() -> None:
    with sandbox(plan=("success",)) as box:
        sibling = box.root / "app" / "build" / "reports" / "instrumented-diagnostics-attempt-1"
        sibling.mkdir(parents=True)
        sentinel = sibling / "owner-data.txt"
        sentinel.write_text("keep", encoding="utf-8")

        result = box.run()

        require(result.returncode == 0, f"expected success, got {result.returncode}\n{result.stdout}")
        require(sentinel.exists(), "an unowned sibling archive was removed")


@scenario
def connected_results_intermediate_symlink_is_not_followed() -> None:
    with sandbox(plan=("success",)) as box:
        outside = box.root / "outside"
        connected = outside / "connected"
        connected.mkdir(parents=True)
        keep = connected / "keep.txt"
        keep.write_text("keep", encoding="utf-8")
        outputs = box.root / "app" / "build" / "outputs"
        outputs.mkdir(parents=True, exist_ok=True)
        (outputs / "androidTest-results").symlink_to(outside, target_is_directory=True)

        result = box.run()

        require(result.returncode == 0, f"expected success, got {result.returncode}\n{result.stdout}")
        require(keep.exists(), "a connected-results symlink was followed and its target changed")


@scenario
def background_capture_cleaned_up_after_interruption() -> None:
    with sandbox(plan=("hang",), timeout="60s") as box:
        process = box.start()
        pid_file = box.state / "gradle-pid-1"
        deadline = time.monotonic() + 15
        while time.monotonic() < deadline:
            if pid_file.exists() and read(pid_file).strip():
                break
            time.sleep(0.05)
        require(pid_file.exists() and read(pid_file).strip(), "Gradle never started")
        process.send_signal(signal.SIGTERM)
        # Model the CI process-group termination of the foreground Gradle child
        # so the shell can run its TERM/EXIT traps; logcat itself is not
        # signalled and must be cleaned up by the wrapper.
        gradle_pid = read(pid_file).strip()
        if gradle_pid.isdigit():
            try:
                os.kill(int(gradle_pid), signal.SIGTERM)
            except ProcessLookupError:
                pass
        try:
            process.wait(timeout=30)
        finally:
            if process.poll() is None:
                process.kill()
            if process.stdout is not None:
                process.stdout.close()
        require(box.logcat_pids(), "logcat capture never started")
        require_dead_logcat(box)
        require_dead_stall_monitors(box)
        # Clean up the orphaned fake Gradle sleep left by the interruption.
        try:
            os.killpg(process.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass


# --- stall thread dump ----------------------------------------------------

STALL_ENV = {
    "INSTRUMENTED_STALL_SECONDS": "1",
    "INSTRUMENTED_STALL_POLL_SECONDS": "1",
}
STALL_STARTED = (
    "12-15 00:00:05.000  100  200 I TestRunner: "
    "started: worldMap(example.WorldMapTest)"
)
STALL_FINISHED = (
    "12-15 00:00:06.000  100  200 I TestRunner: "
    "finished: worldMap(example.WorldMapTest)"
)


@scenario
def stall_with_unmatched_start_triggers_exactly_one_dump() -> None:
    with sandbox(
        plan=("hang",),
        logcat_plan=(STALL_STARTED,),
        timeout="10s",
        env_extra=STALL_ENV,
    ) as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        calls = adb_calls(box)
        require(
            count_adb_calls(box, "shell pidof com.tecruz.countrytracker") == 1,
            f"expected one pidof call: {calls}",
        )
        require(
            count_adb_calls(box, "shell run-as com.tecruz.countrytracker kill -3 4242") == 1,
            f"expected one run-as SIGQUIT: {calls}",
        )
        require(
            count_adb_calls(box, "shell run-as com.tecruz.countrytracker cat /data/anr/anr_0") == 1,
            f"expected one run-as ANR read: {calls}",
        )
        require(
            count_adb_calls(box, "shell kill -3") == 0,
            f"plain shell SIGQUIT must not be needed: {calls}",
        )
        require(
            count_adb_calls(box, "shell su") == 0,
            f"run-as retrieval must not fall back to su: {calls}",
        )
        require_no_adbd_restart(box)
        require(
            (box.diagnostics() / "stall-dump" / "anr-anr_0").exists(),
            "run-as ANR trace missing",
        )
        require(
            "mCurrentFocus" in read(box.diagnostics() / "stall-dump" / "window-focus.txt"),
            "window focus lines missing",
        )
        require_field(box.failure_text(), "stall_dump", "taken")
        require_field(box.failure_text(), "stall_dump_test", "worldMap(example.WorldMapTest)")
        require("SIGQUIT sent to 4242" in box.failure_text(), box.failure_text())
        require_dead_stall_monitors(box)
        require_dead_logcat(box)


@scenario
def no_stall_dump_when_last_test_line_finished() -> None:
    with sandbox(
        plan=("hang",),
        logcat_plan=(STALL_STARTED, STALL_FINISHED),
        timeout="6s",
        env_extra=STALL_ENV,
    ) as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require(
            count_adb_calls(box, "shell pidof com.tecruz.countrytracker") == 0,
            f"unexpected dump: {adb_calls(box)}",
        )
        require(
            not (box.diagnostics() / "stall-dump" / "status.txt").exists(),
            "a dump was recorded for a finished test",
        )
        require_dead_stall_monitors(box)


@scenario
def no_stall_dump_while_test_lines_keep_arriving() -> None:
    with sandbox(
        plan=("hang",),
        logcat_plan=(STALL_STARTED,),
        timeout="6s",
        env_extra={
            "INSTRUMENTED_STALL_SECONDS": "2",
            "INSTRUMENTED_STALL_POLL_SECONDS": "1",
        },
    ) as box:
        (box.state / "logcat-tick").write_text("0.3", encoding="utf-8")
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require(
            count_adb_calls(box, "shell pidof com.tecruz.countrytracker") == 0,
            f"unexpected dump: {adb_calls(box)}",
        )
        require_dead_stall_monitors(box)


@scenario
def stall_dump_failure_keeps_the_exit_status() -> None:
    with sandbox(
        plan=("hang",),
        logcat_plan=(STALL_STARTED,),
        timeout="8s",
        flags=("stall-pid-missing",),
        env_extra=STALL_ENV,
    ) as box:
        result = box.run()
        require(result.returncode == 124, f"dump failure changed the status: {result.returncode}")
        require(
            count_adb_calls(box, "shell pidof com.tecruz.countrytracker") == 1,
            f"expected one pidof attempt: {adb_calls(box)}",
        )
        require(count_adb_calls(box, "shell kill -3") == 0, "SIGQUIT sent without a pid")
        require_no_adbd_restart(box)
        require_field(box.failure_text(), "stall_dump", "failed")
        require("app process not found" in box.failure_text(), box.failure_text())
        require_dead_stall_monitors(box)


@scenario
def stall_monitor_is_reaped_on_success_failure_and_watchdog() -> None:
    for plan, timeout in (
        (("success",), "10s"),
        (("assertion-failure",), "10s"),
        (("hang",), "2s"),
    ):
        with sandbox(plan=plan, timeout=timeout) as box:
            box.run()
            require_dead_stall_monitors(box)
            require_dead_logcat(box)


# --- second review round regressions --------------------------------------

def require_vetoed(box: Sandbox, reason: str) -> None:
    require_field(box.failure_text(), "retry", "no")
    require_field(box.failure_text(), "retry_reason", reason)


@scenario
def installer_exception_with_completed_test_summary_vetoes_retry() -> None:
    with sandbox(plan=("installer-failure-tests-completed", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"test summary must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "execution_evidence", "true")
        require_vetoed(box, "test execution evidence observed")


@scenario
def installer_exception_with_instrumentation_progress_vetoes_retry() -> None:
    with sandbox(
        plan=("installer-failure-instrumentation-status", "success"),
        retry_min=1,
        timeout="60s",
    ) as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"instrumentation progress must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "execution_evidence", "true")
        require_vetoed(box, "test execution evidence observed")


@scenario
def installer_exception_with_failing_tests_summary_vetoes_retry() -> None:
    with sandbox(plan=("installer-failure-failing-tests", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"failing-tests summary must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "execution_evidence", "true")
        require_vetoed(box, "test execution evidence observed")


@scenario
def installer_exception_with_assertion_in_streamed_logcat_vetoes_retry() -> None:
    marker = "12-15 00:00:05.000  100  200 E AndroidRuntime: java.lang.AssertionError: boom"
    with sandbox(
        plan=("installer-failure", "success"),
        logcat_plan=(marker,),
        retry_min=1,
        timeout="60s",
    ) as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"assertion evidence must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "execution_evidence", "true")
        require_vetoed(box, "test execution evidence observed")


@scenario
def installer_exception_with_invalid_apk_in_streamed_logcat_vetoes_retry() -> None:
    marker = (
        "12-15 00:00:05.000  100  200 E PackageManager: "
        "Failure [INSTALL_FAILED_INVALID_APK: Package couldn't be installed]"
    )
    with sandbox(
        plan=("installer-failure", "success"),
        logcat_plan=(marker,),
        retry_min=1,
        timeout="60s",
    ) as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"streamed rejection must veto retry, got {box.invocations()}")
        require_vetoed(box, "deterministic APK rejection")


@scenario
def diagnostics_write_failure_preserves_gradle_status() -> None:
    with sandbox(plan=("installer-failure-exit-139", "success"), retry_min=1, timeout="60s") as box:
        diagnostics = box.diagnostics()
        diagnostics.parent.mkdir(parents=True, exist_ok=True)
        diagnostics.write_text("not a directory", encoding="utf-8")
        result = box.run()
        require(
            result.returncode == 139,
            f"diagnostic write failure replaced Gradle status: {result.returncode}",
        )


@scenario
def installer_exception_with_aggregate_testsuites_counts_vetoes_retry() -> None:
    with sandbox(plan=("installer-failure-testsuites-xml", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"aggregate counts must veto retry, got {box.invocations()}")
        require_vetoed(box, "ambiguous result evidence")


@fifo_scenario
def installer_exception_with_nonregular_xml_file_is_bounded_and_vetoed() -> None:
    started = time.monotonic()
    with sandbox(plan=("installer-failure", "success"), retry_min=1, timeout="60s") as box:
        results = box.connected_results()
        results.mkdir(parents=True)
        os.mkfifo(results / "TEST-pipe.xml")
        result = box.run()
        elapsed = time.monotonic() - started
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"non-regular XML must veto retry, got {box.invocations()}")
        require_vetoed(box, "ambiguous result evidence")
        require(elapsed < 30, f"XML inspection was not bounded: {elapsed:.1f}s")


@scenario
def retry_is_cancelled_when_preparation_exceeds_budget() -> None:
    with sandbox(
        # The empty-suite XML makes connected results exist, so the slow
        # result-cleanup step under test actually runs.
        plan=("installer-failure-empty-xml", "success"),
        timeout="12s",
        retry_min=6,
        env_extra={"FAKE_RM_SLEEP": "8"},
    ) as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"second attempt must not start, got {box.invocations()}")
        require_field(box.failure_text("attempt-1/failure.txt"), "retry", "yes")
        require_field(box.failure_text(), "retry", "no")
        require_field(box.failure_text(), "retry_reason", "insufficient remaining budget")


@scenario
def watchdog_with_testcase_xml_is_a_runtime_hang() -> None:
    with sandbox(plan=("hang-with-testcase-xml-and-install",), timeout="2s") as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "testcase_xml_present", "true")
        require_field(box.failure_text(), "classification", "runtime/test hang")


@scenario
def verification_failure_reports_current_attempt_evidence() -> None:
    marker = "12-15 00:00:05.000  100  200 I TestRunner: started: passes(example.SampleTest)"
    with sandbox(
        plan=("success-mismatched-xml",),
        logcat_plan=(marker,),
        retry_min=1,
        timeout="60s",
    ) as box:
        result = box.run()
        require(result.returncode != 0, f"expected verification failure, got {result.returncode}")
        require_field(box.failure_text(), "classification", "result-verification failure")
        require_field(box.failure_text(), "connected_xml", "testcase")
        require_field(box.failure_text(), "testcase_xml_present", "true")
        require_field(box.failure_text(), "test_start_detected", "true")
        require_vetoed(box, "result-verification failure")


@scenario
def capture_startup_delay_does_not_veto_recovery() -> None:
    with sandbox(
        plan=("installer-failure", "success"),
        retry_min=1,
        timeout="60s",
        env_extra={"FAKE_LOGCAT_START_DELAY": "0.3"},
    ) as box:
        result = box.run()
        output = result.stdout + result.stderr
        require(result.returncode == 0, f"expected recovery, got {result.returncode}\n{output}")
        require(box.invocations() == 2, f"expected two invocations, got {box.invocations()}")
        require_field(
            box.failure_text("attempt-1/failure.txt"),
            "logcat_capture_healthy",
            "true",
        )


# --- third review round regressions ---------------------------------------


def test_marker(kind: str, name: str) -> str:
    return f"12-15 00:00:05.000  100  200 I TestRunner: {kind}: {name}"


@scenario
def sigquit_denied_still_collects_dumpsys() -> None:
    with sandbox(
        plan=("hang",),
        logcat_plan=(STALL_STARTED,),
        timeout="8s",
        flags=("run-as-denied",),
        env_extra=STALL_ENV,
    ) as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        calls = adb_calls(box)
        require(
            count_adb_calls(box, "shell run-as com.tecruz.countrytracker kill -3 4242") == 1,
            f"expected one run-as SIGQUIT attempt: {calls}",
        )
        require(
            count_adb_calls(box, "shell kill -3 4242") == 1,
            f"expected the denied shell fallback: {calls}",
        )
        require(
            count_adb_calls(box, "shell run-as com.tecruz.countrytracker ls") == 0,
            f"no ANR retrieval without SIGQUIT: {calls}",
        )
        require(
            count_adb_calls(box, "shell su") == 0,
            f"no su ANR retrieval without SIGQUIT: {calls}",
        )
        require_no_adbd_restart(box)
        require_field(box.failure_text(), "stall_dump", "failed")
        require("SIGQUIT failed" in box.failure_text(), box.failure_text())
        require(
            "mCurrentFocus" in read(box.diagnostics() / "stall-dump" / "window-focus.txt"),
            "dumpsys window was skipped when SIGQUIT failed",
        )
        require(
            "mResumedActivity" in read(box.diagnostics() / "stall-dump" / "activities.txt"),
            "dumpsys activity was skipped when SIGQUIT failed",
        )
        require_dead_stall_monitors(box)


@scenario
def run_as_read_denial_falls_back_to_su() -> None:
    with sandbox(
        plan=("hang",),
        logcat_plan=(STALL_STARTED,),
        timeout="8s",
        flags=("run-as-read-denied",),
        env_extra=STALL_ENV,
    ) as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        calls = adb_calls(box)
        require(
            count_adb_calls(box, "shell su 0 ls -t /data/anr") == 1,
            f"expected one su ANR listing: {calls}",
        )
        require(
            count_adb_calls(box, "shell su 0 cat /data/anr/trace_00") == 1,
            f"expected one su ANR read: {calls}",
        )
        require_no_adbd_restart(box)
        trace = box.diagnostics() / "stall-dump" / "anr-trace_00"
        require(trace.exists(), "su ANR trace missing")
        require("ANR trace via su" in read(trace), read(trace))
        require_field(box.failure_text(), "stall_dump", "taken")
        require("ANR trace copied via su" in box.failure_text(), box.failure_text())
        require_dead_stall_monitors(box)


@scenario
def su_denial_is_recorded_and_keeps_other_diagnostics() -> None:
    with sandbox(
        plan=("hang",),
        logcat_plan=(STALL_STARTED,),
        timeout="8s",
        flags=("run-as-read-denied", "su-denied"),
        env_extra=STALL_ENV,
    ) as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        calls = adb_calls(box)
        require(
            count_adb_calls(box, "shell su 0 ls -t /data/anr") == 1,
            f"expected one su ANR listing attempt: {calls}",
        )
        require(
            count_adb_calls(box, "shell su 0 cat") == 0,
            f"denied su must not read a trace: {calls}",
        )
        require_no_adbd_restart(box)
        require_field(box.failure_text(), "stall_dump", "taken")
        require("su /data/anr unavailable" in box.failure_text(), box.failure_text())
        require(
            "mResumedActivity" in read(box.diagnostics() / "stall-dump" / "activities.txt"),
            "activity dump was skipped after su denial",
        )
        require(
            "mCurrentFocus" in read(box.diagnostics() / "stall-dump" / "window-focus.txt"),
            "window dump was skipped after su denial",
        )
        require_dead_stall_monitors(box)


@scenario
def non_debuggable_image_skips_su_but_keeps_dumpsys() -> None:
    with sandbox(
        plan=("hang",),
        logcat_plan=(STALL_STARTED,),
        timeout="8s",
        flags=("run-as-read-denied", "not-debuggable"),
        env_extra=STALL_ENV,
    ) as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        calls = adb_calls(box)
        require(
            count_adb_calls(box, "shell getprop ro.debuggable") == 1,
            f"expected one debuggable probe: {calls}",
        )
        require(
            count_adb_calls(box, "shell su") == 0,
            f"non-debuggable images must not use su: {calls}",
        )
        require_no_adbd_restart(box)
        require_field(box.failure_text(), "stall_dump", "taken")
        require("ro.debuggable=0" in box.failure_text(), box.failure_text())
        require(
            "mResumedActivity" in read(box.diagnostics() / "stall-dump" / "activities.txt"),
            "activity dump was skipped on a non-debuggable image",
        )
        require_dead_stall_monitors(box)


@scenario
def unsafe_anr_filename_is_never_read() -> None:
    with sandbox(
        plan=("hang",),
        logcat_plan=(STALL_STARTED,),
        timeout="8s",
        flags=("anr-unsafe-name",),
        env_extra=STALL_ENV,
    ) as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        calls = adb_calls(box)
        require(
            count_adb_calls(box, "shell run-as com.tecruz.countrytracker cat") == 0,
            f"unsafe run-as filename must not be read: {calls}",
        )
        require(
            count_adb_calls(box, "shell su 0 cat") == 0,
            f"unsafe su filename must not be read: {calls}",
        )
        require_no_adbd_restart(box)
        require_field(box.failure_text(), "stall_dump", "taken")
        require_dead_stall_monitors(box)


@scenario
def stopping_the_stall_monitor_kills_active_dump_descendants() -> None:
    with sandbox(
        plan=("hang",),
        logcat_plan=(STALL_STARTED,),
        timeout="6s",
        flags=("pidof-sleep",),
        env_extra=STALL_ENV,
    ) as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        pids = [
            int(line)
            for line in read(box.state / "dump-descendant-pids.log").splitlines()
            if line.strip().isdigit()
        ]
        require(pids, "the dump never started its adb/sleep descendants")
        # Asserted with no grace period: wrapper completion must already mean
        # the whole monitor process group was terminated.
        require_processes_dead(pids)
        require(
            count_adb_calls(box, "shell run-as") == 0,
            f"the dump kept probing after termination: {adb_calls(box)}",
        )
        require(
            count_adb_calls(box, "shell dumpsys activity activities") == 0
            and count_adb_calls(box, "shell dumpsys window") == 0,
            f"the dump kept probing after termination: {adb_calls(box)}",
        )
        require_dead_stall_monitors(box)


@scenario
def suite_start_and_failed_then_finished_tests_do_not_hide_a_stall() -> None:
    first = "first(example.SampleTest)"
    second = "second(example.SampleTest)"
    stalled = "stalled(example.SampleTest)"
    lines = (
        "12-15 00:00:04.000  100  200 I TestRunner: run started: 3 tests",
        test_marker("started", first),
        test_marker("failed", first),
        test_marker("finished", first),
        test_marker("started", second),
        test_marker("failed", second),
        test_marker("finished", second),
        test_marker("started", stalled),
    )
    with sandbox(
        plan=("hang",),
        logcat_plan=lines,
        timeout="8s",
        env_extra=STALL_ENV,
    ) as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require(
            count_adb_calls(box, "shell pidof com.tecruz.countrytracker") == 1,
            f"expected exactly one dump: {adb_calls(box)}",
        )
        require_field(box.failure_text(), "unmatched_start", "true")
        require_field(box.failure_text(), "last_started_test", stalled)
        require_no_adbd_restart(box)
        require(
            stalled in read(box.diagnostics() / "stall-dump" / "status.txt"),
            "the dump did not target the latest unmatched start",
        )
        require_dead_stall_monitors(box)


@scenario
def failed_diagnostics_relocation_vetoes_retry_and_keeps_evidence() -> None:
    with sandbox(
        plan=("installer-failure-empty-xml", "installer-failure-second"),
        retry_min=1,
        timeout="60s",
    ) as box:
        box._write_executable(
            box.root / "bin" / "mv",
            """#!/usr/bin/env bash
set -u
for arg in "$@"; do
  if [[ $arg == */gradle.log ]]; then
    echo "mv: simulated failure" >&2
    exit 1
  fi
done
exec /bin/mv "$@"
""",
        )
        result = box.run()
        require(result.returncode == 1, f"expected first failure status, got {result.returncode}")
        require(box.invocations() == 1, f"retry must be cancelled, got {box.invocations()}")
        require_field(box.failure_text(), "retry", "no")
        require_field(box.failure_text(), "retry_reason", "diagnostics preservation failed")
        require(
            (box.diagnostics() / "gradle.log").exists(),
            "the original Gradle log was lost after a failed relocation",
        )
        require(
            not (box.diagnostics() / "attempt-1" / "gradle.log").exists(),
            "the failed relocation must not be reported as preserved",
        )
        require(
            (box.connected_results() / "TEST-empty.xml").exists(),
            "original results were removed without complete preservation",
        )


@scenario
def verification_timeout_is_terminal() -> None:
    real_python = shutil.which("python3")
    require(real_python is not None, "python3 is not available")
    for plan in (("success",), ("installer-failure-empty-xml", "success")):
        with sandbox(
            plan=plan,
            retry_min=1,
            timeout="30s",
            env_extra={"INSTRUMENTED_VERIFY_TIMEOUT": "1s"},
        ) as box:
            box._write_executable(
                box.root / "bin" / "python3",
                f"""#!/usr/bin/env bash
for arg in "$@"; do
  if [[ $arg == *verify-instrumented-results.py ]]; then
    exec sleep 30
  fi
done
exec {real_python} "$@"
""",
            )
            started = time.monotonic()
            result = box.run()
            elapsed = time.monotonic() - started
            output = result.stdout + result.stderr
            require(result.returncode == 124, f"expected verification timeout, got {result.returncode}\n{output}")
            require(elapsed < 25, f"verification was not bounded: {elapsed:.1f}s")
            require_field(box.failure_text(), "classification", "result-verification failure")
            require_field(box.failure_text(), "retry", "no")
            require("Recovered on attempt 2" not in output, output)


@fifo_scenario
def successful_gradle_with_nonregular_xml_fails_verification_quickly() -> None:
    with sandbox(plan=("success",), timeout="30s") as box:
        results = box.connected_results()
        results.mkdir(parents=True, exist_ok=True)
        os.mkfifo(results / "TEST-pipe.xml")
        started = time.monotonic()
        result = box.run()
        elapsed = time.monotonic() - started
        require(result.returncode != 0, f"expected verification failure, got {result.returncode}")
        require(elapsed < 20, f"verification blocked on a non-regular XML input: {elapsed:.1f}s")
        require_field(box.failure_text(), "classification", "result-verification failure")
        require("not a regular XML result file" in result.stderr, result.stderr)


@scenario
def retry_budget_exhausted_during_result_cleanup_returns_first_status() -> None:
    with sandbox(
        # Connected results must exist for the slow cleanup to consume budget.
        plan=("installer-failure-empty-xml", "success"),
        timeout="8s",
        retry_min=1,
        env_extra={"FAKE_RM_SLEEP": "8"},
    ) as box:
        result = box.run()
        require(result.returncode == 1, f"expected first failure status 1, got {result.returncode}")
        require(box.invocations() == 1, f"second attempt must not start, got {box.invocations()}")
        require_field(box.failure_text(), "retry", "no")
        require_field(box.failure_text(), "retry_reason", "insufficient remaining budget")
        require("Insufficient remaining budget for attempt 2" in result.stderr, result.stderr)


@scenario
def monitor_log_allocation_failure_does_not_abort_the_run() -> None:
    real_mktemp = shutil.which("mktemp")
    require(real_mktemp is not None, "mktemp is not available")
    with sandbox(plan=("success",), timeout="20s") as box:
        box._write_executable(
            box.root / "bin" / "mktemp",
            f"""#!/usr/bin/env bash
for arg in "$@"; do
  if [[ $arg == *instrumented-stall-monitor* ]]; then
    echo "mktemp: simulated failure" >&2
    exit 7
  fi
done
exec {real_mktemp} "$@"
""",
        )
        result = box.run()
        output = result.stdout + result.stderr
        require(result.returncode == 0, f"monitor allocation failure aborted the run: {result.returncode}\n{output}")
        require(box.invocations() == 1, f"expected one invocation, got {box.invocations()}")
        require("stall monitor disabled" in output, output)
        require(
            not list((box.root / "runner-temp").glob("instrumented-stall-monitor.*.pid")),
            "the monitor should be disabled for the attempt",
        )


# --- fourth review round regressions -------------------------------------


@scenario
def individual_connected_test_result_vetoes_retry() -> None:
    for outcome in ("FAILED", "PASSED"):
        line = (
            "CountryDetailScreenTest > heroCard_displaysCountryInfo"
            f"[emulator-5554 - 24] {outcome}"
        )
        with sandbox(
            plan=("installer-failure-individual-result", "success"),
            retry_min=1,
            timeout="60s",
            env_extra={"FAKE_TEST_RESULT_LINE": line},
        ) as box:
            result = box.run()
            require(result.returncode == 1, f"expected original failure, got {result.returncode}")
            require(
                box.invocations() == 1,
                f"individual {outcome} result must veto retry, got {box.invocations()}",
            )
            require_field(box.failure_text(), "execution_evidence", "true")
            require_vetoed(box, "test execution evidence observed")


@scenario
def gradle_task_failure_banner_is_not_execution_evidence() -> None:
    with sandbox(plan=("installer-failure-no-provenance", "success"), retry_min=1, timeout="60s") as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require_field(box.failure_text(), "execution_evidence", "false")
        require_vetoed(box, "no explicit installer exception")


@scenario
def empty_testrunner_marker_keeps_the_original_status() -> None:
    empty_marker = "12-15 00:00:05.000  100  200 I TestRunner: started: "
    for plan, timeout, expected in (
        (("installer-failure-exit-139", "success"), "60s", 139),
        (("hang",), "2s", 124),
    ):
        with sandbox(
            plan=plan,
            logcat_plan=(empty_marker,),
            retry_min=1,
            timeout=timeout,
        ) as box:
            result = box.run()
            require(
                result.returncode == expected,
                f"empty marker replaced status {expected} with {result.returncode}",
            )
            require(box.invocations() == 1, f"empty marker must veto retry, got {box.invocations()}")
            require_field(box.failure_text(), "last_started_test", "none")
            require_field(box.failure_text(), "retry", "no")

    # Even for an ordinary Gradle failure the malformed line remains a veto.
    with sandbox(
        plan=("installer-failure", "success"),
        logcat_plan=(empty_marker,),
        retry_min=1,
        timeout="60s",
    ) as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        require(box.invocations() == 1, f"empty marker must veto retry, got {box.invocations()}")
        require_field(box.failure_text(), "last_started_test", "none")
        require_vetoed(box, "TestRunner execution marker observed")


@scenario
def foreign_anr_with_failed_junit_test_is_not_a_runtime_crash() -> None:
    with sandbox(
        plan=("failure-with-failed-xml",),
        logcat_plan=(
            "12-15 00:00:02.000  500  600 E ActivityManager: ANR in com.google.android.gms (pid 1234)",
        ),
    ) as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        text = box.failure_text()
        require_field(text, "classification", "test failure")
        require_field(text, "foreign_anr_observed", "true")
        require_field(text, "failed_xml_tests", "example.SearchTest#timesOut")
        require_field(text, "last_started_test", "preview(example.PreviewTest)")


@scenario
def app_anr_with_failed_junit_test_remains_a_runtime_crash() -> None:
    with sandbox(
        plan=("failure-with-failed-xml",),
        logcat_plan=(
            "12-15 00:00:02.000  500  600 E ActivityManager: ANR in com.tecruz.countrytracker (pid 42)",
        ),
    ) as box:
        result = box.run()
        require(result.returncode == 1, f"expected original failure, got {result.returncode}")
        text = box.failure_text()
        require_field(text, "classification", "runtime crash")
        require_field(text, "foreign_anr_observed", "false")
        require_field(text, "failed_xml_tests", "example.SearchTest#timesOut")


@scenario
def pre_test_stall_triggers_a_bounded_dump() -> None:
    with sandbox(
        plan=("hang-with-install-evidence",),
        timeout="10s",
        env_extra=STALL_ENV,
    ) as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        status = box.diagnostics() / "stall-dump" / "status.txt"
        require(status.exists(), "pre-test stall dump missing")
        text = status.read_text(encoding="utf-8")
        require("stalled_test: no test started" in text, text)
        require(
            count_adb_calls(box, "shell pidof com.tecruz.countrytracker") == 1,
            f"expected one bounded pidof probe: {adb_calls(box)}",
        )


# --- API 24 connected pre-test stall classification and diagnostics --------

CONNECTED_FREE_CACHE = (
    "12-15 00:00:08.000  1312  1312 I installd: "
    "free_cache(30942218) avail 6245654528"
)


@scenario
def api24_connected_setup_stall_is_classified_and_authorized() -> None:
    for logcat_plan in ((), (CONNECTED_FREE_CACHE,)):
        with sandbox(
            plan=("hang-with-api24-connected-setup",),
            timeout="2s",
            logcat_plan=logcat_plan,
        ) as box:
            result = box.run()
            require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
            require(box.invocations() == 1, f"expected one invocation, got {box.invocations()}")
            text = box.failure_text()
            require_field(text, "classification", "suspected pre-test connected stall")
            require_field(text, "connected_phase_reached", "true")
            require_field(text, "device_online_at_failure", "true")
            require_field(text, "installation_evidence", "false")
            require_field(text, "test_start_detected", "false")
            require_field(text, "test_marker_detected", "false")
            require_field(text, "execution_evidence", "false")
            require_field(text, "outer_retry_authorized", "true")
            require_field(
                text,
                "outer_retry_reason",
                "API 24 watchdog expired during connected setup before test execution; device online",
            )
            require_field(text, "retry", "no")
            require_field(text, "retry_reason", "watchdog expired")
            device_state = read(box.diagnostics() / "device-state.txt")
            require("command_status: 0" in device_state, device_state)
            require("normalized_output: device" in device_state, device_state)
            require("device_online: true" in device_state, device_state)
            package_state = read(box.diagnostics() / "package-state.txt")
            for label in (
                "=== pm path android ===",
                "=== pm path com.tecruz.countrytracker ===",
                "=== pm path com.tecruz.countrytracker.test ===",
                "=== pm list packages com.tecruz.countrytracker ===",
            ):
                require(label in package_state, f"missing probe {label} in:\n{package_state}")
            installer_state = read(box.diagnostics() / "installer-state.txt")
            require("=== pidof installd ===" in installer_state, installer_state)
            require("adb shell dumpsys package" in installer_state, installer_state)
            require(
                "command: adb shell df /data" in read(box.diagnostics() / "device-storage.txt"),
                "device storage probe missing",
            )
            require((box.diagnostics() / "logcat.txt").exists(), "logcat snapshot missing")
            calls = adb_calls(box)
            for prefix in (
                "shell pm path android",
                "shell pm path com.tecruz.countrytracker",
                "shell pm path com.tecruz.countrytracker.test",
                "shell pm list packages com.tecruz.countrytracker",
                "shell pidof installd",
                "shell df /data",
                "shell dumpsys package",
            ):
                require(
                    count_adb_calls(box, prefix) >= 1,
                    f"expected probe {prefix!r}: {calls}",
                )
            require(
                all("pm path android; pm path" not in call for call in calls),
                f"old combined package probe still used: {calls}",
            )
            require_no_adbd_restart(box)
            require_dead_stall_monitors(box)
            require_dead_logcat(box)


@scenario
def api24_connected_stall_negative_evidence_matrix() -> None:
    cases = (
        ("generic-hang", ("hang",), {}, "connected execution was not established"),
        (
            "task-banner-only",
            ("hang-with-task-banner-and-other-apk",),
            {},
            "connected execution was not established",
        ),
        (
            "bare-running-line",
            ("hang-with-running-tests",),
            {},
            "connected execution was not established",
        ),
        (
            "device-qualified-without-task",
            ("hang-with-running-tests-qualified",),
            {},
            "connected execution was not established",
        ),
        (
            "wrong-api",
            ("hang-with-api24-connected-setup",),
            {"api": "37.0", "task": "jacocoAndroidTestReport"},
            None,
        ),
        (
            "wrong-task",
            ("hang-with-api24-connected-setup",),
            {"api": "24", "task": "jacocoAndroidTestReport"},
            None,
        ),
        (
            "unrelated-package",
            ("hang-with-package-manager-only",),
            {},
            "connected execution was not established",
        ),
        (
            "offline-after-readiness",
            ("hang-with-api24-connected-setup-offline",),
            {},
            "device was not online at watchdog expiry",
        ),
        (
            "malformed-state-probe",
            ("hang-with-api24-connected-setup-state-malformed",),
            {},
            "device state unavailable at watchdog expiry",
        ),
        (
            "failed-state-probe",
            ("hang-with-api24-connected-setup-state-fail",),
            {},
            "device was not online at watchdog expiry",
        ),
        (
            "multiple-devices",
            ("hang-with-api24-connected-setup-multiple-devices",),
            {},
            "device was not online at watchdog expiry",
        ),
        (
            "connected-task-failed",
            ("hang-with-api24-connected-setup-connected-failed",),
            {},
            "terminal Gradle failure",
        ),
        (
            "generic-gradle-failure",
            ("hang-with-api24-connected-setup-gradle-failure",),
            {},
            "terminal Gradle failure",
        ),
        (
            "installer-exception",
            ("hang-with-api24-connected-setup-installer-exception",),
            {},
            "terminal Gradle failure",
        ),
        (
            "build-failure",
            ("hang-with-api24-connected-setup-build-failure",),
            {},
            "conflicting failure evidence",
        ),
    )
    for label, plan, options, reason in cases:
        with sandbox(plan=plan, timeout="2s", **options) as box:
            result = box.run()
            require(result.returncode == 124, f"{label}: got {result.returncode}")
            text = box.failure_text()
            require_field(text, "outer_retry_authorized", "false")
            require(
                "classification: suspected pre-test connected stall" not in text,
                f"{label}: {text}",
            )
            if reason is not None:
                require_field(text, "outer_retry_reason", reason)

    # Streamed and diagnostic-snapshot conflicts veto the same fallback.
    marker_cases = (
        ("12-15 00:00:05.000  100  200 I TestRunner: started: passes(example.SampleTest)",),
        ("12-15 00:00:05.000  100  200 I TestRunner: finished: passes(example.SampleTest)",),
        ("12-15 00:00:05.000  100  200 I TestRunner: failed: passes(example.SampleTest)",),
        ("Starting 72 tests on Pixel",),
        ("FATAL EXCEPTION: main",),
        ("Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR)",),
        ("ANR in com.tecruz.countrytracker (pid 42)",),
        ("ANR in com.tecruz.countrytracker.test (pid 43)",),
        ("Failure [INSTALL_FAILED_ALREADY_EXISTS: Attempt to re-install]",),
        ("Failure [INSTALL_PARSE_FAILED_INVALID_APK]",),
        ("AssertionError: boom",),
    )
    for plan_entries in marker_cases:
        line = plan_entries[0]
        with sandbox(
            plan=("hang-with-api24-connected-setup",),
            timeout="2s",
            logcat_plan=(line,),
        ) as box:
            result = box.run()
            require(result.returncode == 124, f"{line}: got {result.returncode}")
            text = box.failure_text()
            require_field(text, "outer_retry_authorized", "false")
            require(
                "classification: suspected pre-test connected stall" not in text,
                f"{line}: {text}",
            )

    # Conflicts present only in the post-watchdog diagnostic snapshot.
    for snapshot_line in (
        "FATAL EXCEPTION: main",
        "AssertionError: boom",
        "adb: device offline",
        "12-15 00:00:05.000  100  200 I TestRunner: started: passes(example.SampleTest)",
    ):
        with sandbox(plan=("hang-with-api24-connected-setup",), timeout="2s") as box:
            (box.state / "logcat-snapshot").write_text(snapshot_line + "\n", encoding="utf-8")
            result = box.run()
            require(result.returncode == 124, f"{snapshot_line}: got {result.returncode}")
            require_field(box.failure_text(), "outer_retry_authorized", "false")

    # Failed capture, XML and preservation vetoes.
    for flag in ("logcat-clear-fails", "logcat-exit-immediately"):
        with sandbox(
            plan=("hang-with-api24-connected-setup",),
            timeout="2s",
            flags=(flag,),
        ) as box:
            result = box.run()
            require(result.returncode == 124, f"{flag}: got {result.returncode}")
            require_field(box.failure_text(), "outer_retry_authorized", "false")

    with sandbox(
        plan=("hang-with-api24-connected-setup-blocked-partial-results",),
        timeout="2s",
    ) as box:
        result = box.run()
        require(result.returncode == 124, f"preservation failure got {result.returncode}")
        require_field(box.failure_text(), "outer_retry_authorized", "false")
        require_field(box.failure_text(), "outer_retry_reason", "essential diagnostics unavailable")

    # Testcase and contradictory XML veto the fallback.
    with sandbox(plan=("hang-with-api24-connected-setup",), timeout="2s") as box:
        results = box.connected_results()
        results.mkdir(parents=True)
        (results / "TEST-example.SampleTest.xml").write_text(
            '<?xml version="1.0"?><testsuite name="S" tests="1" failures="0" errors="0">'
            '<testcase classname="S" name="passes"/></testsuite>\n',
            encoding="utf-8",
        )
        result = box.run()
        require(result.returncode == 124, f"testcase XML got {result.returncode}")
        require_field(box.failure_text(), "outer_retry_authorized", "false")
        require_field(box.failure_text(), "classification", "runtime/test hang")

    with sandbox(plan=("hang-with-api24-connected-setup",), timeout="2s") as box:
        results = box.connected_results()
        results.mkdir(parents=True)
        (results / "TEST-contradictory.xml").write_text(
            '<?xml version="1.0"?><testsuite name="S" tests="1" failures="0" errors="0"/>\n',
            encoding="utf-8",
        )
        result = box.run()
        require(result.returncode == 124, f"ambiguous XML got {result.returncode}")
        require_field(box.failure_text(), "outer_retry_authorized", "false")
        require_field(box.failure_text(), "classification", "ambiguous result evidence")

    # Non-watchdog statuses never take the new fallback.
    for status in (1, 137, 143):
        with sandbox(
            plan=(f"hang-with-api24-connected-setup-exit-{status}",),
            timeout="2s",
        ) as box:
            result = box.run()
            require(result.returncode == status, f"status {status}: got {result.returncode}")
            require(box.invocations() == 1, f"status {status}: unexpected retry")
            text = box.failure_text()
            require_field(text, "outer_retry_authorized", "false")
            require(
                "classification: suspected pre-test connected stall" not in text,
                f"status {status}: {text}",
            )


@scenario
def instrumentation_start_evidence_vetoes_connected_stall() -> None:
    lines = (
        "12-15 00:00:02.000  100  200 I ActivityManager: Start proc 1234:com.tecruz.countrytracker.test/u0a1 for instrumentation com.tecruz.countrytracker.test/androidx.test.runner.AndroidJUnitRunner",
        "INSTRUMENTATION_CODE: 0",
    )
    for line in lines:
        for streamed in (True, False):
            with sandbox(
                plan=("hang-with-api24-connected-setup",),
                timeout="2s",
                logcat_plan=(line,) if streamed else (),
            ) as box:
                if not streamed:
                    (box.state / "logcat-snapshot").write_text(
                        line + "\n", encoding="utf-8"
                    )
                result = box.run()
                source = "streamed" if streamed else "snapshot"
                require(result.returncode == 124, f"{line} ({source}): got {result.returncode}")
                text = box.failure_text()
                require_field(text, "execution_evidence", "true")
                require_field(text, "outer_retry_authorized", "false")
                require_field(text, "outer_retry_reason", "test execution evidence")
                require_field(text, "classification", "runtime/test hang")


@scenario
def connected_stall_state_probe_timeout_stays_bounded_and_nonpositive() -> None:
    started = time.monotonic()
    with sandbox(
        plan=("hang-with-api24-connected-setup-state-hang",),
        timeout="2s",
        diagnostics_timeout="8s",
    ) as box:
        result = box.run()
        elapsed = time.monotonic() - started
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require(elapsed < 20, f"device-state probe was not bounded: {elapsed:.1f}s")
        require_field(box.failure_text(), "outer_retry_authorized", "false")
        require_field(box.failure_text(), "device_online_at_failure", "unknown")
        require_field(
            box.failure_text(),
            "outer_retry_reason",
            "device state unavailable at watchdog expiry",
        )
        pids = [
            int(line)
            for line in read(box.state / "diag-descendant-pids.log").splitlines()
            if line.strip().isdigit()
        ]
        require(pids, "the hanging device-state probe did not record its pid")
        require_processes_dead(pids)


@scenario
def connected_stall_optional_diagnostic_timeout_preserves_exit_status() -> None:
    for flag in ("diag-hang", "package-query-hang"):
        started = time.monotonic()
        with sandbox(
            plan=("hang-with-api24-connected-setup",),
            timeout="2s",
            diagnostics_timeout="2s",
            flags=(flag,),
        ) as box:
            result = box.run()
            elapsed = time.monotonic() - started
            require(
                result.returncode == 124,
                f"{flag}: diagnostic timeout changed status: {result.returncode}",
            )
            require(elapsed < 20, f"{flag}: diagnostics were not bounded: {elapsed:.1f}s")
            pids = [
                int(line)
                for line in read(box.state / "diag-descendant-pids.log").splitlines()
                if line.strip().isdigit()
            ]
            require(pids, f"{flag}: the hanging diagnostic did not record its pid")
            require(len(pids) >= 2, f"{flag}: expected adb and child pids, got {pids}")
            require_processes_dead(pids)
            require_dead_logcat(box)
            require_dead_stall_monitors(box)


@scenario
def individual_diagnostic_timeout_reaps_probe_descendants() -> None:
    # The enclosing diagnostics budget is longer than the individual probe
    # timeout, so the individual timeout must reap the whole probe tree.
    for flag in ("diag-hang", "package-query-hang"):
        started = time.monotonic()
        with sandbox(
            plan=("hang-with-api24-connected-setup",),
            timeout="2s",
            diagnostics_timeout="12s",
            flags=(flag,),
        ) as box:
            result = box.run()
            elapsed = time.monotonic() - started
            require(
                result.returncode == 124,
                f"{flag}: individual probe timeout changed status: {result.returncode}",
            )
            require(elapsed < 25, f"{flag}: probe timeout was not bounded: {elapsed:.1f}s")
            pids = [
                int(line)
                for line in read(box.state / "diag-descendant-pids.log").splitlines()
                if line.strip().isdigit()
            ]
            require(pids, f"{flag}: the hanging diagnostic did not record its pid")
            require(len(pids) >= 2, f"{flag}: expected adb and child pids, got {pids}")
            resistant = [
                int(line)
                for line in read(box.state / "diag-resistant-pids.log").splitlines()
                if line.strip().isdigit()
            ]
            require(resistant, f"{flag}: expected a TERM-resistant child pid")
            require_processes_dead(pids)
            require_processes_dead(resistant)
            require_dead_logcat(box)
            require_dead_stall_monitors(box)


@scenario
def connected_stall_dump_records_package_and_installer_state() -> None:
    with sandbox(
        plan=("hang-with-api24-connected-setup",),
        timeout="10s",
        flags=("stall-pid-missing",),
        env_extra=STALL_ENV,
    ) as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        dump = box.diagnostics() / "stall-dump"
        status_text = read(dump / "status.txt")
        require("stalled_test: no test started" in status_text, status_text)
        require("app process not found" in status_text, status_text)
        package_state = read(dump / "package-state.txt")
        for label in (
            "=== pm path android ===",
            "=== pm path com.tecruz.countrytracker ===",
            "=== pm path com.tecruz.countrytracker.test ===",
            "=== pm list packages com.tecruz.countrytracker ===",
        ):
            require(label in package_state, f"missing {label}:\n{package_state}")
        require("=== pidof installd ===" in read(dump / "installer-state.txt"), "installd probe missing")
        require("dumpsys package" in read(dump / "installer-state.txt"), "dumpsys missing")
        require("=== df /data ===" in read(dump / "device-storage.txt"), "storage probe missing")
        require_no_adbd_restart(box)
        require_dead_stall_monitors(box)
        require_dead_logcat(box)


@scenario
def connected_stall_generated_diagnostics_are_cleared_on_next_run() -> None:
    with sandbox(
        plan=("hang-with-api24-connected-setup", "success"),
        timeout="2s",
    ) as box:
        first = box.run()
        require(first.returncode == 124, f"expected watchdog status, got {first.returncode}")
        for name in ("device-state.txt", "package-state.txt", "installer-state.txt", "device-storage.txt"):
            require((box.diagnostics() / name).exists(), f"missing generated file {name}")
        second = box.run()
        require(second.returncode == 0, f"expected recovery, got {second.returncode}\n{second.stdout}")
        for name in (
            "failure.txt",
            "device-state.txt",
            "package-state.txt",
            "installer-state.txt",
            "device-storage.txt",
            "retry-cleanup.txt",
        ):
            require(
                not (box.diagnostics() / name).exists(),
                f"{name} survived startup cleanup",
            )


@scenario
def stale_positive_device_state_does_not_authorize_a_failed_probe() -> None:
    with sandbox(
        plan=("hang-with-api24-connected-setup-state-malformed",),
        timeout="2s",
    ) as box:
        stale = box.diagnostics()
        own_directory(stale)
        (stale / "device-state.txt").write_text(
            "command_status: 0\nnormalized_output: device\ndevice_online: true\nraw_output:\ndevice\n",
            encoding="utf-8",
        )
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        require_field(box.failure_text(), "outer_retry_authorized", "false")
        require_field(box.failure_text(), "device_online_at_failure", "unknown")
        current = read(stale / "device-state.txt")
        require("device_online: unknown" in current, current)


@scenario
def connected_stall_records_unsupported_installer_probe() -> None:
    with sandbox(
        plan=("hang-with-api24-connected-setup",),
        timeout="2s",
        flags=("dumpsys-package-fails",),
    ) as box:
        result = box.run()
        require(result.returncode == 124, f"expected watchdog status, got {result.returncode}")
        installer_state = read(box.diagnostics() / "installer-state.txt")
        require(
            "[diagnostic command exited 1: adb shell dumpsys package]" in installer_state,
            installer_state,
        )


# --- runner ---------------------------------------------------------------
def run_scenarios() -> int:
    failures: list[str] = []
    for description, function in SCENARIOS:
        try:
            function()
        except AssertionError as exc:
            failures.append(f"{description}: {exc}")
            print(f"FAIL {description}: {exc}", file=sys.stderr)
        else:
            print(f"ok   {description}")
    if failures:
        print(f"{len(failures)} of {len(SCENARIOS)} wrapper scenarios failed", file=sys.stderr)
        return 1
    print(f"run-instrumented wrapper self-test OK ({len(SCENARIOS)} scenarios)")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--self-test", action="store_true", help="run the offline scenarios")
    parser.parse_args(argv)
    return run_scenarios()


if __name__ == "__main__":
    sys.exit(main())
