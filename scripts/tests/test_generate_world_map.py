#!/usr/bin/env python3
"""Offline regression tests for scripts/generate_world_map.py.

The real digest check is exercised against a temporary synthetic GeoJSON
fixture; no network access or committed map asset is required.
"""

from __future__ import annotations

import contextlib
import hashlib
import importlib.util
import io
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

REPO_ROOT = Path(__file__).resolve().parents[2]
SCRIPT = REPO_ROOT / "scripts" / "generate_world_map.py"

_SPEC = importlib.util.spec_from_file_location("generate_world_map", SCRIPT)
assert _SPEC is not None and _SPEC.loader is not None
generate_world_map = importlib.util.module_from_spec(_SPEC)
_SPEC.loader.exec_module(generate_world_map)


def synthetic_geojson() -> bytes:
    return json.dumps(
        {
            "type": "FeatureCollection",
            "features": [
                {
                    "type": "Feature",
                    "properties": {"NAME": "Portugal", "ISO_A2": "PT"},
                    "geometry": {
                        "type": "Polygon",
                        "coordinates": [
                            [
                                [-9.0, 37.0],
                                [-9.0, 42.0],
                                [-6.0, 42.0],
                                [-6.0, 37.0],
                                [-9.0, 37.0],
                            ],
                        ],
                    },
                },
            ],
        },
    ).encode("utf-8")


class GenerateWorldMapTest(unittest.TestCase):
    def setUp(self) -> None:
        self._temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self._temporary.cleanup)
        self.root = Path(self._temporary.name)
        self.source = self.root / "ne_50m_admin_0_map_units.geojson"
        self.source.write_bytes(synthetic_geojson())
        self.digest = hashlib.sha256(self.source.read_bytes()).hexdigest()

    def test_verified_source_accepts_matching_digest(self) -> None:
        with patch.object(generate_world_map, "SOURCE_SHA256", self.digest):
            self.assertEqual(
                self.source.read_bytes(),
                generate_world_map.read_verified_source(self.source),
            )

    def test_verified_source_rejects_mismatched_digest(self) -> None:
        mutated = bytearray(self.source.read_bytes())
        mutated[-2] ^= 0x01
        self.source.write_bytes(bytes(mutated))
        actual = hashlib.sha256(bytes(mutated)).hexdigest()

        with patch.object(generate_world_map, "SOURCE_SHA256", self.digest):
            with self.assertRaises(ValueError) as raised:
                generate_world_map.read_verified_source(self.source)

        message = str(raised.exception)
        self.assertIn(self.source.name, message)
        self.assertIn(self.digest, message)
        self.assertIn(actual, message)

    def test_digest_mismatch_does_not_overwrite_output(self) -> None:
        output = self.root / "world_map_paths.json"
        output.write_text("existing output", encoding="utf-8")

        with patch.object(generate_world_map, "SOURCE_SHA256", "0" * 64):
            with contextlib.redirect_stderr(io.StringIO()) as stderr:
                status = generate_world_map.main(
                    ["generate_world_map.py", str(self.source), "--output", str(output)],
                )

        self.assertNotEqual(0, status)
        self.assertEqual("existing output", output.read_text(encoding="utf-8"))
        self.assertIn("SHA-256", stderr.getvalue())

    def test_verify_only_does_not_generate_output(self) -> None:
        output = self.root / "world_map_paths.json"

        with patch.object(generate_world_map, "SOURCE_SHA256", self.digest):
            status = generate_world_map.main(
                [
                    "generate_world_map.py",
                    str(self.source),
                    "--verify-only",
                    "--output",
                    str(output),
                ],
            )

        self.assertEqual(0, status)
        self.assertFalse(output.exists())

    def test_missing_input_reports_actionable_error(self) -> None:
        missing = self.root / "missing.geojson"

        with contextlib.redirect_stderr(io.StringIO()) as stderr:
            status = generate_world_map.main(["generate_world_map.py", str(missing)])

        self.assertNotEqual(0, status)
        message = stderr.getvalue()
        self.assertIn(str(missing), message)
        self.assertIn("not found", message)


if __name__ == "__main__":
    unittest.main()
