#!/usr/bin/env python3
"""Synchronize dependency versions in documentation with the single source of truth."""

from __future__ import annotations

import argparse
import re
import sys
import tomllib
from collections.abc import Callable
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
VERSION_CATALOG = ROOT / "gradle" / "libs.versions.toml"
GRADLE_WRAPPER = ROOT / "gradle" / "wrapper" / "gradle-wrapper.properties"
APP_BUILD = ROOT / "app" / "build.gradle.kts"
ROBOLECTRIC_PROPERTIES = ROOT / "app" / "src" / "test" / "resources" / "robolectric.properties"


def read_version_catalog() -> dict[str, str]:
    with VERSION_CATALOG.open("rb") as stream:
        versions = tomllib.load(stream)["versions"]
    return {key: str(value) for key, value in versions.items()}


def read_match(path: Path, pattern: str, label: str) -> str:
    text = path.read_text(encoding="utf-8")
    match = re.search(pattern, text, re.MULTILINE)
    if match is None:
        raise ValueError(f"could not determine {label} from {path.relative_to(ROOT)}")
    return match.group(1)


def load_versions() -> dict[str, str]:
    versions = read_version_catalog()
    versions["gradle"] = read_match(
        GRADLE_WRAPPER,
        r"^distributionUrl=.*?gradle-([0-9][0-9.]*)-bin\.zip$",
        "Gradle version",
    )
    versions["jacoco"] = read_match(
        APP_BUILD,
        r'^jacoco\s*\{[^}]*?toolVersion\s*=\s*"([^"]+)"',
        "JaCoCo version",
    )
    versions["java"] = read_match(
        APP_BUILD,
        r"sourceCompatibility\s*=\s*JavaVersion\.VERSION_(\d+)",
        "Java version",
    )
    versions["robolectricSdk"] = read_match(
        ROBOLECTRIC_PROPERTIES,
        r"^\s*sdk\s*=\s*(\d+)\s*$",
        "Robolectric SDK",
    )
    return versions


def table(headers: tuple[str, ...], rows: tuple[tuple[str, ...], ...]) -> str:
    lines = [
        "| " + " | ".join(headers) + " |",
        "|" + "|".join("-" * (len(header) + 2) for header in headers) + "|",
    ]
    lines.extend("| " + " | ".join(row) + " |" for row in rows)
    return "\n".join(lines)


def prerequisites(versions: dict[str, str]) -> str:
    return "\n".join(
        (
            "- Android Studio Ladybug or newer",
            f"- JDK {versions['java']}",
            f"- JDK {versions['testJdk']} for JVM unit tests and screenshot recording",
            f"- Android SDK {versions['compileSdk']}.{versions['compileSdkMinor']} (compileSdk)",
            f"- Minimum device: Android 7.0 (API {versions['minSdk']})",
        )
    )


def readme_tech_stack(versions: dict[str, str]) -> str:
    return table(
        ("Category", "Technology", "Version"),
        (
            ("Language", "Kotlin", versions["kotlin"]),
            ("UI Framework", "Jetpack Compose (BOM)", versions["composeBom"]),
            ("Design System", "Material 3 Expressive", f"{versions['material3Expressive']} (declared pin)"),
            ("Adaptive UI", "Material 3 Adaptive", versions["material3Adaptive"]),
            ("Architecture", "Clean Architecture + MVVM", "-"),
            ("DI", "Koin", versions["koin"]),
            ("Database", "Room", versions["room"]),
            ("Async", "Coroutines + Flow", versions["coroutines"]),
            ("Navigation", "Navigation Compose", versions["navigationCompose"]),
            ("Code Formatting", "Spotless + ktlint", f"{versions['spotless']} / {versions['ktlint']}"),
            ("Static Analysis", "Detekt", versions["detekt"]),
            ("Code Coverage", "Kover + JaCoCo", f"{versions['kover']} / {versions['jacoco']}"),
            ("Build System", "Gradle (Kotlin DSL)", versions["gradle"]),
            ("Annotation Processing", "KSP", versions["ksp"]),
        ),
    )


def architecture_technology_versions(versions: dict[str, str]) -> str:
    return table(
        ("Technology", "Version"),
        (
            ("Kotlin", versions["kotlin"]),
            ("Jetpack Compose BOM", versions["composeBom"]),
            ("Material 3 Expressive", f"{versions['material3Expressive']} (declared pin)"),
            ("Material 3 Adaptive", versions["material3Adaptive"]),
            ("Room", versions["room"]),
            ("Koin", versions["koin"]),
            ("Navigation Compose", versions["navigationCompose"]),
            ("Coroutines", versions["coroutines"]),
            ("AGP", versions["agp"]),
            ("KSP", versions["ksp"]),
            ("Target SDK", versions["targetSdk"]),
            ("Min SDK", versions["minSdk"]),
        ),
    )


def architecture_testing_libraries(versions: dict[str, str]) -> str:
    return table(
        ("Library", "Purpose"),
        (
            (f"JUnit {versions['junit']}", "Unit test framework"),
            (f"MockK {versions['mockk']}", "Mocking library"),
            (f"Turbine {versions['turbine']}", "Flow testing"),
            (f"Coroutines Test {versions['coroutinesTest']}", "Coroutine testing"),
            (f"Arch Core Testing {versions['archCoreTesting']}", "Architecture component testing"),
            (
                f"Robolectric {versions['robolectric']} (SDK {versions['robolectricSdk']})",
                "JVM-based Android framework simulation",
            ),
            (f"Compose UI Test (BOM {versions['composeBom']})", "Compose UI testing"),
            (f"Room Testing {versions['room']}", "Room in-memory database testing"),
        ),
    )


def readme_toolchain_notes(versions: dict[str, str]) -> str:
    return "\n".join(
        (
            f"- **JDK {versions['java']} / JDK {versions['testJdk']} for tests.** Source and target compatibility "
            f"are Java {versions['java']}. JVM unit tests and screenshot recording run on Temurin "
            f"{versions['testJdk']} through a Gradle test launcher toolchain, because Robolectric "
            f"{versions['robolectric']} requires Java {versions['testJdk']} to run SDK {versions['robolectricSdk']}. "
            f"Other CI jobs run on Temurin {versions['java']}. Android Gradle Plugin {versions['agp']} runs on "
            f"JDK {versions['java']} or newer.",
            f"- **Gradle wrapper {versions['gradle']}.** CI and local builds use the wrapper version shown "
            "in the Tech Stack table above.",
            f"- **API {versions['compileSdk']}.{versions['compileSdkMinor']}.** `compileSdk` is API "
            f"{versions['compileSdk']}.{versions['compileSdkMinor']}; `targetSdk` is {versions['targetSdk']} "
            f"and `minSdk` is {versions['minSdk']}. Google Play requires new apps and updates to target "
            f"API 36 or higher, so API {versions['targetSdk']} is an accepted target.",
            f"- **Kotlin {versions['kotlin']} / KSP {versions['ksp']}.** The catalog pins Kotlin "
            f"{versions['kotlin']}; Room's compiler is configured through KSP {versions['ksp']}.",
            f"- **Compose BOM {versions['composeBom']}.** The catalog declares Material 3 Expressive "
            f"{versions['material3Expressive']} and Material 3 Adaptive {versions['material3Adaptive']}. "
            "Both are declarations; the BOM can select a different resolved version.",
        )
    )


def architecture_toolchain_compatibility(versions: dict[str, str]) -> str:
    return table(
        ("Requirement", "Declared", "Compatibility"),
        (
            (
                "Android Gradle Plugin",
                versions["agp"],
                "Applied through the Android application plugin alias in the version catalog.",
            ),
            (
                "Gradle wrapper",
                versions["gradle"],
                "CI and local builds use the Gradle wrapper.",
            ),
            (
                "JDK",
                f"{versions['java']} compile / {versions['testJdk']} tests",
                f"Bytecode target is Java {versions['java']}. JVM unit tests and screenshot recording use "
                f"JDK {versions['testJdk']} (Temurin) through a Gradle toolchain launcher because Robolectric "
                f"{versions['robolectric']} requires Java {versions['testJdk']} for SDK {versions['robolectricSdk']}. "
                f"Other CI jobs use Temurin {versions['java']}. AGP {versions['agp']} runs on "
                f"JDK {versions['java']} or newer.",
            ),
            (
                "Kotlin / KSP",
                f"{versions['kotlin']} / {versions['ksp']}",
                "Room's compiler is configured through KSP.",
            ),
            (
                "Compose BOM",
                versions["composeBom"],
                "Pins the Compose artifact versions. The Material 3 catalog declaration is "
                f"`{versions['material3Expressive']}`; Material 3 Adaptive is `{versions['material3Adaptive']}`.",
            ),
            (
                "compileSdk / targetSdk",
                f"{versions['compileSdk']}.{versions['compileSdkMinor']} / {versions['targetSdk']}",
                f"`compileSdk` is API {versions['compileSdk']}.{versions['compileSdkMinor']} "
                "(Android 17 platform minor release). "
                f"`targetSdk` stays on API {versions['targetSdk']} (37.0 behavior). "
                f"AGP {versions['agp']} supports this compileSdk.",
            ),
            (
                "minSdk",
                versions["minSdk"],
                "Unchanged",
            ),
        ),
    )


def architecture_screenshot_tooling(versions: dict[str, str]) -> str:
    return (
        f"Screenshot regression testing uses Roborazzi {versions['roborazzi']} (Gradle plugin plus the "
        "Compose artifact, both in the version catalog) on the existing "
        f"Robolectric {versions['robolectric']} (SDK {versions['robolectricSdk']}), Compose UI testing and "
        f"JUnit {versions['junit']} stack."
    )


def play_data_safety_catalog_declarations(versions: dict[str, str]) -> str:
    return table(
        ("Declared dependency", "Catalog version"),
        (
            ("`androidx.core:core-ktx`", versions["coreKtx"]),
            ("`androidx.core:core-splashscreen`", versions["splashscreen"]),
            ("`androidx.activity:activity-compose`", versions["activityCompose"]),
            ("AndroidX Lifecycle", versions["lifecycleRuntime"]),
            ("Compose BOM", versions["composeBom"]),
            ("Material 3 (declared pin)", versions["material3Expressive"]),
            ("Material 3 Adaptive", versions["material3Adaptive"]),
            ("Room", versions["room"]),
            ("Koin", versions["koin"]),
            ("Coroutines", versions["coroutines"]),
            ("Navigation Compose", versions["navigationCompose"]),
            ("Kotlin Serialization", versions["kotlinxSerialization"]),
            ("ProfileInstaller", versions["profileinstaller"]),
        ),
    )


def play_data_safety_build_tooling(versions: dict[str, str]) -> str:
    return table(
        ("Tooling", "Version", "Role"),
        (
            ("KSP", versions["ksp"], "Build-time annotation processing"),
            ("Kover / JaCoCo", f"{versions['kover']} / {versions['jacoco']}", "Build-time coverage reporting"),
            (
                "Detekt / Spotless / ktlint",
                f"{versions['detekt']} / {versions['spotless']} / {versions['ktlint']}",
                "Static analysis and formatting",
            ),
            (
                "JUnit / MockK / Turbine / Robolectric",
                f"{versions['junit']} / {versions['mockk']} / {versions['turbine']} / {versions['robolectric']}",
                "Unit test tooling",
            ),
            (
                "Coroutines Test / Arch Core Testing",
                f"{versions['coroutinesTest']} / {versions['archCoreTesting']}",
                "Unit test tooling",
            ),
            (
                "AndroidX Test JUnit / Espresso",
                f"{versions['junitAndroid']} / {versions['espresso']}",
                "Instrumented test tooling",
            ),
            ("AndroidX Room Testing", versions["room"], "Instrumented database migration and preservation testing"),
            ("Compose UI Test / UI Tooling", f"BOM {versions['composeBom']}", "Test and debug tooling"),
        ),
    )


def architecture_coverage_tools(versions: dict[str, str]) -> str:
    return "\n".join(
        (
            f"- **Kover {versions['kover']}** for unit test coverage "
            "(Compose-aware instrumentation, accurate for `@Composable` functions)",
            f"- **JaCoCo {versions['jacoco']}** for instrumented test coverage and combined reports",
        )
    )


def architecture_key_technologies(versions: dict[str, str]) -> str:
    return table(
        ("Technology", "Version", "Purpose"),
        (
            ("Kotlin", versions["kotlin"], "Primary language"),
            ("Jetpack Compose (BOM)", versions["composeBom"], "Declarative UI framework"),
            ("Material 3 Expressive", f"{versions['material3Expressive']} (declared pin)", "Design system"),
            ("Material 3 Adaptive", versions["material3Adaptive"], "Responsive layouts for all screen sizes"),
            ("Room", versions["room"], "Local SQLite database"),
            ("Koin", versions["koin"], "Dependency injection"),
            ("Coroutines", versions["coroutines"], "Asynchronous operations"),
            ("Flow", "(with Coroutines)", "Reactive data streams"),
            ("Navigation Compose", versions["navigationCompose"], "Screen navigation"),
            ("Splash Screen", versions["splashscreen"], "Native splash screen API"),
            ("SavedStateHandle", f"(with Lifecycle {versions['lifecycleRuntime']})", "Process death survival"),
        ),
    )


DOCUMENTS = {
    ROOT / "README.md": {
        "prerequisites": prerequisites,
        "tech-stack": readme_tech_stack,
        "toolchain-notes": readme_toolchain_notes,
    },
    ROOT / "ARCHITECTURE.md": {
        "technology-versions": architecture_technology_versions,
        "toolchain-compatibility": architecture_toolchain_compatibility,
        "testing-libraries": architecture_testing_libraries,
        "coverage-tools": architecture_coverage_tools,
        "key-technologies": architecture_key_technologies,
        "screenshot-tooling": architecture_screenshot_tooling,
    },
    ROOT / "docs" / "play-data-safety.md": {
        "catalog-declarations": play_data_safety_catalog_declarations,
        "build-tooling": play_data_safety_build_tooling,
    },
}


def render_block(name: str, body: str) -> str:
    return f"<!-- versions:{name}:start -->\n{body}\n<!-- versions:{name}:end -->"


def render_document(
    path: Path,
    blocks: dict[str, Callable[[dict[str, str]], str]],
    versions: dict[str, str],
) -> str:
    """Return the document content with every version block rendered, without writing."""
    updated = path.read_text(encoding="utf-8")
    for name, render in blocks.items():
        start = f"<!-- versions:{name}:start -->"
        end = f"<!-- versions:{name}:end -->"
        pattern = re.compile(re.escape(start) + r".*?" + re.escape(end), re.DOTALL)
        if len(pattern.findall(updated)) != 1:
            raise ValueError(
                f"expected exactly one {start} ... {end} block in {path.relative_to(ROOT)}"
            )
        updated = pattern.sub(lambda _match, n=name, b=render(versions): render_block(n, b), updated)
    return updated


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Update documentation versions from Gradle configuration."
    )
    parser.add_argument(
        "--check",
        action="store_true",
        help="exit with status 1 when documentation is out of date instead of writing changes",
    )
    args = parser.parse_args()

    try:
        versions = load_versions()
        pending: dict[Path, str] = {}
        for path, blocks in DOCUMENTS.items():
            original = path.read_text(encoding="utf-8")
            rendered = render_document(path, blocks, versions)
            if rendered != original:
                pending[path] = rendered
    except (OSError, KeyError, ValueError) as error:
        print(f"error: {error}", file=sys.stderr)
        return 2

    if not pending:
        print("Documentation versions are up to date.")
        return 0

    names = ", ".join(str(path.relative_to(ROOT)) for path in pending)
    if args.check:
        print(f"Documentation versions are out of date: {names}", file=sys.stderr)
        print("Run: python scripts/sync-docs-versions.py", file=sys.stderr)
        return 1

    for path, content in pending.items():
        try:
            path.write_text(content, encoding="utf-8", newline="\n")
        except OSError as error:
            print(f"error: {error}", file=sys.stderr)
            return 2
    print(f"Updated documentation versions: {names}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
