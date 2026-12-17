#!/usr/bin/env python3
"""Offline tests for scripts/ci/run-instrumented-retry.sh.

The real wrapper is replaced through INSTRUMENTED_WRAPPER with a fake that
returns a planned sequence of statuses and records every invocation.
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
plan="$FAKE_PLAN"
status=$(sed -n "$(wc -l < "$FAKE_CALLS")p" "$plan")
echo "fake wrapper attempt status=${status:-0}" >&2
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
        self.plan = self.root / "plan.txt"

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def run_retry(self, plan: list[int]) -> subprocess.CompletedProcess[str]:
        self.plan.write_text("\n".join(str(status) for status in plan) + "\n", encoding="utf-8")
        environment = dict(os.environ)
        environment.update(
            {
                "INSTRUMENTED_WRAPPER": str(self.wrapper),
                "FAKE_CALLS": str(self.calls),
                "FAKE_PLAN": str(self.plan),
            }
        )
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
        result = self.run_retry([1, 0])
        self.assertEqual(1, result.returncode)
        self.assertEqual(1, len(self.invocations()))

    def test_watchdog_expiry_is_retried_once(self) -> None:
        result = self.run_retry([124, 0])
        self.assertEqual(0, result.returncode)
        self.assertEqual(2, len(self.invocations()))
        self.assertIn("retrying", result.stderr)

    def test_second_watchdog_expiry_propagates(self) -> None:
        result = self.run_retry([124, 124])
        self.assertEqual(124, result.returncode)
        self.assertEqual(2, len(self.invocations()))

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
