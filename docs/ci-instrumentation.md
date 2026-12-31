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
immediately after readiness **for that invocation**. Every attempt within it
receives only the remaining time under GNU `timeout`, so Gradle execution,
diagnostics, logcat cleanup and retry preparation all consume the same budget.
An authorized outer retry starts a new inner invocation and therefore a new
deadline. Gradle writes straight to the attempt log instead of piping through
`tee`: the whole command is supervised, and a descendant that survives the
watchdog cannot keep a pipeline (and therefore the wrapper) alive.

| Layer | Bound |
|---|---:|
| Emulator runner boot | 300 seconds per invocation |
| Initial readiness | 180-second shared probe deadline |
| Connected APK installation | 120 seconds per installer invocation |
| Gradle execution, inner invocation | One shared 20-minute deadline (12 minutes per invocation on API 24) |
| Stall detection | 300 seconds without a new `TestRunner:` line, polled every 30 seconds |
| Minimum remaining budget for an inner retry | 360 seconds |
| Gradle forced termination grace | 30 seconds |
| One connected XML inspection | 30 seconds |
| One result verification | 60 seconds |
| Diagnostics | 75 seconds plus 5-second forced termination grace |
| Outer-retry package cleanup | 45 seconds total, 15 seconds per adb command plus 2-second kill grace |
| API 24 job | 35 minutes |
| API 37.0 job | 45 minutes |

The 20-minute watchdog, the 30-second kill grace and the 75-second diagnostics
timeout keep their previous production values. Offline tests can override them
with `INSTRUMENTED_GRADLE_TIMEOUT`, `INSTRUMENTED_GRADLE_KILL_AFTER`,
`INSTRUMENTED_DIAGNOSTICS_TIMEOUT`, `INSTRUMENTED_RETRY_MIN_REMAINING`,
`INSTRUMENTED_XML_INSPECT_TIMEOUT`, `INSTRUMENTED_VERIFY_TIMEOUT`,
`INSTRUMENTED_STALL_SECONDS` and `INSTRUMENTED_STALL_POLL_SECONDS`.
Offline tests additionally shorten the cleanup bounds with
`INSTRUMENTED_CLEANUP_COMMAND_TIMEOUT` and
`INSTRUMENTED_CLEANUP_TOTAL_TIMEOUT`.

Known limitation: cancelling the wrapper while Gradle is still running does not
interrupt the Gradle watchdog. The watchdog runs synchronously, so a SIGTERM to
the wrapper waits for it (up to the remaining shared deadline) before the signal
handler can exit, and a forced kill may leave the stall monitor and watchdog
running. The watchdog's own bound still applies to normal runs.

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

## Retry layers

There are two independent retry layers. They never stack: the outer wrapper
disables the inner retry on its second invocation, so at most two Gradle
executions happen in total.

| Layer | Wrapper | Retried outcome | Eligibility | Time budget | First-attempt archive | Max Gradle executions |
|---|---|---|---|---|---|---:|
| Inner | `run-instrumented.sh` | Ordinary Gradle failure (status `1`) | Explicit connected-test APK installer exception before any test evidence, with every veto below clear, healthy capture, unambiguous XML and preserved essential evidence | Remaining time under this invocation's deadline; at least 360 seconds must remain | `instrumented-diagnostics/attempt-1/` | 2 |
| Outer | `run-instrumented-retry.sh` (API 24 in CI) | Watchdog expiry (status `124`) of the inner first attempt | Inner summary says `outer_retry_authorized: true` and matches either the existing package-bound pre-test installation stall (`installation_evidence: true`, `device_online_at_failure: true`) or the API 24 pre-test connected stall (`installation_evidence: false`, `api_level: 24`, `gradle_task: connectedDebugAndroidTest`, `connected_phase_reached: true`, `device_online_at_failure: true`), with no transport, deterministic APK-rejection, runtime-crash/ANR, build failure, terminal `BUILD FAILED` or test-execution conflict, healthy capture, clearly empty XML and preserved essential evidence | Each inner invocation gets a fresh deadline (12 minutes on API 24); the 35-minute job timeout bounds both; bounded package cleanup runs between them | `instrumented-diagnostics-attempt-1/` (sibling, moved) including `retry-cleanup.txt` | 2 total across both layers |

A watchdog expiry is therefore terminal for the inner wrapper but not
necessarily for the API 24 outer wrapper: the outer layer consumes only the
inner classifier's explicit authorization. It never infers a retry from exit
`124` or from installer-looking text alone. Both authorized pre-test stall
signatures require no test execution, no conflicting failure evidence, healthy
logcat capture, conclusively empty XML and preserved essential evidence.

A connected pre-test stall is eligible for one infrastructure retry only when
the current API 24 attempt positively establishes connected execution and an
online device, with no test execution or conflicting failure evidence.

The outer retry also requires the current well-formed summary fields
`exit_code: 124`, `terminal_build_failed: false`,
`test_marker_detected: false` and, for both stall signatures,
`device_online_at_failure: true`, in addition to its existing conflict, XML,
capture and preservation vetoes. Before the single retry it binds to one
unambiguous online `emulator-*` device (honoring `ANDROID_SERIAL` when set),
verifies package state with a bounded `pm list packages` query, uninstalls
`com.tecruz.countrytracker.test` and then `com.tecruz.countrytracker` under
individual timeouts, and verifies both packages are absent. It never uses
`adb uninstall -k`, `pm clear`, `adb root`, an adb server restart, a reboot or
broad package removal, and it refuses physical or ambiguous device targets. If
cleanup cannot establish absence it writes the failure to
`retry-cleanup.txt`, preserves the original diagnostics and returns the
original watchdog status `124` without launching a second Gradle execution.
The cleanup artifact stays in the first-attempt archive even when the retry
succeeds and leaves no live failure summary.

## Inner installer-only retry

The outer connected-setup fallback is independent of the ordinary status-`1`
installer recovery described here: the inner retry is still limited to an
explicit installer exception and never handles watchdog expiry.

A second Gradle invocation is allowed only when all of the following hold:

1. It is the first attempt and Gradle exited with status exactly `1` (an
   ordinary Gradle failure).
2. It was not a watchdog, forced termination, interruption, signal-derived
   status or command-execution failure. Any other status (for example `124`,
   `137`, `130`, `143`, `127` or `139`) is never retried by the inner wrapper and
   is preserved as its exit status (the outer layer may still act on an explicit
   authorization for `124`).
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
   `FATAL EXCEPTION`, an ANR in this application, or build/dependency failures.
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
   creation). That last check runs before the generic expired-deadline branch,
   including when zero or negative time remains, and returns the saved first
   failure status without launching.

Missing XML, missing test markers or a short elapsed time are never
authorization. A watchdog expiry is never retried by the inner wrapper, even
when the log also contains installer text; it only publishes
`outer_retry_authorized` for an unambiguous pre-test installation stall or the
API 24 pre-test connected-setup stall with a positively online device, which
the outer wrapper checks together with the conflict fields and device-state
evidence. Any second-attempt
failure is final within its layer. The inner installer retry and outer watchdog fallback keep the same task and
installation options on the same emulator; the emulator is never rebooted and
device-global settings are never changed.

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

## Stall thread dump

While Gradle runs, a background monitor polls the attempt-local logcat stream
and the Gradle log every `INSTRUMENTED_STALL_POLL_SECONDS` (default 30). It
tracks the individual `TestRunner` `started:`/`finished:`/`failed:` markers by
test name: suite-level `run started:`/`run finished:` lines are ignored, and a
failed test is completed once even though AndroidX logs both `failed:` and
`finished:`. The monitor uses the `TestRunner:` line count and the Gradle log
file size as its progress counters; it does not measure complete logcat
inactivity. When neither the stream nor the Gradle log has changed for
`INSTRUMENTED_STALL_SECONDS` (default 300), it attempts one best-effort thread
dump per attempt. Two cases qualify:

- a started test has no matching completion, or
- no test has started at all (the pre-test installation/startup stall), which
  is recorded as `stalled_test: no test started`.

1. `adb shell pidof com.tecruz.countrytracker` (instrumentation runs in the app
   process).
2. SIGQUIT through the debuggable app's own UID:
   `adb shell run-as com.tecruz.countrytracker kill -3 <pid>`, followed by a
   three-second wait for the runtime to write the ANR trace. A plain
   `adb shell kill -3 <pid>` is only a fallback, because adbd normally drops to
   the shell UID, which cannot signal the app process.
3. Retrieve the trace without restarting adbd: `run-as ... ls -t /data/anr`
   followed by `run-as ... cat` of the newest trace file. Only if that fails,
   `getprop ro.debuggable` is `1` and the image provides `su` does it try
   `su 0 ls -t /data/anr` and `su 0 cat` of the newest file. The filename must
   be a plain basename before it is passed to the remote shell. A denied or
   missing `su` leaves the trace unavailable; the monitor never runs
   `adb root`, `adb wait-for-device` or `adb pull /data/anr`, because
   restarting adbd kills the stalled run and replaces the real failure with an
   adb transport error.
4. Bounded `dumpsys activity activities` and `dumpsys window` focus lines,
   collected independently of whether SIGQUIT succeeded.
5. For `stalled_test: no test started` only, additional read-only, individually
   bounded package and installer visibility: `stall-dump/package-state.txt`
   (`pm path android`, application and test package paths, `pm list packages
   com.tecruz.countrytracker`), `stall-dump/installer-state.txt` (`pidof
   installd` and a bounded filtered `dumpsys package` dump) and
   `stall-dump/device-storage.txt` (`df /data`). Each probe records its UTC
   timestamp, command and exit status, including unsupported or denied probes.

Every adb call is wrapped in `timeout`. Output goes to
`app/build/reports/instrumented-diagnostics/stall-dump/` (`status.txt`,
`README.txt`, `sigquit.txt`, `anr*`, `activities.txt`, `window-focus.txt`,
`package-state.txt`, `installer-state.txt`, `device-storage.txt` and
per-command logs). Failures are recorded in `status.txt`/`README.txt` and never
change the wrapper's exit status; `failure.txt` repeats `stall_dump`,
`stall_dump_test` and `stall_dump_note`. The monitor runs with its adb/timeout
children in a dedicated process group (`setsid`); stopping the capture TERMs and
then KILLs that whole group and reaps the monitor, so an in-progress dump cannot
outlive the attempt or block the job. A failed monitor-log allocation disables
the monitor for that attempt only and Gradle still runs.

## Diagnostics

Diagnostics live under `app/build/reports/instrumented-diagnostics/`. Ordinary
terminal failures use the root directory. When an inner retry happens, the first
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
│   ├── stall-dump/
│   └── ...existing device and host diagnostics
├── failure.txt
├── essential-evidence.txt
├── gradle.log
├── logcat-stream.txt
├── logcat.txt
├── last-tests.txt
├── device-state.txt
├── package-state.txt
├── installer-state.txt
├── device-storage.txt
├── partial-results/
├── stall-dump/
└── ...existing device and host diagnostics
```

An outer retry archives the first attempt beside the live directory instead:

```text
instrumented-diagnostics-attempt-1/
├── connected-results/       # first attempt's connected XML, copied before clearing
├── failure.txt
├── essential-evidence.txt
├── gradle.log
├── logcat-stream.txt
├── logcat.txt
├── device-state.txt
├── package-state.txt
├── installer-state.txt
├── device-storage.txt
├── retry-cleanup.txt
├── partial-results/
└── ...generated device and host diagnostics
```

Root-level failure files exist only when the final execution fails; a
successful inner retry keeps `attempt-1/` for the unconditional artifact
upload. The API 24 emulator retry wrapper is an outer invocation: before its
one retry it moves the first attempt out of the shared diagnostics directory
into the sibling `app/build/reports/instrumented-diagnostics-attempt-1/`
(including `connected-results/`), so the second inner invocation starts with a
fresh root. That second invocation runs with `INSTRUMENTED_DISABLE_RETRY=1`, so
it cannot retry internally and cannot create another `attempt-1/`. A successful
outer retry therefore leaves the first attempt under the sibling archive, not
under the live directory.
Both wrappers resolve their diagnostics directory through
`scripts/ci/instrumented-diagnostics.sh` (honoring
`INSTRUMENTED_DIAGNOSTICS_DIR`), so they always inspect the same location.
Both diagnostics paths must be absolute, non-overlapping
`instrumented-diagnostics*` directories inside the build or temporary
directory. Paths are canonicalized (existing parents are resolved physically)
and compared as real filesystem paths; a symlink at any existing component, a
relative segment or a textual alias (for example repeated separators) that
resolves into the other path is refused before anything is touched. Repeated
separators are normalized before comparison rather than rejected by
themselves. Clearing a previous archive requires the wrapper-owned marker but
never deletes the whole tree on that marker alone: only known generated entries
are removed (and generated-name subdirectories only when they carry their own
generated marker), and the directory itself is removed only when nothing but
the ownership marker remains. A marker symlink or unrecognized marker content is
never accepted. An existing diagnostics directory is reused only when it
already carries that marker, so an unmarked directory with unrelated data is
never claimed. At startup every generated entry from an earlier invocation
(summary, Gradle log, logcat snapshot and stream, partial results, stall dump,
`attempt-1/`, temporary XML listings and control temporaries) is removed, so
classification can never read a stale `logcat.txt`. Unrelated files are left
alone in both live directories and archives, including when a previously live
directory is later selected as an archive. Invocations sharing the workspace are
serialized by an exclusive `flock` around these operations. A missing `flock`
is a hard failure rather than an unserialized run; the lock file is opened for
append (never truncated); and an inherited "lock held" marker is honored only
when its descriptor is open on the expected lock file and already carries the
lock.

Before its one retry the outer wrapper moves only generated evidence into
`app/build/reports/instrumented-diagnostics-attempt-1/` (unrelated files stay in
the live directory), preserves the first attempt's connected results under
`connected-results/` and clears
`app/build/outputs/androidTest-results/connected/`. It retries only a watchdog
expiry of the inner runner's first attempt whose summary explicitly says
`outer_retry_authorized: true` and matches exactly one of the two stall
signatures, with all conflict fields false, an accepted `terminal_build_failed:
false` and `test_marker_detected: false`, healthy logcat capture, clearly empty
result XML and complete essential evidence. It then writes `retry-cleanup.txt`
after the bounded package cleanup described under retry layers. The inner
runner's own retry is disabled for that second invocation so at most two Gradle
executions happen in total. A timeout after a test started, while verifying
results, after an inner retry, or with conflicting or incomplete evidence is
returned unchanged.
`failure.txt` records the API level, task, attempt number, phase, original exit
status and elapsed time, configured watchdog, installer timeout and remaining
budget, capture health, XML availability and testcase presence, test-start and
other execution evidence, `test_marker_detected`,
`connected_phase_reached`, `device_online_at_failure` (three-state
`true`/`false`/`unknown` from the bounded current-attempt `adb get-state`
probe), the last started test, the failed testcase identities from the XML,
whether a foreign ANR was observed, the evidence-based classification,
installation and conflict evidence, the explicit outer-retry authorization and
the inner retry decision. Device state remains `unknown` on the first
classification pass before diagnostics; only a completed probe whose status is
`0` and whose normalized output is exactly `device` yields `true`. `essential-evidence.txt` records
`ok` only when the Gradle log,
logcat stream and every applicable XML report were preserved; a retry requires
it. Essential evidence is copied before optional device probes, so a hanging
probe cannot destroy it. `last-tests.txt` extracts recent `TestRunner` markers.
`failure.txt`, `essential-evidence.txt` and the stall status are published
atomically through a temporary file and rename, so a preexisting symlink is
replaced rather than followed and a reader never sees partially written
content. The predictable stall-monitor PID file under `RUNNER_TEMP` is
published the same way instead of through ordinary redirection.

## Classification

| Classification | Evidence |
|---|---|
| Boot/readiness failure | Emulator startup failure or failed adb, boot-completion or package-manager probes |
| Confirmed installer failure | Explicit connected-test installer exception |
| Suspected pre-test installation stall | Connected phase reached, positive installation evidence bound on the same line to the exact CountryTracker/test-package or debug/test APK identity, no XML, marker or other execution evidence, no transport, deterministic-rejection, runtime-crash/ANR, build or terminal `BUILD FAILED` conflict, and blocked installation |
| Suspected pre-test connected stall | API 24 `connectedDebugAndroidTest` watchdog exit `124` whose Gradle log has the exact connected-task line followed by a device-qualified `Running tests on devices:` line, no installation-specific provenance, a positively online device at diagnostics time, no XML, marker or other execution evidence, and no transport, deterministic-rejection, runtime-crash/ANR, installer-exception, connected-task failure, generic Gradle failure heading, build or terminal `BUILD FAILED` conflict |
| Device lost before test start | Watchdog expiry with an ADB transport failure (device offline, not found, disconnected or unauthorized), no test execution evidence and no other failure evidence; inconclusive and never authorizes a retry |
| Runtime/test hang | Test execution observed (start marker, TestRunner marker, testcase XML or other instrumentation evidence) followed by loss of progress or watchdog termination |
| Runtime crash | `FATAL EXCEPTION`, an ANR in this application, process termination or system-server evidence after execution begins |
| Test failure | JUnit XML reports failed testcases and no app-scoped crash or ANR evidence is present; foreign-process ANRs are recorded but do not decide this |
| Build/configuration failure | Compilation, dependency resolution or Gradle configuration errors |
| Result-verification failure | Gradle succeeds but the verifier rejects the results; the current attempt's XML and marker evidence is still recorded in the summary |
| Unknown | Missing, incomplete or conflicting evidence |

Only the confirmed installer-failure classification can authorize an inner
retry, subject to every guard above. The outer wrapper retries only the
separately authorized pre-test installation stall or API 24 pre-test connected
stall described in the retry-layer table; the new classification establishes
where progress stopped, not the exact blocked installation operation.
`Running tests on devices` alone is never installation evidence and is never
sufficient for the connected fallback either: a
watchdog is classified as a suspected installation stall only when the Gradle
log, logcat stream or diagnostic snapshot shows an actual install/dexopt action
(for example `Installing APK`, `Installing APKs`, `Performing streamed install`
or a `PackageManager` install/dexopt line) bound on the same line to the exact
CountryTracker application/test package (with a real name boundary) or one of
its debug/test APK files. A connected task banner elsewhere in the file does not
authorize an unrelated APK, and a bare `PackageManager` package line without an
APK path is not enough. Unrelated package activity
(`No package com.example.other installed`, `uninstall com.example.other`,
`dexopt ... com.example.other.apk`) is not installation evidence. Recognized
test progress (`Starting N tests on ...`), native fatal signals, runtime
crashes/ANRs (including the test process), `INSTRUMENTATION_FAILED`,
`Process crashed`, assertion errors and terminal Gradle `BUILD FAILED` output
explicitly veto the watchdog authorization; these conflict checks apply to all
three evidence sources. The terminal footer does not veto an explicit
connected-test installer exception for the inner retry, while genuine
independent build/dependency errors still do. Raw evidence is preserved rather than reduced to an
exhaustive shell classifier.

## Result verification

Exactly one verification runs inside the wrapper after a successful Gradle
invocation, bounded by `INSTRUMENTED_VERIFY_TIMEOUT` (default 60 seconds).
Expiry is a terminal verification failure, never a retry.
`scripts/ci/verify-instrumented-results.py` is shared by both APIs:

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

The verifier rejects any non-regular XML input (for example a named pipe)
without opening it, so a blocking result path cannot consume the job budget.

## Historical findings

| Incident | Finding |
|---|---|
| API 24 runs `49376052439` and `49442980765` | Readiness succeeded; evidence supports a pre-test streamed APK installation stall, with PackageManager shell errors following watchdog termination |
| API 37 runs `49423509132` and `49376052439` | Job-level cancellation during the device phase without sufficient runtime diagnostics to identify the cause |
| API 37 run `49525243916` | `WorldMapColoringTest.worldMap_inLandscapeOrientation_isDisplayed` started at 11:13:36; the activity was recreated for landscape at 11:13:38 and then nothing happened for 17 minutes (idle app, only GC) until the 20-minute watchdog killed Gradle. The test thread was blocked in something unbounded, probably `composeTestRule.waitForIdle()` or `composeTestRule.activity` after the rotation, but no thread dump existed. The HeroCard animation fix was present in this run, so the animation hypothesis does not explain the API 37 hang |
| API 37 run `49545753400` (head `ed9b3e3`) | Same test stalled again; the stall dump (SIGQUIT via `run-as`) captured the stacks. The **instrumentation thread** was blocked in `WorldMapColoringTest.worldMap_inLandscapeOrientation_isDisplayed` line 59 (`composeTestRule.waitUntil`) -> `fetchSemanticsNodes` -> `AndroidComposeUiTestEnvironment.waitForIdle` -> `Espresso.onIdle` (waiting on a FutureTask). The **main thread** was `Runnable` and had accumulated about 280 s of CPU time; it was sampled executing Espresso `loopMainThreadUntilIdle` -> `ComposeIdlingResource.isIdleNow` -> `checkLayoutBusy`, iterating the Compose roots. A single sample cannot attribute the cumulative CPU time to a specific idle check, and the `waitUntil` timeout cannot fire because the wait happens inside `waitForIdle` |
| PR #163 | Reported system crash after 136 of 192 tests; distinct from boot and pre-test installation failures |
| API 37 job `152198239506` | Successful comparison with approximately four minutes of connected execution |

The API 24 evidence includes both first-APK and second-APK installation stalls,
no observed test starts, and PackageManager shell write failures when the
watchdog terminated the host process. Those historical runs predate the
explicit outer-retry authorization and cannot be reclassified retroactively.

The December 20–31 incidents add two concrete findings. Six API 24 watchdog
expiries exited `124` after approximately 722 seconds, reported no started
test, healthy capture and no connected XML, and were classified `unknown`.
Three of the six have extracted artifacts that establish the exact
`> Task :app:connectedDebugAndroidTest` / `Running tests on devices: test(AVD)
- 7.0` Gradle tail, `free_cache` activity from `installd`, an online
`emulator-5554` at diagnostics time, and no package-bound installation log
line; the other three establish consistent summaries but not complete
eligibility. Separately, three earlier authorized retries finished in 20–45
seconds with `no executed instrumented tests found`; the issue comment for run
`51429186969` reports that the documented retry failed with
`INSTALL_FAILED_ALREADY_EXISTS` because the stalled first installation had
landed on the device and the retry started without removing it. The new
connected-stall fallback and bounded package cleanup address both demonstrated
limitations while the verifier continues to reject empty results.
The installation timeout is intended to convert a supported installation stall
into an explicit, earlier installer failure before the inner watchdog expires;
the outer layer retries a watchdog expiry only when current evidence positively
establishes either a pre-test connected installation stall or the API 24
pre-test connected-setup stall with a positively online device, without
conflicting failure evidence.

## Remaining hypotheses

Observations and hypotheses are deliberately separated:

- **Observation:** `CountryDetailScreenTest.heroCard_displaysWithAnimationsEnabled`
  used to mutate the global `animator_duration_scale` through
  `uiAutomation.executeShellCommand(...).close()` and restore it in `finally`,
  with a fixed propagation sleep. Closing the returned descriptor does not wait
  for the shell command, so the set and restore were unsynchronized.
- **Hypothesis (unproven for API 24):** that mutation contributed to historical
  runtime hangs or crashes. The animation test now passes an explicit policy
  input, so it no longer touches device-global state. The hypothesis is refuted
  for the API 37 hang in run `49525243916`: the fix was present and the hang
  still happened. Its contribution to earlier API 24 failures cannot be proven
  from the available logs.
- **Proven limitation (now addressed):** the old classifier required
  package-bound installation provenance and therefore did not classify the
  December connected-setup stall evidence; the issue comment for run
  `51429186969` attributes the leftover package to the stalled first
  installation, which caused the retry to be rejected. The new evidence and
  cleanup contract addresses those classifier/recovery gaps without claiming
  the underlying platform cause.
- **Unresolved:** the underlying cause of the API 24 installer blockage.
- **Strong inference, not proof:** the blockage occurs during connected APK
  installation or closely associated setup (`free_cache` is consistent with
  preparation for installation, not package-bound proof), but the exact blocked
  PackageManager/installd/adb call is unknown.
- **Unresolved:** the installer timeout may not interrupt every blocked
  transport or cleanup path.
- **Candidates for API 37:** snapshot restoration, graphics emulation,
  Compose/Espresso idling, dialogs and IME behavior.
- **Observation (API 37):** the stall dump in run `49545753400` shows the
  instrumentation thread waiting in `waitForNextChoreographerFrame` through
  `Espresso.onIdle`, while the main thread spins in Espresso ->
  `ComposeIdlingResource.isIdleNow`. The recreated `MainActivity` window was
  RESUMED, visible and focused, and had completed its post-relaunch draw.
- **Root cause (high confidence, callback loss inferred):** Compose UI Test
  1.13.0's `waitForNextChoreographerFrame` captures one root view and posts a
  frame callback on it. `WorldMapColoringTest` requested rotation and then
  synchronized with Compose while the activity was being recreated; when the
  callback was queued on the detached portrait view it could never complete,
  and the outer frame loop kept synchronizing with Espresso. Upstream AndroidX
  changed precisely this code and the fix is present in 1.14.0-alpha02. The
  captured stack and the activity timing support this explanation; the exact
  interleaving is inferred because the dump cannot show the captured view.
- **App not at fault:** the map canvas, splash screen, insets/IME, pager and
  adaptive layout paths show no repeated invalidation, and the recreated window
  drew normally. No production change is warranted.
- **Fix:** a lifecycle-aware rotation barrier in the test. It requests the
  orientation through `ActivityScenario`, observes the replacement
  `MainActivity` RESUMED in landscape through
  `ActivityLifecycleMonitorRegistry`, waits (bounded, 15 seconds) for the
  decor view's first layout/pre-draw, and only then resumes Compose queries.
  The original requested orientation is restored through the same barrier,
  scoped to the rotation test instead of an asynchronous `@After` reset.
- **Historical note (removed known wart):** the dump used to fall back to
  `adb root`, which restarts adbd and killed the stalled Gradle run early
  (exit 1, reported as an adb transport failure instead of a runtime/test
  hang). That fallback destroyed the evidence it was meant to collect. On
  debuggable images `su 0` reads `/data/anr` without restarting the daemon, and
  a denied `su` simply leaves the trace unavailable while the activity and
  window dumps are still collected.

To distinguish failure classes from artifacts: boot/readiness failures show
failed adb, boot-completion or package-manager probes before Gradle; installer
failures show connected-phase installation evidence without `TestRunner`
markers; runtime hangs show started tests followed by lost progress; runtime
crashes show `FATAL EXCEPTION`, an ANR in this application or process-death
evidence after execution begins; JUnit failures without such evidence are
reported as test failures, and foreign-process ANRs are recorded separately;
anything else is reported as unknown rather than guessed.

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
conflicts, non-ordinary exit statuses, large logs, preservation failure
including a forced `mv` failure and a budget that crosses or exhausts during
second-capture or later retry preparation while returning the first status),
watchdog expiry and classification with XML evidence, verification-failure
summaries that retain the current attempt's evidence, verification timeouts on
both successful Gradle paths, successful Gradle with a non-regular XML path,
diagnostic write failures that preserve the Gradle status, bounded diagnostics
and interruption cleanup. Stall-monitor fixtures cover an unmatched `started:`
line triggering exactly one `pidof`/`run-as kill -3`/`run-as` ANR read, no dump
when the last test line is `finished:` or when `TestRunner:` lines keep
arriving, suite-level `run started:` plus failed-and-finished tests not hiding a
later unmatched start, `dumpsys` still collected when SIGQUIT is denied,
`su 0` trace retrieval only after `run-as` retrieval fails on a debuggable
image, `su` denial recorded while activity/window dumps are retained, no `su`
attempt on a non-debuggable image, no remote read of an unsafe ANR filename,
no `adb root`/`wait-for-device`/`pull /data/anr` in any stall scenario, a failed
dump that preserves the watchdog exit status, no surviving dump descendants
after the monitor's process group is stopped, monitor cleanup on success,
failure, watchdog and interruption, and a monitor-log allocation failure that
leaves Gradle running. The fake capture publishes a ready marker after its
initial output, and fake Gradle waits for it under a bounded deadline, so
artificial capture-startup delays cannot produce a spurious "capture
unavailable" veto; the explicit missing-capture fixture remains separate.
`python3 scripts/ci/verify-instrumented-results.py --self-test` keeps the
verifier semantics covered, including rejection of a non-regular XML input.
`python3 scripts/tests/test_run_instrumented_retry.py` covers the outer policy:
canonical path resolution (intermediate and leaf symlinks, repeated-separator
aliases, nested aliases, relative segments and sentinel preservation), stale
diagnostics cleanup, every published watchdog veto, both authorized stall
signatures and their exact evidence fields, duplicate/missing/contradictory
fields, bounded cleanup order and package absence verification, cleanup failure
and hang handling, device ambiguity and explicit serial selection, archive and
connected-results preservation failures, and integration cases where the real
outer wrapper invokes the real inner wrapper through the fake Gradle/adb
sandbox with a custom diagnostics directory. The inner-wrapper fixtures now
include the exact observed API 24 connected-setup signature with and without
`free_cache`, its positive/negative classifier matrix, bounded device-state
probes and timeouts, active-stall package/installer/storage probes, generated
file cleanup and late diagnostic-snapshot conflicts. Emulator acceptance still
requires a KVM-capable CI run: a normal API 24 run must show one Gradle
execution and no cleanup; a controlled pre-test stall must show the connected
classification, online device state, bounded cleanup and exactly one fresh
complete-inventory execution; genuine failures and API 37.0 coverage runs must
not trigger the outer retry or package cleanup.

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
