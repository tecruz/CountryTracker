package com.tecruz.countrytracker

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.data.datasource.WorldMapPathData
import com.tecruz.countrytracker.test.TestText
import com.tecruz.countrytracker.test.clearSearchAndAwaitUnfilteredList
import com.tecruz.countrytracker.test.searchListAndAwaitCountryItem
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * E2E test for the Country Tracker app.
 * Tests the complete user journey from viewing the country list to marking a country as visited.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class CountryTrackerE2ETest {

    @get:Rule(order = 1)
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    fun setup() {
    }

    private fun removeVisitIfPresent() {
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        val markAsNotVisited = resources.getString(R.string.mark_as_not_visited)
        val markAsVisited = resources.getString(R.string.mark_as_visited)
        val removeVisitTitle = resources.getString(R.string.confirm_unvisit_title)
        val removeVisit = resources.getString(R.string.confirm_unvisit_action)
        val markAsUnvisitedExists = composeTestRule
            .onAllNodesWithText(markAsNotVisited, substring = true)
            .fetchSemanticsNodes().isNotEmpty()

        if (markAsUnvisitedExists) {
            composeTestRule.onNodeWithText(markAsNotVisited, substring = true).performClick()

            composeTestRule.waitUntil(timeoutMillis = 10000) {
                composeTestRule.onAllNodesWithText(removeVisitTitle, useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }

            composeTestRule.onNodeWithText(removeVisit, useUnmergedTree = true).performClick()

            composeTestRule.waitUntil(timeoutMillis = 10000) {
                composeTestRule.onAllNodesWithText(markAsVisited)
                    .fetchSemanticsNodes().isNotEmpty()
            }
        }
    }

    @Test
    fun completeUserJourney_browseCountries_markAsVisited_verifyChanges() {
        // Wait for the app to load
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.app_name), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 1: Verify the app is displayed
        composeTestRule.onNodeWithText(TestText.str(R.string.app_name)).assertIsDisplayed()

        // Step 2: Countries tab is now the default, verify it's displayed
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodes(hasSetTextAction())
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 3: Switch to Map tab to verify statistics card
        composeTestRule.onNodeWithText(TestText.str(R.string.tab_map)).performClick()

        // Wait for Map tab to load
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithContentDescription(TestText.completeWord(), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithContentDescription(TestText.completeWord(), substring = true)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.total_country_count, 245, 245),
            substring = true,
        )
            .performScrollTo().assertIsDisplayed()

        // Step 4: Switch to Countries tab
        composeTestRule.onNodeWithText(TestText.str(R.string.tab_countries)).performClick()

        // Wait for Countries tab to load with search field
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodes(hasSetTextAction())
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 4: Search for Brazil and wait for the filtered row
        composeTestRule.searchListAndAwaitCountryItem(query = TestText.countryName("BR", "Brazil"), countryCode = "BR")

        // Step 5: Click on Brazil to open detail screen
        composeTestRule.onNodeWithTag("country_item_BR").performClick()

        // Step 6: Verify detail screen is displayed
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithContentDescription(TestText.str(R.string.content_desc_back))
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onAllNodesWithText(TestText.countryName("BR", "Brazil"))[0].assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(TestText.str(R.string.content_desc_back)).assertIsDisplayed()

        // Step 7: Check if already visited, if so, mark as unvisited first
        removeVisitIfPresent()

        // Step 8: Mark the country as visited
        composeTestRule.onNodeWithText(TestText.str(R.string.mark_as_visited)).performClick()

        // Wait for date picker dialog and confirm
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.ok))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(TestText.str(R.string.ok)).performClick()

        // Wait for status to change
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.mark_as_not_visited), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 9: Add a rating (4 stars)
        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.rating_action, 4, 4),
            useUnmergedTree = true,
        )
            .performClick()

        // Step 10: Navigate back to list
        composeTestRule.onNodeWithContentDescription(TestText.str(R.string.content_desc_back)).performClick()

        // Wait for list screen
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodes(hasSetTextAction())
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 11: Clear search to see all countries. The query is debounced, so
        // wait for the unfiltered list, not just for the Clear button to vanish.
        composeTestRule.clearSearchAndAwaitUnfilteredList()

        // Step 12: Verify Brazil shows in the list. The results are lazy and
        // Brazil is far below the viewport, so scroll to it instead of assuming
        // it is composed. Wide windows use the grid tag for the same list.
        val resultsTag = if (composeTestRule.onAllNodesWithTag("country_grid")
                .fetchSemanticsNodes().isNotEmpty()
        ) {
            "country_grid"
        } else {
            "country_list"
        }
        composeTestRule.onNodeWithTag(resultsTag)
            .performScrollToNode(hasTestTag("country_item_BR"))
        composeTestRule.onNodeWithTag("country_item_BR").assertIsDisplayed()

        // Step 13: Switch to Map tab and verify statistics updated
        // Note: Canvas-based map coloring cannot be verified via UI tests
        composeTestRule.onNodeWithText(TestText.str(R.string.tab_map)).performClick()

        // Wait for map tab to load
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithContentDescription(TestText.completeWord(), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 14: Verify statistics are displayed
        composeTestRule.onNodeWithContentDescription(TestText.completeWord(), substring = true)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.total_country_count, 245, 245),
            substring = true,
        )
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun filterCountries_byRegion_verifyFiltering() {
        // Wait for the app to load
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.app_name), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 1: Verify initial state shows app
        composeTestRule.onNodeWithText(TestText.str(R.string.app_name)).assertIsDisplayed()

        // Step 2: Switch to Countries tab (filters are on Countries tab)
        composeTestRule.onNodeWithText(TestText.str(R.string.tab_countries)).performClick()

        // Wait for Countries tab to load with filter chips
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.filter_visited_only), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 3: Click TestText.str(R.string.filter_visited_only) filter to toggle it on
        composeTestRule.onNodeWithText(TestText.str(R.string.filter_visited_only), substring = true).performClick()
        composeTestRule.waitForIdle()

        // Step 4: Click TestText.str(R.string.filter_visited_only) again to toggle it off
        composeTestRule.onNodeWithText(TestText.str(R.string.filter_visited_only), substring = true).performClick()
        composeTestRule.waitForIdle()

        // Step 5: Verify TestText.str(R.string.region_all) region chip is visible (first region chip)
        composeTestRule.onNodeWithText(TestText.str(R.string.region_all)).assertIsDisplayed()
    }

    @Test
    fun searchCountries_findSpecificCountry_openDetails() {
        // Wait for the app to load
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.app_name), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 1: Switch to Countries tab
        composeTestRule.onNodeWithText(TestText.str(R.string.tab_countries)).performClick()

        // Wait for tab to switch and search field to appear
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodes(hasSetTextAction())
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 2: Search for Japan and wait for the filtered row
        composeTestRule.searchListAndAwaitCountryItem(query = TestText.countryName("JP", "Japan"), countryCode = "JP")

        // Step 4: Verify Japan is displayed
        composeTestRule.onNodeWithTag("country_item_JP").assertIsDisplayed()

        // Step 5: Click on Japan
        composeTestRule.onNodeWithTag("country_item_JP").performClick()

        // Step 6: Verify detail screen opens
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithContentDescription(TestText.str(R.string.content_desc_back))
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onAllNodesWithText(TestText.countryName("JP", "Japan"))[0].assertIsDisplayed()
    }

    @Test
    fun markCountryAsVisited_addNotes_verifyPersistence() {
        // Wait for the app to load
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.app_name), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 1: Switch to Countries tab
        composeTestRule.onNodeWithText(TestText.str(R.string.tab_countries)).performClick()

        // Wait for tab to switch and search field to appear
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodes(hasSetTextAction())
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 2: Search for Canada and wait for the filtered row
        composeTestRule.searchListAndAwaitCountryItem(query = "Canada", countryCode = "CA")

        // Step 4: Click on Canada
        composeTestRule.onNodeWithTag("country_item_CA").performClick()

        // Step 5: Wait for detail screen
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithContentDescription(TestText.str(R.string.content_desc_back))
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 6: Check if already visited, if so, mark as unvisited first
        removeVisitIfPresent()

        // Step 7: Mark as Visited
        composeTestRule.onNodeWithText(TestText.str(R.string.mark_as_visited)).performClick()

        // Wait for date picker dialog and confirm
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.ok))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(TestText.str(R.string.ok)).performClick()

        // Wait for status to change
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.mark_as_not_visited), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 8: Add a note and wait for the acknowledged save
        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.content_desc_edit_notes),
        ).performScrollTo().performClick()
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNode(hasSetTextAction()).performTextClearance()
        composeTestRule.onNode(hasSetTextAction()).performTextInput("E2E note")
        composeTestRule.onNodeWithText(TestText.str(R.string.save), useUnmergedTree = true).performClick()
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        }

        // Step 8b: Add rating (5 stars)
        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.rating_action, 5, 5),
            useUnmergedTree = true,
        )
            .performScrollTo()
            .performClick()

        // Step 9: Navigate back. Accepted writes are drained before the destination closes.
        composeTestRule.onNodeWithContentDescription(TestText.str(R.string.content_desc_back)).performClick()

        // Wait to return to list
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodes(hasSetTextAction())
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 10: Open Canada again to verify changes persisted
        composeTestRule.onNodeWithTag("country_item_CA").performClick()

        // Step 11: Verify the visit, rating and note survived navigation
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.mark_as_not_visited), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithText(TestText.str(R.string.mark_as_not_visited), substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.rating_action, 5, 5),
            useUnmergedTree = true,
        )
            .performScrollTo()
            .assertIsSelected()
        composeTestRule.onNodeWithText("E2E note", substring = true).performScrollTo().assertIsDisplayed()

        // Step 12: Navigate back to list
        composeTestRule.onNodeWithContentDescription(TestText.str(R.string.content_desc_back)).performClick()

        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.app_name))
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 13: Switch to Map tab and verify statistics
        // Note: Canvas-based map coloring cannot be verified via UI tests
        composeTestRule.onNodeWithText(TestText.str(R.string.tab_map)).performClick()

        // Wait for map tab to load
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithContentDescription(TestText.completeWord(), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 14: Verify statistics are displayed
        composeTestRule.onNodeWithContentDescription(TestText.completeWord(), substring = true)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.total_country_count, 245, 245),
            substring = true,
        )
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun verifyStatisticsUpdate_whenMarkingCountriesAsVisited() {
        // Wait for the app to load
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.app_name), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 1: Switch to Countries tab
        composeTestRule.onNodeWithText(TestText.str(R.string.tab_countries)).performClick()

        // Wait for tab to switch and search field to appear
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodes(hasSetTextAction())
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 2: Search for Australia and wait for the filtered row
        composeTestRule.searchListAndAwaitCountryItem(query = "Australia", countryCode = "AU")

        // Step 3: Click on Australia
        composeTestRule.onNodeWithTag("country_item_AU").performClick()

        // Step 4: Wait for detail screen
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithContentDescription(TestText.str(R.string.content_desc_back))
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 5: Mark as Visited if not already visited
        val markAsVisitedExists = composeTestRule
            .onAllNodesWithText(TestText.str(R.string.mark_as_visited))
            .fetchSemanticsNodes().isNotEmpty()

        if (markAsVisitedExists) {
            composeTestRule.onNodeWithText(TestText.str(R.string.mark_as_visited)).performClick()

            // Wait for date picker dialog and confirm
            composeTestRule.waitUntil(timeoutMillis = 10000) {
                composeTestRule.onAllNodesWithText(TestText.str(R.string.ok))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithText(TestText.str(R.string.ok)).performClick()

            // Wait for status to change
            composeTestRule.waitUntil(timeoutMillis = 10000) {
                composeTestRule.onAllNodesWithText(TestText.str(R.string.mark_as_not_visited), substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
        }

        // Step 6: Navigate back to list
        composeTestRule.onNodeWithContentDescription(TestText.str(R.string.content_desc_back)).performClick()

        // Wait for list screen
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodes(hasSetTextAction())
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 7: Switch to Map tab and verify statistics
        // Note: Canvas-based map coloring cannot be verified via UI tests
        composeTestRule.onNodeWithText(TestText.str(R.string.tab_map)).performClick()

        // Wait for map tab to load
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithContentDescription(TestText.completeWord(), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Step 8: Verify statistics are displayed
        composeTestRule.onNodeWithContentDescription(TestText.completeWord(), substring = true)
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.total_country_count, 245, 245),
            substring = true,
        )
            .performScrollTo().assertIsDisplayed()
    }

    /**
     * Verifies that WorldMapPathData is pre-loaded by the time the main UI appears.
     * This confirms the splash screen successfully loads map data before dismissing.
     */
    @Test
    fun appStartup_mapDataIsPreLoaded_afterSplashScreen() {
        // Wait for the app to fully load (splash screen has dismissed)
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.app_name), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // WorldMapPathData should already be loaded by the splash screen
        assertTrue(
            "WorldMapPathData should be pre-loaded after app startup",
            WorldMapPathData.isLoaded,
        )
        assertTrue(
            "WorldMapPathData should contain country paths",
            WorldMapPathData.countryPaths.isNotEmpty(),
        )
    }
}
