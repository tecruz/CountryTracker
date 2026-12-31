#!/usr/bin/env python3
"""Offline tests for scripts/ci/run-instrumented-retry.sh.

The real wrapper is replaced through INSTRUMENTED_WRAPPER with a fake that
returns a planned sequence of statuses, records every invocation and writes the
attempt evidence a real wrapper would leave in failure.txt.
"""

from __future__ import annotations

import importlib.util
import os
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
RETRY_SOURCE = REPO_ROOT / "scripts" / "ci" / "run-instrumented-retry.sh"
DIAGNOSTICS_LIBRARY = REPO_ROOT / "scripts" / "ci" / "instrumented-diagnostics.sh"


def process_is_alive(pid: int) -> bool:
    try:
        stat = Path(f"/proc/{pid}/stat").read_text(encoding="utf-8")
    except OSError:
        return False
    return stat.rsplit(")", 1)[1].split()[0] != "Z"

OWNER_MARKER = ".instrumented-diagnostics-owner"
OWNER_MARKER_TEXT = "Wrapper-owned instrumented diagnostics; safe to delete."
GENERATED_MARKER = ".instrumented-diagnostics-generated"
GENERATED_MARKER_TEXT = "Wrapper-generated instrumented diagnostics entry."

FAKE_WRAPPER = """#!/usr/bin/env bash
echo "$*" >> "$FAKE_CALLS"
echo "${INSTRUMENTED_DISABLE_RETRY:-0}" >> "$FAKE_DISABLE_LOG"
plan="$FAKE_PLAN"
status=$(sed -n "$(wc -l < "$FAKE_CALLS")p" "$plan")
echo "fake wrapper attempt status=${status:-0}" >&2
if [[ -n ${FAKE_ARCHIVE_CONFLICT:-} ]]; then
  mkdir -p "$FAKE_ARCHIVE_CONFLICT"
  echo "conflicting archive entry" > "$FAKE_ARCHIVE_CONFLICT/failure.txt"
fi
if [[ -n ${FAKE_CONNECTED_INVALID:-} ]]; then
  mkdir -p "$(dirname "$FAKE_CONNECTED_INVALID")"
  echo "not a directory" > "$FAKE_CONNECTED_INVALID"
fi
if [[ ${status:-0} -ne 0 && -n ${FAKE_DIAGNOSTICS:-} ]]; then
  mkdir -p "$FAKE_DIAGNOSTICS"
  emit_field() {
    if [[ ",${FAKE_SKIP_FIELDS:-}," != *",$1,"* ]]; then
      echo "$1: $2"
    fi
  }
  {
    emit_field phase "${FAKE_PHASE:-gradle}"
    emit_field api_level "${FAKE_API_LEVEL:-24}"
    emit_field gradle_task "${FAKE_GRADLE_TASK:-connectedDebugAndroidTest}"
    emit_field attempt "${FAKE_ATTEMPT:-1}"
    emit_field exit_code "${FAKE_EXIT_CODE:-$status}"
    emit_field last_started_test "${FAKE_LAST_STARTED:-none}"
    emit_field test_start_detected "${FAKE_TEST_STARTED:-false}"
    emit_field test_marker_detected "${FAKE_TEST_MARKER_DETECTED:-false}"
    emit_field testcase_xml_present "${FAKE_XML_PRESENT:-false}"
    emit_field failed_xml_tests "${FAKE_FAILED_TESTS:-none}"
    emit_field execution_evidence "${FAKE_EXECUTION_EVIDENCE:-false}"
    emit_field terminal_build_failed "${FAKE_TERMINAL_BUILD_FAILED:-false}"
    emit_field connected_phase_reached "${FAKE_CONNECTED_PHASE_REACHED:-false}"
    emit_field device_online_at_failure "${FAKE_DEVICE_ONLINE_AT_FAILURE:-unknown}"
    emit_field logcat_capture_healthy "${FAKE_LOGCAT_CAPTURE_HEALTHY:-true}"
    emit_field connected_xml "${FAKE_CONNECTED_XML:-none}"
    emit_field classification "${FAKE_CLASSIFICATION:-suspected pre-test installation stall}"
    emit_field installation_evidence "${FAKE_INSTALLATION_EVIDENCE:-true}"
    emit_field transport_failure_evidence "${FAKE_TRANSPORT_FAILURE:-false}"
    emit_field deterministic_rejection_evidence "${FAKE_DETERMINISTIC_REJECTION:-false}"
    emit_field runtime_conflict_evidence "${FAKE_RUNTIME_CONFLICT:-false}"
    emit_field build_failure_evidence "${FAKE_BUILD_FAILURE:-false}"
    emit_field outer_retry_authorized "${FAKE_OUTER_RETRY_AUTHORIZED:-true}"
    emit_field outer_retry_reason "${FAKE_OUTER_RETRY_REASON:-watchdog expired during connected installation}"
    [[ -z ${FAKE_SUMMARY_EXTRA:-} ]] || printf '%s\\n' "$FAKE_SUMMARY_EXTRA"
  } > "$FAKE_DIAGNOSTICS/failure.txt"
  echo "${FAKE_ESSENTIAL_EVIDENCE:-ok}" > "$FAKE_DIAGNOSTICS/essential-evidence.txt"
fi
exit "${status:-0}"
"""

FAKE_ADB = """#!/usr/bin/env bash
set -u
state_dir="${FAKE_ADB_STATE:?}"
printf '%s\\n' "$*" >> "$state_dir/adb-calls.log"
if [[ -n ${FAKE_EXPECT_ARCHIVE:-} && -f ${FAKE_EXPECT_ARCHIVE}/failure.txt ]]; then
  echo "archive-before-cleanup" >> "$state_dir/cleanup-order.log"
fi
if [[ -n ${FAKE_EXPECT_CONNECTED:-} && ! -e ${FAKE_EXPECT_CONNECTED} ]]; then
  echo "connected-cleared-before-cleanup" >> "$state_dir/cleanup-order.log"
fi
if [[ ${1:-} == -s && $# -ge 3 ]]; then
  shift 2
fi
case "${1:-}" in
  devices)
    if [[ -f $state_dir/devices-resistant-inherited || -f $state_dir/devices-resistant-redirected ]]; then
      if [[ -f $state_dir/devices-resistant-redirected ]]; then
        bash -c 'trap "" TERM; echo $$ > "$1/descendant.pid"; exec sleep 30' _ "$state_dir" \
          > /dev/null 2>&1 &
      else
        bash -c 'trap "" TERM; echo $$ > "$1/descendant.pid"; exec sleep 30' _ "$state_dir" &
      fi
      exec sleep 30
    fi
    if [[ -f $state_dir/devices-hang ]]; then
      sleep 30
    fi
    echo "List of devices attached"
    if [[ -f $state_dir/devices-multiple ]]; then
      echo "emulator-5554 device"
      echo "emulator-5556 device"
    elif [[ -f $state_dir/devices-physical ]]; then
      echo "R58M123456A device"
    elif [[ -f $state_dir/devices-tcp-address ]]; then
      echo "emulator-phone.local:5555 device product:oriole model:Pixel_6"
    elif [[ -f $state_dir/devices-emulator-usb ]]; then
      echo "emulator-5554 device usb:1-1 product:oriole model:Pixel_6"
    elif [[ -f $state_dir/devices-unrecognized-entry ]]; then
      echo "emulator-5554 device"
      echo "R58M123456A no permissions"
    elif [[ -f $state_dir/devices-offline ]]; then
      echo "emulator-5554 offline"
    elif [[ -f $state_dir/devices-empty ]]; then
      :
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
      "pm list packages com.tecruz.countrytracker")
        if [[ -f $state_dir/package-query-hang ]]; then
          sleep 30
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
      *)
        echo ""
        ;;
    esac
    ;;
  *)
    exit 0
    ;;
esac
"""

@unittest.skipIf(os.name == "nt", "requires a POSIX bash")
class RetryPolicyTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory(prefix="retry-test-")
        self.root = Path(self._tmp.name)
        # Run a private copy of the wrapper from a private repository layout: the
        # production wrapper derives connected-results paths from its own
        # location, so running the checkout's copy could delete real results.
        self.repo = self.root / "repo"
        ci_dir = self.repo / "scripts" / "ci"
        ci_dir.mkdir(parents=True)
        shutil.copy2(RETRY_SOURCE, ci_dir / "run-instrumented-retry.sh")
        shutil.copy2(DIAGNOSTICS_LIBRARY, ci_dir / "instrumented-diagnostics.sh")
        self.retry = ci_dir / "run-instrumented-retry.sh"
        self.connected = self.repo / "app" / "build" / "outputs" / "androidTest-results" / "connected"
        self.wrapper = self.root / "fake-wrapper.sh"
        self.wrapper.write_text(FAKE_WRAPPER, encoding="utf-8")
        self.calls = self.root / "calls.log"
        self.calls.touch()
        self.disable_log = self.root / "disable-retry.log"
        self.disable_log.touch()
        self.plan = self.root / "plan.txt"
        self.diagnostics = self.root / "instrumented-diagnostics"
        self.preserved = self.root / "instrumented-diagnostics-attempt-1"
        self.preserved_override: str | None = None
        self.adb_state = self.root / "adb-state"
        self.adb_state.mkdir()
        bin_dir = self.root / "bin"
        bin_dir.mkdir()
        adb = bin_dir / "adb"
        adb.write_text(FAKE_ADB, encoding="utf-8")
        adb.chmod(0o755)
        self.extra_environment: dict[str, str] = {}

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def own(self, path: Path) -> None:
        path.mkdir(parents=True, exist_ok=True)
        (path / OWNER_MARKER).write_text(OWNER_MARKER_TEXT + "\n", encoding="utf-8")

    def generated(self, path: Path) -> None:
        path.mkdir(parents=True, exist_ok=True)
        (path / GENERATED_MARKER).write_text(GENERATED_MARKER_TEXT + "\n", encoding="utf-8")

    def base_environment(self) -> dict[str, str]:
        environment = dict(os.environ)
        # Inherited overrides must never redirect this fixture into the real
        # checkout; every INSTRUMENTED_* value is set explicitly by the caller.
        for key in [key for key in environment if key.startswith("INSTRUMENTED_")]:
            del environment[key]
        environment.pop("ANDROID_SERIAL", None)
        environment.update(
            {
                "PATH": str(self.root / "bin") + os.pathsep + environment.get("PATH", ""),
                "FAKE_ADB_STATE": str(self.adb_state),
                "FAKE_EXPECT_ARCHIVE": (
                    self.preserved_override
                    if self.preserved_override is not None
                    else str(self.preserved)
                ),
                "FAKE_EXPECT_CONNECTED": str(self.connected),
                "INSTRUMENTED_WRAPPER": str(self.wrapper),
                "INSTRUMENTED_DIAGNOSTICS_DIR": str(self.diagnostics),
                "INSTRUMENTED_DIAGNOSTICS_ATTEMPT_ONE_DIR": (
                    self.preserved_override
                    if self.preserved_override is not None
                    else str(self.preserved)
                ),
                "INSTRUMENTED_CLEANUP_COMMAND_TIMEOUT": "1",
                "INSTRUMENTED_CLEANUP_TOTAL_TIMEOUT": "6",
            },
        )
        environment.update(self.extra_environment)
        return environment

    def retry_environment(
        self,
        plan: list[int],
        write_evidence: bool = True,
        **evidence: str,
    ) -> dict[str, str]:
        self.plan.write_text("\n".join(str(status) for status in plan) + "\n", encoding="utf-8")
        evidence.setdefault("device_online_at_failure", "true")
        environment = self.base_environment()
        environment.update(
            {
                "FAKE_CALLS": str(self.calls),
                "FAKE_PLAN": str(self.plan),
                "FAKE_DISABLE_LOG": str(self.disable_log),
                "FAKE_DIAGNOSTICS": str(self.diagnostics) if write_evidence else "",
                "FAKE_PRESERVED_DIR": str(self.preserved),
                "FAKE_CONNECTED_PATH": str(self.connected),
            },
        )
        environment.update({"FAKE_" + key.upper(): value for key, value in evidence.items()})
        return environment

    def run_retry(
        self,
        plan: list[int],
        write_evidence: bool = True,
        **evidence: str,
    ) -> subprocess.CompletedProcess[str]:
        return subprocess.run(
            ["bash", str(self.retry), "connectedDebugAndroidTest"],
            capture_output=True,
            text=True,
            env=self.retry_environment(plan, write_evidence, **evidence),
            check=False,
        )

    def invocations(self) -> list[str]:
        return self.calls.read_text(encoding="utf-8").splitlines()

    def flag(self, name: str) -> None:
        (self.adb_state / name).write_text("", encoding="utf-8")

    def unflag(self, *names: str) -> None:
        for name in names:
            try:
                (self.adb_state / name).unlink()
            except FileNotFoundError:
                pass

    def adb_calls(self) -> list[str]:
        path = self.adb_state / "adb-calls.log"
        if not path.exists():
            return []
        return [line for line in path.read_text(encoding="utf-8").splitlines() if line]

    def cleanup_report(self) -> str:
        return (self.preserved / "retry-cleanup.txt").read_text(encoding="utf-8")

    def lock_is_releasable(self) -> bool:
        import fcntl

        lock_path = self.repo / "app" / "build" / "instrumented-diagnostics.lock"
        if not lock_path.exists():
            return True
        with lock_path.open("a", encoding="utf-8") as lock_file:
            try:
                fcntl.flock(lock_file.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
            except OSError:
                return False
            fcntl.flock(lock_file.fileno(), fcntl.LOCK_UN)
            return True

    def connected_stall_evidence(self, **overrides: str) -> dict[str, str]:
        defaults = {
            "classification": "suspected pre-test connected stall",
            "installation_evidence": "false",
            "connected_phase_reached": "true",
            "device_online_at_failure": "true",
            "outer_retry_reason": (
                "API 24 watchdog expired during connected setup before test execution; device online"
            ),
        }
        defaults.update(overrides)
        return defaults

    def run_new_connected_stall(self, plan: list[int], **evidence: str):
        return self.run_retry(plan, **self.connected_stall_evidence(**evidence))

    def test_success_runs_once(self) -> None:
        result = self.run_retry([0])
        self.assertEqual(0, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_test_failure_is_never_retried(self) -> None:
        result = self.run_retry([1, 0], last_started="com.example.Test#failing")
        self.assertEqual(1, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_pre_test_stall_is_retried_once(self) -> None:
        result = self.run_retry([124, 0])
        self.assertEqual(0, result.returncode)
        self.assertEqual(2, len(self.invocations()))
        self.assertIn("Pre-test installation stall", result.stderr)

    def test_timeout_after_test_start_is_not_retried(self) -> None:
        result = self.run_retry(
            [124, 0],
            last_started="com.example.Test#first",
            test_started="true",
        )
        self.assertEqual(124, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_verification_timeout_is_not_retried(self) -> None:
        result = self.run_retry([124, 0], phase="verify", last_started="com.example.Test#last")
        self.assertEqual(124, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_missing_attempt_evidence_is_not_retried(self) -> None:
        result = self.run_retry([124, 0], write_evidence=False)
        self.assertEqual(124, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_unhealthy_logcat_capture_is_not_retried(self) -> None:
        result = self.run_retry([124, 0], logcat_capture_healthy="false")
        self.assertEqual(124, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_ambiguous_result_xml_is_not_retried(self) -> None:
        result = self.run_retry([124, 0], connected_xml="ambiguous")
        self.assertEqual(124, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_execution_evidence_is_not_retried(self) -> None:
        result = self.run_retry([124, 0], execution_evidence="true")
        self.assertEqual(124, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_failed_essential_evidence_is_not_retried(self) -> None:
        result = self.run_retry([124, 0], essential_evidence="failed")
        self.assertEqual(124, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_inner_retry_already_consumed_is_not_retried_again(self) -> None:
        result = self.run_retry([124, 0], attempt="2")
        self.assertEqual(124, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_overlapping_diagnostics_paths_are_rejected(self) -> None:
        self.preserved = self.diagnostics

        result = self.run_retry([124, 0])

        self.assertEqual(1, result.returncode)
        self.assertEqual(0, len(self.invocations()))

    def test_diagnostics_outside_build_and_temp_are_rejected(self) -> None:
        self.diagnostics = Path.home() / "instrumented-diagnostics"

        result = self.run_retry([124, 0])

        self.assertEqual(1, result.returncode)
        self.assertEqual(0, len(self.invocations()))

    def test_undedicated_diagnostics_directory_is_rejected(self) -> None:
        self.diagnostics = self.root / "user-data"

        result = self.run_retry([124, 0])

        self.assertEqual(1, result.returncode)
        self.assertEqual(0, len(self.invocations()))

    def test_previous_attempt_archive_is_cleared_before_a_clean_run(self) -> None:
        self.run_retry([124, 0])
        self.assertTrue((self.preserved / "failure.txt").exists())
        self.calls.write_text("", encoding="utf-8")

        result = self.run_retry([0])

        self.assertEqual(0, result.returncode)
        self.assertFalse(self.preserved.exists())

    def test_stale_failure_summary_is_not_retried(self) -> None:
        # A previous invocation leaves a retryable summary behind; a new
        # invocation that fails without writing diagnostics must not reuse it.
        self.run_retry([124, 124])
        self.calls.write_text("", encoding="utf-8")

        result = self.run_retry([124, 0], write_evidence=False)

        self.assertEqual(124, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_second_watchdog_expiry_propagates(self) -> None:
        result = self.run_retry([124, 124])
        self.assertEqual(124, result.returncode)
        self.assertEqual(2, len(self.invocations()))

    def test_first_attempt_diagnostics_are_preserved_before_retry(self) -> None:
        result = self.run_retry([124, 0])
        self.assertEqual(0, result.returncode)
        preserved = (self.preserved / "failure.txt").read_text(encoding="utf-8")
        self.assertIn("classification: suspected pre-test installation stall", preserved)
        # Moved, not copied: a recovered run must not look like a failure.
        self.assertFalse((self.diagnostics / "failure.txt").exists())

    def test_outer_retry_disables_the_inner_retry(self) -> None:
        result = self.run_retry([124, 0])
        self.assertEqual(0, result.returncode)
        self.assertEqual(["0", "1"], self.disable_log.read_text(encoding="utf-8").split())

    def test_other_statuses_are_not_retried(self) -> None:
        for status in (2, 7, 130, 137):
            with self.subTest(status=status):
                self.calls.write_text("", encoding="utf-8")
                result = self.run_retry([status, 0])
                self.assertEqual(status, result.returncode)
                self.assertEqual(1, len(self.invocations()))

    def test_unrelated_sentinel_survives_a_valid_run(self) -> None:
        self.own(self.diagnostics)
        sentinel = self.diagnostics / "owner-notes.txt"
        sentinel.write_text("keep", encoding="utf-8")
        (self.diagnostics / "failure.txt").write_text("stale", encoding="utf-8")

        result = self.run_retry([0])

        self.assertEqual(0, result.returncode)
        self.assertTrue(sentinel.exists())
        self.assertFalse((self.diagnostics / "failure.txt").exists())

    def test_unrelated_sentinel_survives_an_outer_retry_and_a_later_invocation(self) -> None:
        self.assertEqual(0, self.run_retry([0]).returncode)
        sentinel = self.diagnostics / "owner-notes.txt"
        sentinel.write_text("keep", encoding="utf-8")
        (self.diagnostics / "failure.txt").write_text("first failure", encoding="utf-8")
        self.calls.write_text("", encoding="utf-8")

        result = self.run_retry([124, 0])

        self.assertEqual(0, result.returncode)
        self.assertTrue(sentinel.exists())
        self.assertFalse((self.preserved / "owner-notes.txt").exists())

        self.calls.write_text("", encoding="utf-8")
        result = self.run_retry([0])

        self.assertEqual(0, result.returncode)
        self.assertTrue(sentinel.exists(), "a later invocation deleted an unrelated file")

    def test_previous_live_directory_reused_as_archive_preserves_unrelated_files(self) -> None:
        # A directory that was live in an earlier invocation still carries the
        # ordinary ownership marker. Selecting it as the next archive must not
        # turn that marker into authorization to delete unrelated files.
        previous_live = self.root / "instrumented-diagnostics-previous"
        self.own(previous_live)
        sentinel = previous_live / "owner-notes.txt"
        sentinel.write_text("keep", encoding="utf-8")
        (previous_live / "failure.txt").write_text("stale", encoding="utf-8")
        self.diagnostics = self.root / "instrumented-diagnostics-current"
        self.preserved_override = str(previous_live)

        result = self.run_retry([0])

        self.assertEqual(0, result.returncode)
        self.assertTrue(sentinel.exists(), "archive cleanup deleted an unrelated file")
        self.assertFalse(
            (previous_live / "failure.txt").exists(),
            "stale generated evidence survived archive cleanup",
        )

    def test_unmarked_existing_diagnostics_are_not_claimed(self) -> None:
        self.diagnostics.mkdir()
        sentinel = self.diagnostics / "owner-notes.txt"
        sentinel.write_text("keep", encoding="utf-8")

        result = self.run_retry([0])

        self.assertEqual(1, result.returncode)
        self.assertTrue(sentinel.exists())
        self.assertFalse((self.diagnostics / OWNER_MARKER).exists())

    def test_marker_symlink_is_rejected_without_overwriting_its_target(self) -> None:
        self.diagnostics.mkdir()
        external = self.root / "external.txt"
        external.write_text("do not overwrite", encoding="utf-8")
        (self.diagnostics / OWNER_MARKER).symlink_to(external)

        result = self.run_retry([0])

        self.assertEqual(1, result.returncode)
        self.assertEqual("do not overwrite", external.read_text(encoding="utf-8"))

    def test_archive_marker_symlink_is_rejected_without_overwriting_its_target(self) -> None:
        self.preserved.mkdir()
        external = self.root / "external.txt"
        external.write_text("do not overwrite", encoding="utf-8")
        (self.preserved / OWNER_MARKER).symlink_to(external)

        result = self.run_retry([0])

        self.assertEqual(1, result.returncode)
        self.assertEqual("do not overwrite", external.read_text(encoding="utf-8"))

    def test_archive_with_unrecognized_marker_is_not_removed(self) -> None:
        self.preserved.mkdir()
        (self.preserved / OWNER_MARKER).write_text("not our marker\n", encoding="utf-8")
        sentinel = self.preserved / "owner-data.txt"
        sentinel.write_text("keep", encoding="utf-8")

        result = self.run_retry([0])

        self.assertEqual(1, result.returncode)
        self.assertTrue(sentinel.exists())

    def test_connected_results_intermediate_symlink_is_rejected(self) -> None:
        outside = self.root / "outside"
        connected = outside / "connected"
        connected.mkdir(parents=True)
        keep = connected / "keep.txt"
        keep.write_text("keep", encoding="utf-8")
        outputs = self.repo / "app" / "build" / "outputs"
        outputs.mkdir(parents=True)
        (outputs / "androidTest-results").symlink_to(outside, target_is_directory=True)

        result = self.run_retry([0])

        self.assertEqual(1, result.returncode)
        self.assertEqual(0, len(self.invocations()))
        self.assertTrue(keep.exists())

    def test_diagnostics_nested_in_connected_results_are_rejected(self) -> None:
        self.diagnostics = (
            self.repo
            / "app"
            / "build"
            / "outputs"
            / "androidTest-results"
            / "connected"
            / "instrumented-diagnostics"
        )

        result = self.run_retry([0])

        self.assertEqual(1, result.returncode)
        self.assertEqual(0, len(self.invocations()))

    def test_intermediate_symlink_is_rejected_without_deleting_targets(self) -> None:
        target = self.root / "target"
        target.mkdir()
        archive_sentinel = target / "instrumented-diagnostics-attempt-1"
        archive_sentinel.mkdir()
        archive_keep = archive_sentinel / "keep.txt"
        archive_keep.write_text("keep", encoding="utf-8")
        diagnostic_sentinel = target / "instrumented-diagnostics"
        diagnostic_sentinel.mkdir()
        diagnostic_keep = diagnostic_sentinel / "keep.txt"
        diagnostic_keep.write_text("keep", encoding="utf-8")
        alias = self.root / "alias"
        alias.symlink_to(target, target_is_directory=True)
        self.diagnostics = alias / "instrumented-diagnostics"
        self.preserved = alias / "instrumented-diagnostics-attempt-1"

        result = self.run_retry([124, 0])

        self.assertEqual(1, result.returncode)
        self.assertEqual(0, len(self.invocations()))
        self.assertTrue(archive_keep.exists())
        self.assertTrue(diagnostic_keep.exists())

    def test_leaf_symlink_is_rejected_without_deleting_targets(self) -> None:
        target = self.root / "target"
        target.mkdir()
        target_keep = target / "keep.txt"
        target_keep.write_text("keep", encoding="utf-8")
        self.diagnostics.symlink_to(target, target_is_directory=True)
        self.preserved.mkdir()
        archive_keep = self.preserved / "keep.txt"
        archive_keep.write_text("keep", encoding="utf-8")

        result = self.run_retry([124, 0])

        self.assertEqual(1, result.returncode)
        self.assertEqual(0, len(self.invocations()))
        self.assertTrue(target_keep.exists())
        self.assertTrue(archive_keep.exists())

    def test_repeated_separator_alias_is_rejected_as_overlap(self) -> None:
        self.own(self.diagnostics)
        sentinel = self.diagnostics / "keep.txt"
        sentinel.write_text("keep", encoding="utf-8")
        # Keep the raw separator spelling: pathlib would collapse it before Bash
        # ever sees it, which would make this test identical to the exact match.
        self.preserved_override = str(self.root) + "//instrumented-diagnostics"

        result = self.run_retry([124, 0])

        self.assertEqual(1, result.returncode)
        self.assertEqual(0, len(self.invocations()))
        self.assertTrue(sentinel.exists())

    def test_nested_separator_alias_is_rejected_as_overlap(self) -> None:
        self.own(self.diagnostics)
        sentinel = self.diagnostics / "keep.txt"
        sentinel.write_text("keep", encoding="utf-8")
        self.preserved_override = (
            str(self.diagnostics) + "//nested//instrumented-diagnostics-attempt-1"
        )

        result = self.run_retry([124, 0])

        self.assertEqual(1, result.returncode)
        self.assertEqual(0, len(self.invocations()))
        self.assertTrue(sentinel.exists())

    def test_nested_alias_is_rejected_as_overlap(self) -> None:
        self.own(self.diagnostics)
        sentinel = self.diagnostics / "keep.txt"
        sentinel.write_text("keep", encoding="utf-8")
        self.preserved = self.diagnostics / "nested" / "instrumented-diagnostics-attempt-1"

        result = self.run_retry([124, 0])

        self.assertEqual(1, result.returncode)
        self.assertEqual(0, len(self.invocations()))
        self.assertTrue(sentinel.exists())

    def test_relative_segment_is_rejected(self) -> None:
        self.diagnostics = Path(str(self.root) + "/sub/../instrumented-diagnostics")

        result = self.run_retry([124, 0])

        self.assertEqual(1, result.returncode)
        self.assertEqual(0, len(self.invocations()))

    def test_stale_generated_diagnostics_are_removed_before_a_clean_run(self) -> None:
        self.run_retry([124, 124])
        self.assertTrue(self.preserved.exists())
        for name in ("gradle.log", "logcat.txt", "logcat-stream.txt", ".xml-files", ".marker.leftover"):
            (self.diagnostics / name).write_text("stale", encoding="utf-8")
        self.generated(self.diagnostics / "partial-results")
        (self.diagnostics / "partial-results" / "TEST-stale.xml").write_text("<testsuite/>", encoding="utf-8")
        self.generated(self.diagnostics / "stall-dump")
        (self.diagnostics / "stall-dump" / "status.txt").write_text("stall_dump: taken\n", encoding="utf-8")
        self.calls.write_text("", encoding="utf-8")

        result = self.run_retry([0])

        self.assertEqual(0, result.returncode)
        self.assertFalse(self.preserved.exists())
        for name in (
            "failure.txt",
            "gradle.log",
            "logcat.txt",
            "logcat-stream.txt",
            ".xml-files",
            ".marker.leftover",
            "partial-results",
            "stall-dump",
        ):
            self.assertFalse((self.diagnostics / name).exists(), f"{name} survived startup cleanup")

    def test_unmarked_generated_name_subtree_is_preserved(self) -> None:
        self.own(self.diagnostics)
        unrelated = self.diagnostics / "partial-results" / "owner-data.txt"
        unrelated.parent.mkdir()
        unrelated.write_text("keep", encoding="utf-8")

        result = self.run_retry([0])

        self.assertEqual(0, result.returncode)
        self.assertTrue(unrelated.exists())

    def test_unauthorized_outer_retry_is_not_retried(self) -> None:
        result = self.run_retry([124, 0], outer_retry_authorized="false")
        self.assertEqual(124, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_conflicting_watchdog_evidence_vetoes_outer_retry(self) -> None:
        cases = {
            "transport_failure": "true",
            "deterministic_rejection": "true",
            "runtime_conflict": "true",
            "build_failure": "true",
        }
        for field, value in cases.items():
            with self.subTest(field=field):
                self.calls.write_text("", encoding="utf-8")
                result = self.run_retry([124, 0], **{field: value})
                self.assertEqual(124, result.returncode)
                self.assertEqual(1, len(self.invocations()))

    def test_missing_installation_evidence_vetoes_outer_retry(self) -> None:
        result = self.run_retry([124, 0], installation_evidence="false")
        self.assertEqual(124, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_duplicate_summary_field_vetoes_outer_retry(self) -> None:
        result = self.run_retry(
            [124, 0],
            summary_extra="outer_retry_authorized: false",
        )
        self.assertEqual(124, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_new_connected_stall_signature_is_retried_once(self) -> None:
        result = self.run_new_connected_stall([124, 0])
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(2, len(self.invocations()))
        self.assertIn("Pre-test connected stall", result.stderr)
        preserved = (self.preserved / "failure.txt").read_text(encoding="utf-8")
        self.assertIn("classification: suspected pre-test connected stall", preserved)
        self.assertIn("installation_evidence: false", preserved)
        self.assertEqual(["0", "1"], self.disable_log.read_text(encoding="utf-8").split())

    def test_installation_stall_requires_online_device_evidence(self) -> None:
        cases = {
            "offline": {"device_online_at_failure": "false"},
            "failed_probe": {"device_online_at_failure": "unknown"},
            "inconclusive_missing": {"skip_fields": "device_online_at_failure"},
        }
        for label, evidence in cases.items():
            with self.subTest(label=label):
                self.calls.write_text("", encoding="utf-8")
                adb_log = self.adb_state / "adb-calls.log"
                if adb_log.exists():
                    adb_log.write_text("", encoding="utf-8")
                result = self.run_retry([124, 0], **evidence)
                self.assertEqual(124, result.returncode, result.stderr)
                self.assertEqual(1, len(self.invocations()))
                self.assertEqual([], self.adb_calls())
                self.assertFalse(self.preserved.exists())

    def test_early_cleanup_failures_report_not_run_without_shell_errors(self) -> None:
        for flag in (
            "devices-empty",
            "devices-offline",
            "package-query-fails",
            "package-query-hang",
            "package-query-malformed",
        ):
            with self.subTest(flag=flag):
                self.calls.write_text("", encoding="utf-8")
                (self.adb_state / "adb-calls.log").write_text("", encoding="utf-8")
                try:
                    (self.preserved / "retry-cleanup.txt").unlink()
                except FileNotFoundError:
                    pass
                self.flag(flag)
                result = self.run_new_connected_stall([124, 0])
                self.assertEqual(124, result.returncode, result.stderr)
                self.assertEqual(1, len(self.invocations()))
                self.assertNotIn("unbound variable", result.stderr)
                self.assertNotIn("syntax error", result.stderr)
                self.assertNotIn("run-instrumented-retry.sh: line", result.stderr)
                report = self.cleanup_report()
                self.assertIn("started_utc:", report)
                self.assertIn("finished_utc:", report)
                self.assertIn("cleanup: failed", report)
                self.assertIn("test_uninstall: not-run", report)
                self.assertIn("app_uninstall: not-run", report)
                self.assertIn("test_uninstall_status: not-run", report)
                self.assertIn("app_uninstall_status: not-run", report)
                self.assertNotIn("cleanup_reason: none", report)
                self.unflag(flag)

    def test_connected_stall_requires_exact_evidence(self) -> None:
        cases = {
            "installation_true": {"installation_evidence": "true"},
            "missing_connected_phase": {"skip_fields": "connected_phase_reached"},
            "missing_device_online": {"skip_fields": "device_online_at_failure"},
            "missing_api": {"skip_fields": "api_level"},
            "missing_task": {"skip_fields": "gradle_task"},
            "connected_false": {"connected_phase_reached": "false"},
            "device_false": {"device_online_at_failure": "false"},
            "device_unknown": {"device_online_at_failure": "unknown"},
            "wrong_api": {"api_level": "37.0"},
            "wrong_task": {"gradle_task": "jacocoAndroidTestReport"},
        }
        for label, evidence in cases.items():
            with self.subTest(label=label):
                self.calls.write_text("", encoding="utf-8")
                result = self.run_new_connected_stall([124, 0], **evidence)
                self.assertEqual(124, result.returncode, result.stderr)
                self.assertEqual(1, len(self.invocations()))
                self.assertFalse(self.preserved.exists())

    def test_missing_installation_evidence_without_new_signature_is_rejected(self) -> None:
        result = self.run_retry([124, 0], installation_evidence="false")
        self.assertEqual(124, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_forged_unknown_classification_is_not_retried(self) -> None:
        result = self.run_retry(
            [124, 0],
            classification="unknown",
            installation_evidence="false",
            connected_phase_reached="true",
            device_online_at_failure="true",
        )
        self.assertEqual(124, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_missing_classification_is_not_retried(self) -> None:
        result = self.run_retry([124, 0], skip_fields="classification")
        self.assertEqual(124, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_missing_or_contradictory_new_fields_are_rejected(self) -> None:
        for field in (
            "connected_phase_reached",
            "device_online_at_failure",
        ):
            with self.subTest(field=field):
                self.calls.write_text("", encoding="utf-8")
                result = self.run_new_connected_stall([124, 0], skip_fields=field)
                self.assertEqual(124, result.returncode)
                self.assertEqual(1, len(self.invocations()))
        self.calls.write_text("", encoding="utf-8")
        self.plan.write_text("124\n0\n", encoding="utf-8")
        result = self.run_new_connected_stall(
            [124, 0], connected_phase_reached="true", skip_fields="device_online_at_failure"
        )
        self.assertEqual(124, result.returncode)

    def test_duplicate_new_field_is_rejected(self) -> None:
        result = self.run_new_connected_stall(
            [124, 0], summary_extra="connected_phase_reached: true"
        )
        self.assertEqual(124, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_wrong_phase_attempt_exit_and_consistency_fields_are_rejected(self) -> None:
        cases = {
            "phase": {"phase": "verify"},
            "attempt": {"attempt": "2"},
            "exit_code": {"exit_code": "1"},
            "test_marker": {"test_marker_detected": "true"},
            "terminal_footer": {"terminal_build_failed": "true"},
            "missing_test_marker": {"skip_fields": "test_marker_detected"},
            "missing_terminal": {"skip_fields": "terminal_build_failed"},
            "missing_exit": {"skip_fields": "exit_code"},
        }
        for label, evidence in cases.items():
            with self.subTest(label=label):
                self.calls.write_text("", encoding="utf-8")
                result = self.run_new_connected_stall([124, 0], **evidence)
                self.assertEqual(124, result.returncode, result.stderr)
                self.assertEqual(1, len(self.invocations()))

    def test_conflict_and_xml_vetoes_apply_to_new_signature(self) -> None:
        cases = {
            "transport_failure": {"transport_failure": "true"},
            "deterministic_rejection": {"deterministic_rejection": "true"},
            "runtime_conflict": {"runtime_conflict": "true"},
            "build_failure": {"build_failure": "true"},
            "terminal_footer": {"terminal_build_failed": "true"},
            "test_started": {"test_started": "true"},
            "test_marker": {"test_marker_detected": "true"},
            "execution_evidence": {"execution_evidence": "true"},
            "testcase_xml": {"xml_present": "true"},
            "failed_xml": {"failed_tests": "example.SampleTest#fails"},
            "ambiguous_xml": {"connected_xml": "ambiguous"},
            "unhealthy_capture": {"logcat_capture_healthy": "false"},
            "failed_preservation": {"essential_evidence": "failed"},
        }
        for label, evidence in cases.items():
            with self.subTest(label=label):
                self.calls.write_text("", encoding="utf-8")
                result = self.run_new_connected_stall([124, 0], **evidence)
                self.assertEqual(124, result.returncode, result.stderr)
                self.assertEqual(1, len(self.invocations()))
                self.assertEqual([], self.adb_calls())

    def test_successful_first_invocation_runs_no_cleanup(self) -> None:
        result = self.run_retry([0])
        self.assertEqual(0, result.returncode)
        self.assertEqual(1, len(self.invocations()))
        self.assertEqual([], self.adb_calls())
        self.assertFalse(self.preserved.exists())

    def test_cleanup_removes_both_packages_in_exact_order(self) -> None:
        self.flag("test-installed")
        self.flag("app-installed")
        result = self.run_new_connected_stall([124, 0])
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(2, len(self.invocations()))
        self.assertEqual(
            [
                "devices -l",
                "-s emulator-5554 shell pm list packages com.tecruz.countrytracker",
                "-s emulator-5554 uninstall com.tecruz.countrytracker.test",
                "-s emulator-5554 uninstall com.tecruz.countrytracker",
                "-s emulator-5554 shell pm list packages com.tecruz.countrytracker",
            ],
            self.adb_calls(),
        )
        uninstalls = [call for call in self.adb_calls() if " uninstall " in call]
        self.assertEqual(
            [
                "-s emulator-5554 uninstall com.tecruz.countrytracker.test",
                "-s emulator-5554 uninstall com.tecruz.countrytracker",
            ],
            uninstalls,
        )
        report = self.cleanup_report()
        self.assertIn("device: emulator-5554", report)
        self.assertIn("before_app_installed: true", report)
        self.assertIn("before_test_installed: true", report)
        self.assertIn("test_uninstall_status: 0", report)
        self.assertIn("app_uninstall_status: 0", report)
        self.assertIn("after_app_installed: false", report)
        self.assertIn("after_test_installed: false", report)
        self.assertIn("cleanup: successful", report)
        self.assertIn("started_utc:", report)
        self.assertIn("finished_utc:", report)
        order = (self.adb_state / "cleanup-order.log").read_text(encoding="utf-8")
        self.assertIn("archive-before-cleanup", order)
        self.assertIn("connected-cleared-before-cleanup", order)

    def test_cleanup_handles_only_application_installed(self) -> None:
        self.flag("app-installed")
        result = self.run_new_connected_stall([124, 0])
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(2, len(self.invocations()))
        report = self.cleanup_report()
        self.assertIn("before_app_installed: true", report)
        self.assertIn("before_test_installed: false", report)
        self.assertIn("test_uninstall_status: 1", report)
        self.assertIn("app_uninstall_status: 0", report)
        self.assertIn("after_app_installed: false", report)
        self.assertIn("after_test_installed: false", report)
        self.assertIn("cleanup: successful", report)

    def test_cleanup_handles_no_packages_installed(self) -> None:
        result = self.run_new_connected_stall([124, 0])
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(2, len(self.invocations()))
        report = self.cleanup_report()
        self.assertIn("before_app_installed: false", report)
        self.assertIn("before_test_installed: false", report)
        self.assertIn("after_app_installed: false", report)
        self.assertIn("after_test_installed: false", report)
        self.assertIn("cleanup: successful", report)

    def test_cleanup_failure_keeps_package_and_returns_watchdog_status(self) -> None:
        self.flag("app-installed")
        self.flag("app-uninstall-fails")
        result = self.run_new_connected_stall([124, 0])
        self.assertEqual(124, result.returncode, result.stderr)
        self.assertEqual(1, len(self.invocations()))
        self.assertTrue((self.preserved / "failure.txt").exists())
        report = self.cleanup_report()
        self.assertIn("cleanup: failed", report)
        self.assertIn("after_app_installed: true", report)
        self.assertIn("packages remain installed after cleanup", report)
        self.assertNotIn("Pre-test connected stall", result.stderr)

    def test_cleanup_uninstall_hang_is_bounded_and_does_not_retry(self) -> None:
        self.flag("app-installed")
        self.flag("app-uninstall-hang")
        started = time.monotonic()
        result = self.run_new_connected_stall([124, 0])
        elapsed = time.monotonic() - started
        self.assertEqual(124, result.returncode, result.stderr)
        self.assertEqual(1, len(self.invocations()))
        self.assertLess(elapsed, 15)
        report = self.cleanup_report()
        self.assertIn("cleanup: failed", report)
        self.assertIn("app package uninstall timed out", report)

    def test_cleanup_terminates_term_resistant_descendants_quickly(self) -> None:
        for flag in ("devices-resistant-inherited", "devices-resistant-redirected"):
            with self.subTest(flag=flag):
                self.calls.write_text("", encoding="utf-8")
                (self.adb_state / "adb-calls.log").write_text("", encoding="utf-8")
                try:
                    (self.preserved / "retry-cleanup.txt").unlink()
                except FileNotFoundError:
                    pass
                pid_file = self.adb_state / "descendant.pid"
                try:
                    pid_file.unlink()
                except FileNotFoundError:
                    pass
                self.flag(flag)
                started = time.monotonic()
                result = self.run_new_connected_stall([124, 0])
                elapsed = time.monotonic() - started
                pid = 0
                if pid_file.exists():
                    text = pid_file.read_text(encoding="utf-8").strip()
                    if text.isdigit():
                        pid = int(text)
                try:
                    self.assertEqual(124, result.returncode, result.stderr)
                    self.assertEqual(1, len(self.invocations()))
                    self.assertLess(elapsed, 10, f"{flag}: cleanup was not bounded")
                    self.assertGreater(pid, 0, f"{flag}: descendant pid was not recorded")
                    self.assertFalse(
                        process_is_alive(pid),
                        f"{flag}: TERM-resistant descendant {pid} survived cleanup",
                    )
                    report = self.cleanup_report()
                    self.assertIn("started_utc:", report)
                    self.assertIn("finished_utc:", report)
                    self.assertIn("cleanup: failed", report)
                    self.assertIn("cleanup_reason: device list probe failed (exit 124)", report)
                    self.assertIn("test_uninstall_status: not-run", report)
                    self.assertIn("app_uninstall_status: not-run", report)
                finally:
                    self.unflag(flag)
                    if pid > 0 and process_is_alive(pid):
                        try:
                            os.kill(pid, signal.SIGKILL)
                        except OSError:
                            pass

    def test_cleanup_cancellation_terminates_active_probe_and_releases_lock(self) -> None:
        for flag in ("devices-resistant-inherited", "devices-resistant-redirected"):
            with self.subTest(flag=flag):
                self.calls.write_text("", encoding="utf-8")
                (self.adb_state / "adb-calls.log").write_text("", encoding="utf-8")
                try:
                    (self.preserved / "retry-cleanup.txt").unlink()
                except FileNotFoundError:
                    pass
                pid_file = self.adb_state / "descendant.pid"
                try:
                    pid_file.unlink()
                except FileNotFoundError:
                    pass
                self.extra_environment = {
                    "INSTRUMENTED_CLEANUP_COMMAND_TIMEOUT": "5",
                    "INSTRUMENTED_CLEANUP_TOTAL_TIMEOUT": "10",
                }
                self.flag(flag)
                environment = self.retry_environment(
                    [124, 0], **self.connected_stall_evidence()
                )
                process = subprocess.Popen(
                    ["bash", str(self.retry), "connectedDebugAndroidTest"],
                    env=environment,
                    stdout=subprocess.PIPE,
                    stderr=subprocess.PIPE,
                    text=True,
                )
                pid = 0
                try:
                    wait_deadline = time.monotonic() + 15
                    while time.monotonic() < wait_deadline:
                        if pid_file.exists():
                            text = pid_file.read_text(encoding="utf-8").strip()
                            if text.isdigit() and int(text) > 0:
                                pid = int(text)
                                break
                        if process.poll() is not None:
                            break
                        time.sleep(0.01)
                    self.assertGreater(pid, 0, f"{flag}: descendant pid was not recorded")
                    self.assertTrue(
                        process_is_alive(pid),
                        f"{flag}: TERM-resistant descendant {pid} exited before cancellation",
                    )
                    started = time.monotonic()
                    process.terminate()
                    _, stderr = process.communicate(timeout=10)
                    elapsed = time.monotonic() - started
                    self.assertEqual(143, process.returncode, stderr)
                    self.assertLess(elapsed, 5, f"{flag}: cancellation was not prompt")
                    self.assertFalse(
                        process_is_alive(pid),
                        f"{flag}: TERM-resistant descendant {pid} survived cancellation",
                    )
                    self.assertTrue(
                        self.lock_is_releasable(),
                        f"{flag}: workspace lock stayed held after cancellation",
                    )
                    self.assertEqual(1, len(self.invocations()))
                    self.assertEqual(
                        [],
                        list(self.preserved.glob(".control.retry-cleanup.*")),
                    )
                finally:
                    if process.poll() is None:
                        process.kill()
                        process.communicate()
                    self.unflag(flag)
                    self.extra_environment = {}
                    if pid > 0 and process_is_alive(pid):
                        try:
                            os.kill(pid, signal.SIGKILL)
                        except OSError:
                            pass

    def test_cleanup_cancellation_is_not_reentrant_during_teardown(self) -> None:
        sequences = (
            ("TERM-then-TERM", signal.SIGTERM, signal.SIGTERM, 143),
            ("INT-then-TERM", signal.SIGINT, signal.SIGTERM, 130),
        )
        for flag in ("devices-resistant-inherited", "devices-resistant-redirected"):
            for name, first_signal, second_signal, expected_status in sequences:
                with self.subTest(flag=flag, signals=name):
                    self.calls.write_text("", encoding="utf-8")
                    (self.adb_state / "adb-calls.log").write_text("", encoding="utf-8")
                    try:
                        (self.preserved / "retry-cleanup.txt").unlink()
                    except FileNotFoundError:
                        pass
                    pid_file = self.adb_state / "descendant.pid"
                    try:
                        pid_file.unlink()
                    except FileNotFoundError:
                        pass
                    self.extra_environment = {
                        "INSTRUMENTED_CLEANUP_COMMAND_TIMEOUT": "5",
                        "INSTRUMENTED_CLEANUP_TOTAL_TIMEOUT": "10",
                    }
                    self.flag(flag)
                    environment = self.retry_environment(
                        [124, 0], **self.connected_stall_evidence()
                    )
                    process = subprocess.Popen(
                        ["bash", str(self.retry), "connectedDebugAndroidTest"],
                        env=environment,
                        stdout=subprocess.PIPE,
                        stderr=subprocess.PIPE,
                        text=True,
                    )
                    pid = 0
                    try:
                        wait_deadline = time.monotonic() + 15
                        while time.monotonic() < wait_deadline:
                            if pid_file.exists():
                                text = pid_file.read_text(encoding="utf-8").strip()
                                if text.isdigit() and int(text) > 0:
                                    pid = int(text)
                                    break
                            if process.poll() is not None:
                                break
                            time.sleep(0.01)
                        self.assertGreater(pid, 0, f"{flag}: descendant pid was not recorded")
                        self.assertTrue(
                            process_is_alive(pid),
                            f"{flag}: TERM-resistant descendant {pid} exited before cancellation",
                        )
                        started = time.monotonic()
                        process.send_signal(first_signal)
                        time.sleep(0.15)
                        self.assertIsNone(
                            process.poll(),
                            f"{flag}/{name}: wrapper exited before repeated cancellation",
                        )
                        process.send_signal(second_signal)
                        _, stderr = process.communicate(timeout=10)
                        elapsed = time.monotonic() - started
                        self.assertEqual(expected_status, process.returncode, stderr)
                        self.assertLess(
                            elapsed, 5, f"{flag}/{name}: cancellation was not prompt"
                        )
                        self.assertFalse(
                            process_is_alive(pid),
                            f"{flag}/{name}: TERM-resistant descendant {pid} survived cancellation",
                        )
                        self.assertTrue(
                            self.lock_is_releasable(),
                            f"{flag}/{name}: workspace lock stayed held after cancellation",
                        )
                        self.assertEqual(1, len(self.invocations()))
                        self.assertEqual(
                            [],
                            list(self.preserved.glob(".control.retry-cleanup.*")),
                        )
                    finally:
                        if process.poll() is None:
                            process.kill()
                            process.communicate()
                        self.unflag(flag)
                        self.extra_environment = {}
                        if pid > 0 and process_is_alive(pid):
                            try:
                                os.kill(pid, signal.SIGKILL)
                            except OSError:
                                pass

    def test_cleanup_package_query_hang_or_failure_does_not_retry(self) -> None:
        for flag in ("package-query-hang", "package-query-fails", "package-query-malformed"):
            with self.subTest(flag=flag):
                self.calls.write_text("", encoding="utf-8")
                (self.adb_state / "adb-calls.log").write_text("", encoding="utf-8")
                try:
                    (self.preserved / "retry-cleanup.txt").unlink()
                except FileNotFoundError:
                    pass
                self.flag(flag)
                started = time.monotonic()
                result = self.run_new_connected_stall([124, 0])
                elapsed = time.monotonic() - started
                self.assertEqual(124, result.returncode, result.stderr)
                self.assertEqual(1, len(self.invocations()))
                self.assertLess(elapsed, 15)
                report = self.cleanup_report()
                self.assertIn("cleanup: failed", report)
                self.assertIn("before package query", report)
                self.assertFalse(
                    any(" uninstall " in call for call in self.adb_calls()),
                    self.adb_calls(),
                )
                self.unflag(flag)

    def test_cleanup_device_lost_does_not_retry_or_uninstall(self) -> None:
        for flag in ("devices-empty", "devices-offline"):
            with self.subTest(flag=flag):
                self.calls.write_text("", encoding="utf-8")
                (self.adb_state / "adb-calls.log").write_text("", encoding="utf-8")
                try:
                    (self.preserved / "retry-cleanup.txt").unlink()
                except FileNotFoundError:
                    pass
                self.flag(flag)
                result = self.run_new_connected_stall([124, 0])
                self.assertEqual(124, result.returncode, result.stderr)
                self.assertEqual(1, len(self.invocations()))
                calls = self.adb_calls()
                self.assertEqual(["devices -l"], calls)
                report = self.cleanup_report()
                self.assertIn("cleanup: failed", report)
                self.unflag(flag)

    def test_cleanup_refuses_physical_or_ambiguous_targets(self) -> None:
        cases = (
            "devices-physical",
            "devices-multiple",
            "devices-tcp-address",
            "devices-emulator-usb",
            "devices-unrecognized-entry",
        )
        for flag in cases:
            with self.subTest(flag=flag):
                self.calls.write_text("", encoding="utf-8")
                (self.adb_state / "adb-calls.log").write_text("", encoding="utf-8")
                try:
                    (self.preserved / "retry-cleanup.txt").unlink()
                except FileNotFoundError:
                    pass
                self.flag(flag)
                result = self.run_new_connected_stall([124, 0])
                self.assertEqual(124, result.returncode, result.stderr)
                self.assertEqual(1, len(self.invocations()))
                calls = self.adb_calls()
                self.assertEqual(["devices -l"], calls)
                self.assertFalse(any("uninstall" in call for call in calls), calls)
                report = self.cleanup_report()
                self.assertIn("cleanup: failed", report)
                self.unflag(flag)

    def test_cleanup_respects_explicit_emulator_serial(self) -> None:
        self.flag("devices-multiple")
        self.flag("app-installed")
        self.extra_environment = {"ANDROID_SERIAL": "emulator-5556"}
        result = self.run_new_connected_stall([124, 0])
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(2, len(self.invocations()))
        calls = self.adb_calls()
        self.assertTrue(all("emulator-5556" in call for call in calls if call != "devices -l"), calls)
        self.assertIn("device: emulator-5556", self.cleanup_report())

    def test_archive_failure_runs_no_cleanup_or_retry(self) -> None:
        result = self.run_new_connected_stall(
            [124, 0], archive_conflict=str(self.preserved)
        )
        self.assertEqual(124, result.returncode, result.stderr)
        self.assertEqual(1, len(self.invocations()))
        self.assertEqual([], self.adb_calls())
        self.assertTrue((self.preserved / "failure.txt").exists())

    def test_connected_results_preservation_failure_runs_no_cleanup_or_retry(self) -> None:
        result = self.run_new_connected_stall(
            [124, 0], connected_invalid=str(self.connected)
        )
        self.assertEqual(124, result.returncode, result.stderr)
        self.assertEqual(1, len(self.invocations()))
        self.assertEqual([], self.adb_calls())
        self.assertTrue((self.preserved / "failure.txt").exists())
        self.assertFalse((self.preserved / "retry-cleanup.txt").exists())

    def test_second_invocation_failure_and_timeout_propagate_without_third(self) -> None:
        for plan, expected in (([124, 1], 1), ([124, 124], 124)):
            with self.subTest(expected=expected):
                self.calls.write_text("", encoding="utf-8")
                self.plan.write_text("\n".join(str(status) for status in plan) + "\n", encoding="utf-8")
                environment = self.base_environment()
                environment.update(
                    {
                        "FAKE_CALLS": str(self.calls),
                        "FAKE_PLAN": str(self.plan),
                        "FAKE_DISABLE_LOG": str(self.disable_log),
                        "FAKE_DIAGNOSTICS": str(self.diagnostics),
                        "FAKE_CONNECTED_PHASE_REACHED": "true",
                        "FAKE_DEVICE_ONLINE_AT_FAILURE": "true",
                        "FAKE_INSTALLATION_EVIDENCE": "false",
                        "FAKE_CLASSIFICATION": "suspected pre-test connected stall",
                    }
                )
                result = subprocess.run(
                    ["bash", str(self.retry), "connectedDebugAndroidTest"],
                    capture_output=True,
                    text=True,
                    env=environment,
                    check=False,
                )
                self.assertEqual(expected, result.returncode, result.stderr)
                self.assertEqual(2, len(self.invocations()))
                self.assertTrue((self.preserved / "failure.txt").exists())
                self.assertTrue((self.preserved / "retry-cleanup.txt").exists())

    def test_cleanup_output_survives_with_unrelated_sentinel(self) -> None:
        self.own(self.diagnostics)
        sentinel = self.diagnostics / "owner-notes.txt"
        sentinel.write_text("keep", encoding="utf-8")
        result = self.run_new_connected_stall([124, 0])
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertTrue(sentinel.exists())
        self.assertFalse((self.preserved / "owner-notes.txt").exists())
        self.assertIn("cleanup: successful", self.cleanup_report())
        self.assertIn(
            "classification: suspected pre-test connected stall",
            (self.preserved / "failure.txt").read_text(encoding="utf-8"),
        )

    def test_developer_checkout_connected_results_sentinel_is_untouched(self) -> None:
        # A second temporary repository simulates a developer checkout. The
        # fixture must never write into the real checkout (REPO_ROOT).
        developer = self.root / "developer-checkout"
        external = developer / "app" / "build" / "outputs" / "androidTest-results" / "connected"
        external.mkdir(parents=True)
        sentinel = external / "developer-results-sentinel.keep"
        sentinel.write_text("external developer results\n", encoding="utf-8")

        result = self.run_retry([124, 0])

        self.assertEqual(0, result.returncode)
        self.assertEqual(
            "external developer results\n",
            sentinel.read_text(encoding="utf-8"),
            "the retry fixture touched the simulated developer checkout",
        )
        self.assertFalse(
            (self.preserved / "connected-results" / sentinel.name).exists(),
            "the simulated checkout's results were archived by the fixture",
        )

    def test_concurrent_invocations_are_serialized(self) -> None:
        slow = self.root / "slow-wrapper.sh"
        slow.write_text(
            """#!/usr/bin/env bash
echo "start $(date +%s%N)" >> "$SERIAL_LOG"
sleep 1
echo "end $(date +%s%N)" >> "$SERIAL_LOG"
""",
            encoding="utf-8",
        )
        serial = self.root / "serial.log"
        environment = self.base_environment()
        environment.update({"INSTRUMENTED_WRAPPER": str(slow), "SERIAL_LOG": str(serial)})
        command = ["bash", str(self.retry), "connectedDebugAndroidTest"]
        first = subprocess.Popen(
            command, env=environment, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL
        )
        second = subprocess.Popen(
            command, env=environment, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL
        )
        self.assertEqual(0, first.wait(timeout=60))
        self.assertEqual(0, second.wait(timeout=60))
        events = [line.split()[0] for line in serial.read_text(encoding="utf-8").splitlines()]
        self.assertEqual(["start", "end", "start", "end"], events)

    def test_task_arguments_are_forwarded(self) -> None:
        self.run_retry([0])
        self.assertEqual(["connectedDebugAndroidTest"], self.invocations())


@unittest.skipIf(os.name == "nt", "requires a POSIX bash")
class RealWrapperIntegrationTest(unittest.TestCase):
    """Runs the real outer wrapper around the real inner wrapper.

    The fake Gradle/adb sandbox from the inner-wrapper suite provides the
    emulator and build outputs, so the diagnostics override and the published
    retry authorization are exercised across the actual process boundary.
    """

    @classmethod
    def setUpClass(cls) -> None:
        path = REPO_ROOT / "scripts" / "ci" / "test-run-instrumented.py"
        spec = importlib.util.spec_from_file_location("instrumented_wrapper_suite", path)
        assert spec is not None and spec.loader is not None
        cls.inner = importlib.util.module_from_spec(spec)
        # Importing the harness must not leave build artifacts in the source tree.
        previous = sys.dont_write_bytecode
        sys.dont_write_bytecode = True
        try:
            spec.loader.exec_module(cls.inner)
        finally:
            sys.dont_write_bytecode = previous

    def run_both_wrappers(
        self,
        plan: tuple[str, ...],
        *,
        state_files: dict[str, str] | None = None,
        **sandbox_options,
    ):
        box = self.inner.Sandbox(plan=plan, **sandbox_options)
        self.addCleanup(box.close)
        for name, content in (state_files or {}).items():
            (box.state / name).write_text(content, encoding="utf-8")
        shutil.copy2(RETRY_SOURCE, box.root / "scripts" / "ci" / "run-instrumented-retry.sh")
        diagnostics = box.root / "app" / "build" / "reports" / "instrumented-diagnostics-custom"
        preserved = box.root / "app" / "build" / "reports" / "instrumented-diagnostics-custom-attempt-1"
        environment = box.environment()
        environment["INSTRUMENTED_DIAGNOSTICS_DIR"] = str(diagnostics)
        environment["INSTRUMENTED_DIAGNOSTICS_ATTEMPT_ONE_DIR"] = str(preserved)
        result = subprocess.run(
            [
                "bash",
                str(box.root / "scripts" / "ci" / "run-instrumented-retry.sh"),
                box.task,
            ],
            cwd=box.root,
            env=environment,
            capture_output=True,
            text=True,
            timeout=180,
        )
        return box, diagnostics, preserved, result

    def test_outer_retry_uses_the_real_inner_runner_and_custom_diagnostics(self) -> None:
        box, diagnostics, preserved, result = self.run_both_wrappers(
            ("hang-with-install-and-xml", "success"),
            timeout="2s",
            retry_min=1,
        )

        output = result.stdout + result.stderr
        self.assertEqual(0, result.returncode, output)
        self.assertEqual(2, box.invocations())
        self.assertTrue((diagnostics / ".instrumented-diagnostics-owner").exists())
        self.assertFalse((diagnostics / "failure.txt").exists())
        summary = (preserved / "failure.txt").read_text(encoding="utf-8")
        self.assertIn("outer_retry_authorized: true", summary)
        self.assertIn("classification: suspected pre-test installation stall", summary)
        # The first attempt's connected XML is preserved and cleared before the
        # second invocation, so only the retry's valid report remains.
        self.assertTrue((preserved / "connected-results" / "TEST-empty.xml").exists())
        connected = box.connected_results()
        self.assertFalse((connected / "TEST-empty.xml").exists())
        self.assertTrue((connected / "TEST-example.SampleTest.xml").exists())
        # The inner runner wrote to the override, not the hardcoded default.
        self.assertFalse((box.root / "app" / "build" / "reports" / "instrumented-diagnostics").exists())

    def test_real_wrappers_veto_conflicting_watchdog_evidence(self) -> None:
        cases = {
            "hang-with-install-and-transport": "transport_failure_evidence: true",
            "hang-with-install-and-rejection": "deterministic_rejection_evidence: true",
            "hang-with-install-and-fatal": "runtime_conflict_evidence: true",
            "hang-with-install-and-anr": "runtime_conflict_evidence: true",
            "hang-with-install-and-build-failure": "build_failure_evidence: true",
        }
        for action, expected in cases.items():
            with self.subTest(action=action):
                box, diagnostics, preserved, result = self.run_both_wrappers(
                    (action, "success"),
                    timeout="2s",
                    retry_min=1,
                )
                output = result.stdout + result.stderr
                self.assertEqual(124, result.returncode, output)
                self.assertEqual(1, box.invocations())
                self.assertFalse(preserved.exists())
                summary = (diagnostics / "failure.txt").read_text(encoding="utf-8")
                self.assertIn(expected, summary)
                self.assertIn("outer_retry_authorized: false", summary)
                self.assertNotIn("classification: suspected pre-test installation stall", summary)


    def test_installation_stall_with_unusable_device_evidence_does_not_cleanup(self) -> None:
        for action in (
            "hang-with-api24-connected-setup-offline",
            "hang-with-api24-connected-setup-state-fail",
            "hang-with-api24-connected-setup-state-malformed",
        ):
            with self.subTest(action=action):
                box, diagnostics, preserved, result = self.run_both_wrappers(
                    (action, "success"),
                    timeout="2s",
                    retry_min=1,
                    logcat_plan=("Installing APK app-debug.apk",),
                )
                output = result.stdout + result.stderr
                self.assertEqual(124, result.returncode, output)
                self.assertEqual(1, box.invocations())
                self.assertFalse(preserved.exists())
                summary = (diagnostics / "failure.txt").read_text(encoding="utf-8")
                self.assertIn("classification: suspected pre-test installation stall", summary)
                self.assertNotIn("device_online_at_failure: true", summary)
                calls = (box.state / "adb-args.log").read_text(encoding="utf-8")
                self.assertNotIn("uninstall", calls, calls)

    def test_connected_stall_recovers_with_cleanup_and_fresh_results(self) -> None:
        box, diagnostics, preserved, result = self.run_both_wrappers(
            ("hang-with-api24-connected-setup", "success"),
            timeout="2s",
            retry_min=1,
        )
        output = result.stdout + result.stderr
        self.assertEqual(0, result.returncode, output)
        self.assertEqual(2, box.invocations())
        summary = (preserved / "failure.txt").read_text(encoding="utf-8")
        self.assertIn("classification: suspected pre-test connected stall", summary)
        self.assertIn("installation_evidence: false", summary)
        self.assertIn("connected_phase_reached: true", summary)
        self.assertIn("device_online_at_failure: true", summary)
        self.assertIn("outer_retry_authorized: true", summary)
        report = (preserved / "retry-cleanup.txt").read_text(encoding="utf-8")
        self.assertIn("cleanup: successful", report)
        self.assertIn("device: emulator-5554", report)
        self.assertFalse((diagnostics / "failure.txt").exists())
        connected = box.connected_results()
        self.assertTrue((connected / "TEST-example.SampleTest.xml").exists())
        self.assertIn("Pre-test connected stall", result.stderr)

    def test_cleanup_prevents_leftover_package_rejection(self) -> None:
        box, diagnostics, preserved, result = self.run_both_wrappers(
            (
                "hang-with-api24-connected-setup-linked-installed",
                "success-requires-clean-install",
            ),
            timeout="2s",
            retry_min=1,
        )
        output = result.stdout + result.stderr
        self.assertEqual(0, result.returncode, output)
        self.assertEqual(2, box.invocations())
        report = (preserved / "retry-cleanup.txt").read_text(encoding="utf-8")
        self.assertIn("before_app_installed: true", report)
        self.assertIn("after_app_installed: false", report)
        self.assertIn("cleanup: successful", report)
        calls = [line for line in (box.state / "adb-args.log").read_text(encoding="utf-8").splitlines() if line]
        self.assertIn("-s emulator-5554 uninstall com.tecruz.countrytracker.test", calls)
        self.assertIn("-s emulator-5554 uninstall com.tecruz.countrytracker", calls)
        self.assertFalse((box.state / "app-installed").exists())
        self.assertTrue((diagnostics / ".instrumented-diagnostics-owner").exists())

    def test_connected_stall_retry_genuine_failure_is_final(self) -> None:
        box, diagnostics, preserved, result = self.run_both_wrappers(
            ("hang-with-api24-connected-setup", "failure-with-failed-xml"),
            timeout="2s",
            retry_min=1,
        )
        output = result.stdout + result.stderr
        self.assertEqual(1, result.returncode, output)
        self.assertEqual(2, box.invocations())
        self.assertTrue((preserved / "failure.txt").exists())
        summary = (diagnostics / "failure.txt").read_text(encoding="utf-8")
        self.assertIn("classification: test failure", summary)
        self.assertIn("failed_xml_tests: example.SearchTest#timesOut", summary)
        self.assertTrue((box.connected_results() / "TEST-example.SampleTest.xml").exists())

    def test_connected_stall_retry_empty_results_still_fails_verification(self) -> None:
        box, diagnostics, preserved, result = self.run_both_wrappers(
            ("hang-with-api24-connected-setup", "success-without-results"),
            timeout="2s",
            retry_min=1,
        )
        output = result.stdout + result.stderr
        self.assertNotEqual(0, result.returncode, output)
        self.assertEqual(2, box.invocations())
        self.assertTrue((preserved / "failure.txt").exists())
        summary = (diagnostics / "failure.txt").read_text(encoding="utf-8")
        self.assertIn("classification: result-verification failure", summary)
        self.assertTrue(
            "no executed instrumented tests" in output
            or "connected test report directory not found" in output,
            output,
        )

    def test_connected_stall_late_diagnostic_conflict_vetoes_retry_and_cleanup(self) -> None:
        for line in (
            "FATAL EXCEPTION: main",
            "AssertionError: boom",
            "adb: device offline",
            "12-15 00:00:05.000  100  200 I TestRunner: started: passes(example.SampleTest)",
        ):
            with self.subTest(line=line):
                box, diagnostics, preserved, result = self.run_both_wrappers(
                    ("hang-with-api24-connected-setup", "success"),
                    timeout="2s",
                    retry_min=1,
                    state_files={"logcat-snapshot": line + "\n"},
                )
                output = result.stdout + result.stderr
                self.assertEqual(124, result.returncode, output)
                self.assertEqual(1, box.invocations())
                self.assertFalse(preserved.exists())
                summary = (diagnostics / "failure.txt").read_text(encoding="utf-8")
                self.assertIn("outer_retry_authorized: false", summary)
                self.assertNotIn("classification: suspected pre-test connected stall", summary)
                calls = (box.state / "adb-args.log").read_text(encoding="utf-8")
                self.assertNotIn("uninstall", calls, calls)


if __name__ == "__main__":
    sys.exit(unittest.main())
