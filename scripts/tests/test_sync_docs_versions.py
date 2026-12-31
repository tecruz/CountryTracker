"""Regression tests for the documentation version synchronization script.

The tests run the real CLI against isolated temporary trees so that the
read-only ``--check`` contract and the update mode can both be exercised
without touching the repository's own documentation.
"""

from __future__ import annotations

import importlib.util
import io
import os
import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

REPO_ROOT = Path(__file__).resolve().parents[2]
SCRIPT = REPO_ROOT / "scripts" / "sync-docs-versions.py"
INPUT_FILES = (
    "gradle/libs.versions.toml",
    "gradle/wrapper/gradle-wrapper.properties",
    "app/build.gradle.kts",
    "app/src/test/resources/robolectric.properties",
)

README_BLOCKS = ("prerequisites", "tech-stack", "toolchain-notes")
ARCHITECTURE_BLOCKS = (
    "technology-versions",
    "toolchain-compatibility",
    "testing-libraries",
    "coverage-tools",
    "key-technologies",
    "screenshot-tooling",
)
PLAY_DATA_SAFETY_BLOCKS = ("catalog-declarations", "build-tooling")


def marker_block(name: str, body: str = "stale") -> str:
    return f"<!-- versions:{name}:start -->\n{body}\n<!-- versions:{name}:end -->\n"


class SyncDocsVersionsTest(unittest.TestCase):
    def setUp(self) -> None:
        self._temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self._temporary.cleanup)
        self.root = Path(self._temporary.name)
        self._build_fixture()

    def _build_fixture(self) -> None:
        scripts = self.root / "scripts"
        scripts.mkdir()
        (scripts / "sync-docs-versions.py").write_text(
            SCRIPT.read_text(encoding="utf-8"), encoding="utf-8"
        )
        for relative in INPUT_FILES:
            destination = self.root / relative
            destination.parent.mkdir(parents=True, exist_ok=True)
            destination.write_bytes((REPO_ROOT / relative).read_bytes())
        self.readme = self.root / "README.md"
        self.architecture = self.root / "ARCHITECTURE.md"
        self.play_data_safety = self.root / "docs" / "play-data-safety.md"
        self._write_stale_documents()

    def _write_stale_documents(self) -> None:
        self.readme.write_text(
            "# README\n\n" + "".join(marker_block(name) for name in README_BLOCKS),
            encoding="utf-8",
        )
        self.architecture.write_text(
            "# ARCHITECTURE\n\n" + "".join(marker_block(name) for name in ARCHITECTURE_BLOCKS),
            encoding="utf-8",
        )
        self.play_data_safety.parent.mkdir(parents=True, exist_ok=True)
        self.play_data_safety.write_text(
            "# PLAY\n\nHistorical: core-ktx 1.19.1\n\n"
            + "".join(marker_block(name) for name in PLAY_DATA_SAFETY_BLOCKS),
            encoding="utf-8",
        )

    def _run(self, *arguments: str) -> subprocess.CompletedProcess[str]:
        return subprocess.run(
            [sys.executable, str(self.root / "scripts" / "sync-docs-versions.py"), *arguments],
            cwd=self.root,
            capture_output=True,
            text=True,
            check=False,
        )

    def _contents(self) -> tuple[str, str, str]:
        return (
            self.readme.read_text(encoding="utf-8"),
            self.architecture.read_text(encoding="utf-8"),
            self.play_data_safety.read_text(encoding="utf-8"),
        )

    def _load_script_module(self):
        path = self.root / "scripts" / "sync-docs-versions.py"
        spec = importlib.util.spec_from_file_location("sync_docs_versions_under_test", path)
        assert spec is not None and spec.loader is not None
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        return module

    def test_check_clean_returns_zero_without_writes(self) -> None:
        self.assertEqual(self._run().returncode, 0)
        clean = self._contents()

        result = self._run("--check")

        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self._contents(), clean)

    def test_check_drift_returns_one_without_writes(self) -> None:
        stale = self._contents()

        result = self._run("--check")

        self.assertEqual(result.returncode, 1)
        self.assertEqual(self._contents(), stale)
        self.assertIn("stale", self._contents()[0])

    def test_check_reports_all_changed_documents(self) -> None:
        result = self._run("--check")

        self.assertEqual(result.returncode, 1)
        self.assertIn("README.md", result.stderr)
        self.assertIn("ARCHITECTURE.md", result.stderr)
        self.assertIn("docs/play-data-safety.md", result.stderr)

    def test_play_data_safety_update_preserves_historical_prose(self) -> None:
        self.assertEqual(self._run().returncode, 0)

        text = self.play_data_safety.read_text(encoding="utf-8")

        self.assertIn("Historical: core-ktx 1.19.1", text)
        self.assertNotIn("stale", text)
        self.assertEqual(self._run("--check").returncode, 0)

    def test_catalog_drift_is_detected_in_new_blocks(self) -> None:
        self.assertEqual(self._run().returncode, 0)
        catalog = self.root / "gradle" / "libs.versions.toml"
        original = catalog.read_text(encoding="utf-8")

        for key in ("composeBom", "ksp", "coreKtx", "robolectric"):
            with self.subTest(key=key):
                catalog.write_text(
                    re.sub(rf'^{key}\s*=\s*"[^"]*"', f'{key} = "0.0.0-drift"', original, flags=re.MULTILINE),
                    encoding="utf-8",
                )

                result = self._run("--check")

                self.assertEqual(result.returncode, 1, result.stderr)
                self.assertIn("docs/play-data-safety.md", result.stderr)
                catalog.write_text(original, encoding="utf-8")

    def test_test_jdk_drift_is_detected_in_readme_and_architecture(self) -> None:
        self.assertEqual(self._run().returncode, 0)
        catalog = self.root / "gradle" / "libs.versions.toml"
        original = catalog.read_text(encoding="utf-8")
        catalog.write_text(
            re.sub(r'^testJdk\s*=\s*"[^"]*"', 'testJdk = "99"', original, flags=re.MULTILINE),
            encoding="utf-8",
        )

        result = self._run("--check")

        self.assertEqual(result.returncode, 1, result.stderr)
        self.assertIn("README.md", result.stderr)
        self.assertIn("ARCHITECTURE.md", result.stderr)

    def test_robolectric_sdk_drift_is_detected_in_readme_and_architecture(self) -> None:
        self.assertEqual(self._run().returncode, 0)
        properties = self.root / "app" / "src" / "test" / "resources" / "robolectric.properties"
        properties.write_text("sdk=99\n", encoding="utf-8")

        result = self._run("--check")

        self.assertEqual(result.returncode, 1, result.stderr)
        self.assertIn("README.md", result.stderr)
        self.assertIn("ARCHITECTURE.md", result.stderr)

    def test_generated_docs_distinguish_compile_and_test_jdk(self) -> None:
        self.assertEqual(self._run().returncode, 0)
        catalog = self.root / "gradle" / "libs.versions.toml"
        versions = re.search(r'^testJdk\s*=\s*"([^"]*)"', catalog.read_text(encoding="utf-8"), re.MULTILINE)
        self.assertIsNotNone(versions)
        test_jdk = versions.group(1)

        readme = self.readme.read_text(encoding="utf-8")
        architecture = self.architecture.read_text(encoding="utf-8")

        self.assertIn("Java 17", readme)
        self.assertIn(f"JDK {test_jdk}", readme)
        self.assertIn("Java 17", architecture)
        self.assertIn(f"JDK {test_jdk}", architecture)

    def test_missing_robolectric_sdk_returns_two_without_writes(self) -> None:
        properties = self.root / "app" / "src" / "test" / "resources" / "robolectric.properties"
        properties.write_text("qualifiers=en-rUS\n", encoding="utf-8")
        stale = self._contents()

        result = self._run()

        self.assertEqual(result.returncode, 2)
        self.assertEqual(self._contents(), stale)

    def test_malformed_robolectric_sdk_returns_two_without_writes(self) -> None:
        properties = self.root / "app" / "src" / "test" / "resources" / "robolectric.properties"
        properties.write_text("sdk=not-a-number\n", encoding="utf-8")
        stale = self._contents()

        result = self._run()

        self.assertEqual(result.returncode, 2)
        self.assertEqual(self._contents(), stale)

    def test_check_never_calls_write_text(self) -> None:
        module = self._load_script_module()
        with patch.object(sys, "argv", ["sync-docs-versions.py", "--check"]):
            with patch("pathlib.Path.write_text") as write_text:
                self.assertEqual(module.main(), 1)
        write_text.assert_not_called()

    def test_update_writes_changed_documents_only(self) -> None:
        self.assertEqual(self._run().returncode, 0)
        clean_readme = self.readme.read_text(encoding="utf-8")
        old_timestamp = 1_000_000_000
        os.utime(self.readme, (old_timestamp, old_timestamp))
        self.architecture.write_text(
            "# ARCHITECTURE\n\n" + "".join(marker_block(name) for name in ARCHITECTURE_BLOCKS),
            encoding="utf-8",
        )

        result = self._run()

        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.readme.read_text(encoding="utf-8"), clean_readme)
        self.assertEqual(self.readme.stat().st_mtime, old_timestamp)
        self.assertNotIn("stale", self.architecture.read_text(encoding="utf-8"))

    def test_update_then_check_is_idempotent(self) -> None:
        self.assertEqual(self._run().returncode, 0)

        result = self._run("--check")

        self.assertEqual(result.returncode, 0, result.stderr)

    def test_update_write_failure_returns_two_with_diagnostic(self) -> None:
        module = self._load_script_module()
        stale = self._contents()
        with patch.object(sys, "argv", ["sync-docs-versions.py"]):
            with patch("pathlib.Path.write_text", side_effect=OSError("disk full")):
                with patch("sys.stderr", new_callable=io.StringIO) as stderr:
                    self.assertEqual(module.main(), 2)

        self.assertIn("disk full", stderr.getvalue())
        self.assertEqual(self._contents(), stale)

    def test_invalid_markers_return_two_without_writes(self) -> None:
        readme = self.readme.read_text(encoding="utf-8")
        broken = readme.replace("<!-- versions:tech-stack:end -->", "")
        self.readme.write_text(broken, encoding="utf-8")
        architecture = self.architecture.read_text(encoding="utf-8")

        result = self._run()

        self.assertEqual(result.returncode, 2)
        self.assertEqual(self.readme.read_text(encoding="utf-8"), broken)
        self.assertEqual(self.architecture.read_text(encoding="utf-8"), architecture)

    def test_invalid_marker_in_play_data_safety_returns_two_without_writes(self) -> None:
        play_data_safety = self.play_data_safety.read_text(encoding="utf-8")
        broken = play_data_safety.replace("<!-- versions:build-tooling:end -->", "")
        self.play_data_safety.write_text(broken, encoding="utf-8")
        readme = self.readme.read_text(encoding="utf-8")

        result = self._run()

        self.assertEqual(result.returncode, 2)
        self.assertEqual(self.play_data_safety.read_text(encoding="utf-8"), broken)
        self.assertEqual(self.readme.read_text(encoding="utf-8"), readme)

    def test_invalid_version_input_returns_two(self) -> None:
        catalog = self.root / "gradle" / "libs.versions.toml"
        text = catalog.read_text(encoding="utf-8")
        lines = [
            line
            for line in text.splitlines(keepends=True)
            if line.split("=")[0].strip() != "kotlin"
        ]
        catalog.write_text("".join(lines), encoding="utf-8")
        stale = self._contents()

        result = self._run()

        self.assertEqual(result.returncode, 2)
        self.assertEqual(self._contents(), stale)


if __name__ == "__main__":
    unittest.main()
