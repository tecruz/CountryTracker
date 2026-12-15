#!/usr/bin/env python3
"""Verify connected instrumented test results.

API 37.0 keeps the original semantics: the connected report directory must
exist and at least one test must have executed.

API 24 additionally requires a complete, passing suite. The expected
inventory is derived from the ``@Test`` declarations under
``app/src/androidTest``, excluding methods suppressed below the API level
with ``@SdkSuppress(minSdkVersion = ...)``. This makes a truncated suite fail
even if Gradle unexpectedly reports success.

Pass ``--self-test`` to exercise the verifier against synthetic reports; no
Android tooling is needed for that.
"""

from __future__ import annotations

import argparse
import glob
import io
import os
import re
import stat
import sys
import tempfile
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]

CONNECTED_REPORTS = Path("app/build/reports/androidTests/connected")
CONNECTED_RESULTS = Path("app/build/outputs/androidTest-results/connected")
ANDROID_TEST_SOURCES = Path("app/src/androidTest")

PACKAGE_RE = re.compile(r"^\s*package\s+([\w.]+)\s*$")
CLASS_RE = re.compile(r"(?:^|\s)class\s+([A-Za-z_]\w*)\b")
FUN_RE = re.compile(r"^\s*fun\s+([A-Za-z_]\w*)\s*\(")
# Supported JUnit 4/5 test annotations, unqualified or fully qualified.
TEST_RE = re.compile(r"@(?:org\.junit\.Test|org\.junit\.jupiter\.api\.Test|Test)\b")
# Any @Test-shaped annotation, including qualified forms we do not understand.
ANY_TEST_ANNOTATION_RE = re.compile(r"@(?:[A-Za-z_]\w*\.)*Test\b")
SDK_SUPPRESS_RE = re.compile(
    r"@(?:[A-Za-z_]\w*\.)*SdkSuppress\s*\(\s*minSdkVersion\s*=\s*(\d+)\s*\)"
)
SDK_SUPPRESS_NAME_RE = re.compile(r"@(?:[A-Za-z_]\w*\.)*SdkSuppress\b")
UNSUPPORTED_ANNOTATION_RE = re.compile(
    r"@(?:[A-Za-z_]\w*\.)*(?:Ignore|TestFactory|RepeatedTest|ParameterizedTest)\b"
)
TEST_ANNOTATION_NAMES = frozenset(
    {"Test", "SdkSuppress", "Ignore", "TestFactory", "RepeatedTest", "ParameterizedTest"}
)
ALIASED_IMPORT_RE = re.compile(r"^\s*import\s+([\w.]+)\s+as\s+([A-Za-z_]\w*)\s*$")
TYPEALIAS_RE = re.compile(r"^\s*typealias\s+([A-Za-z_]\w*)\s*=\s*([\w.]+)\s*$")
DECLARATION_RE = re.compile(
    r"^\s*(?:(?:private|public|internal|protected|override|suspend)\s+)*"
    r"(?:val|var|class|object|companion|init)\b"
)


class VerificationError(Exception):
    """A result report does not satisfy the required checks."""


class InventoryError(Exception):
    """The instrumented test sources cannot be parsed reliably."""


@dataclass(frozen=True)
class TestDeclaration:
    class_name: str
    method_name: str
    min_sdk: int | None

    @property
    def identity(self) -> tuple[str, str]:
        return (self.class_name, self.method_name)


@dataclass(frozen=True)
class ResultCase:
    class_name: str
    name: str
    skipped: bool
    failed: bool
    path: str

    @property
    def identity(self) -> tuple[str, str]:
        return (self.class_name, self.name)


@dataclass(frozen=True)
class ResultDocumentIssue:
    path: str
    description: str


def _mask_non_code(source: str) -> str:
    """Blank comments and string/char literals while preserving newlines."""
    out: list[str] = []
    index = 0
    length = len(source)
    state = "code"
    escape = False

    while index < length:
        char = source[index]
        following = source[index + 1] if index + 1 < length else ""

        if state == "code":
            if char == "/" and following == "/":
                state = "line_comment"
                out.append("  ")
                index += 2
                continue
            if char == "/" and following == "*":
                state = "block_comment"
                out.append("  ")
                index += 2
                continue
            if char == '"':
                if source.startswith('"""', index):
                    state = "raw_string"
                    out.append("   ")
                    index += 3
                    continue
                state = "string"
                out.append(" ")
                index += 1
                continue
            if char == "'":
                state = "char"
                out.append(" ")
                index += 1
                continue
            out.append(char)
            index += 1
            continue

        if state == "line_comment":
            if char == "\n":
                state = "code"
                out.append("\n")
            else:
                out.append(" ")
            index += 1
            continue

        if state == "block_comment":
            if char == "*" and following == "/":
                state = "code"
                out.append("  ")
                index += 2
                continue
            out.append("\n" if char == "\n" else " ")
            index += 1
            continue

        if state == "raw_string":
            if source.startswith('"""', index):
                state = "code"
                out.append("   ")
                index += 3
                continue
            out.append("\n" if char == "\n" else " ")
            index += 1
            continue

        # string or char literal
        quote = '"' if state == "string" else "'"
        if escape:
            escape = False
        elif char == "\\":
            escape = True
        elif char == quote:
            state = "code"
        out.append("\n" if char == "\n" else " ")
        index += 1

    if state in {"string", "char", "raw_string", "block_comment"}:
        raise InventoryError(f"unterminated {state} while scanning test sources")
    return "".join(out)


def _check_java_sources(sources_dir: Path) -> None:
    """Reject Java test sources: the inventory parser only understands Kotlin."""
    for path in sorted(sources_dir.rglob("*.java")):
        try:
            text = _mask_non_code(path.read_text(encoding="utf-8"))
        except (OSError, UnicodeError) as exc:
            raise InventoryError(f"cannot read {path}: {exc}") from exc
        for line_number, line in enumerate(text.splitlines(), start=1):
            if ANY_TEST_ANNOTATION_RE.search(line):
                raise InventoryError(
                    f"{path}:{line_number}: unsupported Java test declaration; "
                    "the inventory only understands Kotlin @Test/@org.junit.Test"
                )


def parse_test_inventory(sources_dir: Path, api_level: int) -> tuple[list[TestDeclaration], int]:
    """Return tests eligible for ``api_level`` and the total declared count."""
    _check_java_sources(sources_dir)
    files = sorted(sources_dir.rglob("*.kt"))
    if not files:
        raise InventoryError(f"no Kotlin test sources found under {sources_dir}")

    declarations: list[TestDeclaration] = []

    for path in files:
        try:
            text = _mask_non_code(path.read_text(encoding="utf-8"))
        except (OSError, UnicodeError) as exc:
            raise InventoryError(f"cannot read {path}: {exc}") from exc

        package: str | None = None
        depth = 0
        current_class: str | None = None
        class_body_depth: int | None = None
        pending_test = False
        pending_sdk: int | None = None

        for line_number, line in enumerate(text.splitlines(), start=1):
            stripped = line.strip()
            start_depth = depth

            if not stripped:
                depth += line.count("{") - line.count("}")
                continue

            if start_depth == 0:
                aliased_import = ALIASED_IMPORT_RE.match(stripped)
                if aliased_import:
                    imported_symbol = aliased_import.group(1).rsplit(".", 1)[-1]
                    if imported_symbol in TEST_ANNOTATION_NAMES:
                        raise InventoryError(
                            f"{path}:{line_number}: aliased test annotation import is unsupported: "
                            f"{stripped}"
                        )
                typealias = TYPEALIAS_RE.match(stripped)
                if typealias and typealias.group(2).rsplit(".", 1)[-1] in TEST_ANNOTATION_NAMES:
                    raise InventoryError(
                        f"{path}:{line_number}: aliased test annotation typealias is unsupported: "
                        f"{stripped}"
                    )

                if (
                    ANY_TEST_ANNOTATION_RE.search(stripped)
                    or SDK_SUPPRESS_NAME_RE.search(stripped)
                    or UNSUPPORTED_ANNOTATION_RE.search(stripped)
                ):
                    raise InventoryError(
                        f"{path}:{line_number}: unsupported top-level test annotation"
                    )

                package_match = PACKAGE_RE.match(line)
                if package_match:
                    if package is not None:
                        raise InventoryError(f"{path}:{line_number}: multiple package declarations")
                    package = package_match.group(1)

                class_match = CLASS_RE.search(line)
                if class_match:
                    if current_class is not None:
                        raise InventoryError(
                            f"{path}:{line_number}: nested top-level class tracking is unsupported"
                        )
                    if "{" not in line:
                        raise InventoryError(
                            f"{path}:{line_number}: class body must open on the declaration line"
                        )
                    declaration = line[class_match.start():]
                    if re.search(r"\b(abstract|open)\b", line[: class_match.end()]):
                        raise InventoryError(
                            f"{path}:{line_number}: abstract/open test classes are unsupported"
                        )
                    if ":" in declaration.split("{", 1)[0]:
                        raise InventoryError(
                            f"{path}:{line_number}: inherited test classes are unsupported"
                        )
                    current_class = class_match.group(1)
                    class_body_depth = depth + line.count("{") - line.count("}")
                    if class_body_depth != 1:
                        raise InventoryError(
                            f"{path}:{line_number}: expected class body depth 1, "
                            f"got {class_body_depth}"
                        )
                    pending_test = False
                    pending_sdk = None

            elif current_class is not None and start_depth == class_body_depth:
                if TEST_RE.search(stripped):
                    if pending_test:
                        raise InventoryError(
                            f"{path}:{line_number}: consecutive @Test annotations without a method"
                        )
                    pending_test = True
                elif ANY_TEST_ANNOTATION_RE.search(stripped):
                    raise InventoryError(
                        f"{path}:{line_number}: unsupported @Test annotation form; "
                        "expected @Test or @org.junit.Test"
                    )

                sdk_match = SDK_SUPPRESS_RE.search(stripped)
                if sdk_match:
                    if pending_sdk is not None:
                        raise InventoryError(
                            f"{path}:{line_number}: multiple @SdkSuppress annotations"
                        )
                    pending_sdk = int(sdk_match.group(1))
                elif SDK_SUPPRESS_NAME_RE.search(stripped):
                    raise InventoryError(
                        f"{path}:{line_number}: unsupported @SdkSuppress form "
                        "(expected '@SdkSuppress(minSdkVersion = N)')"
                    )

                if UNSUPPORTED_ANNOTATION_RE.search(stripped):
                    raise InventoryError(
                        f"{path}:{line_number}: unsupported test annotation; "
                        "inventory generation would be unreliable"
                    )

                fun_match = FUN_RE.match(line)
                if fun_match:
                    if pending_test:
                        if package is None:
                            raise InventoryError(f"{path}:{line_number}: test class has no package")
                        declarations.append(
                            TestDeclaration(
                                class_name=f"{package}.{current_class}",
                                method_name=fun_match.group(1),
                                min_sdk=pending_sdk,
                            )
                        )
                    pending_test = False
                    pending_sdk = None
                elif (pending_test or pending_sdk is not None) and DECLARATION_RE.match(stripped):
                    raise InventoryError(
                        f"{path}:{line_number}: @Test/@SdkSuppress is not followed by a supported method"
                    )
            else:
                if ANY_TEST_ANNOTATION_RE.search(stripped):
                    raise InventoryError(
                        f"{path}:{line_number}: @Test outside a supported top-level test class body"
                    )
                if SDK_SUPPRESS_NAME_RE.search(stripped) or UNSUPPORTED_ANNOTATION_RE.search(stripped):
                    raise InventoryError(
                        f"{path}:{line_number}: unsupported test annotation placement"
                    )

            depth += line.count("{") - line.count("}")
            if depth < 0:
                raise InventoryError(f"{path}:{line_number}: unbalanced closing brace")
            if current_class is not None and class_body_depth is not None and depth < class_body_depth:
                if pending_test:
                    raise InventoryError(f"{path}:{line_number}: dangling @Test annotation")
                current_class = None
                class_body_depth = None
                pending_test = False
                pending_sdk = None

        if depth != 0:
            raise InventoryError(f"{path}: unbalanced braces at end of file")
        if pending_test:
            raise InventoryError(f"{path}: dangling @Test annotation at end of file")

    identities = [declaration.identity for declaration in declarations]
    duplicates = sorted({identity for identity in identities if identities.count(identity) > 1})
    if duplicates:
        shown = ", ".join(f"{class_name}#{method}" for class_name, method in duplicates)
        raise InventoryError(f"duplicate test identities (overloads are unsupported): {shown}")

    eligible = [
        declaration
        for declaration in declarations
        if declaration.min_sdk is None or declaration.min_sdk <= api_level
    ]
    return eligible, len(declarations)


def _connected_xml_files(results_dir: Path) -> list[Path]:
    pattern = str(results_dir / "**" / "*.xml")
    return sorted(Path(path) for path in glob.glob(pattern, recursive=True))


def _parse_results(
    paths: list[Path],
) -> tuple[int, int, list[ResultCase], list[ResultDocumentIssue]]:
    executed = 0
    skipped = 0
    cases: list[ResultCase] = []
    issues: list[ResultDocumentIssue] = []

    for path in paths:
        try:
            mode = os.stat(path).st_mode
        except OSError as exc:
            raise VerificationError(f"cannot read {path}: {exc}") from exc
        if not stat.S_ISREG(mode):
            raise VerificationError(f"not a regular XML result file: {path}")
        try:
            root = ET.parse(path).getroot()
        except ET.ParseError as exc:
            raise VerificationError(f"malformed XML in {path}: {exc}") from exc
        except OSError as exc:
            raise VerificationError(f"cannot read {path}: {exc}") from exc

        testcase_failure_elements: set[int] = set()
        for case in root.iter("testcase"):
            is_skipped = case.find("skipped") is not None
            failure = case.find("failure")
            error = case.find("error")
            is_failed = failure is not None or error is not None
            if failure is not None:
                testcase_failure_elements.add(id(failure))
            if error is not None:
                testcase_failure_elements.add(id(error))
            cases.append(
                ResultCase(
                    class_name=case.get("classname") or "",
                    name=case.get("name") or "",
                    skipped=is_skipped,
                    failed=is_failed,
                    path=str(path),
                )
            )
            if is_skipped:
                skipped += 1
            else:
                executed += 1

        # Failure/error elements outside a testcase are still real failures.
        for element in root.iter():
            if element.tag in {"failure", "error"} and id(element) not in testcase_failure_elements:
                issues.append(
                    ResultDocumentIssue(
                        str(path), f"unexpected <{element.tag}> element outside a testcase"
                    )
                )

        # A suite can report failures in its counters without a matching child.
        for suite in root.iter("testsuite"):
            for counter in ("failures", "errors"):
                raw = suite.get(counter)
                if raw is None:
                    continue
                try:
                    value = int(raw)
                except ValueError as exc:
                    raise VerificationError(
                        f"invalid testsuite {counter} counter in {path}: {raw!r}"
                    ) from exc
                if value != 0:
                    issues.append(
                        ResultDocumentIssue(str(path), f"testsuite {counter}={value}")
                    )
    return executed, skipped, cases, issues


def _format_identities(identities: list[tuple[str, str]], limit: int = 20) -> str:
    shown = ", ".join(f"{class_name}#{method}" for class_name, method in identities[:limit])
    if len(identities) > limit:
        shown += f" (+{len(identities) - limit} more)"
    return shown


def _verify_api24_inventory(
    repo_root: Path,
    api_level: int,
    cases: list[ResultCase],
    document_issues: list[ResultDocumentIssue],
    out=sys.stdout,
) -> None:
    eligible, total = parse_test_inventory(repo_root / ANDROID_TEST_SOURCES, api_level)
    if not eligible:
        raise InventoryError(f"no instrumented tests are eligible for API {api_level}")

    if document_issues:
        shown = "; ".join(
            f"{issue.path}: {issue.description}" for issue in document_issues[:10]
        )
        if len(document_issues) > 10:
            shown += f" (+{len(document_issues) - 10} more)"
        raise VerificationError(
            f"instrumented result document reports failures or errors: {shown}"
        )

    failures = sorted({case.identity for case in cases if case.failed})
    if failures:
        raise VerificationError(
            f"instrumented test failures or errors: {_format_identities(failures)}"
        )

    by_identity: dict[tuple[str, str], list[ResultCase]] = {}
    for case in cases:
        by_identity.setdefault(case.identity, []).append(case)

    expected = {declaration.identity for declaration in eligible}
    missing = sorted(expected - by_identity.keys())
    if missing:
        raise VerificationError(
            f"incomplete API {api_level} suite: {len(missing)} eligible test(s) missing "
            f"from {total} declared: {_format_identities(missing)}"
        )

    skipped_eligible = sorted(
        identity for identity in expected if all(case.skipped for case in by_identity[identity])
    )
    if skipped_eligible:
        raise VerificationError(
            f"eligible API {api_level} test(s) unexpectedly skipped: "
            f"{_format_identities(skipped_eligible)}"
        )

    print(f"API {api_level} inventory complete: {len(eligible)} eligible tests", file=out)


def verify(
    api_level: str,
    *,
    repo_root: Path = REPO_ROOT,
    reports_dir: Path | None = None,
    results_dir: Path | None = None,
    out=sys.stdout,
    err=sys.stderr,
) -> int:
    reports = reports_dir if reports_dir is not None else repo_root / CONNECTED_REPORTS
    results = results_dir if results_dir is not None else repo_root / CONNECTED_RESULTS

    try:
        try:
            major_api = int(api_level.split(".")[0])
        except (AttributeError, ValueError) as exc:
            raise VerificationError(f"invalid API level: {api_level!r}") from exc

        if not reports.is_dir():
            raise VerificationError(f"connected test report directory not found: {reports}")

        executed, skipped, cases, document_issues = _parse_results(
            _connected_xml_files(results)
        )
        if executed == 0:
            raise VerificationError(
                f"no executed instrumented tests found (skipped={skipped})"
            )
        print(f"{executed} instrumented tests executed, {skipped} skipped", file=out)

        if major_api == 24:
            _verify_api24_inventory(repo_root, major_api, cases, document_issues, out)
        return 0
    except (VerificationError, InventoryError) as exc:
        print(f"error: {exc}", file=err)
        return 1


# --- Offline self-tests ----------------------------------------------------


def _write_source(root: Path) -> None:
    source = root / ANDROID_TEST_SOURCES / "kotlin" / "example" / "SampleTest.kt"
    source.parent.mkdir(parents=True)
    source.write_text(
        """
package example

class SampleTest {
    @Test
    fun passes() {}

    @Test
    fun alsoPasses() {}

    // Mocking is only possible on newer APIs.
    @SdkSuppress(minSdkVersion = 28)
    @Test
    fun suppressed() {}
}
""".lstrip(),
        encoding="utf-8",
    )


def _write_results(
    root: Path,
    cases: list[tuple[str, str, str]],
    *,
    suite_attributes: dict[str, str] | None = None,
    suite_failure_count: int = 0,
    suite_error_count: int = 0,
) -> tuple[Path, Path]:
    reports = root / CONNECTED_REPORTS
    results = root / CONNECTED_RESULTS
    reports.mkdir(parents=True)
    results.mkdir(parents=True)
    suite = ET.Element("testsuite", name="example.SampleTest", **(suite_attributes or {}))
    for class_name, name, kind in cases:
        case = ET.SubElement(suite, "testcase", classname=class_name, name=name)
        if kind == "skipped":
            ET.SubElement(case, "skipped")
        elif kind == "failure":
            ET.SubElement(case, "failure", message="boom")
        elif kind == "error":
            ET.SubElement(case, "error", message="boom")
    for _ in range(suite_failure_count):
        ET.SubElement(suite, "failure", message="suite failure")
    for _ in range(suite_error_count):
        ET.SubElement(suite, "error", message="suite error")
    ET.ElementTree(suite).write(results / "TEST-example.SampleTest.xml", encoding="utf-8")
    return reports, results


def _run_case(
    cases: list[tuple[str, str, str]],
    api_level: str = "24",
    **result_options,
) -> int:
    with tempfile.TemporaryDirectory() as directory:
        root = Path(directory)
        _write_source(root)
        reports, results = _write_results(root, cases, **result_options)
        return verify(
            api_level,
            repo_root=root,
            reports_dir=reports,
            results_dir=results,
            out=io.StringIO(),
            err=io.StringIO(),
        )


def _run_inventory_case(
    source: str, *, java_source: str | None = None
) -> tuple[str, str]:
    with tempfile.TemporaryDirectory() as directory:
        root = Path(directory)
        source_path = root / ANDROID_TEST_SOURCES / "kotlin" / "example" / "SampleTest.kt"
        source_path.parent.mkdir(parents=True)
        source_path.write_text(source, encoding="utf-8")
        if java_source is not None:
            java_path = (
                root / ANDROID_TEST_SOURCES / "java" / "example" / "SampleJavaTest.java"
            )
            java_path.parent.mkdir(parents=True)
            java_path.write_text(java_source, encoding="utf-8")
        try:
            eligible, total = parse_test_inventory(root / ANDROID_TEST_SOURCES, 24)
        except InventoryError as exc:
            return "error", str(exc)
        return "ok", f"{len(eligible)}/{total}"


def run_self_test() -> int:
    passing = [("example.SampleTest", "passes", "passed")]
    complete = passing + [("example.SampleTest", "alsoPasses", "passed")]
    suppressed_skipped = complete + [("example.SampleTest", "suppressed", "skipped")]

    checks = [
        ("complete suite passes", complete, "24", 0),
        ("SDK-suppressed method is ignored", suppressed_skipped, "24", 0),
        ("truncated suite fails", passing, "24", 1),
        ("failed testcase fails", complete + [("example.SampleTest", "passes", "failure")], "24", 1),
        ("errored testcase fails", complete + [("example.SampleTest", "passes", "error")], "24", 1),
        (
            "eligible skipped test fails",
            [("example.SampleTest", "passes", "skipped"), complete[1]],
            "24",
            1,
        ),
        ("empty report fails", [], "24", 1),
        ("empty report fails on API 37.0", [], "37.0", 1),
        ("single result still passes on API 37.0", passing, "37.0", 0),
    ]

    failures = []
    for description, cases, api_level, expected in checks:
        actual = _run_case(cases, api_level)
        if actual != expected:
            failures.append(f"{description}: expected {expected}, got {actual}")

    # Suite-level failure markers and counters must not be hidden by a
    # complete set of passing testcases. API 37.0 keeps its original semantics.
    suite_issue_checks = [
        (
            "suite-level error with errors counter fails on API 24",
            {"suite_attributes": {"errors": "1"}, "suite_error_count": 1},
            "24",
            1,
        ),
        (
            "suite-level error with errors counter still passes on API 37.0",
            {"suite_attributes": {"errors": "1"}, "suite_error_count": 1},
            "37.0",
            0,
        ),
        (
            "suite failure counter without an element fails on API 24",
            {"suite_attributes": {"failures": "1"}},
            "24",
            1,
        ),
    ]
    for description, options, api_level, expected in suite_issue_checks:
        actual = _run_case(complete, api_level, **options)
        if actual != expected:
            failures.append(f"{description}: expected {expected}, got {actual}")

    # Unsupported declarations must fail loudly instead of silently shrinking
    # the expected inventory.
    inventory_checks = [
        (
            "qualified @org.junit.Test is recognized",
            """
package example

class SampleTest {
    @org.junit.Test
    fun qualified() {}
}
""".lstrip(),
            None,
            ("ok", "1/1"),
        ),
        (
            "aliased @Test import fails",
            """
package example

import org.junit.Test as JUnitTest

class SampleTest {
    @JUnitTest
    fun aliased() {}
}
""".lstrip(),
            None,
            ("error", ""),
        ),
        (
            "Java test source fails instead of shrinking the inventory",
            """
package example

class SampleTest {
    @Test
    fun kotlinTest() {}
}
""".lstrip(),
            """
package example;

import org.junit.Test;

public class SampleJavaTest {
    @Test
    public void javaTest() {}
}
""".lstrip(),
            ("error", ""),
        ),
        (
            "unknown qualified @Test annotation fails",
            """
package example

class SampleTest {
    @com.example.Test
    fun unknown() {}
}
""".lstrip(),
            None,
            ("error", ""),
        ),
    ]
    for description, source, java_source, (expected_kind, expected_detail) in inventory_checks:
        kind, detail = _run_inventory_case(source, java_source=java_source)
        if kind != expected_kind or (expected_detail and detail != expected_detail):
            failures.append(
                f"{description}: expected {expected_kind} {expected_detail}, "
                f"got {kind} {detail}"
            )

    # A malformed document must fail for both API levels.
    for api_level in ("24", "37.0"):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            _write_source(root)
            reports = root / CONNECTED_REPORTS
            results = root / CONNECTED_RESULTS
            reports.mkdir(parents=True)
            results.mkdir(parents=True)
            (results / "TEST-broken.xml").write_text("<testsuite><testcase", encoding="utf-8")
            actual = verify(
                api_level,
                repo_root=root,
                reports_dir=reports,
                results_dir=results,
                out=io.StringIO(),
                err=io.StringIO(),
            )
            if actual != 1:
                failures.append(f"malformed XML on API {api_level}: expected 1, got {actual}")

    # A non-regular XML input must be rejected without opening it (a FIFO would
    # otherwise block the verifier forever).
    with tempfile.TemporaryDirectory() as directory:
        root = Path(directory)
        _write_source(root)
        reports = root / CONNECTED_REPORTS
        results = root / CONNECTED_RESULTS
        reports.mkdir(parents=True)
        results.mkdir(parents=True)
        (results / "TEST-valid.xml").write_text(
            '<testsuite name="example.SampleTest" tests="1" failures="0" errors="0">'
            '<testcase classname="example.SampleTest" name="passes"/></testsuite>',
            encoding="utf-8",
        )
        os.mkfifo(results / "TEST-pipe.xml")
        actual = verify(
            "24",
            repo_root=root,
            reports_dir=reports,
            results_dir=results,
            out=io.StringIO(),
            err=io.StringIO(),
        )
        if actual != 1:
            failures.append(f"non-regular XML input: expected 1, got {actual}")

    if failures:
        for failure in failures:
            print(f"self-test failed: {failure}", file=sys.stderr)
        return 1
    print("verify-instrumented-results self-test OK")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("api_level", nargs="?", help="API level, for example 24 or 37.0")
    parser.add_argument("--self-test", action="store_true", help="run offline checks and exit")
    args = parser.parse_args(argv)

    if args.self_test:
        return run_self_test()
    if not args.api_level:
        parser.error("api_level is required unless --self-test is used")
    return verify(args.api_level)


if __name__ == "__main__":
    sys.exit(main())
