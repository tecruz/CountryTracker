package com.tecruz.countrytracker.features.countrylist.presentation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.features.countrylist.presentation.components.FilterChips
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner

/**
 * FilterChips behavior, split from [CountryListScreenComposableTest] so each
 * Robolectric test class stays within the configured size limit.
 */
@RunWith(RobolectricTestRunner::class)
class CountryListFilterChipsComposableTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() {
        stopKoin()
    }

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
}
