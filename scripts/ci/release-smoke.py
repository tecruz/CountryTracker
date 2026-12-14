#!/usr/bin/env python3
"""Black-box smoke test for the R8-minified release build.

The release APKs must already be installed on a booted emulator (CI does that
with bundletool). The script drives the app through ADB and UI Automator and
writes a sanitized JUnit XML plus a short text log to the report directory.

It deliberately avoids fixed screen coordinates, long sleeps, Compose test tags
(which external UI Automator cannot see) and full UI hierarchy dumps.

Country rows merge their content into a single accessibility description
(``<name>, <region>, <visit status>``), so country names are read from the
``content-desc`` attribute rather than from text nodes.

Pass ``--self-test`` to run the offline parser checks against a synthetic UI
Automator hierarchy; no emulator or adb is needed for that.
"""

from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from datetime import datetime, timezone

DEFAULT_PACKAGE = "com.tecruz.countrytracker"
DEFAULT_ACTIVITY = ".MainActivity"
DEFAULT_OUTPUT_DIR = os.path.join("app", "build", "reports", "release-smoke")
UI_DUMP_PATH = "/sdcard/window.xml"
POLL_INTERVAL_SECONDS = 1.0

# Text that belongs to application chrome, filters or statistics rather than to
# a country list item. Region names are excluded because list items also show
# their region and only the country name is needed for navigation.
CHROME_TEXTS = {
    "Country Tracker",
    "Search countries…",
    "Search countries...",
    "Visited only",
    "Filter by Region",
    "All",
    "Countries",
    "Map",
    "VISITED",
    "TOTAL",
    "COMPLETE",
    "Visited",
    "Not visited",
    "No countries found",
}
REGION_TEXTS = {
    "Africa",
    "Antarctica",
    "Asia",
    "Europe",
    "North America",
    "Oceania",
    "South America",
}
IGNORED_TEXTS = CHROME_TEXTS | REGION_TEXTS
MAP_ERROR_TEXTS = ("Could not load the world map", "Could not read the world map shapes")

# Statistics descriptions rendered by StatsCard. Each value is exposed with
# clearAndSetSemantics, so UI Automator only sees them in content-desc. The
# wording mirrors app/src/main/res/values/strings.xml:
#   visited_country_count -> "%1$d country visited" / "%1$d countries visited"
#   total_country_count   -> "%1$d country total" / "%1$d countries total"
#   stats_complete_percentage -> "%1$s complete" (the percentage is "20%")
# The patterns search instead of matching the whole description so a merged
# accessibility node is still accepted.
STATS_VISITED_DESCRIPTION = re.compile(r"\b\d+ countr(?:y|ies) visited\b")
STATS_TOTAL_DESCRIPTION = re.compile(r"\b\d+ countr(?:y|ies) total\b")
STATS_COMPLETE_DESCRIPTION = re.compile(r"\b\d+\s*%\s+complete\b")

BOUNDS_PATTERN = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
# Regional-indicator pairs that make up a flag emoji. Row descriptions may
# start with one even though the current CountryListItem does not include it.
FLAG_PATTERN = re.compile("[\U0001F1E6-\U0001F1FF]+")
SEARCH_LABEL_PREFIX = "Search countries"


class SmokeFailure(RuntimeError):
    """A named smoke-test step failed."""


@dataclass
class Bounds:
    left: int
    top: int
    right: int
    bottom: int

    @property
    def center(self) -> tuple[int, int]:
        return (self.left + self.right) // 2, (self.top + self.bottom) // 2


def parse_bounds(value: str | None) -> Bounds | None:
    match = BOUNDS_PATTERN.fullmatch(value or "")
    if not match:
        return None
    left, top, right, bottom = (int(part) for part in match.groups())
    return Bounds(left, top, right, bottom)


class Adb:
    def __init__(self, serial: str | None = None) -> None:
        self._serial = serial
        self._prefix = ["adb"] + (["-s", serial] if serial else [])

    def bind_emulator(self) -> str:
        """Resolve the connected emulator and bind all later commands to it.

        Clearing application data is destructive, so a physical device is
        rejected before any command that can delete state is issued.
        """
        result = self.run("devices", timeout=15)
        connected = []
        # Device lines are "<serial>\t<state>"; skip the header and the
        # "* daemon ..." notices that a freshly started adb server prints.
        device_states = {"device", "offline", "unauthorized", "bootloader", "recovery", "sideload"}
        for line in result.stdout.splitlines():
            fields = line.split()
            if len(fields) >= 2 and fields[1] in device_states:
                connected.append(fields[0])

        if self._serial is not None:
            if self._serial not in connected:
                raise SmokeFailure(f"requested device '{self._serial}' is not connected")
            serial = self._serial
        else:
            if len(connected) != 1:
                raise SmokeFailure(f"expected exactly one connected device, found {connected or 'none'}")
            serial = connected[0]

        if not serial.startswith("emulator-"):
            raise SmokeFailure(f"refusing to run against non-emulator device '{serial}'")

        self._serial = serial
        self._prefix = ["adb", "-s", serial]

        qemu = self.run("shell", "getprop", "ro.kernel.qemu", timeout=15)
        if qemu.stdout.strip() != "1":
            raise SmokeFailure(f"device '{serial}' did not identify as an Android emulator")
        return serial

    def run(self, *args: str, timeout: int = 30, check: bool = True) -> subprocess.CompletedProcess[str]:
        command = self._prefix + list(args)
        try:
            result = subprocess.run(command, capture_output=True, text=True, timeout=timeout)
        except FileNotFoundError as exc:
            raise SmokeFailure("adb was not found on PATH") from exc
        except subprocess.TimeoutExpired as exc:
            raise SmokeFailure(f"adb {' '.join(args)} timed out after {timeout}s") from exc
        if check and result.returncode != 0:
            detail = (result.stderr or result.stdout).strip().splitlines()
            reason = detail[-1] if detail else f"exit code {result.returncode}"
            raise SmokeFailure(f"adb {' '.join(args)} failed: {reason}")
        return result

    def shell(self, *args: str, timeout: int = 30, check: bool = True) -> subprocess.CompletedProcess[str]:
        return self.run("shell", *args, timeout=timeout, check=check)

    def dump_ui(self) -> ET.Element:
        self.shell("uiautomator", "dump", UI_DUMP_PATH)
        xml_text = self.shell("cat", UI_DUMP_PATH).stdout
        try:
            return ET.fromstring(xml_text)
        except ET.ParseError as exc:
            raise SmokeFailure(f"could not parse the UI hierarchy: {exc}") from exc

    def tap(self, bounds: Bounds) -> None:
        x, y = bounds.center
        self.shell("input", "tap", str(x), str(y))


def text_nodes(root: ET.Element):
    for node in root.iter("node"):
        text = " ".join((node.get("text") or "").split())
        if text:
            yield node, text


def description_nodes(root: ET.Element):
    for node in root.iter("node"):
        description = " ".join((node.get("content-desc") or "").split())
        if description:
            yield node, description


def country_name_from_description(description: str) -> str | None:
    """Extract a country name from a merged row content description.

    ``CountryListItem`` uses ``clearAndSetSemantics`` with
    ``"<name>, <region>, <visit status>"`` (the flag may precede the name), so
    the name is the first comma-separated segment. The region and visit status
    are localized and are deliberately ignored. Descriptions without a comma
    are standalone labels (search field, tabs, statistics), not country rows.
    """
    segments = [segment.strip() for segment in description.split(",")]
    if len(segments) < 2:
        return None
    for segment in segments:
        candidate = FLAG_PATTERN.sub("", segment).strip()
        if not candidate:
            continue
        if candidate in IGNORED_TEXTS:
            return None
        if len(candidate) < 2 or not any(character.isalpha() for character in candidate):
            return None
        # Statistics and dates ("3 countries visited", "12%") are not names.
        if candidate[0].isdigit() or candidate.endswith("%"):
            return None
        return candidate
    return None


def find_text(root: ET.Element, expected: str, *, exact: bool = True) -> ET.Element | None:
    for node, text in text_nodes(root):
        if (text == expected) if exact else (expected in text):
            return node
    return None


def name_matches(actual: str, expected: str) -> bool:
    """Match a country name even when accessibility merges the region into it."""
    actual = actual.strip()
    expected = expected.strip()
    if not actual or not expected:
        return False
    if actual == expected:
        return True
    for short, long in ((actual, expected), (expected, actual)):
        if long.startswith(short) and (len(long) == len(short) or long[len(short)] in " ,-"):
            return True
    return False


def find_matching_text(root: ET.Element, expected: str) -> ET.Element | None:
    for node, text in text_nodes(root):
        if name_matches(text, expected):
            return node
    # Country rows expose their name only through content-desc after
    # clearAndSetSemantics, so match the parsed name there as well.
    for node, description in description_nodes(root):
        name = country_name_from_description(description)
        if name is not None and name_matches(name, expected):
            return node
    return None


def find_description(root: ET.Element, expected: str) -> ET.Element | None:
    for node in root.iter("node"):
        if (node.get("content-desc") or "").strip() == expected:
            return node
    return None


def find_map_tab(root: ET.Element) -> ET.Element | None:
    """Find the Map tab by its label or its merged accessibility description.

    The tabs are Material3 ``Tab`` items in a ``PrimaryTabRow`` (not the
    ``FilterChips`` row), so they still expose the visible labels "Countries"
    and "Map"; only the content of the Map page changed.
    """
    node = find_text(root, "Map")
    if node is not None:
        return node
    return find_description(root, "Map")


def has_statistics(root: ET.Element) -> bool:
    """Return whether the statistics card is present.

    Accepts both the pre-#133 text nodes ("VISITED"/"TOTAL") and the current
    content descriptions from StatsCard. The percentage or the visited count
    is enough together with the total, matching the card's three values.
    """
    has_visited_text = find_text(root, "VISITED", exact=False) is not None
    has_total_text = find_text(root, "TOTAL", exact=False) is not None
    if has_visited_text and has_total_text:
        return True

    descriptions = [description for _, description in description_nodes(root)]
    has_visited = any(STATS_VISITED_DESCRIPTION.search(text) for text in descriptions)
    has_total = any(STATS_TOTAL_DESCRIPTION.search(text) for text in descriptions)
    has_complete = any(STATS_COMPLETE_DESCRIPTION.search(text) for text in descriptions)
    return has_total and (has_visited or has_complete)


def search_field(root: ET.Element) -> ET.Element | None:
    nodes = list(root.iter("node"))
    # The text field itself is the most reliable match; its content-desc is
    # the localized "Search countries" label, and the placeholder text uses
    # the same prefix.
    for node in nodes:
        if "EditText" in (node.get("class") or ""):
            return node
    for node in nodes:
        text = node.get("text") or ""
        description = node.get("content-desc") or ""
        if text.startswith(SEARCH_LABEL_PREFIX) or description.startswith(SEARCH_LABEL_PREFIX):
            return node
    return None


def first_country(root: ET.Element) -> tuple[ET.Element, str] | None:
    search = search_field(root)
    if search is None:
        return None
    search_bounds = parse_bounds(search.get("bounds"))
    if search_bounds is None:
        return None

    for node, description in description_nodes(root):
        bounds = parse_bounds(node.get("bounds"))
        if bounds is None or bounds.top <= search_bounds.bottom:
            continue
        name = country_name_from_description(description)
        if name is None:
            continue
        return node, name
    return None


def wait_for(adb: Adb, predicate, description: str, timeout: float):
    """Poll the UI hierarchy until predicate returns a truthy value."""
    deadline = time.monotonic() + timeout
    last_error: SmokeFailure | None = None
    while time.monotonic() < deadline:
        try:
            value = predicate(adb.dump_ui())
        except SmokeFailure as exc:
            last_error = exc
            value = None
        if value:
            return value
        time.sleep(POLL_INTERVAL_SECONDS)
    suffix = f" (last error: {last_error})" if last_error else ""
    raise SmokeFailure(f"timed out after {timeout:.0f}s waiting for {description}{suffix}")


@dataclass
class StepResult:
    name: str
    passed: bool
    seconds: float
    detail: str = ""


class SmokeRunner:
    def __init__(self, adb: Adb, package: str, activity: str, timeout: float, country: str | None) -> None:
        self.adb = adb
        self.package = package
        self.activity = activity
        self.timeout = timeout
        self.requested_country = country
        self.results: list[StepResult] = []

    def _step(self, name: str, action) -> object:
        started = time.monotonic()
        try:
            value = action()
        except SmokeFailure as exc:
            self.results.append(StepResult(name, False, time.monotonic() - started, str(exc)))
            raise
        self.results.append(StepResult(name, True, time.monotonic() - started))
        return value

    def run(self) -> None:
        self._step("emulator connected", self._require_device)
        self._step("application installed", self._require_installed)
        self._step("application data cleared", self._clear_data)
        self._step("application starts", self._launch)
        self._step("country list renders", self._wait_for_country_list)
        country = self._step("country selected", self._open_first_country)
        self._step("country detail renders", lambda: self._wait_for_detail(country))
        self._step("back navigation works", self._navigate_back)
        self._step("country list restored", lambda: self._wait_for_country_list(expect=country))
        self._step("map statistics render", self._open_map_tab)
        self._step("application process alive", self._require_process_alive)

    def _require_device(self) -> None:
        serial = self.adb.bind_emulator()
        result = self.adb.run("get-state", timeout=15)
        if result.stdout.strip() != "device":
            raise SmokeFailure(f"expected emulator '{serial}' to be ready, got state '{result.stdout.strip()}'")

    def _require_installed(self) -> None:
        result = self.adb.shell("pm", "path", self.package, check=False)
        if result.returncode != 0 or "package:" not in result.stdout:
            raise SmokeFailure(f"{self.package} is not installed")

    def _clear_data(self) -> None:
        result = self.adb.shell("pm", "clear", self.package, timeout=60)
        if "Success" not in result.stdout:
            raise SmokeFailure(f"could not clear application data: {result.stdout.strip()}")

    def _launch(self) -> None:
        component = f"{self.package}/{self.activity}"
        result = self.adb.shell("am", "start", "-W", "-n", component, timeout=90)
        if "Status: ok" not in result.stdout:
            raise SmokeFailure("activity manager did not report a successful launch")

    def _wait_for_country_list(self, expect: str | None = None) -> str:
        def predicate(root: ET.Element):
            if find_text(root, "Country Tracker") is None or search_field(root) is None:
                return None
            if expect is not None and find_matching_text(root, expect) is None:
                return None
            candidate = first_country(root)
            return candidate[1] if candidate else None

        description = "the country list" + (f" showing {expect}" if expect else "")
        return wait_for(self.adb, predicate, description, self.timeout)

    def _open_first_country(self) -> str:
        def predicate(root: ET.Element):
            candidate = first_country(root)
            if candidate is None:
                return None
            node, text = candidate
            if self.requested_country and not name_matches(text, self.requested_country):
                return None
            bounds = parse_bounds(node.get("bounds"))
            if bounds is None:
                return None
            self.adb.tap(bounds)
            return text

        return wait_for(self.adb, predicate, "a visible country list item", self.timeout)

    def _wait_for_detail(self, country: str) -> None:
        def predicate(root: ET.Element):
            if find_description(root, "Navigate back") is None:
                return None
            # The top bar title is the country name; matching also covers
            # content-desc because list rows expose their name that way.
            if find_matching_text(root, country) is None:
                return None
            # Application data was cleared, so this country is unvisited and
            # the detail screen must offer the exact visit action.
            if find_text(root, "Mark as Visited") is None:
                return None
            return True

        wait_for(self.adb, predicate, f"the detail screen for {country}", self.timeout)

    def _navigate_back(self) -> None:
        root = self.adb.dump_ui()
        node = find_description(root, "Navigate back")
        if node is None:
            raise SmokeFailure("back button was not visible")
        bounds = parse_bounds(node.get("bounds"))
        if bounds is None:
            raise SmokeFailure("back button had no usable bounds")
        self.adb.tap(bounds)

    def _open_map_tab(self) -> None:
        root = self.adb.dump_ui()
        node = find_map_tab(root)
        if node is None:
            raise SmokeFailure("Map tab was not visible")
        bounds = parse_bounds(node.get("bounds"))
        if bounds is None:
            raise SmokeFailure("Map tab had no usable bounds")
        self.adb.tap(bounds)

        def predicate(hierarchy: ET.Element):
            # The statistics can render even when the map itself failed, so an
            # error state is rejected before accepting the statistics.
            for error in MAP_ERROR_TEXTS:
                if find_text(hierarchy, error, exact=False) is not None:
                    return error
            return True if has_statistics(hierarchy) else None

        result = wait_for(self.adb, predicate, "the map statistics", self.timeout)
        if result in MAP_ERROR_TEXTS:
            raise SmokeFailure(f"map failed to load: {result}")

    def _require_process_alive(self) -> None:
        result = self.adb.shell("pidof", self.package, check=False)
        pids = result.stdout.split()
        if not pids or not all(pid.isdigit() for pid in pids):
            fallback = self.adb.shell("ps", "-A", check=False).stdout
            if self.package not in fallback:
                raise SmokeFailure("application process is no longer running")


def write_reports(results: list[StepResult], output_dir: str, started: datetime) -> None:
    os.makedirs(output_dir, exist_ok=True)
    elapsed = (datetime.now(timezone.utc) - started).total_seconds()
    failures = sum(1 for result in results if not result.passed)

    suite = ET.Element(
        "testsuite",
        name="release-smoke",
        tests=str(len(results)),
        failures=str(failures),
        errors="0",
        skipped="0",
        time=f"{elapsed:.3f}",
    )
    for result in results:
        case = ET.SubElement(
            suite,
            "testcase",
            classname="com.tecruz.countrytracker.release.SmokeTest",
            name=result.name,
            time=f"{result.seconds:.3f}",
        )
        if not result.passed:
            failure = ET.SubElement(case, "failure", message=result.detail[:500])
            failure.text = result.detail
    ET.ElementTree(suite).write(
        os.path.join(output_dir, "release-smoke.xml"),
        encoding="utf-8",
        xml_declaration=True,
    )

    with open(os.path.join(output_dir, "release-smoke.txt"), "w", encoding="utf-8") as log:
        log.write(f"release smoke test started {started.isoformat()}\n")
        for result in results:
            status = "PASS" if result.passed else "FAIL"
            line = f"{status} {result.name} ({result.seconds:.1f}s)"
            if result.detail:
                line += f": {result.detail}"
            log.write(line + "\n")
        log.write(f"finished with {failures} failure(s)\n")


SELF_TEST_HIERARCHY = """<?xml version='1.0' encoding='UTF-8' standalone='yes'?>
<hierarchy rotation="0">
  <node index="0" text="" class="android.widget.FrameLayout" package="com.tecruz.countrytracker" content-desc="" bounds="[0,0][1080,2400]">
    <node index="0" text="Country Tracker" class="android.widget.TextView" content-desc="" bounds="[0,0][1080,150]" />
    <node index="1" text="" class="android.widget.EditText" content-desc="Search countries" bounds="[48,192][1032,336]" />
    <node index="2" text="VISITED" class="android.widget.TextView" content-desc="" bounds="[48,400][400,500]" />
    <node index="3" text="" class="android.widget.Button" content-desc="\U0001F1E6\U0001F1E9 Andorra, Europe, Not visited" bounds="[48,560][1032,760]" />
    <node index="4" text="" class="android.widget.Button" content-desc="Albania, Europe, Not visited" bounds="[48,800][1032,1000]" />
    <node index="5" text="" class="android.widget.Button" content-desc="Côte d'Ivoire, Africa, Visited" bounds="[48,1040][1032,1240]" />
    <node index="6" text="" class="android.view.View" content-desc="VISITED 0" bounds="[48,1300][400,1400]" />
    <node index="7" text="" class="android.view.View" content-desc="Filter countries" bounds="[48,1440][500,1540]" />
    <node index="8" text="" class="android.view.View" content-desc="0 countries visited" bounds="[48,1600][400,1700]" />
    <node index="9" text="" class="android.view.View" content-desc="75 countries total" bounds="[48,1750][400,1850]" />
    <node index="10" text="" class="android.view.View" content-desc="0% complete" bounds="[48,1900][400,2000]" />
    <node index="11" text="Map" class="android.widget.TextView" content-desc="" bounds="[540,2100][1080,2200]" />
  </node>
</hierarchy>
"""


def run_self_test() -> int:
    """Run offline parser checks against a synthetic UI Automator hierarchy."""
    import unittest

    class ReleaseSmokeSelfTest(unittest.TestCase):
        def setUp(self) -> None:
            self.root = ET.fromstring(SELF_TEST_HIERARCHY)

        def test_search_field_prefers_edit_text(self) -> None:
            node = search_field(self.root)
            self.assertIsNotNone(node)
            self.assertIn("EditText", node.get("class") or "")

        def test_search_field_falls_back_to_content_desc(self) -> None:
            root = ET.fromstring(
                '<hierarchy><node class="android.view.View" '
                'content-desc="Search countries" bounds="[0,0][100,100]" /></hierarchy>',
            )
            self.assertIsNotNone(search_field(root))

        def test_first_country_uses_row_description(self) -> None:
            candidate = first_country(self.root)
            self.assertIsNotNone(candidate)
            node, name = candidate
            self.assertEqual(name, "Andorra")
            self.assertEqual(
                node.get("content-desc"),
                "\U0001F1E6\U0001F1E9 Andorra, Europe, Not visited",
            )

        def test_first_country_ignores_chrome_and_statistics(self) -> None:
            root = ET.fromstring(
                '<hierarchy>'
                '<node class="android.widget.EditText" text="Search countries\u2026" bounds="[0,0][100,100]" />'
                '<node class="android.view.View" content-desc="VISITED 0" bounds="[0,110][100,200]" />'
                '<node class="android.view.View" content-desc="Filter countries" bounds="[0,210][100,300]" />'
                '</hierarchy>',
            )
            self.assertIsNone(first_country(root))

        def test_map_statistics_from_content_desc(self) -> None:
            # StatsCard clears its child semantics, so the values only exist as
            # content descriptions in the synthetic hierarchy.
            descriptions = [description for _, description in description_nodes(self.root)]
            self.assertIn("75 countries total", descriptions)
            self.assertIn("0% complete", descriptions)
            self.assertTrue(has_statistics(self.root))

        def test_map_statistics_accepts_singular_and_legacy_text(self) -> None:
            singular = ET.fromstring(
                '<hierarchy>'
                '<node class="android.view.View" content-desc="1 country visited" />'
                '<node class="android.view.View" content-desc="1 country total" />'
                '<node class="android.view.View" content-desc="1% complete" />'
                '</hierarchy>',
            )
            self.assertTrue(has_statistics(singular))

            legacy = ET.fromstring(
                '<hierarchy>'
                '<node class="android.widget.TextView" text="VISITED" />'
                '<node class="android.widget.TextView" text="TOTAL" />'
                '</hierarchy>',
            )
            self.assertTrue(has_statistics(legacy))

            incomplete = ET.fromstring(
                '<hierarchy><node class="android.view.View" content-desc="75 countries total" /></hierarchy>',
            )
            self.assertFalse(has_statistics(incomplete))

        def test_map_tab_is_found_by_label_or_description(self) -> None:
            node = find_map_tab(self.root)
            self.assertIsNotNone(node)
            self.assertEqual("Map", " ".join((node.get("text") or "").split()))
            by_description = ET.fromstring(
                '<hierarchy><node class="android.widget.Button" content-desc="Map" /></hierarchy>',
            )
            self.assertIsNotNone(find_map_tab(by_description))

        def test_find_matching_text_considers_content_desc(self) -> None:
            self.assertIsNotNone(find_matching_text(self.root, "Albania"))
            self.assertIsNotNone(find_matching_text(self.root, "Côte d'Ivoire"))
            self.assertIsNone(find_matching_text(self.root, "France"))

        def test_list_detail_back_flow(self) -> None:
            # Country list renders and a row can be selected by its description.
            self.assertIsNotNone(find_text(self.root, "Country Tracker"))
            self.assertIsNotNone(search_field(self.root))
            candidate = first_country(self.root)
            self.assertIsNotNone(candidate)
            country = candidate[1]

            # Detail screen exposes the title, back button and visit action.
            detail = ET.fromstring(
                '<hierarchy>'
                '<node class="android.widget.ImageButton" content-desc="Navigate back" bounds="[0,0][100,100]" />'
                '<node class="android.widget.TextView" text="Andorra" bounds="[0,100][500,200]" />'
                '<node class="android.widget.Button" text="Mark as Visited" bounds="[0,200][500,300]" />'
                '</hierarchy>',
            )
            self.assertIsNotNone(find_description(detail, "Navigate back"))
            self.assertIsNotNone(find_matching_text(detail, country))
            self.assertIsNotNone(find_text(detail, "Mark as Visited"))

            # Back on the list the restored row is still matched by content-desc.
            self.assertIsNotNone(find_matching_text(self.root, country))
            self.assertIsNotNone(first_country(self.root))

        def test_country_name_from_description(self) -> None:
            cases = {
                "Andorra, Europe, Not visited": "Andorra",
                "\U0001F1E6\U0001F1E9 Andorra, Europe, Not visited": "Andorra",
                "Côte d'Ivoire, Africa, Visited": "Côte d'Ivoire",
                "Andorra, Europa, Não visitada": "Andorra",
                "Search countries": None,
                "Navigate back": None,
                "VISITED 0": None,
                "Europe, Not visited": None,
                "3 countries visited, 2%": None,
            }
            for description, expected in cases.items():
                with self.subTest(description=description):
                    self.assertEqual(country_name_from_description(description), expected)

        def test_name_matches_still_handles_merged_region(self) -> None:
            self.assertTrue(name_matches("Andorra, Europe, Not visited", "Andorra"))
            self.assertFalse(name_matches("Andorra, Europe, Not visited", "Albania"))

    suite = unittest.defaultTestLoader.loadTestsFromTestCase(ReleaseSmokeSelfTest)
    result = unittest.TextTestRunner(verbosity=2).run(suite)
    return 0 if result.wasSuccessful() else 1


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--package", default=DEFAULT_PACKAGE)
    parser.add_argument("--activity", default=DEFAULT_ACTIVITY)
    parser.add_argument("--serial", default=None, help="adb serial; defaults to the single connected device")
    parser.add_argument("--country", default=None, help="optional country name to select instead of the first visible one")
    parser.add_argument("--timeout", type=float, default=60.0, help="per-step timeout in seconds")
    parser.add_argument("--output-dir", default=DEFAULT_OUTPUT_DIR)
    parser.add_argument("--self-test", action="store_true", help="run offline parser checks and exit")
    args = parser.parse_args(argv)

    if args.self_test:
        return run_self_test()

    started = datetime.now(timezone.utc)
    runner = SmokeRunner(Adb(args.serial), args.package, args.activity, args.timeout, args.country)
    exit_code = 0
    try:
        runner.run()
    except SmokeFailure as exc:
        print(f"release smoke test failed: {exc}", file=sys.stderr)
        exit_code = 1

    write_reports(runner.results, args.output_dir, started)
    passed = sum(1 for result in runner.results if result.passed)
    print(f"release smoke test: {passed}/{len(runner.results)} steps passed")
    return exit_code


if __name__ == "__main__":
    raise SystemExit(main())
