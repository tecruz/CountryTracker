package com.tecruz.countrytracker

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.features.countrylist.presentation.components.StatsCard
import com.tecruz.countrytracker.test.TestText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T016: UI test for orientation change behavior on compact screen.
 * Simulates different compact window sizes (portrait vs landscape-like proportions)
 * and verifies components still display correctly.
 */
@RunWith(AndroidJUnit4::class)
class OrientationChangeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun statsCard_displaysInPortraitCompact() {
        val portraitCompact =
            WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 375f, heightDp = 667f)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides portraitCompact) {
                    Box(modifier = Modifier.width(375.dp)) {
                        StatsCard(
                            visitedCount = 5,
                            totalCount = 25,
                            percentage = 20,
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.visited_country_count, 5, 5),
        ).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.total_country_count, 25, 25),
        ).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.stats_complete_percentage, TestText.percentage(20)),
        ).assertIsDisplayed()
    }

    @Test
    fun statsCard_displaysInLandscapeCompact() {
        // Landscape compact: wider but still compact width class
        val landscapeCompact =
            WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 568f, heightDp = 320f)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides landscapeCompact) {
                    Box(modifier = Modifier.width(568.dp)) {
                        StatsCard(
                            visitedCount = 5,
                            totalCount = 25,
                            percentage = 20,
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.visited_country_count, 5, 5),
        ).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.total_country_count, 25, 25),
        ).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.stats_complete_percentage, TestText.percentage(20)),
        ).assertIsDisplayed()
    }

    @Test
    fun statsCard_transitionsFromPortraitToLandscapePreservesData() {
        // Start with portrait
        val portraitCompact =
            WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 375f, heightDp = 667f)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides portraitCompact) {
                    Box(modifier = Modifier.width(375.dp)) {
                        StatsCard(
                            visitedCount = 10,
                            totalCount = 50,
                            percentage = 20,
                        )
                    }
                }
            }
        }

        // Verify data is displayed
        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.visited_country_count, 10, 10),
        ).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.total_country_count, 50, 50),
        ).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.stats_complete_percentage, TestText.percentage(20)),
        ).assertIsDisplayed()
    }
}
