# AGENTS.md

## Build Commands

```bash
# Format check/fix
./gradlew spotlessCheck
./gradlew spotlessApply

# Static analysis
./gradlew detekt

# Unit tests (require JDK 21; Robolectric runs SDK 37)
./gradlew testDebugUnitTest

# Instrumented tests (requires emulator)
./gradlew connectedDebugAndroidTest

# Coverage
./gradlew koverHtmlReport        # Unit tests (Compose-aware)
./gradlew koverVerify            # Enforce the unit-test coverage threshold
./gradlew jacocoAndroidTestReport  # Instrumented tests
./gradlew jacocoCombinedReport  # Unit + instrumented

# Build
./gradlew assembleDebug
./gradlew assembleRelease
./gradlew bundleRelease          # Unsigned release AAB

# Lint
./gradlew lintDebug
./gradlew lintRelease
```

## Testing Stack

- JUnit 4, MockK, Turbine for unit tests
- Robolectric 4.18.1 at SDK 37 with the offline runtime `org.robolectric:android-all-instrumented:17-robolectric-16653203-i7` for Compose UI tests on JVM (tests run on JDK 21)
- Kover for unit test coverage (accurate for @Composable)
- JaCoCo for instrumented test coverage

## Architecture Notes

- **Clean Architecture** with feature-based package structure (`features/countrylist/`, `features/countrydetail/`)
- **Koin** for DI (not Hilt) — modules defined per layer in each feature
- **MVI** pattern: `*State`, `*Action`, `*Event`, `*ViewModel`
- **Room** database with 75+ pre-populated countries to track visits

## Adaptive Layouts

Uses `WindowSizeClass` (Compact/Medium/Expanded) for responsive design across phones, foldables, tablets.

## CI Pipeline

Runs on every push/PR to `main`/`master`/`develop`:
1. Build + JVM Unit Tests (JDK 21) + Kover coverage verification
2. Instrumented tests on an API 24 and API 37.0 emulator matrix (JaCoCo coverage on API 37.0)
3. Android Lint (blocking, reviewed baseline)
4. Detekt
5. Spotless formatting check
6. Release Validation (PRs to main/master and pushes to main/master): release lint, R8 release build, bundletool AAB validation, minified-release runtime smoke. It waits for the full instrumented matrix; unsigned APK/AAB artifacts are retained only on main/master pushes.

## Key Files

- `gradle/libs.versions.toml` — Version catalog
- `app/build.gradle.kts` — App config, Kover/JaCoCo exclusions, lint settings
- `config/detekt/detekt.yml` — Static analysis rules
- `.github/workflows/ci.yml` — CI pipeline