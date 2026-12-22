package com.tecruz.countrytracker.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records the Baseline Profile and the Startup Profile for Country Tracker.
 *
 * The Startup Profile is the part that lets R8 place startup classes in the
 * primary dex; only startup journeys should set `includeInStartupProfile`.
 *
 * Requires a connected device or emulator on API 33+ (or a rooted API 28+
 * device), and a `benchmarkRelease` app build signed with a local key.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun startup() = baselineProfileRule.collect(
        packageName = TARGET_PACKAGE,
        includeInStartupProfile = true,
    ) {
        coldStartUntilSettled()
    }
}
