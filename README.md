# Country Tracker

[![CI](https://github.com/tecruz/CountryTracker/actions/workflows/ci.yml/badge.svg)](https://github.com/tecruz/CountryTracker/actions/workflows/ci.yml)
[![codecov](https://codecov.io/gh/tecruz/CountryTracker/branch/master/graph/badge.svg?token=jT9FMf2Q4Y)](https://codecov.io/gh/tecruz/CountryTracker)

A modern Android application for tracking countries you've visited around the world. Built with Jetpack Compose, Clean Architecture, and Material 3.

## Screenshots

| Country List | World Map | Country Detail |  
|:---:|:---:|:---:|
| <img width="540" height="1200" alt="image" src="https://github.com/user-attachments/assets/e3ed1c94-36dd-4df2-b418-550722f5eb15" /> | <img width="540" height="1200" alt="image" src="https://github.com/user-attachments/assets/744f6c5d-2845-4425-8a24-2a13decb9eea" /> | <img width="540" height="1200" alt="image" src="https://github.com/user-attachments/assets/96902965-f22d-43d0-ab06-e2fdfae7d05d" /> |

| Tablet portrait | Tablet landscape |
|:---:|:---:|
|<img width="800" height="1280" alt="image" src="https://github.com/user-attachments/assets/5bb68a63-d862-47d2-9d86-eee6ea428dba" /> | <img width="1280" height="800" alt="image" src="https://github.com/user-attachments/assets/7ce985f5-dc1e-480b-bb31-3e77d13cb374" />

| Foldable portrait | Foldable landscape |
|:---:|:---:|
|<img width="1104" height="920" alt="image" src="https://github.com/user-attachments/assets/115fca64-d317-44d5-a57c-efdb10eb1955" /> | <img width="920" height="1104" alt="image" src="https://github.com/user-attachments/assets/cafea5bf-e0be-4b2e-8849-31479764e34f" />



## Features

- **Static World Map** - SVG-based world map highlighting visited countries in green with contrasting outlines and hatching
- **Statistics Dashboard** - View visited count, total countries, and completion percentage
- **Search & Filter** - Find countries by name, filter by region and visited status
- **Visit Tracking** - Mark countries as visited with date picker
- **5-Star Rating System** - Rate your travel experiences
- **Travel Notes** - Add personal notes up to 500 characters per country
- **Export & Import** - Move visits, dates, notes and ratings between devices as a JSON file, with a preview and merge or replace. Export and import reads can be cancelled; applying an import is not cancellable because it may already be committing
- **245 country and territory entries** across six regions.
  See [data protection and catalog coverage](docs/data-protection.md)
  for coverage limitations and backup behavior.
- **Dark/Light Theme** - Material 3 dynamic theming support
- **Splash Screen** - Native splash screen with background data loading
- **Edge-to-Edge Display** - Modern immersive UI with themed status bar
- **Process Death Handling** - Filter states and UI preserved across configuration changes
- **Adaptive Layouts** - WindowSizeClass support for responsive tablet/foldable experiences

## Prerequisites

<!-- versions:prerequisites:start -->
- Android Studio Ladybug or newer
- JDK 17
- JDK 21 for JVM unit tests and screenshot recording
- Android SDK 37.1 (compileSdk)
- Minimum device: Android 7.0 (API 24)
<!-- versions:prerequisites:end -->

## Getting Started

1. Clone the repository
   ```bash
   git clone https://github.com/tecruz/CountryTracker.git
   ```
2. Open in Android Studio
3. Wait for Gradle sync to complete
4. Run on emulator or device

## Tech Stack

<!-- versions:tech-stack:start -->
| Category | Technology | Version |
|----------|------------|---------|
| Language | Kotlin | 2.5.0 |
| UI Framework | Jetpack Compose (BOM) | 2026.12.00 |
| Design System | Material 3 Expressive | 1.5.0-rc01 (declared pin) |
| Adaptive UI | Material 3 Adaptive | 1.3.0 |
| Architecture | Clean Architecture + MVVM | - |
| DI | Koin | 4.2.2 |
| Database | Room | 2.8.5 |
| Async | Coroutines + Flow | 1.11.0 |
| Navigation | Navigation Compose | 2.10.2 |
| Code Formatting | Spotless + ktlint | 8.12.0 / 1.5.0 |
| Static Analysis | Detekt | 1.23.8 |
| Code Coverage | Kover + JaCoCo | 0.9.11 / 0.8.14 |
| Build System | Gradle (Kotlin DSL) | 9.9.4 |
| Annotation Processing | KSP | 2.3.16 |
<!-- versions:tech-stack:end -->

## Toolchain and release policy

The table and toolchain notes above are generated from `gradle/libs.versions.toml`, the Gradle wrapper, and `app/build.gradle.kts`. `python3 scripts/sync-docs-versions.py --check` reports drift without rewriting any file and fails a pull request when the generated sections are stale; run the script without `--check` to update them. The same check covers ARCHITECTURE.md and docs/play-data-safety.md. [ARCHITECTURE.md](ARCHITECTURE.md) records the compatibility evidence.

<!-- versions:toolchain-notes:start -->
- **JDK 17 / JDK 21 for tests.** Source and target compatibility are Java 17. JVM unit tests and screenshot recording run on Temurin 21 through a Gradle test launcher toolchain, because Robolectric 4.18.1 requires Java 21 to run SDK 37. Other CI jobs run on Temurin 17. Android Gradle Plugin 9.5.3 runs on JDK 17 or newer.
- **Gradle wrapper 9.9.4.** CI and local builds use the wrapper version shown in the Tech Stack table above.
- **API 37.1.** `compileSdk` is API 37.1; `targetSdk` is 37 and `minSdk` is 24. Google Play requires new apps and updates to target API 36 or higher, so API 37 is an accepted target.
- **Kotlin 2.5.0 / KSP 2.3.16.** The catalog pins Kotlin 2.5.0; Room's compiler is configured through KSP 2.3.16.
- **Compose BOM 2026.12.00.** The catalog declares Material 3 Expressive 1.5.0-rc01 and Material 3 Adaptive 1.3.0. Both are declarations; the BOM can select a different resolved version.
<!-- versions:toolchain-notes:end -->

Resolved artifact versions and the API 37.1 requirement are recorded in [ARCHITECTURE.md](ARCHITECTURE.md#toolchain-compatibility).

## Project Structure

```
app/src/main/kotlin/com/tecruz/countrytracker/
├── CountryTrackerApplication.kt
├── MainActivity.kt
├── core/
│   ├── data/
│   │   ├── database/              # Room database, DAO, Entity
│   │   ├── datasource/            # World map data and pre-population
│   │   ├── mapper/                # Entity-to-domain mapping
│   │   ├── repository/            # CountryRepository and MapRepository
│   │   └── transfer/              # Travel record exchange codec and document store
│   ├── designsystem/              # Theme, Colors, Typography, Previews
│   ├── di/                        # Core data and presentation modules
│   ├── domain/                    # Country model, repositories, Result, errors
│   ├── navigation/                # Navigation graph and routes
│   ├── presentation/              # MainViewModel, UiText, error extensions
│   └── util/                      # Shared utilities (SVG parser, window size)
└── features/
    ├── countrydetail/
    │   ├── domain/                # Use cases and DI
    │   └── presentation/          # Screen, ViewModel, UI model, components, DI
    ├── countrylist/
        ├── domain/                # Use cases, list models, DI
        └── presentation/          # Screen, ViewModel, components, DI
    └── traveltransfer/
        ├── domain/                # Exchange models, import planner, DI
        └── presentation/          # Transfer screen, ViewModel, picker host, DI
```

See [ARCHITECTURE.md](ARCHITECTURE.md) for detailed architecture documentation.

## Quality

### Code Formatting

```bash
# Check formatting
./gradlew spotlessCheck

# Auto-fix formatting
./gradlew spotlessApply
```

### Static Analysis

```bash
./gradlew detekt
./gradlew lintDebug
./gradlew lintRelease
```

Lint runs with `abortOnError = true` against the reviewed baseline in `app/lint-baseline.xml`. The baseline is never regenerated in CI. Refresh it with `./gradlew :app:updateLintBaseline` only for confirmed pre-existing findings, review the diff, and remove entries as they are fixed; new code must not be added to it.

### Testing

To run JVM unit tests, install JDK 21 and either set `JAVA_HOME` to the JDK 21 installation or configure Gradle's `org.gradle.java.installations.paths` to include the JDK 21 installation (for example in `~/.gradle/gradle.properties`).

```bash
# Documentation version script regression tests (Python 3.11+)
python3 -B -m unittest discover -s scripts/tests -p 'test_*.py' -v

# Unit tests
./gradlew testDebugUnitTest

# Instrumented tests
./gradlew connectedDebugAndroidTest

# Unit test coverage (Kover - Compose-aware)
./gradlew koverHtmlReport

# Enforce the minimum unit-test coverage threshold
./gradlew koverVerify

# Instrumented test coverage (JaCoCo, requires a device or emulator)
./gradlew jacocoAndroidTestReport

# Combined coverage (JaCoCo - unit + instrumented, requires a device)
./gradlew jacocoCombinedReport

# Build the release bundle and APK (unsigned unless signing is configured)
./gradlew bundleRelease assembleRelease
```

### Test Coverage

| Layer | Tests |
|-------|-------|
| **Data** | `CountryRepositoryImplTest`, `CountryFieldUpdatesTest` |
| **Domain** | `GetAllCountriesUseCaseTest`, `GetCountryStatisticsUseCaseTest`, `MarkCountryAsVisitedUseCaseTest`, `MarkCountryAsUnvisitedUseCaseTest`, `UpdateCountryNotesUseCaseTest`, `UpdateCountryRatingUseCaseTest`, `GetCountryByCodeUseCaseTest` |
| **Presentation** | `CountryListViewModelTest`, `CountryDetailViewModelTest`, `CountryDetailWriteQueueTest`, `CountryListScreenComposableTest`, `CountryListRowResponsiveTest` |
| **Design System** | `AdaptiveScaffoldTest`, `AdaptiveGridTest`, `ResponsiveCardTest`, `WindowSizeClassExtTest` |
| **UI (Instrumented)** | `CountryListScreenTest`, `CountryListScreenCompactTest`, `CountryListScreenMediumTest`, `CountryDetailScreenTest`, `CountryDetailScreenCompactTest`, `CountryDetailScreenTabletTest`, `CountryDetailScreenDialogsTest` |
| **World Map** | `WorldMapColoringTest`, `WorldMapCanvasCompactTest`, `WorldMapCanvasTabletTest`, `WorldMapPathDataTest` |
| **Integration** | `CountryDaoTest`, `CountryListRepositoryIntegrationTest`, `CountryDetailRepositoryIntegrationTest` |
| **E2E & Adaptive** | `CountryTrackerE2ETest`, `AdaptiveLayoutE2ETest`, `OrientationChangeTest`, `FoldableTransitionTest` |

Testing libraries: JUnit 4, MockK, Turbine, Coroutines Test, Compose UI Test, Robolectric

Coverage excludes generated code (Android resources, `BuildConfig`, Room `*_Impl` implementations), the `@Database`-annotated Room database, test classes, and preview-only infrastructure. Handwritten production packages remain measured.

### Performance

`:baselineprofile` generates the app's Baseline Profile and Startup Profile and contains cold-start macrobenchmarks. Profile generation needs a connected API 33+ device or emulator; see [`docs/performance.md`](docs/performance.md) for commands and evidence.

### CI Pipeline

The CI pipeline runs on pushes and pull requests targeting `main`, `master`, or `develop`. Fast JVM checks run separately from the slower emulator tests:

| Job | Description |
|-----|-------------|
| **Build & Unit Tests** | Runs on Temurin JDK 21: compiles the debug APK, runs JVM/Robolectric tests at SDK 37, generates Kover reports and enforces the coverage threshold |
| **Code Formatting** | Verifies code style with Spotless + ktlint |
| **Android Lint** | Runs blocking Android lint checks against a reviewed baseline |
| **Detekt Analysis** | Static code analysis with `maxIssues: 0` |
| **Instrumented Tests** | Runs the full instrumented suite on API 24 (`default`, fresh cold boot) and API 37.0 (`google_apis`, cached AVD). API 37.0 also produces JaCoCo coverage and uploads it to Codecov |
| **Documentation Versions** | Checks README and ARCHITECTURE against the version catalog (skipped for Dependabot) |
| **Release Validation** | On PRs to main/master and pushes to main/master: runs release lint, R8 release build, validates the unsigned AAB with bundletool, and runs the minified-release runtime smoke test. Unsigned APK/AAB artifacts are retained only for successful main/master pushes |

Unit tests, instrumented tests and coverage reports are uploaded as separate artifacts so a failure can be diagnosed without rerunning the job. Both API matrix entries run through `scripts/ci/run-instrumented.sh` and upload emulator diagnostics (`instrumented-diagnostics-api-24` and `instrumented-diagnostics-api-37.0`, retained for 7 days) for failures that occur after the runner script starts, including the preserved `attempt-1/` folder after a successful installer retry. If the emulator fails to start before the script runs, no diagnostics artifact may exist. See [`docs/ci-instrumentation.md`](docs/ci-instrumentation.md) for the execution policy, retry rules and investigation notes.

## Build Variants

- **Debug** - Unit and instrumented test coverage enabled
- **Release** - R8 minification with optional release signing. See the [release runbook](docs/release.md).
- **Benchmark / Non-minified Release** - Created by the Baseline Profile plugin for profile generation and macrobenchmarks. Locally signed with the debug key so they can be installed without release credentials. See [`docs/performance.md`](docs/performance.md).

## License

Licensed under the [Apache License, Version 2.0](LICENSE). Attribution notices are in [NOTICE](NOTICE).
