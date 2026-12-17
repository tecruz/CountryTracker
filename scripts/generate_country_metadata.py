#!/usr/bin/env python3
"""Rebuilds ``app/src/main/assets/countries_metadata.json`` from CLDR.

Usage::

    python scripts/generate_country_metadata.py en-territories.json

The catalog code set and continent grouping are kept from the current file:
they are project decisions, not upstream data. Names come from CLDR
(https://cldr.unicode.org/, Unicode License v3), with a short override list for
labels CLDR makes unnecessarily long. Flags are derived from the code as
regional indicator symbols - plain Unicode characters, no artwork.
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "app/src/main/assets/countries_metadata.json"

# CLDR's formal territory labels are long for these; the short forms are
# common English names and project-authored facts.
SHORT_NAMES = {
    "CD": "DR Congo",
    "CG": "Congo",
    "HK": "Hong Kong",
    "MO": "Macao",
    "PS": "Palestine",
}

REGIONAL_INDICATOR_A = 0x1F1E6
ORDINAL_A = ord("A")
ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"


def flag(code: str) -> str:
    if len(code) != 2 or any(letter not in ALPHABET for letter in code):
        raise ValueError(f"not a two-letter code: {code}")
    return "".join(chr(REGIONAL_INDICATOR_A + ord(letter) - ORDINAL_A) for letter in code)


def main(argv: list[str]) -> int:
    if len(argv) != 2:
        print(__doc__, file=sys.stderr)
        return 2
    cldr = json.loads(Path(argv[1]).read_text(encoding="utf-8"))
    territories = cldr["main"]["en"]["localeDisplayNames"]["territories"]
    current = json.loads(OUTPUT.read_text(encoding="utf-8"))

    lines = ["{"]
    entries = []
    for code in sorted(current):
        name = SHORT_NAMES.get(code) or territories.get(code)
        if not name:
            raise SystemExit(f"no CLDR territory name for {code}")
        entry = {"name": name, "continent": current[code]["continent"], "flag": flag(code)}
        entries.append(f'  "{code}": ' + json.dumps(entry, ensure_ascii=False, separators=(", ", ": ")))
    lines.append(",\n".join(entries))
    lines.append("}")
    with OUTPUT.open("w", encoding="utf-8", newline="\n") as handle:
        handle.write("\n".join(lines) + "\n")
    print(f"wrote {len(entries)} entries to {OUTPUT.relative_to(ROOT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
