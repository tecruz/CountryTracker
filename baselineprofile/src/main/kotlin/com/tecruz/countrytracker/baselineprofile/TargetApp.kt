package com.tecruz.countrytracker.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until

/** The application under test. Keep in sync with the applicationId in app/build.gradle.kts. */
internal const val TARGET_PACKAGE = "com.tecruz.countrytracker"

/**
 * Resource ID of the settled country list. `CountryListScreen` sets this test
 * tag once every initial read has completed, and `MainActivity` exposes test
 * tags as resource IDs. Keep in sync with the app module.
 */
private const val COUNTRY_LIST_READY_TAG = "country_list_ready"

private const val SETTLE_TIMEOUT_MS = 10_000L

/**
 * Cold start from the launcher until the country list is usable.
 *
 * Shared by the profile generator and the benchmarks so what counts as
 * "startup" cannot drift between them.
 */
internal fun MacrobenchmarkScope.coldStart() {
    pressHome()
    startActivityAndWait()
    awaitCountryListReady()
}

/**
 * Waits for the app to reach a usable country list, and fails with a clear
 * message on timeout. A fixed sleep would make the profile and the benchmark
 * depend on emulator speed instead of the app's actual startup completion.
 */
private fun MacrobenchmarkScope.awaitCountryListReady() {
    val ready = device.wait(
        Until.hasObject(By.res(TARGET_PACKAGE, COUNTRY_LIST_READY_TAG)),
        SETTLE_TIMEOUT_MS,
    )
    check(ready) { "Country list did not become ready within $SETTLE_TIMEOUT_MS ms" }
}
