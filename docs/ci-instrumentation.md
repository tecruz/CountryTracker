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
preparation all consume the same budget. Gradle writes straight to the attempt
log instead of piping through `tee`: the whole command is supervised, and a
descendant that survives the watchdog cannot keep a pipeline (and therefore the
wrapper) alive.

| Layer | Bound |
|---|---:|
| Emulator runner boot | 300 seconds per invocation |
| Initial readiness | 180-second shared probe deadline |
| Connected APK installation | 120 seconds per installer invocation |
| Gradle execution | One shared 20-minute deadline |
| Minimum remaining budget for retry | 360 seconds |
| Gradle forced termination grace | 30 seconds |
| One connected XML inspection | 30 seconds |
| Diagnostics | 75 seconds plus 5-second forced termination grace |
| API 24 job | 35 minutes |
| API 37.0 job | 45 minutes |

The 20-minute watchdog, the 30-second kill grace and the 75-second diagnostics
timeout keep their previous production values. Offline tests can override them
with `INSTRUMENTED_GRADLE_TIMEOUT`, `INSTRUMENTED_GRADLE_KILL_AFTER`,
`INSTRUMENTED_DIAGNOSTICS_TIMEOUT`, `INSTRUMENTED_RETRY_MIN_REMAINING` and
`INSTRUMENTED_XML_INSPECT_TIMEOUT`.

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

1. It is the first attempt and Gradle exited with status exactly `1` (an
   ordinary Gradle failure).
2. It was not a watchdog, forced termination, interruption, signal-derived
   status or command-execution failure. Any other status (for example `124`,
   `137`, `130`, `143`, `127` or `139`) is never retried and is preserved as the
   wrapper's exit status.
3. The complete Gradle output is available in the attempt log.
4. The output contains an explicit connected-test installer exception with the
   verified engine message structure, for example
   `java.lang.RuntimeException: Failed to install APK <path>.apk: ...` or
   `Failed to install APKs <path>.apk, <path>.apk: ...`, together with real
   installer or engine provenance from the exception itself
   (`AndroidTestRunner failed on ...`, `AdbApkInstaller` or the Android test
   engine classes such as `com.android.tools.androidtest` /
   `com.android.tools.idea.testing`). The engine-rendered message without the
   exception class is accepted when that provenance is established. A Gradle
   task banner such as `> Task :app:connectedDebugAndroidTest FAILED` names the
   task, not the origin of the exception, so it is not provenance.
5. No conflicting evidence is present in the Gradle output, the complete
   attempt-local logcat stream or the diagnostic logcat snapshot: adb transport
   errors (offline, disconnected, not found, unauthorized), deterministic APK
   rejections (incompatible signatures, invalid APK, version downgrade,
   insufficient storage), any `TestRunner` `started:`, `finished:` or `failed:`
   marker, `INSTRUMENTATION_STATUS` / `INSTRUMENTATION_RESULT` progress,
   completed-test or failing-test summaries, `AssertionError`,
   `FATAL EXCEPTION`, ANR, or build/dependency failures.
6. Connected result XML is bounded and inconclusive evidence fails closed. No
   document contains a parsed `<testcase>` element. Element local names are
   matched, so namespace prefixes do not hide execution. A truncated report
   that already contains a testcase is execution evidence. Any nonzero or
   contradictory `tests`, `failures` or `errors` count on a `testsuite` or an
   aggregate `testsuites` element, any non-regular result file, any read or
   traversal error and any inspector timeout is ambiguous and vetoes a retry.
7. The capture is healthy: `adb logcat -c` succeeded before the attempt and the
   capture process is alive with output.
8. Essential first-attempt evidence (Gradle log, logcat stream and every
   applicable XML report) was preserved successfully. A preservation failure
   returns the original failure and keeps the original results. Diagnostic and
   summary write failures are non-fatal and never replace the saved Gradle
   status.
9. At least 360 seconds remain under the original deadline. The check runs
   after the second capture is initialized, and again inside the launch path
   immediately before attempt 2 (after result deletion and temporary-log
   creation). If the budget is insufficient there, the wrapper returns the
   first failure status without launching.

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

Before each Gradle invocation the wrapper clears the device log buffer with
`adb logcat -c` and starts `adb logcat -v threadtime` in the background into an
attempt-specific file under `RUNNER_TEMP`. Clearing makes every captured line
belong to the current attempt without a clock-based boundary, and a failed
clear vetoes automatic retry because historical markers could otherwise be
mistaken for current execution. The capture PID is tracked, unexpected
termination is recorded, and cleanup is bounded (TERM, short grace, KILL, reap)
so a stalled capture cannot consume the job timeout. Capture failure vetoes
automatic retry but does not fail an otherwise successful, verified suite. The
bounded `adb logcat -d` snapshot remains a secondary evidence source.

## Diagnostics

Diagnostics live under `app/build/reports/instrumented-diagnostics/`. Ordinary
terminal failures use the root directory. When a retry happens, the first
failure is preserved before the second invocation:

```text
instrumented-diagnostics/
├── attempt-1/
│   ├── failure.txt
│   ├── essential-evidence.txt
│   ├── gradle.log
│   ├── logcat-stream.txt
│   ├── logcat.txt
│   ├── last-tests.txt
│   ├── partial-results/
│   └── ...existing device and host diagnostics
├── failure.txt
├── essential-evidence.txt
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
budget, capture health, XML availability and testcase presence, test-start and
other execution evidence, the last started test, the evidence-based
classification and the retry decision. `essential-evidence.txt` records `ok` only when the Gradle log,
logcat stream and every applicable XML report were preserved; a retry requires
it. Essential evidence is copied before optional device probes, so a hanging
probe cannot destroy it. `last-tests.txt` extracts recent `TestRunner` markers.

## Classification

| Classification | Evidence |
|---|---|
| Boot/readiness failure | Emulator startup failure or failed adb, boot-completion or package-manager probes |
| Confirmed installer failure | Explicit connected-test installer exception |
| Suspected pre-test installation stall | Connected phase reached, installation evidence, no XML, marker or other execution evidence and blocked installation |
| Runtime/test hang | Test execution observed (start marker, TestRunner marker, testcase XML or other instrumentation evidence) followed by loss of progress or watchdog termination |
| Runtime crash | Crash, ANR, process termination or system-server evidence after execution begins |
| Build/configuration failure | Compilation, dependency resolution or Gradle configuration errors |
| Result-verification failure | Gradle succeeds but the verifier rejects the results; the current attempt's XML and marker evidence is still recorded in the summary |
| Unknown | Missing, incomplete or conflicting evidence |

Only the confirmed installer-failure classification can authorize a retry,
subject to every guard above. `Running tests on devices` alone is never
installation evidence: a watchdog is classified as a suspected installation
stall only when the Gradle log or logcat shows actual installation activity
(for example `Installing APK`, `PackageManager` or `dexopt`). Raw evidence is
preserved rather than reduced to an exhaustive shell classifier.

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
veto (including clear failure, started/finished markers in Gradle output, the
stream and the diagnostic snapshot, completed-test/failing-test/instrumentation
progress summaries, streamed assertion and APK-rejection evidence,
namespaced/truncated/contradictory XML including aggregate `testsuites`
counters, non-regular and unreadable result paths, transport and dependency
conflicts, non-ordinary exit statuses, large logs, preservation failure and a
budget that crosses the threshold during second-capture or later retry
preparation), watchdog expiry and classification with XML evidence,
verification-failure summaries that retain the current attempt's evidence,
diagnostic write failures that preserve the Gradle status, bounded diagnostics
and interruption cleanup. The fake capture publishes a ready marker after its
initial output, and fake Gradle waits for it under a bounded deadline, so
artificial capture-startup delays cannot produce a spurious "capture
unavailable" veto; the explicit missing-capture fixture remains separate.
`python3 scripts/ci/verify-instrumented-results.py --self-test` keeps the
verifier semantics covered.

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
