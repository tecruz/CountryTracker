#!/usr/bin/env python3
"""Verify that the exact release commit has successful push CI on the default branch.

The release workflow runs this from a trusted default-branch checkout before it
enters the protected ``release`` environment. ``GITHUB_SHA`` identifies the
candidate commit, ``GITHUB_REPOSITORY`` the repository and ``DEFAULT_BRANCH`` the
trusted branch. The commit is resolved locally and must remain reachable from
the checked-out default branch.

Pass ``--self-test`` to run the offline checks against synthetic GitHub API
responses; no GitHub access, authentication, Android tooling or signing
credentials are needed for that.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
import tempfile
import unittest

CI_WORKFLOW = "ci.yml"
DOCUMENTATION_JOB = "Documentation Versions"

# Exact names rendered by .github/workflows/ci.yml.
REQUIRED_JOBS = {
    "Build & Unit Tests",
    "Android Lint",
    "Detekt Analysis",
    "Code Formatting",
    "Instrumented Tests (API 24)",
    "Instrumented Tests (API 37.0)",
    "Release Validation",
}

COMMIT_PATTERN = re.compile(r"^[0-9a-f]{40}$")
# Accept SHA-1 and SHA-256 object IDs; the resolved commit itself must be SHA-1.
OBJECT_ID_PATTERN = re.compile(r"^[0-9a-fA-F]{40}(?:[0-9a-fA-F]{24})?$")


class VerificationError(Exception):
    """The release evidence is missing, malformed or does not satisfy the gate."""


def run_git(args: list[str]) -> str:
    """Run git with an argument list and return its standard output."""
    try:
        completed = subprocess.run(
            ["git", *args],
            check=True,
            capture_output=True,
            text=True,
        )
    except subprocess.CalledProcessError as exc:
        detail = (exc.stderr or "").strip()
        message = f"git {' '.join(args)} failed"
        if detail:
            message = f"{message}: {detail}"
        raise VerificationError(message) from exc
    return completed.stdout


def resolve_release_commit(event_sha: str, git=run_git) -> str:
    """Resolve GITHUB_SHA to a commit that is reachable from the checked-out HEAD."""
    if not OBJECT_ID_PATTERN.fullmatch(event_sha):
        raise VerificationError(f"GITHUB_SHA is not a full hexadecimal object ID: {event_sha!r}")

    # ^{commit} accepts a commit and peels annotated tags to their commit. It
    # never substitutes the current branch tip for the event SHA.
    resolved = git(["rev-parse", "--verify", f"{event_sha}^{{commit}}"]).strip().lower()
    if not COMMIT_PATTERN.fullmatch(resolved):
        raise VerificationError(f"git resolved GITHUB_SHA to an invalid commit ID: {resolved!r}")

    try:
        git(["merge-base", "--is-ancestor", resolved, "HEAD"])
    except VerificationError as exc:
        raise VerificationError(
            f"release commit {resolved} is not reachable from the default-branch checkout: {exc}"
        ) from exc
    return resolved


def run_gh_api(endpoint: str, parameters: dict[str, object]) -> object:
    """Call gh api with query parameters and slurped pagination."""
    command = ["gh", "api", "--method", "GET", endpoint]
    for key, value in parameters.items():
        flag = "-F" if isinstance(value, int) else "-f"
        command.extend([flag, f"{key}={value}"])
    command.extend(["--paginate", "--slurp"])

    try:
        completed = subprocess.run(command, check=True, capture_output=True, text=True)
    except subprocess.CalledProcessError as exc:
        # Do not echo stderr: it can contain request details or authentication
        # headers when gh runs with debug output.
        raise VerificationError(
            f"gh api {endpoint} failed with exit status {exc.returncode}"
        ) from exc
    try:
        return json.loads(completed.stdout)
    except json.JSONDecodeError as exc:
        raise VerificationError(f"gh api {endpoint} returned malformed JSON") from exc


def flatten_pages(payload: object, key: str) -> list[dict]:
    """Flatten the array of pages produced by ``gh api --paginate --slurp``."""
    if not isinstance(payload, list):
        raise VerificationError("GitHub API pagination did not return a JSON array")
    items: list[dict] = []
    for page in payload:
        if not isinstance(page, dict) or not isinstance(page.get(key), list):
            raise VerificationError(
                f"malformed GitHub API page: expected an object with a {key!r} list"
            )
        for item in page[key]:
            if not isinstance(item, dict):
                raise VerificationError(f"malformed entry in GitHub API {key!r} list")
            items.append(item)
    return items


def require_int(entry: dict, field: str, description: str) -> int:
    value = entry.get(field)
    if not isinstance(value, int) or isinstance(value, bool):
        raise VerificationError(f"malformed {description}: missing integer {field!r}")
    return value


def fetch_ci_runs(repository: str, commit: str, branch: str, api=run_gh_api) -> list[dict]:
    """Return ci.yml push runs for the commit, verifying every returned field."""
    endpoint = f"repos/{repository}/actions/workflows/{CI_WORKFLOW}/runs"
    payload = api(
        endpoint,
        {
            "head_sha": commit,
            "event": "push",
            "branch": branch,
            "per_page": 100,
        },
    )
    runs = flatten_pages(payload, "workflow_runs")

    for run in runs:
        source = run.get("repository")
        source_name = source.get("full_name") if isinstance(source, dict) else None
        head_source = run.get("head_repository")
        head_source_name = head_source.get("full_name") if isinstance(head_source, dict) else None
        mismatches = []
        if run.get("head_sha") != commit:
            mismatches.append(f"head_sha={run.get('head_sha')!r}")
        if run.get("event") != "push":
            mismatches.append(f"event={run.get('event')!r}")
        if run.get("head_branch") != branch:
            mismatches.append(f"head_branch={run.get('head_branch')!r}")
        if source_name != repository:
            mismatches.append(f"repository={source_name!r}")
        if head_source_name != repository:
            mismatches.append(f"head_repository={head_source_name!r}")
        if mismatches:
            raise VerificationError(
                f"CI run {run.get('id')!r} does not match the release evidence "
                f"(expected {commit} on push to {branch} in {repository}): "
                + ", ".join(mismatches)
            )

    if not runs:
        raise VerificationError(f"no push CI runs found for {commit} on {branch}")
    return runs


def select_latest_run(runs: list[dict], commit: str) -> dict:
    """Select the newest run by run number and require its current attempt to pass."""
    run = max(runs, key=lambda item: require_int(item, "run_number", "workflow run"))
    run_id = require_int(run, "id", "workflow run")
    attempt = require_int(run, "run_attempt", "workflow run")
    status = run.get("status")
    conclusion = run.get("conclusion")
    if status != "completed" or conclusion != "success":
        raise VerificationError(
            f"latest CI run {run_id} attempt {attempt} for {commit} is "
            f"{status!r}/{conclusion!r}, not completed/success"
        )
    return run


def fetch_attempt_jobs(repository: str, run: dict, api=run_gh_api) -> list[dict]:
    """Fetch jobs for exactly one run attempt and reject evidence from another."""
    run_id = require_int(run, "id", "workflow run")
    attempt = require_int(run, "run_attempt", "workflow run")
    endpoint = f"repos/{repository}/actions/runs/{run_id}/attempts/{attempt}/jobs"
    payload = api(endpoint, {"per_page": 100})
    jobs = flatten_pages(payload, "jobs")

    for job in jobs:
        if job.get("run_id") != run_id or job.get("run_attempt") != attempt:
            raise VerificationError(
                f"job {job.get('name')!r} belongs to run {job.get('run_id')!r} "
                f"attempt {job.get('run_attempt')!r}, not run {run_id} attempt {attempt}"
            )
    return jobs


def check_jobs(jobs: list[dict], run_id: int, attempt: int) -> None:
    """Enforce the exact mandatory-job contract and the conditional documentation job."""
    by_name: dict[str, list[dict]] = {}
    for job in jobs:
        name = job.get("name")
        if not isinstance(name, str):
            raise VerificationError(
                f"malformed job in run {run_id} attempt {attempt}: missing name"
            )
        by_name.setdefault(name, []).append(job)

    problems: list[str] = []
    for name in sorted(REQUIRED_JOBS):
        entries = by_name.get(name, [])
        if not entries:
            problems.append(f"missing required job {name!r}")
        elif len(entries) > 1:
            problems.append(f"duplicate required job {name!r} ({len(entries)} entries)")
        else:
            job = entries[0]
            if job.get("status") != "completed" or job.get("conclusion") != "success":
                problems.append(
                    f"required job {name!r} is "
                    f"{job.get('status')!r}/{job.get('conclusion')!r}"
                )

    entries = by_name.get(DOCUMENTATION_JOB, [])
    if not entries:
        problems.append(f"missing conditional job {DOCUMENTATION_JOB!r}")
    elif len(entries) > 1:
        problems.append(
            f"duplicate conditional job {DOCUMENTATION_JOB!r} ({len(entries)} entries)"
        )
    else:
        job = entries[0]
        # The job only runs on non-Dependabot pull requests, so a push run may
        # legitimately skip it. The exception never extends to mandatory jobs.
        if job.get("status") != "completed" or job.get("conclusion") not in ("success", "skipped"):
            problems.append(
                f"conditional job {DOCUMENTATION_JOB!r} is "
                f"{job.get('status')!r}/{job.get('conclusion')!r}"
            )

    if problems:
        raise VerificationError(
            f"CI run {run_id} attempt {attempt} does not satisfy the release gate: "
            + "; ".join(problems)
        )


def verify_ci_evidence(repository: str, branch: str, commit: str, api=run_gh_api) -> tuple[int, int]:
    """Verify one run attempt's evidence and return its run ID and attempt."""
    runs = fetch_ci_runs(repository, commit, branch, api)
    run = select_latest_run(runs, commit)
    run_id = require_int(run, "id", "workflow run")
    attempt = require_int(run, "run_attempt", "workflow run")
    jobs = fetch_attempt_jobs(repository, run, api)
    check_jobs(jobs, run_id, attempt)
    return run_id, attempt


def execute_gate(
    event_sha: str,
    repository: str,
    default_branch: str,
    output_path: str | None,
    git=run_git,
    api=run_gh_api,
) -> None:
    """Run the whole gate, writing the verified SHA only after every check passes."""
    commit = resolve_release_commit(event_sha, git)
    run_id, attempt = verify_ci_evidence(repository, default_branch, commit, api)
    if output_path:
        with open(output_path, "a", encoding="utf-8") as handle:
            handle.write(f"sha={commit}\n")
    print(f"accepted CI run {run_id} attempt {attempt} for release commit {commit}")


# --- Offline self-tests ----------------------------------------------------

TEST_SHA = "1" * 40
TEST_REPOSITORY = "tecruz/countrytracker"
TEST_BRANCH = "master"
TEST_RUN_ID = 4242
TEST_ATTEMPT = 2

# Independent copy of the CI contract: changing the production sets without
# changing the workflow contract must fail the self-test.
EXPECTED_REQUIRED_JOBS = {
    "Build & Unit Tests",
    "Android Lint",
    "Detekt Analysis",
    "Code Formatting",
    "Instrumented Tests (API 24)",
    "Instrumented Tests (API 37.0)",
    "Release Validation",
}
EXPECTED_DOCUMENTATION_JOB = "Documentation Versions"


def sample_run(**overrides) -> dict:
    run = {
        "id": TEST_RUN_ID,
        "run_number": 10,
        "run_attempt": TEST_ATTEMPT,
        "head_sha": TEST_SHA,
        "event": "push",
        "head_branch": TEST_BRANCH,
        "status": "completed",
        "conclusion": "success",
        "repository": {"full_name": TEST_REPOSITORY},
        "head_repository": {"full_name": TEST_REPOSITORY},
    }
    run.update(overrides)
    return run


def sample_job(name: str, **overrides) -> dict:
    job = {
        "name": name,
        "run_id": TEST_RUN_ID,
        "run_attempt": TEST_ATTEMPT,
        "status": "completed",
        "conclusion": "success",
    }
    job.update(overrides)
    return job


def successful_jobs(documentation: str = "skipped") -> list[dict]:
    jobs = [sample_job(name) for name in sorted(EXPECTED_REQUIRED_JOBS)]
    jobs.append(sample_job(EXPECTED_DOCUMENTATION_JOB, conclusion=documentation))
    return jobs


class FakeGit:
    def __init__(self, resolved: str = TEST_SHA, ancestor: bool = True, resolve_error: bool = False):
        self.resolved = resolved
        self.ancestor = ancestor
        self.resolve_error = resolve_error
        self.calls: list[list[str]] = []

    def __call__(self, args: list[str]) -> str:
        self.calls.append(list(args))
        if args[0] == "rev-parse":
            if self.resolve_error:
                raise VerificationError("git rev-parse failed")
            return self.resolved + "\n"
        if args[0] == "merge-base":
            if not self.ancestor:
                raise VerificationError("git merge-base --is-ancestor failed")
            return ""
        raise AssertionError(f"unexpected git call: {args}")


class FakeApi:
    def __init__(self, runs_pages=None, jobs_pages=None, error: str | None = None):
        self.runs_pages = (
            runs_pages if runs_pages is not None else [{"workflow_runs": [sample_run()]}]
        )
        self.jobs_pages = (
            jobs_pages if jobs_pages is not None else [{"jobs": successful_jobs()}]
        )
        self.error = error
        self.calls: list[tuple[str, dict]] = []

    def __call__(self, endpoint: str, parameters: dict) -> object:
        self.calls.append((endpoint, dict(parameters)))
        if self.error:
            raise VerificationError(self.error)
        if endpoint.endswith("/runs"):
            return self.runs_pages
        if endpoint.endswith("/jobs"):
            return self.jobs_pages
        raise AssertionError(f"unexpected API endpoint: {endpoint}")


class ReleaseGateSelfTest(unittest.TestCase):
    def verify(self, api=None, git=None, event_sha: str = TEST_SHA) -> tuple[str, int, int]:
        api = api if api is not None else FakeApi()
        git = git if git is not None else FakeGit()
        commit = resolve_release_commit(event_sha, git)
        run_id, attempt = verify_ci_evidence(TEST_REPOSITORY, TEST_BRANCH, commit, api)
        return commit, run_id, attempt

    def test_required_job_contract(self) -> None:
        self.assertEqual(REQUIRED_JOBS, EXPECTED_REQUIRED_JOBS)
        self.assertEqual(DOCUMENTATION_JOB, EXPECTED_DOCUMENTATION_JOB)

    def test_successful_push_run_with_documentation_skipped(self) -> None:
        commit, run_id, attempt = self.verify()
        self.assertEqual(commit, TEST_SHA)
        self.assertEqual((run_id, attempt), (TEST_RUN_ID, TEST_ATTEMPT))

    def test_successful_push_run_with_documentation_successful(self) -> None:
        api = FakeApi(jobs_pages=[{"jobs": successful_jobs("success")}])
        self.assertEqual(self.verify(api)[0], TEST_SHA)

    def test_each_mandatory_job_missing_fails(self) -> None:
        for name in sorted(EXPECTED_REQUIRED_JOBS):
            with self.subTest(job=name):
                jobs = [job for job in successful_jobs() if job["name"] != name]
                api = FakeApi(jobs_pages=[{"jobs": jobs}])
                with self.assertRaises(VerificationError) as raised:
                    self.verify(api)
                self.assertIn(name, str(raised.exception))

    def test_duplicate_mandatory_job_fails(self) -> None:
        jobs = successful_jobs() + [sample_job("Build & Unit Tests")]
        with self.assertRaises(VerificationError) as raised:
            self.verify(FakeApi(jobs_pages=[{"jobs": jobs}]))
        self.assertIn("duplicate", str(raised.exception))

    def test_emulator_job_names_must_be_exact(self) -> None:
        cases = {
            "API 24 missing": [j for j in successful_jobs() if j["name"] != "Instrumented Tests (API 24)"],
            "API 37.0 missing": [j for j in successful_jobs() if j["name"] != "Instrumented Tests (API 37.0)"],
            "API 37.0 renamed to 37": [
                sample_job("Instrumented Tests (API 37)") if j["name"] == "Instrumented Tests (API 37.0)" else j
                for j in successful_jobs()
            ],
        }
        for description, jobs in cases.items():
            with self.subTest(case=description):
                with self.assertRaises(VerificationError):
                    self.verify(FakeApi(jobs_pages=[{"jobs": jobs}]))

    def test_unsuccessful_required_job_states_fail(self) -> None:
        states = [
            ("completed", "failure"),
            ("completed", "cancelled"),
            ("completed", "skipped"),
            ("queued", None),
            ("in_progress", None),
        ]
        for status, conclusion in states:
            with self.subTest(status=status, conclusion=conclusion):
                jobs = [
                    sample_job("Build & Unit Tests", status=status, conclusion=conclusion)
                    if job["name"] == "Build & Unit Tests"
                    else job
                    for job in successful_jobs()
                ]
                with self.assertRaises(VerificationError):
                    self.verify(FakeApi(jobs_pages=[{"jobs": jobs}]))

    def test_documentation_job_failure_fails(self) -> None:
        api = FakeApi(jobs_pages=[{"jobs": successful_jobs("failure")}])
        with self.assertRaises(VerificationError):
            self.verify(api)

    def test_unsuccessful_workflow_run_states_fail(self) -> None:
        states = [
            ("completed", "failure"),
            ("completed", "cancelled"),
            ("queued", None),
            ("in_progress", None),
        ]
        for status, conclusion in states:
            with self.subTest(status=status, conclusion=conclusion):
                api = FakeApi(runs_pages=[{"workflow_runs": [sample_run(status=status, conclusion=conclusion)]}])
                with self.assertRaises(VerificationError):
                    self.verify(api)

    def test_pull_request_evidence_fails(self) -> None:
        api = FakeApi(runs_pages=[{"workflow_runs": [sample_run(event="pull_request")]}])
        with self.assertRaises(VerificationError):
            self.verify(api)

    def test_wrong_sha_branch_or_repository_fails(self) -> None:
        cases = {
            "sha": {"head_sha": "2" * 40},
            "branch": {"head_branch": "feature"},
            "repository": {"repository": {"full_name": "someone/fork"}},
            "head repository": {"head_repository": {"full_name": "someone/fork"}},
            "missing head repository": {"head_repository": None},
        }
        for description, overrides in cases.items():
            with self.subTest(case=description):
                api = FakeApi(runs_pages=[{"workflow_runs": [sample_run(**overrides)]}])
                with self.assertRaises(VerificationError):
                    self.verify(api)

    def test_newer_unsuccessful_run_wins_over_older_success(self) -> None:
        # The older run is fully successful: only run-number selection can make
        # this fail, and if the older run were selected its jobs would pass.
        older_jobs = [
            dict(job, run_id=1, run_attempt=1) for job in successful_jobs()
        ]
        for status, conclusion in (("completed", "cancelled"), ("in_progress", None)):
            with self.subTest(status=status, conclusion=conclusion):
                runs = [
                    sample_run(id=1, run_number=1, run_attempt=1),
                    sample_run(id=2, run_number=2, status=status, conclusion=conclusion),
                ]
                api = FakeApi(
                    runs_pages=[{"workflow_runs": runs}],
                    jobs_pages=[{"jobs": older_jobs}],
                )
                with self.assertRaises(VerificationError) as raised:
                    self.verify(api)
                message = str(raised.exception)
                self.assertIn("latest CI run 2 attempt 2", message)
                self.assertIn(f"{status!r}/{conclusion!r}", message)
                job_endpoints = [
                    endpoint for endpoint, _ in api.calls if endpoint.endswith("/jobs")
                ]
                self.assertEqual(job_endpoints, [])

    def test_latest_attempt_is_not_combined_with_earlier_attempt(self) -> None:
        run = sample_run(run_attempt=2)
        # Attempt 2 only has a subset of jobs; attempt 1 had a full success set.
        jobs = [job for job in successful_jobs() if job["name"] != "Release Validation"]
        jobs = [dict(job, run_attempt=2) for job in jobs]
        api = FakeApi(runs_pages=[{"workflow_runs": [run]}], jobs_pages=[{"jobs": jobs}])
        with self.assertRaises(VerificationError):
            self.verify(api)
        job_endpoints = [endpoint for endpoint, _ in api.calls if endpoint.endswith("/jobs")]
        self.assertEqual(len(job_endpoints), 1)
        self.assertIn("/attempts/2/jobs", job_endpoints[0])

    def test_paginated_results_pass(self) -> None:
        jobs = successful_jobs()
        split = len(jobs) // 2
        api = FakeApi(
            runs_pages=[{"workflow_runs": []}, {"workflow_runs": [sample_run()]}],
            jobs_pages=[{"jobs": jobs[:split]}, {"jobs": jobs[split:]}],
        )
        commit, run_id, attempt = self.verify(api)
        self.assertEqual((commit, run_id, attempt), (TEST_SHA, TEST_RUN_ID, TEST_ATTEMPT))

    def test_api_failure_fails(self) -> None:
        with self.assertRaises(VerificationError):
            self.verify(FakeApi(error="API unavailable"))

    def test_malformed_evidence_fails(self) -> None:
        cases = {
            "not a page array": {"runs_pages": {"workflow_runs": []}},
            "page without runs": {"runs_pages": [[{"unexpected": []}]]},
            "run without number": {"runs_pages": [{"workflow_runs": [sample_run(run_number=None)]}]},
            "jobs not a list": {"jobs_pages": [{"jobs": "nope"}]},
        }
        for description, arguments in cases.items():
            with self.subTest(case=description):
                with self.assertRaises(VerificationError):
                    self.verify(FakeApi(**arguments))

    def test_failed_ancestry_check_fails(self) -> None:
        with self.assertRaises(VerificationError) as raised:
            self.verify(git=FakeGit(ancestor=False))
        self.assertIn("not reachable", str(raised.exception))

    def test_invalid_event_sha_fails(self) -> None:
        for value in ("", "abc123", TEST_SHA + "zz"):
            with self.subTest(value=value):
                with self.assertRaises(VerificationError):
                    resolve_release_commit(value, FakeGit())

    def test_commit_and_tag_resolution(self) -> None:
        cases = {
            "dispatch commit": "a" * 40,
            "lightweight tag": "b" * 40,
            "annotated tag": "c" * 40,
        }
        for description, event_sha in cases.items():
            with self.subTest(case=description):
                git = FakeGit(resolved=TEST_SHA)
                self.assertEqual(resolve_release_commit(event_sha, git), TEST_SHA)
                self.assertEqual(git.calls[0], ["rev-parse", "--verify", f"{event_sha}^{{commit}}"])
                self.assertEqual(git.calls[1], ["merge-base", "--is-ancestor", TEST_SHA, "HEAD"])

    def test_failed_verification_writes_no_sha_output(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            output = os.path.join(directory, "github-output")
            with self.assertRaises(VerificationError):
                execute_gate(
                    TEST_SHA,
                    TEST_REPOSITORY,
                    TEST_BRANCH,
                    output,
                    git=FakeGit(ancestor=False),
                    api=FakeApi(),
                )
            self.assertFalse(os.path.exists(output))

    def test_successful_verification_writes_verified_sha_output(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            output = os.path.join(directory, "github-output")
            execute_gate(
                TEST_SHA,
                TEST_REPOSITORY,
                TEST_BRANCH,
                output,
                git=FakeGit(),
                api=FakeApi(),
            )
            with open(output, encoding="utf-8") as handle:
                self.assertEqual(handle.read(), f"sha={TEST_SHA}\n")


def run_self_test() -> int:
    suite = unittest.defaultTestLoader.loadTestsFromTestCase(ReleaseGateSelfTest)
    result = unittest.TextTestRunner(verbosity=2).run(suite)
    return 0 if result.wasSuccessful() else 1


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--self-test", action="store_true", help="run offline checks and exit")
    args = parser.parse_args(argv)

    if args.self_test:
        return run_self_test()

    missing = [
        name
        for name in ("GITHUB_SHA", "GITHUB_REPOSITORY", "DEFAULT_BRANCH")
        if not os.environ.get(name)
    ]
    if missing:
        print(
            f"missing required environment variable(s): {', '.join(missing)}",
            file=sys.stderr,
        )
        return 1

    try:
        execute_gate(
            os.environ["GITHUB_SHA"],
            os.environ["GITHUB_REPOSITORY"],
            os.environ["DEFAULT_BRANCH"],
            os.environ.get("GITHUB_OUTPUT"),
        )
    except VerificationError as exc:
        print(f"release CI verification failed: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
