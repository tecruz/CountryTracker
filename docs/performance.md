# Performance: Baseline Profiles and Macrobenchmarks

Status: the Baseline Profile and Startup Profile are generated and committed.
Recording representative benchmark numbers still requires a physical device and
is tracked as pending evidence below.

## Why

A Baseline Profile lets ART ahead-of-time compile the methods used on the app's
critical paths when the app is installed, instead of interpreting and JIT
compiling them on first use. The Startup Profile is the subset of that profile
used by R8 to place startup classes in the primary dex.

The app already ships profiles from its libraries (Compose and AndroidX) and
`androidx.profileinstaller` installs them. This module adds a profile for the
app's own code and a startup profile for launch.

## Layout

| Path | Purpose |
|---|---|
| `baselineprofile/src/main/kotlin/.../TargetApp.kt` | Target package and the shared cold-start journey |
| `baselineprofile/src/main/kotlin/.../BaselineProfileGenerator.kt` | Collects the Baseline Profile and Startup Profile |
| `baselineprofile/src/main/kotlin/.../StartupBenchmarks.kt` | Cold-start macrobenchmark with and without compilation |
| `app/src/release/generated/baselineProfiles/` | Generated profile sources, committed after review |

## Requirements

- A connected device or emulator on API 33 or higher (API 28 or higher if the
  device is rooted), as required by `BaselineProfileRule`.
- A `benchmarkRelease`/`nonMinifiedRelease` build of `:app`. The Baseline Profile
  plugin creates these variants from `release`; `app/build.gradle.kts` signs them
  with the debug key so they can be installed when release signing is not
  configured. Collection runs against the non-minified variant and the plugin
  maps the rules onto the obfuscated release build.
- A physical device for representative numbers. Emulator results are a smoke
  check only.
- `MainActivity` exposes Compose test tags as resource IDs, and the list screen
  tags itself `country_list_ready` once the initial reads settle. The benchmark
  module depends on that marker; keep the tag in sync across modules.

## Generate the profile

```bash
./gradlew :app:generateReleaseBaselineProfile
```

With an emulator, suppress the benchmark library's emulator error:

```bash
./gradlew :app:generateReleaseBaselineProfile \
  -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR
```

`saveInSrc = true` writes the result to `app/src/release/generated/baselineProfiles/`.
Review the diff and commit it with the change that produced it.

## Measure startup

```bash
./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR
```

Compare `startupWithNoCompilation` (`CompilationMode.None`) with
`startupWithBaselineProfile` (`CompilationMode.Partial(BaselineProfileMode.Require)`).
The delta covers the whole shipped profile stack, including library profiles for
Compose and AndroidX; it is not evidence for the app's own rules by itself.
After generating a profile, confirm that app rules are present before
attributing a gain to them:

```bash
grep -c 'com/tecruz/countrytracker' app/src/release/generated/baselineProfiles/baseline-prof.txt
```

The benchmark JSON and Perfetto traces are written under
`baselineprofile/build/outputs/`.

## Time to full display and the ready marker

`CountryListRoot` calls `ReportDrawnWhen` once every initial Room read has
settled, including failure states. This marks time to full display (TTFD) at the
moment the list screen is usable. Without it the platform reports time to
initial display (TTID) instead and the startup benchmark attributes less work to
startup.

The same predicate drives a `country_list_ready` test tag on the list screen.
`MainActivity` exposes Compose test tags as resource IDs, and the shared startup
journey waits for that marker with a 10-second bound, failing the test instead of
sleeping when the screen never becomes usable.

## Regeneration policy

- Regenerate for every release. Startup journeys and the code they exercise
  change between releases, and a profile collected from an older build is not
  evidence for a newer one.
- Use the plugin's `generateReleaseBaselineProfile` task. It collects from the
  `nonMinifiedRelease` variant and maps the rules to the `release` build; do not
  copy a profile between variants or builds by hand.
- Keep the compiled profile under 1.5 MB, the limit for the binary profile.
  Check `BUNDLE-METADATA/com.android.tools.build.profiles/baseline.prof` in the
  AAB.
- Never edit generated profile files by hand.

## Limitations

- Emulator measurements are not representative of real devices.
- The profile optimizes code execution; it does not replace Play Android vitals
  crash and ANR monitoring.
- Only startup is covered today. List scrolling and map journeys can be added to
  `BaselineProfileGenerator` when they are measured.

## Evidence

| Item | Result |
|---|---|
| `:baselineprofile:assembleBenchmarkRelease` | Passed locally (Windows, 2026-12-22) |
| Targeted `CountryListInitialReadsTest` + Spotless | Passed locally (2026-12-22) |
| Profile generated on a device | Generated 2026-12-23 on an API 36 x86_64 Play Store emulator with `:app:generateReleaseBaselineProfile`: `baseline-prof.txt` has 22,467 rules (1,363 for `com.tecruz.countrytracker`). `startup-prof.txt` is identical because the only journey is the startup journey with `includeInStartupProfile = true`. |
| Startup benchmark, device and API | Pending - needs a physical device; emulator numbers are not representative |
| TTID/TTFD without profile | Pending |
| TTID/TTFD with profile | Pending |
| Compiled profile size | 17,558 B (`baseline.prof`) + 766 B (`baseline.profm`) in the release AAB `BUNDLE-METADATA`, 2026-12-23 - well under the 1.5 MB limit |

## Resource shrinking comparison (#223)

Measured on 2026-12-22 from the #223 working tree on top of `ed2c843`, with AGP
9.5.3, Gradle 9.9.4 and Temurin JDK 17.0.21.1. Both configurations were built
from the same sources and differ only in `isShrinkResources`; release signing was
not configured, so both artifacts are unsigned. Bundletool 1.18.3 (the version
pinned in CI) validated both AABs.

| Measurement | Shrinking off | Shrinking on | Difference |
|---|---:|---:|---:|
| Release APK bytes | 9,267,063 | 8,781,129 | 485,934 bytes (5.24%) |
| Release AAB bytes | 23,187,862 | 22,689,044 | 498,818 bytes (2.15%) |
| Bundletool validation | Passed | Passed | — |
| Release smoke test (API 37) | Not run | Not run | No connected device or emulator in this environment |
| Signed-device validation | Not run | Not run | No signing configuration or device in this environment |

These are archive sizes. Installed size and Play download size differ and were
not measured. Resource shrinking removes resources the app does not reference
statically; because it can break resources resolved only at runtime, the enabled
build still needs a smoke test on a signed candidate before it can ship. Until
that evidence exists, `isShrinkResources` stays `false` in `app/build.gradle.kts`
and the lint hint is retained.
