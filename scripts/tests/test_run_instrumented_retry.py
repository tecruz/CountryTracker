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
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
RETRY_SOURCE = REPO_ROOT / "scripts" / "ci" / "run-instrumented-retry.sh"
DIAGNOSTICS_LIBRARY = REPO_ROOT / "scripts" / "ci" / "instrumented-diagnostics.sh"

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
if [[ ${status:-0} -ne 0 && -n ${FAKE_DIAGNOSTICS:-} ]]; then
  mkdir -p "$FAKE_DIAGNOSTICS"
  {
    echo "phase: ${FAKE_PHASE:-gradle}"
    echo "attempt: ${FAKE_ATTEMPT:-1}"
    echo "last_started_test: ${FAKE_LAST_STARTED:-none}"
    echo "test_start_detected: ${FAKE_TEST_STARTED:-false}"
    echo "testcase_xml_present: ${FAKE_XML_PRESENT:-false}"
    echo "failed_xml_tests: ${FAKE_FAILED_TESTS:-none}"
    echo "execution_evidence: ${FAKE_EXECUTION_EVIDENCE:-false}"
    echo "logcat_capture_healthy: ${FAKE_LOGCAT_CAPTURE_HEALTHY:-true}"
    echo "connected_xml: ${FAKE_CONNECTED_XML:-none}"
    echo "classification: ${FAKE_CLASSIFICATION:-suspected pre-test installation stall}"
    echo "installation_evidence: ${FAKE_INSTALLATION_EVIDENCE:-true}"
    echo "transport_failure_evidence: ${FAKE_TRANSPORT_FAILURE:-false}"
    echo "deterministic_rejection_evidence: ${FAKE_DETERMINISTIC_REJECTION:-false}"
    echo "runtime_conflict_evidence: ${FAKE_RUNTIME_CONFLICT:-false}"
    echo "build_failure_evidence: ${FAKE_BUILD_FAILURE:-false}"
    echo "outer_retry_authorized: ${FAKE_OUTER_RETRY_AUTHORIZED:-true}"
    echo "outer_retry_reason: ${FAKE_OUTER_RETRY_REASON:-watchdog expired during connected installation}"
    [[ -z ${FAKE_SUMMARY_EXTRA:-} ]] || printf '%s\\n' "$FAKE_SUMMARY_EXTRA"
  } > "$FAKE_DIAGNOSTICS/failure.txt"
  echo "${FAKE_ESSENTIAL_EVIDENCE:-ok}" > "$FAKE_DIAGNOSTICS/essential-evidence.txt"
fi
exit "${status:-0}"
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
        environment.update(
            {
                "INSTRUMENTED_WRAPPER": str(self.wrapper),
                "INSTRUMENTED_DIAGNOSTICS_DIR": str(self.diagnostics),
                "INSTRUMENTED_DIAGNOSTICS_ATTEMPT_ONE_DIR": (
                    self.preserved_override
                    if self.preserved_override is not None
                    else str(self.preserved)
                ),
            },
        )
        return environment

    def run_retry(
        self,
        plan: list[int],
        write_evidence: bool = True,
        **evidence: str,
    ) -> subprocess.CompletedProcess[str]:
        self.plan.write_text("\n".join(str(status) for status in plan) + "\n", encoding="utf-8")
        environment = self.base_environment()
        environment.update(
            {
                "FAKE_CALLS": str(self.calls),
                "FAKE_PLAN": str(self.plan),
                "FAKE_DISABLE_LOG": str(self.disable_log),
                "FAKE_DIAGNOSTICS": str(self.diagnostics) if write_evidence else "",
            },
        )
        environment.update({"FAKE_" + key.upper(): value for key, value in evidence.items()})
        return subprocess.run(
            ["bash", str(self.retry), "connectedDebugAndroidTest"],
            capture_output=True,
            text=True,
            env=environment,
            check=False,
        )

    def invocations(self) -> list[str]:
        return self.calls.read_text(encoding="utf-8").splitlines()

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

    def run_both_wrappers(self, plan: tuple[str, ...], **sandbox_options):
        box = self.inner.Sandbox(plan=plan, **sandbox_options)
        self.addCleanup(box.close)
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


if __name__ == "__main__":
    sys.exit(unittest.main())
