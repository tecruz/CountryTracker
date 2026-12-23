package com.tecruz.countrytracker

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.features.countrylist.presentation.components.CountryListItem
import com.tecruz.countrytracker.features.countrylist.presentation.components.FilterChips
import com.tecruz.countrytracker.features.countrylist.presentation.components.SearchBar
import com.tecruz.countrytracker.features.countrylist.presentation.components.StatsCard
import com.tecruz.countrytracker.test.TestText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem as CountryListItemModel

@RunWith(AndroidJUnit4::class)
class CountryListScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testCountry = CountryListItemModel(
        code = "US",
        name = "United States",
        region = "North America",
        visited = false,
        flagEmoji = "\uD83C\uDDFA\uD83C\uDDF8",
    )

    private val visitedCountry = CountryListItemModel(
        code = "FR",
        name = "France",
        region = "Europe",
        visited = true,
        flagEmoji = "\uD83C\uDDEB\uD83C\uDDF7",
    )

    @Test
    fun statsCard_displaysCorrectValues() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                StatsCard(
                    visitedCount = 10,
                    totalCount = 50,
                    percentage = 20,
                )
            }
        }

        composeTestRule
            .onNodeWithContentDescription(TestText.plural(R.plurals.visited_country_count, 10, 10))
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithContentDescription(TestText.plural(R.plurals.total_country_count, 50, 50))
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithContentDescription(
                TestText.str(R.string.stats_complete_percentage, TestText.percentage(20)),
            )
            .assertIsDisplayed()
    }

    @Test
    fun searchBar_acceptsInput() {
        var searchQuery = ""

        composeTestRule.setContent {
            CountryTrackerTheme {
                SearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                )
            }
        }

        composeTestRule.onNodeWithContentDescription(TestText.str(R.string.content_desc_search_countries))
            .assertIsDisplayed()
    }

    @Test
    fun filterChips_displayAllRegions() {
        val regions = listOf(Region.EUROPE, Region.ASIA)

        composeTestRule.setContent {
            CountryTrackerTheme {
                FilterChips(
                    allRegions = regions,
                    selectedRegion = Region.ALL,
                    showOnlyVisited = false,
                    onToggleVisited = {},
                    onRegionSelect = {},
                )
            }
        }

        composeTestRule.onNodeWithText(TestText.regionLabel(Region.EUROPE)).assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.regionLabel(Region.ASIA)).assertIsDisplayed()
    }

    @Test
    fun filterChips_visitedOnlyCanBeToggled() {
        var showOnlyVisited = false

        composeTestRule.setContent {
            CountryTrackerTheme {
                FilterChips(
                    allRegions = emptyList(),
                    selectedRegion = Region.ALL,
                    showOnlyVisited = showOnlyVisited,
                    onToggleVisited = { showOnlyVisited = !showOnlyVisited },
                    onRegionSelect = {},
                )
            }
        }

        composeTestRule.onNodeWithText(TestText.str(R.string.filter_visited_only)).performClick()
        assert(showOnlyVisited)
    }

    @Test
    fun countryListItem_displaysCountryInfo() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CountryListItem(
                    country = testCountry,
                    onClick = {},
                )
            }
        }

        composeTestRule
            .onNodeWithContentDescription(TestText.countryName("US", "United States"), substring = true)
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithContentDescription(TestText.regionLabel("North America"), substring = true)
            .assertIsDisplayed()
    }

    @Test
    fun countryListItem_showsVisitedIndicator() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CountryListItem(
                    country = visitedCountry,
                    onClick = {},
                )
            }
        }

        composeTestRule
            .onNodeWithContentDescription(TestText.countryName("FR", "France"), substring = true)
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithContentDescription(TestText.str(R.string.content_desc_visited), substring = true)
            .assertIsDisplayed()
    }

    @Test
    fun countryListItem_clickTriggersCallback() {
        var clicked = false

        composeTestRule.setContent {
            CountryTrackerTheme {
                CountryListItem(
                    country = testCountry,
                    onClick = { clicked = true },
                )
            }
        }

        composeTestRule
            .onNodeWithContentDescription(TestText.countryName("US", "United States"), substring = true)
            .performClick()
        assert(clicked)
    }

    @Test
    fun filterChips_regionSelectionWorks() {
        var selectedRegion = Region.ALL

        composeTestRule.setContent {
            CountryTrackerTheme {
                FilterChips(
                    allRegions = listOf(Region.EUROPE, Region.ASIA),
                    selectedRegion = selectedRegion,
                    showOnlyVisited = false,
                    onToggleVisited = {},
                    onRegionSelect = { selectedRegion = it },
                )
            }
        }

        composeTestRule.onNodeWithText(TestText.regionLabel(Region.EUROPE)).performClick()
        assert(selectedRegion == Region.EUROPE)
    }
}
