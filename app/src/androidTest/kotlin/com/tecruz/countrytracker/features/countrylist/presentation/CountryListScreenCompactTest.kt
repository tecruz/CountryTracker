package com.tecruz.countrytracker.features.countrylist.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.tecruz.countrytracker.LocalWindowSizeClass
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.core.presentation.CountryLocalization
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import com.tecruz.countrytracker.features.countrylist.presentation.components.CountryListItem
import com.tecruz.countrytracker.features.countrylist.presentation.components.FilterChips
import com.tecruz.countrytracker.features.countrylist.presentation.components.SearchBar
import com.tecruz.countrytracker.features.countrylist.presentation.components.StatsCard
import com.tecruz.countrytracker.test.TestText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T012: UI test for CountryListScreen components on compact screen (375dp).
 * Verifies that all components display properly without clipping on a compact screen.
 */
@RunWith(AndroidJUnit4::class)
class CountryListScreenCompactTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val compactWindowSizeClass =
        WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 375f, heightDp = 667f)

    private val testCountries = listOf(
        CountryListItem(
            code = "US",
            name = "United States of America",
            region = TestText.regionLabel("North America"),
            visited = false,
            flagEmoji = "\uD83C\uDDFA\uD83C\uDDF8",
        ),
        CountryListItem(
            code = "FR",
            name = TestText.countryName("FR", "France"),
            region = "Europe",
            visited = true,
            flagEmoji = "\uD83C\uDDEB\uD83C\uDDF7",
        ),
    )

    @Test
    fun statsCard_displaysCorrectlyOnCompact() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides compactWindowSizeClass) {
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

    @Test
    fun searchBar_displaysOnCompact() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides compactWindowSizeClass) {
                    Box(modifier = Modifier.width(375.dp)) {
                        SearchBar(
                            query = "",
                            onQueryChange = {},
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.content_desc_search_countries),
        ).assertIsDisplayed()
    }

    @Test
    fun countryListItem_displaysFullNameOnCompact() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides compactWindowSizeClass) {
                    Box(modifier = Modifier.width(375.dp)) {
                        CountryListItem(
                            country = testCountries[0],
                            onClick = {},
                        )
                    }
                }
            }
        }

        // Country name is localized by the app, so assert the full localized
        // name rather than the English metadata name.
        val locale = InstrumentationRegistry.getInstrumentation()
            .targetContext.resources.configuration.locales[0]
        val displayName = CountryLocalization.displayName("US", "United States of America", locale)
        composeTestRule.onNodeWithContentDescription(displayName, substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.regionLabel("North America"),
            substring = true,
        ).assertIsDisplayed()
    }

    @Test
    fun countryListItem_showsVisitedIndicatorOnCompact() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides compactWindowSizeClass) {
                    Box(modifier = Modifier.width(375.dp)) {
                        CountryListItem(
                            country = testCountries[1],
                            onClick = {},
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithContentDescription(
            TestText.countryName("FR", "France"),
            substring = true,
        ).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.content_desc_visited),
            substring = true,
        ).assertIsDisplayed()
    }

    @Test
    fun filterChips_displayOnCompact() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides compactWindowSizeClass) {
                    Box(modifier = Modifier.width(375.dp)) {
                        FilterChips(
                            allRegions = listOf(Region.EUROPE, Region.ASIA, Region.NORTH_AMERICA),
                            selectedRegion = Region.ALL,
                            showOnlyVisited = false,
                            onToggleVisited = {},
                            onRegionSelect = {},
                        )
                    }
                }
            }
        }

        // At minimum, the visited only chip and All chip should be visible
        composeTestRule.onNodeWithText(TestText.str(R.string.filter_visited_only)).assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.str(R.string.region_all)).assertIsDisplayed()
    }
}
