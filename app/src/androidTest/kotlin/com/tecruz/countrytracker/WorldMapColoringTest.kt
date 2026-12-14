package com.tecruz.countrytracker

import android.content.pm.ActivityInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Test for verifying that countries are correctly colored on the world map
 * when marked as visited.
 *
 * The WorldMapCanvas uses semantic contentDescription to expose which countries
 * are currently marked as visited, enabling verification of map coloring state.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class WorldMapColoringTest {

    @get:Rule(order = 1)
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    fun setup() {
    }

    @After
    fun tearDown() {
        // Reset orientation to portrait after each test
        composeTestRule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    @Test
    fun worldMap_inLandscapeOrientation_isDisplayed() {
        // Wait for the app to load
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText("Country Tracker", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Switch to Map tab (Countries is now the default tab)
        composeTestRule.onNodeWithText("Map").performClick()

        // Verify the world map is displayed in portrait
        composeTestRule.waitUntil(timeoutMillis = 3000) {
            composeTestRule.onAllNodesWithTag("world_map")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("world_map").assertIsDisplayed()

        // Rotate to landscape orientation
        composeTestRule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE

        // Wait for rotation to complete and map to be displayed again
        composeTestRule.waitForIdle()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithTag("world_map")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("world_map").assertIsDisplayed()

        // Verify statistics are also accessible (may need to scroll)
        composeTestRule.onNodeWithContentDescription("complete", substring = true).assertExists()
    }

    @Test
    fun worldMap_whenCountryMarkedAsVisited_showsCountryCodeInSemantics() {
        // Wait for the app to load
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText("Country Tracker", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Countries tab is now the default tab, switch to Map tab to verify it exists
        composeTestRule.onNodeWithText("Map").performClick()

        // Verify the world map is displayed on the Map tab
        composeTestRule.waitUntil(timeoutMillis = 3000) {
            composeTestRule.onAllNodesWithTag("world_map")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("world_map").assertIsDisplayed()

        // Mark Germany as visited (this will switch to Countries tab internally)
        markCountryAsVisited("Germany", "DE")

        // Switch to Map tab
        composeTestRule.onNodeWithText("Map").performClick()

        // Wait for map to load
        composeTestRule.waitUntil(timeoutMillis = 3000) {
            composeTestRule.onAllNodesWithTag("world_map")
                .fetchSemanticsNodes().isNotEmpty()
        }

        // The map summary is localized and no longer dumps ISO codes.
        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionContains("visited countr", substring = true)

        // The accessible alternative still exposes the tracked country and
        // its visit state.
        composeTestRule.onNodeWithText("Show country list").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("map_country_list").performScrollToNode(hasTestTag("map_country_DE"))
        // The row merges its visible text; the visit state is announced as
        // text rather than a separate content description.
        composeTestRule.onNodeWithTag("map_country_DE")
            .assertTextContains("Visited", substring = true)
    }

    @Test
    fun worldMap_multipleCountriesVisited_showsAllCountryCodesInSemantics() {
        // Wait for the app to load
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText("Country Tracker", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Mark France as visited
        markCountryAsVisited("France", "FR")

        // Mark Italy as visited
        markCountryAsVisited("Italy", "IT")

        // Switch to Map tab
        composeTestRule.onNodeWithText("Map").performClick()

        // Wait for map to load
        composeTestRule.waitUntil(timeoutMillis = 3000) {
            composeTestRule.onAllNodesWithTag("world_map")
                .fetchSemanticsNodes().isNotEmpty()
        }

        // The map summary reflects the global visit set regardless of list filters.
        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionContains("visited countr", substring = true)

        composeTestRule.onNodeWithText("Show country list").performScrollTo().performClick()
        listOf("FR", "IT").forEach { code ->
            composeTestRule.onNodeWithTag("map_country_list").performScrollToNode(hasTestTag("map_country_$code"))
            composeTestRule.onNodeWithTag("map_country_$code")
                .assertTextContains("Visited", substring = true)
        }
    }

    /**
     * Helper function to mark a country as visited.
     */
    private fun markCountryAsVisited(countryName: String, countryCode: String) {
        // Switch to Countries tab
        composeTestRule.onNodeWithText("Countries").performClick()

        // Wait for Countries tab to load
        composeTestRule.waitUntil(timeoutMillis = 3000) {
            composeTestRule.onAllNodes(hasSetTextAction())
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Clear existing search text and enter new search
        composeTestRule.onNode(hasSetTextAction())
            .performTextReplacement(countryName)

        composeTestRule.waitForIdle()

        // Wait for search results
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithTag("country_item_$countryCode")
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Click on the country
        composeTestRule.onNodeWithTag("country_item_$countryCode").performClick()

        // Wait for detail screen
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithContentDescription("Navigate back")
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Check if already visited
        val alreadyVisited = composeTestRule
            .onAllNodesWithText("Mark as not visited", substring = true)
            .fetchSemanticsNodes().isNotEmpty()

        if (!alreadyVisited) {
            // Mark as visited
            composeTestRule.onNodeWithText("Mark as Visited").performClick()

            // Wait for date picker dialog and confirm
            composeTestRule.waitUntil(timeoutMillis = 3000) {
                composeTestRule.onAllNodesWithText("OK")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithText("OK").performClick()

            // Wait for status to change
            composeTestRule.waitUntil(timeoutMillis = 3000) {
                composeTestRule.onAllNodesWithText("Mark as not visited", substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
        }

        // Navigate back to list
        composeTestRule.onNodeWithContentDescription("Navigate back").performClick()

        // Wait for list screen
        composeTestRule.waitUntil(timeoutMillis = 3000) {
            composeTestRule.onAllNodesWithText("Country Tracker")
                .fetchSemanticsNodes().isNotEmpty()
        }
    }
}
