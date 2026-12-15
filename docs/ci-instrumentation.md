# Instrumented test execution and diagnostics

This document records how the instrumented matrix runs, why it is bounded and
what is known about the historical API 24 and API 37.0 failures tracked by
issue #176.

## Startup and readiness

The matrix keeps its API-specific startup policies:

| API | Image | Startup | Gradle task | Job timeout |
|---|---|---|---|---|
| 24 | `default`, x86_64 | Fresh cold boot (`force-avd-creation: true`, `-no-snapshot`) | `connectedDebugAndroidTest` | 35 min |
| 37.0 | `google_apis`, x86_64 | Cached AVD restored from a snapshot (`-no-snapshot-save`) | `jacocoAndroidTestReport` | 45 min |

Both entries use the Pixel profile, headless SwiftShader graphics and
`disable-animations: true`. Instrumentation emulator invocations, including
snapshot generation, set an explicit 300-second boot timeout. The independent
release-smoke AVD keeps its own cache and settings.

After the emulator runner reports the device, `scripts/ci/wait-for-emulator.sh`
requires `adb get-state = device`, `sys.boot_completed = 1` and a working
package manager (`pm path android`). Every probe is bounded by one shared
180-second readiness deadline, so a wedged emulator cannot hang the job.

## Bounded Gradle execution

`scripts/ci/run-instrumented.sh` establishes one absolute Gradle deadline
immediately after readiness. Every attempt receives only the remaining time
under GNU `timeout`, so Gradle execution, diagnostics, logcat cleanup and retry
preparation all consume the same budget.

| Layer | Bound |
|---|---:|
| Emulator runner boot | 300 seconds per invocation |
| Initial readiness | 180-second shared probe deadline |
| Connected APK installation | 120 seconds per installer invocation |
| Gradle execution | One shared 20-minute deadline |
| Minimum remaining budget for retry | 360 seconds |
| Gradle forced termination grace | 30 seconds |
| Diagnostics | 75 seconds plus 5-second forced termination grace |
| API 24 job | 35 minutes |
| API 37.0 job | 45 minutes |

The 20-minute watchdog, the 30-second kill grace and the 75-second diagnostics
timeout keep their previous production values. Offline tests can override them
with `INSTRUMENTED_GRADLE_TIMEOUT`, `INSTRUMENTED_GRADLE_KILL_AFTER`,
`INSTRUMENTED_DIAGNOSTICS_TIMEOUT` and `INSTRUMENTED_RETRY_MIN_REMAINING`.

### APK installation timeout

The wrapper passes
`-Pandroid.experimental.testOptions.installApkTimeout=120` on every attempt.
AGP 9.5.3 accepts this experimental property in **seconds** and converts it to
milliseconds for the Android test engine, whose `AdbApkInstaller` installs the
application and test APKs before `am instrument` starts. The property bounds
individual installer commands where the engine supports it; it does not replace
the process watchdog, because a stall can occur below the engine's timeout
handling or during adb cleanup.

No suite-wide `timeout_msec` runner argument is used: the AndroidX runner
implements it with a separate JUnit timeout thread that does not cover the
complete rule and fixture lifecycle.

## Installer-only retry

A second Gradle invocation is allowed only when all of the following hold:

1. It is the first attempt and it failed with an ordinary nonzero status.
2. It was not a watchdog, forced termination, interruption or shell failure
   (statuses `124`, `137`, `130` and `143` are never retried).
3. `tee` succeeded and the complete Gradle output is available.
4. The output contains an explicit connected-test installer exception, for
   example `java.lang.RuntimeException: Failed to install APK <path>.apk: ...`
   or the engine-rendered message without the exception class when the
   connected-test installer origin is established.
5. No conflicting evidence is present: adb transport errors, deterministic APK
   rejections (incompatible signatures, invalid APK, version downgrade,
   insufficient storage), assertion failures, crashes or ANRs.
6. No connected result XML contains a `<testcase>` element, and the XML is
   neither unreadable nor ambiguous.
7. The attempt-local streamed logcat contains no `TestRunner` `started:` marker
   and the capture is healthy.
8. First-attempt diagnostics were preserved and at least 360 seconds remain
   under the original deadline.

Missing XML, missing test markers or a short elapsed time are never
authorization. A watchdog expiry is terminal even when the log also contains
installer text. Any second-attempt failure is final. The same task and
installation options are used on the same emulator; the emulator is never
rebooted and device-global settings are never changed.

A rejected retry records the actual veto, for example:

```text
attempt: 1
classification: runtime/test hang
installer_failure_detected: true
testcase_xml_present: false
test_start_detected: true
logcat_capture_healthy: true
remaining_budget_seconds: 412
retry: no
retry_reason: TestRunner start marker observed
```

## Continuous logcat capture

Before each Gradle invocation the wrapper starts `adb logcat -v threadtime` in
the background into an attempt-specific file under `RUNNER_TEMP`. An
attempt-local boundary is taken from the device clock, so historical markers
from earlier runs are excluded without clearing unrelated device evidence. The
capture PID is tracked, unexpected termination is recorded, and cleanup is
bounded (TERM, short grace, KILL, reap) so a stalled capture cannot consume the
job timeout. Capture failure vetoes automatic retry but does not fail an
otherwise successful, verified suite. The existing bounded `adb logcat -d`
snapshot remains a secondary source.

## Diagnostics

Diagnostics live under `app/build/reports/instrumented-diagnostics/`. Ordinary
terminal failures use the root directory. When a retry happens, the first
failure is preserved before the second invocation:

```text
instrumented-diagnostics/
├── attempt-1/
│   ├── failure.txt
│   ├── gradle.log
│   ├── logcat-stream.txt
│   ├── logcat-stream.boundary.txt
│   ├── logcat.txt
│   ├── last-tests.txt
│   ├── partial-results/
│   └── ...existing device and host diagnostics
├── failure.txt
├── gradle.log
├── logcat-stream.txt
├── logcat.txt
├── last-tests.txt
├── partial-results/
└── ...existing device and host diagnostics
```

Root-level failure files exist only when the final execution fails; a
successful retry keeps `attempt-1/` for the unconditional artifact upload.
`failure.txt` records the API level, task, attempt number, phase, original exit
status and elapsed time, configured watchdog, installer timeout and remaining
budget, capture health, XML availability and testcase presence, test-start
evidence, the last started test, the evidence-based classification and the
retry decision. `last-tests.txt` extracts recent `TestRunner` markers.

## Classification

| Classification | Evidence |
|---|---|
| Boot/readiness failure | Emulator startup failure or failed adb, boot-completion or package-manager probes |
| Confirmed installer failure | Explicit connected-test installer exception |
| Suspected pre-test installation stall | Connected phase reached, installation evidence, no observed execution and blocked installation |
| Runtime/test hang | Test execution observed followed by loss of progress or watchdog termination |
| Runtime crash | Crash, ANR, process termination or system-server evidence after execution begins |
| Build/configuration failure | Compilation, dependency resolution or Gradle configuration errors |
| Result-verification failure | Gradle succeeds but the verifier rejects the results |
| Unknown | Missing, incomplete or conflicting evidence |

Only the confirmed installer-failure classification can authorize a retry,
subject to every guard above. Raw evidence is preserved rather than reduced to
an exhaustive shell classifier.

## Result verification

Exactly one verification runs inside the wrapper after a successful Gradle
invocation. `scripts/ci/verify-instrumented-results.py` is shared by both APIs:

- **API 24** additionally requires the complete eligible inventory. It parses
  the `@Test` declarations under `app/src/androidTest`, honors
  `@SdkSuppress(minSdkVersion = ...)`, and rejects missing, skipped, failed or
  errored eligible tests. A truncated suite fails even if Gradle reports
  success.
- **API 37.0** keeps its original semantics: the connected report directory
  must exist and at least one test must have executed. `jacocoAndroidTestReport`
  already depends on `connectedDebugAndroidTest` and consumes the connected
  `.ec` files, so the matrix task is passed through unchanged and the suite is
  never invoked separately to generate coverage. The workflow checks that
  `app/build/reports/jacoco/jacocoAndroidTestReport/jacocoAndroidTestReport.xml`
  exists and uploads it with the Codecov instrumentation flag.

## Historical findings

| Incident | Finding |
|---|---|
| API 24 runs `49376052439` and `49442980765` | Readiness succeeded; evidence supports a pre-test streamed APK installation stall, with PackageManager shell errors following watchdog termination |
| API 37 runs `49423509132` and `49376052439` | Job-level cancellation during the device phase without sufficient runtime diagnostics to identify the cause |
| PR #163 | Reported system crash after 136 of 192 tests; distinct from boot and pre-test installation failures |
| API 37 job `152198239506` | Successful comparison with approximately four minutes of connected execution |

The API 24 evidence includes both first-APK and second-APK installation stalls,
no observed test starts, and PackageManager shell write failures when the
watchdog terminated the host process. Those historical watchdog failures would
still be ineligible for retry: the installation timeout is intended to convert
a supported installation stall into an explicit, earlier installer failure
before the shared watchdog expires.

## Remaining hypotheses

Observations and hypotheses are deliberately separated:

- **Observation:** `CountryDetailScreenTest.heroCard_displaysWithAnimationsEnabled`
  used to mutate the global `animator_duration_scale` through
  `uiAutomation.executeShellCommand(...).close()` and restore it in `finally`,
  with a fixed propagation sleep. Closing the returned descriptor does not wait
  for the shell command, so the set and restore were unsynchronized.
- **Hypothesis (unproven):** that mutation contributed to historical runtime
  hangs or crashes. The animation test now passes an explicit policy input, so
  it no longer touches device-global state; its contribution to past failures
  cannot be proven from the available logs.
- **Unresolved:** the underlying cause of the API 24 installer blockage.
- **Unresolved:** the installer timeout may not interrupt every blocked
  transport or cleanup path.
- **Candidates for API 37:** snapshot restoration, graphics emulation,
  Compose/Espresso idling, dialogs and IME behavior.

To distinguish failure classes from artifacts: boot/readiness failures show
failed adb, boot-completion or package-manager probes before Gradle; installer
failures show connected-phase installation evidence without `TestRunner`
markers; runtime hangs show started tests followed by lost progress; runtime
crashes show `FATAL EXCEPTION`, ANR or process-death evidence after execution
begins; anything else is reported as unknown rather than guessed.

## Reproduction and validation

Offline validation is the mandatory repeatable coverage:
`python3 scripts/ci/test-run-instrumented.py --self-test` exercises the real
wrapper, readiness probe and verifier with fake Gradle/adb executables across
successful API 24 and API 37.0 runs, authorized installer recovery, every retry
veto, watchdog expiry, budget exhaustion, bounded diagnostics and interruption
cleanup. `python3 scripts/ci/verify-instrumented-results.py --self-test` keeps
the verifier semantics covered.

Emulator reproduction requires KVM-capable GitHub Actions runners; the local
execution environment has no KVM, so no emulator reproduction was possible
here. On disposable emulators, reproduce the baseline named test in isolation
and compare it with the deterministic implementation, then run the revised
enabled and disabled tests independently on both APIs while reading
`adb shell settings get global animator_duration_scale` before and after. Run
the complete suites through the wrapper with `INSTRUMENTED_API_LEVEL=24` and
`INSTRUMENTED_API_LEVEL=37.0`, and confirm both HeroCard tests execute with no
new exclusions or filters.

If API 37.0 hangs recur, compare cached and cold boots in a separate controlled
validation run before changing the committed startup policy.
