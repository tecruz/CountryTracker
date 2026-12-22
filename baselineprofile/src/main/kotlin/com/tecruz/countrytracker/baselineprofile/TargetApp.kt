package com.tecruz.countrytracker.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope

/** The application under test. Keep in sync with the applicationId in app/build.gradle.kts. */
internal const val TARGET_PACKAGE = "com.tecruz.countrytracker"

private const val SETTLE_TIMEOUT_MS = 2_000L

/**
 * Cold start from the launcher until the first frame is drawn.
 *
 * Shared by the profile generator and the benchmarks so a change to what counts
 * as "startup" is used consistently by both.
 */
internal fun MacrobenchmarkScope.coldStart() {
    pressHome()
    startActivityAndWait()
}

/**
 * Cold start plus a short settle window, so profile generation also captures
 * the first list composition and the asynchronous catalog read that follow the
 * first frame. Benchmarks use [coldStart] instead: startup timing is measured by
 * the platform and does not need this wait.
 */
internal fun MacrobenchmarkScope.coldStartUntilSettled() {
    coldStart()
    device.waitForIdle(SETTLE_TIMEOUT_MS)
}
