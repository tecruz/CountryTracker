#!/usr/bin/env python3
"""Offline tests for scripts/ci/run-instrumented-retry.sh.

The real wrapper is replaced through INSTRUMENTED_WRAPPER with a fake that
returns a planned sequence of statuses, records every invocation and writes the
attempt evidence a real wrapper would leave in failure.txt.
"""

from __future__ import annotations

import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
RETRY = REPO_ROOT / "scripts" / "ci" / "run-instrumented-retry.sh"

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
        self.wrapper = self.root / "fake-wrapper.sh"
        self.wrapper.write_text(FAKE_WRAPPER, encoding="utf-8")
        self.calls = self.root / "calls.log"
        self.calls.touch()
        self.disable_log = self.root / "disable-retry.log"
        self.disable_log.touch()
        self.plan = self.root / "plan.txt"
        self.diagnostics = self.root / "instrumented-diagnostics"
        self.preserved = self.root / "instrumented-diagnostics-attempt-1"

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def run_retry(
        self,
        plan: list[int],
        write_evidence: bool = True,
        **evidence: str,
    ) -> subprocess.CompletedProcess[str]:
        self.plan.write_text("\n".join(str(status) for status in plan) + "\n", encoding="utf-8")
        environment = dict(os.environ)
        environment.update(
            {
                "INSTRUMENTED_WRAPPER": str(self.wrapper),
                "FAKE_CALLS": str(self.calls),
                "FAKE_PLAN": str(self.plan),
                "FAKE_DISABLE_LOG": str(self.disable_log),
                "FAKE_DIAGNOSTICS": str(self.diagnostics) if write_evidence else "",
                "INSTRUMENTED_DIAGNOSTICS_DIR": str(self.diagnostics),
                "INSTRUMENTED_DIAGNOSTICS_ATTEMPT_ONE_DIR": str(self.preserved),
            },
        )
        environment.update({"FAKE_" + key.upper(): value for key, value in evidence.items()})
        return subprocess.run(
            ["bash", str(RETRY), "connectedDebugAndroidTest"],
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

    def test_task_arguments_are_forwarded(self) -> None:
        self.run_retry([0])
        self.assertEqual(["connectedDebugAndroidTest"], self.invocations())


if __name__ == "__main__":
    sys.exit(unittest.main())
