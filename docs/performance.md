# Performance: Baseline Profiles and Macrobenchmarks

Status: build infrastructure is in the repository. Generating the profile and
recording benchmark numbers require a connected device or emulator and are
tracked as pending evidence below.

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
| `baselineprofile/src/main/kotlin/.../StartupBenchmarks.kt` | Cold-start macrobenchmark with and without the profile |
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

Compare `startupWithoutBaselineProfile` (`CompilationMode.None`) with
`startupWithBaselineProfile` (`CompilationMode.Partial(BaselineProfileMode.Require)`).
The benchmark JSON and Perfetto traces are written under
`baselineprofile/build/outputs/`.

## Time to full display

`CountryListRoot` calls `ReportDrawnWhen` once every initial Room read has
settled, including failure states. This marks time to full display (TTFD) at the
moment the list screen is usable. Without it the platform reports time to
initial display (TTID) instead and the startup benchmark attributes less work to
startup.

## Regeneration policy

- Regenerate for every release. R8 renames app classes, so rules from an older
  build may no longer match.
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
| Profile generated on a device | Blocked in this environment: the Play Store AVD had 386 MB free in `/data`, and a disposable API 34 AOSP AVD rendered no frames (`gfxinfo` reported 0 frames, black screencap). Needs a working device or emulator. |
| Startup benchmark, device and API | Pending |
| TTID/TTFD without profile | Pending |
| TTID/TTFD with profile | Pending |
| Compiled profile size | Pending |
