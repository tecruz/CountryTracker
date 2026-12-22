package com.tecruz.countrytracker.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Until
import java.util.regex.Pattern

/** The application under test. Keep in sync with the applicationId in app/build.gradle.kts. */
internal const val TARGET_PACKAGE = "com.tecruz.countrytracker"

/**
 * Terminal startup markers of the country list. `CountryListScreen` sets
 * exactly one of them, and `MainActivity` exposes test tags as resource IDs.
 * Keep in sync with the app module.
 */
private const val COUNTRY_LIST_READY_TAG = "country_list_ready"
private const val COUNTRY_LIST_ERROR_TAG = "country_list_error"

private val TERMINAL_MARKER: BySelector =
    By.res(Pattern.compile(".*country_list_(ready|error)"))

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
 * Waits once, with a bounded timeout, for either terminal startup marker, and
 * fails with a distinct message for an initial-load error and for a timeout. A
 * fixed sleep would make the profile and the benchmark depend on emulator speed
 * instead of the app's actual startup completion.
 */
private fun MacrobenchmarkScope.awaitCountryListReady() {
    val terminalMarkerShown = device.wait(
        Until.hasObject(TERMINAL_MARKER),
        SETTLE_TIMEOUT_MS,
    )
    check(terminalMarkerShown) {
        "Country list neither became ready nor reported an initial-load error " +
            "within $SETTLE_TIMEOUT_MS ms"
    }
    check(!device.hasObject(By.res(COUNTRY_LIST_ERROR_TAG))) {
        "Country list failed its initial load: $COUNTRY_LIST_ERROR_TAG was shown"
    }
    check(device.hasObject(By.res(COUNTRY_LIST_READY_TAG))) {
        "Country list showed a startup marker that is neither ready nor error"
    }
}
