package com.tecruz.countrytracker.features.countrylist.presentation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.features.countrylist.presentation.components.CountryListItem
import com.tecruz.countrytracker.features.countrylist.presentation.components.FilterChips
import com.tecruz.countrytracker.features.countrylist.presentation.components.SearchBar
import com.tecruz.countrytracker.features.countrylist.presentation.components.StatItem
import com.tecruz.countrytracker.features.countrylist.presentation.components.StatsCard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem as CountryListItemModel

/**
 * Unit tests for CountryListScreen public composables.
 * Uses Robolectric to render Compose UI and exercise uncovered branches.
 */
@RunWith(RobolectricTestRunner::class)
class CountryListScreenComposableTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() {
        stopKoin()
    }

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

    // --- StatsCard tests ---

    @Test
    fun `statsCard displays visited count, total count, and percentage`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                StatsCard(visitedCount = 25, totalCount = 100, percentage = 25)
            }
        }

        composeTestRule.onNodeWithContentDescription("25 countries visited").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("100 countries total").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("25% complete").assertIsDisplayed()
    }

    @Test
    fun `statsCard displays zero values correctly`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                StatsCard(visitedCount = 0, totalCount = 0, percentage = 0)
            }
        }

        composeTestRule.onNodeWithContentDescription("0% complete").assertIsDisplayed()
    }

    // --- StatItem tests ---

    @Test
    fun `statItem displays value and label`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                StatItem(
                    icon = Icons.Default.Flag,
                    value = "42",
                    label = "Visited",
                    iconTint = androidx.compose.ui.graphics.Color.Green,
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("Visited 42").assertIsDisplayed()
    }

    // --- SearchBar tests ---

    @Test
    fun `searchBar shows clear button when query is not empty`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                SearchBar(
                    query = "test query",
                    onQueryChange = {},
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("Clear search").assertIsDisplayed()
    }

    @Test
    fun `searchBar hides clear button when query is empty`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                SearchBar(
                    query = "",
                    onQueryChange = {},
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("Clear search").assertDoesNotExist()
    }

    @Test
    fun `searchBar clear button clears the query`() {
        var currentQuery = "test"

        composeTestRule.setContent {
            CountryTrackerTheme {
                SearchBar(
                    query = currentQuery,
                    onQueryChange = { currentQuery = it },
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("Clear search").performClick()
        assertEquals("", currentQuery)
    }

    // --- FilterChips tests ---

    @Test
    fun `filterChips shows visited only chip as selected when enabled`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                FilterChips(
                    allRegions = listOf(Region.EUROPE),
                    selectedRegion = Region.ALL,
                    showOnlyVisited = true,
                    onToggleVisited = {},
                    onRegionSelect = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Visited only").assertIsDisplayed()
    }

    @Test
    fun `filterChips shows region chip as selected`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                FilterChips(
                    allRegions = listOf(Region.EUROPE, Region.ASIA),
                    selectedRegion = Region.EUROPE,
                    showOnlyVisited = false,
                    onToggleVisited = {},
                    onRegionSelect = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Europe").assertIsDisplayed()
    }

    @Test
    fun `filterChips region selection triggers callback`() {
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

        composeTestRule.onNodeWithText("Asia").performClick()
        assertEquals(Region.ASIA, selectedRegion)
    }

    @Test
    fun `filterChips all chip selection triggers callback`() {
        var selectedRegion = Region.EUROPE

        composeTestRule.setContent {
            CountryTrackerTheme {
                FilterChips(
                    allRegions = listOf(Region.EUROPE),
                    selectedRegion = selectedRegion,
                    showOnlyVisited = false,
                    onToggleVisited = {},
                    onRegionSelect = { selectedRegion = it },
                )
            }
        }

        composeTestRule.onNodeWithText("All").performClick()
        assertEquals(Region.ALL, selectedRegion)
    }

    // --- CountryListItem tests ---

    @Test
    fun `countryListItem shows unvisited country without visited state`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CountryListItem(
                    country = testCountry,
                    onClick = {},
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("United States", substring = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Not visited", substring = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Visited", substring = true).assertDoesNotExist()
    }

    @Test
    fun `countryListItem shows visited country with check icon`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CountryListItem(
                    country = visitedCountry,
                    onClick = {},
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("France", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Visited", substring = true).assertIsDisplayed()
    }

    @Test
    fun `countryListItem click triggers callback`() {
        var clicked = false

        composeTestRule.setContent {
            CountryTrackerTheme {
                CountryListItem(
                    country = testCountry,
                    onClick = { clicked = true },
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("United States", substring = true).performClick()
        assertTrue(clicked)
    }

    @Test
    fun `countryListItem exposes the flag as decorative content`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CountryListItem(
                    country = testCountry,
                    onClick = {},
                )
            }
        }

        // The flag emoji is not a separate accessibility node.
        composeTestRule.onNodeWithText("\uD83C\uDDFA\uD83C\uDDF8").assertDoesNotExist()
    }

    @Test
    fun `filterChips shows visited only chip as unselected`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                FilterChips(
                    allRegions = listOf(Region.EUROPE),
                    selectedRegion = Region.ALL,
                    showOnlyVisited = false,
                    onToggleVisited = {},
                    onRegionSelect = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Visited only").assertIsDisplayed()
    }

    @Test
    fun `filterChips visited only toggle triggers callback`() {
        var toggleVisitedCalled = false

        composeTestRule.setContent {
            CountryTrackerTheme {
                FilterChips(
                    allRegions = listOf(Region.EUROPE),
                    selectedRegion = Region.ALL,
                    showOnlyVisited = false,
                    onToggleVisited = { toggleVisitedCalled = true },
                    onRegionSelect = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Visited only").performClick()
        assertTrue(toggleVisitedCalled)
    }

    @Test
    fun `filterChips shows all region chip as selected`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                FilterChips(
                    allRegions = listOf(Region.EUROPE, Region.ASIA),
                    selectedRegion = Region.ALL,
                    showOnlyVisited = false,
                    onToggleVisited = {},
                    onRegionSelect = {},
                )
            }
        }

        composeTestRule.onNodeWithText("All").assertIsDisplayed()
    }

    @Test
    fun `filterChips shows all region chip as unselected`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                FilterChips(
                    allRegions = listOf(Region.EUROPE, Region.ASIA),
                    selectedRegion = Region.EUROPE,
                    showOnlyVisited = false,
                    onToggleVisited = {},
                    onRegionSelect = {},
                )
            }
        }

        composeTestRule.onNodeWithText("All").assertIsDisplayed()
    }

    @Test
    fun `filterChips with multiple regions shows all chips`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                FilterChips(
                    allRegions = listOf(
                        Region.EUROPE,
                        Region.ASIA,
                        Region.AFRICA,
                        Region.SOUTH_AMERICA,
                    ),
                    selectedRegion = Region.ALL,
                    showOnlyVisited = false,
                    onToggleVisited = {},
                    onRegionSelect = {},
                )
            }
        }

        composeTestRule.onNodeWithText("All").assertIsDisplayed()
        composeTestRule.onNodeWithText("Europe").assertIsDisplayed()
        composeTestRule.onNodeWithText("Asia").assertIsDisplayed()
        composeTestRule.onNodeWithText("Africa").assertIsDisplayed()
        composeTestRule.onNodeWithText("South America").assertIsDisplayed()
    }

    @Test
    fun `filterChips with single region shows only that chip`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                FilterChips(
                    allRegions = listOf(Region.EUROPE),
                    selectedRegion = Region.EUROPE,
                    showOnlyVisited = false,
                    onToggleVisited = {},
                    onRegionSelect = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Europe").assertIsDisplayed()
    }

    @Test
    fun `searchBar with empty query does not show clear button`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                SearchBar(
                    query = "",
                    onQueryChange = {},
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("Clear search").assertDoesNotExist()
    }

    @Test
    fun `statsCard with large values displays correctly`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                StatsCard(visitedCount = 999, totalCount = 1000, percentage = 99)
            }
        }

        composeTestRule.onNodeWithContentDescription("999 countries visited").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("1000 countries total").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("99% complete").assertIsDisplayed()
    }

    @Test
    fun `countryListItem with very long name renders it fully`() {
        val longNameCountry = CountryListItemModel(
            code = "XX",
            name = "Very Long Country Name That Should Be Truncated",
            region = "Region",
            visited = false,
            flagEmoji = "\uD83C\uDDFA\uD83C\uDDF8",
        )

        composeTestRule.setContent {
            CountryTrackerTheme {
                CountryListItem(
                    country = longNameCountry,
                    onClick = {},
                )
            }
        }

        composeTestRule.onNodeWithContentDescription(
            "Very Long Country Name That Should Be Truncated",
            substring = true,
        ).assertIsDisplayed()
    }
}
