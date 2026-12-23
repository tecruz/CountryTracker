package com.tecruz.countrytracker.features.countrylist.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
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
import com.tecruz.countrytracker.features.countrylist.presentation.components.SearchBar
import com.tecruz.countrytracker.features.countrylist.presentation.components.StatsCard
import com.tecruz.countrytracker.test.TestText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T030: UI test for CountryListScreen on medium screen (600dp).
 * T031: UI test for CountryListScreen on large screen (840dp).
 * Verifies components display correctly at tablet sizes.
 */
@RunWith(AndroidJUnit4::class)
class CountryListScreenMediumTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val mediumWindowSizeClass =
        WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 700f, heightDp = 900f)
    private val expandedWindowSizeClass =
        WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 900f, heightDp = 1200f)

    @Test
    fun statsCard_displaysOnMediumScreen() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides mediumWindowSizeClass) {
                    Box(modifier = Modifier.width(700.dp)) {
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
    fun statsCard_displaysOnExpandedScreen() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides expandedWindowSizeClass) {
                    Box(modifier = Modifier.width(900.dp)) {
                        StatsCard(
                            visitedCount = 15,
                            totalCount = 75,
                            percentage = 20,
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.visited_country_count, 15, 15),
        ).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.total_country_count, 75, 75),
        ).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.stats_complete_percentage, TestText.percentage(20)),
        ).assertIsDisplayed()
    }

    @Test
    fun countryListItem_displaysOnMediumScreen() {
        val testCountry = CountryListItem(
            code = "US",
            name = "United States of America",
            region = "North America",
            visited = true,
            flagEmoji = "\uD83C\uDDFA\uD83C\uDDF8",
        )

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides mediumWindowSizeClass) {
                    Box(modifier = Modifier.width(700.dp)) {
                        CountryListItem(
                            country = testCountry,
                            onClick = {},
                        )
                    }
                }
            }
        }

        val locale = InstrumentationRegistry.getInstrumentation()
            .targetContext.resources.configuration.locales[0]
        val displayName = CountryLocalization.displayName("US", "United States of America", locale)
        composeTestRule.onNodeWithContentDescription(displayName, substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.content_desc_visited),
            substring = true,
        ).assertIsDisplayed()
    }

    @Test
    fun searchBar_displaysOnExpandedScreen() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides expandedWindowSizeClass) {
                    Box(modifier = Modifier.width(900.dp)) {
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

    // --- Full-screen adaptive cases ---

    private val screenCountries = listOf(
        CountryListItem(
            code = "US",
            name = "United States",
            region = "North America",
            visited = false,
            flagEmoji = "\uD83C\uDDFA\uD83C\uDDF8",
        ),
        CountryListItem(
            code = "FR",
            name = "France",
            region = "Europe",
            visited = true,
            flagEmoji = "\uD83C\uDDEB\uD83C\uDDF7",
        ),
        CountryListItem(
            code = "JP",
            name = "Japan",
            region = "Asia",
            visited = false,
            flagEmoji = "\uD83C\uDDEF\uD83C\uDDF5",
        ),
    )

    // Enough items that the final row requires scrolling in every size class.
    private val gridCountries = List(48) { index ->
        CountryListItem(
            code = "C${index.toString().padStart(2, '0')}",
            name = "Country ${index.toString().padStart(2, '0')}",
            region = if (index % 2 == 0) "Asia" else "Europe",
            visited = index % 3 == 0,
            flagEmoji = "\uD83C\uDFF3",
        )
    }

    private fun gridItemTag(index: Int) = "country_item_C${index.toString().padStart(2, '0')}"

    private fun populatedState(
        countries: List<CountryListItem> = screenCountries,
        searchQuery: String = "",
        selectedRegion: Region = Region.ALL,
    ) = CountryListState(
        countries = countries,
        allCountries = countries,
        visitedCountryCodes = countries.filter { it.visited }.map { it.code }.toSet(),
        visitedCount = countries.count { it.visited },
        totalCount = countries.size,
        percentage = if (countries.isEmpty()) 0 else countries.count { it.visited } * 100 / countries.size,
        selectedRegion = selectedRegion,
        searchQuery = searchQuery,
        debouncedSearchQuery = searchQuery,
        allRegions = listOf(Region.ASIA, Region.EUROPE, Region.NORTH_AMERICA),
        isLoading = false,
        countriesStatus = DataReadStatus.Ready,
        statisticsStatus = DataReadStatus.Ready,
        visitedCodesStatus = DataReadStatus.Ready,
        regionsStatus = DataReadStatus.Ready,
    )

    /**
     * Asserts the actual placement of the first items: [expectedColumns] share the
     * first row, are ordered left-to-right, and the next item wraps to a new row.
     */
    private fun assertGridColumns(expectedColumns: Int) {
        val firstRow = (0 until expectedColumns).map { index ->
            composeTestRule.onNodeWithTag(gridItemTag(index)).fetchSemanticsNode().boundsInRoot
        }

        firstRow.forEach { assertEquals(firstRow.first().top, it.top, 1f) }
        firstRow.zipWithNext().forEach { (left, right) ->
            assertTrue("Expected a left-to-right item order", right.left > left.left)
        }

        val wrapped = composeTestRule.onNodeWithTag(gridItemTag(expectedColumns))
            .fetchSemanticsNode().boundsInRoot
        assertTrue("Expected item $expectedColumns to wrap to a new row", wrapped.top > firstRow.first().top)
    }

    @Test
    fun countryListScreen_mediumLayoutUsesTwoColumnGrid() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides mediumWindowSizeClass) {
                    CountryListScreen(state = populatedState(countries = gridCountries), onAction = {})
                }
            }
        }

        composeTestRule.onNodeWithTag("country_grid").assertIsDisplayed()
        assertGridColumns(expectedColumns = 2)

        composeTestRule.onNodeWithTag("country_grid")
            .performScrollToNode(hasTestTag(gridItemTag(gridCountries.lastIndex)))
        composeTestRule.onNodeWithTag(gridItemTag(gridCountries.lastIndex)).assertIsDisplayed()
    }

    @Test
    fun countryListScreen_expandedLayoutUsesThreeColumnGrid() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides expandedWindowSizeClass) {
                    CountryListScreen(state = populatedState(countries = gridCountries), onAction = {})
                }
            }
        }

        composeTestRule.onNodeWithTag("country_grid").assertIsDisplayed()
        assertGridColumns(expectedColumns = 3)

        composeTestRule.onNodeWithTag("country_grid")
            .performScrollToNode(hasTestTag(gridItemTag(gridCountries.lastIndex)))
        composeTestRule.onNodeWithTag(gridItemTag(gridCountries.lastIndex)).assertIsDisplayed()
    }

    @Test
    fun countryListScreen_filteredResultsRemainSelectable() {
        var clickedCode: String? = null

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides mediumWindowSizeClass) {
                    CountryListScreen(
                        state = populatedState(
                            countries = listOf(screenCountries.last()),
                            searchQuery = "Ja",
                            selectedRegion = Region.ASIA,
                        ),
                        onAction = { action ->
                            if (action is CountryListAction.OnCountryClick) {
                                clickedCode = action.code
                            }
                        },
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("country_item_JP").assertIsDisplayed().performClick()
        assertEquals("JP", clickedCode)
    }

    @Test
    fun countryListScreen_constrainedHeightKeepsControlsAndResultsReachable() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides mediumWindowSizeClass) {
                    Box(modifier = Modifier.height(320.dp)) {
                        CountryListScreen(state = populatedState(), onAction = {})
                    }
                }
            }
        }

        composeTestRule.onNode(hasSetTextAction()).assertExists()
        composeTestRule.onNodeWithText(TestText.str(R.string.filter_visited_only)).assertExists()

        composeTestRule.onNodeWithTag("country_grid")
            .performScrollToNode(hasTestTag("country_item_JP"))
        composeTestRule.onNodeWithTag("country_item_JP").assertIsDisplayed()
    }
}
