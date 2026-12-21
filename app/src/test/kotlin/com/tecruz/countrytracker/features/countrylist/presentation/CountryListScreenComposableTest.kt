package com.tecruz.countrytracker.features.countrylist.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flag
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.tecruz.countrytracker.LocalWindowSizeClass
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.core.domain.repository.CountryRepository
import com.tecruz.countrytracker.features.countrylist.domain.GetCountryStatisticsUseCase
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryStatistics
import com.tecruz.countrytracker.features.countrylist.presentation.components.CountryListItem
import com.tecruz.countrytracker.features.countrylist.presentation.components.SearchBar
import com.tecruz.countrytracker.features.countrylist.presentation.components.StatItem
import com.tecruz.countrytracker.features.countrylist.presentation.components.StatsCard
import com.tecruz.countrytracker.test.ProvideLocale
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import java.text.NumberFormat
import java.util.Locale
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

    @Test
    fun `English completion boundaries match visible and spoken percentages`() {
        assertCompletionBoundaries(Locale.ENGLISH)
    }

    @Test
    fun `Portuguese completion boundaries match visible and spoken percentages`() {
        assertCompletionBoundaries(Locale.forLanguageTag("pt-PT"))
    }

    private fun assertCompletionBoundaries(locale: Locale) {
        val visited = MutableStateFlow(0)
        val total = MutableStateFlow(245)
        val repository = mockk<CountryRepository> {
            every { getVisitedCount() } returns visited
            every { getTotalCount() } returns total
        }
        val statisticsUseCase = GetCountryStatisticsUseCase(repository)
        var statistics by mutableStateOf(
            CountryStatistics(visitedCount = 0, totalCount = 245, percentage = 0),
        )

        composeTestRule.setContent {
            ProvideLocale(locale) {
                CountryTrackerTheme {
                    StatsCard(
                        visitedCount = statistics.visitedCount,
                        totalCount = statistics.totalCount,
                        percentage = statistics.percentage,
                    )
                }
            }
        }

        val completeLabel = if (locale.language == "pt") "concluído" else "complete"
        val percentFormat = NumberFormat.getPercentInstance(locale).apply {
            maximumFractionDigits = 0
        }
        val cases = listOf(
            Triple(0, 245, 0),
            Triple(1, 245, 1),
            Triple(244, 245, 99),
            Triple(245, 245, 100),
        )

        for ((visitedCount, totalCount, expectedPercentage) in cases) {
            visited.value = visitedCount
            total.value = totalCount

            val actual = runBlocking { statisticsUseCase().first() }
            assertEquals(
                "use case percentage for $visitedCount of $totalCount",
                expectedPercentage,
                actual.percentage,
            )
            // Render the real use-case result, never the expected value, so a
            // regression in the clamp is visible here as well.
            statistics = actual

            val percentageToken = percentFormat.format(expectedPercentage / 100.0)
            composeTestRule.onNodeWithText(percentageToken, useUnmergedTree = true)
                .assertIsDisplayed()
            composeTestRule.onNodeWithContentDescription("$percentageToken $completeLabel")
                .assertIsDisplayed()
        }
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

    // --- CountryListScreen integration tests ---

    private fun compactWindow(): WindowSizeClass =
        WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 375f, heightDp = 667f)

    private fun mediumWindow(): WindowSizeClass =
        WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 700f, heightDp = 900f)

    private val populatedCountries = listOf(
        CountryListItemModel(
            code = "US",
            name = "United States",
            region = "North America",
            visited = false,
            flagEmoji = "\uD83C\uDDFA\uD83C\uDDF8",
        ),
        CountryListItemModel(
            code = "FR",
            name = "France",
            region = "Europe",
            visited = true,
            flagEmoji = "\uD83C\uDDEB\uD83C\uDDF7",
        ),
        CountryListItemModel(
            code = "JP",
            name = "Japan",
            region = "Asia",
            visited = false,
            flagEmoji = "\uD83C\uDDEF\uD83C\uDDF5",
        ),
    )

    private fun populatedState(countries: List<CountryListItemModel> = populatedCountries) = CountryListState(
        countries = countries,
        allCountries = countries,
        visitedCountryCodes = countries.filter { it.visited }.map { it.code }.toSet(),
        visitedCount = countries.count { it.visited },
        totalCount = countries.size,
        percentage = if (countries.isEmpty()) 0 else countries.count { it.visited } * 100 / countries.size,
        allRegions = listOf(Region.EUROPE, Region.ASIA, Region.NORTH_AMERICA),
        isLoading = false,
        countriesStatus = DataReadStatus.Ready,
        statisticsStatus = DataReadStatus.Ready,
        visitedCodesStatus = DataReadStatus.Ready,
        regionsStatus = DataReadStatus.Ready,
    )

    @Test
    fun `restoring the list keeps the scroll position`() {
        val entries = (1..55).map {
            CountryListItemModel("Q$it", "Country ${100 + it}", "Europe", false, "XX")
        }
        val state = populatedState(countries = entries)
        val restorationTester = StateRestorationTester(composeTestRule)

        restorationTester.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides compactWindow()) {
                    CountryListScreen(state = state, onAction = {})
                }
            }
        }

        composeTestRule.onNodeWithTag("country_list").performScrollToIndex(35)
        composeTestRule.waitForIdle()
        val before = scrollPosition()
        assertTrue(before > 0f)

        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        assertEquals(before, scrollPosition(), 1f)
    }

    @Test
    fun `changing the window size keeps the list scroll position`() {
        val entries = (1..55).map {
            CountryListItemModel("Q$it", "Country ${100 + it}", "Europe", false, "XX")
        }
        var window by mutableStateOf(compactWindow())

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides window) {
                    CountryListScreen(state = populatedState(countries = entries), onAction = {})
                }
            }
        }

        composeTestRule.onNodeWithTag("country_list").performScrollToIndex(35)
        composeTestRule.waitForIdle()
        val before = scrollPosition()
        assertTrue(before > 0f)

        window = mediumWindow()
        composeTestRule.waitForIdle()
        window = compactWindow()
        composeTestRule.waitForIdle()

        assertEquals(before, scrollPosition(), 1f)
    }

    @Test
    fun `changing the search query scrolls the list back to the top`() {
        val entries = (1..55).map {
            CountryListItemModel("Q$it", "Country ${100 + it}", "Europe", false, "XX")
        }
        var state by mutableStateOf(populatedState(countries = entries))

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides compactWindow()) {
                    CountryListScreen(state = state, onAction = {})
                }
            }
        }

        composeTestRule.onNodeWithTag("country_list").performScrollToIndex(30)
        composeTestRule.waitForIdle()
        assertTrue(scrollPosition() > 0f)

        state = state.copy(searchQuery = "Q", debouncedSearchQuery = "Q")
        composeTestRule.waitForIdle()

        assertEquals(0f, scrollPosition(), 1f)
    }

    private fun scrollPosition(): Float = composeTestRule.onNodeWithTag("country_list")
        .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    @Test
    fun `search keyboard action retains query and clears focus`() {
        var query by mutableStateOf("Japan")
        var focusCleared = false
        val focusManager = object : FocusManager {
            override fun clearFocus(force: Boolean) {
                focusCleared = true
            }

            override fun moveFocus(focusDirection: FocusDirection): Boolean = false
        }

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalFocusManager provides focusManager) {
                    SearchBar(query = query, onQueryChange = { query = it })
                }
            }
        }

        composeTestRule.onNode(hasSetTextAction()).performClick()
        composeTestRule.onNode(hasSetTextAction()).performImeAction()
        composeTestRule.waitForIdle()

        assertEquals("Japan", query)
        assertTrue(focusCleared)
    }

    @Test
    fun `search clear still works after keyboard dismissal`() {
        var query by mutableStateOf("Japan")

        composeTestRule.setContent {
            CountryTrackerTheme {
                SearchBar(query = query, onQueryChange = { query = it })
            }
        }

        composeTestRule.onNode(hasSetTextAction()).performClick()
        composeTestRule.onNode(hasSetTextAction()).performImeAction()
        composeTestRule.onNodeWithContentDescription("Clear search").performClick()

        assertEquals("", query)
    }

    @Test
    fun `search field keeps focus and text when viewport shrinks across constrained threshold`() {
        var query by mutableStateOf("")
        var viewportHeight by mutableStateOf(600.dp)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides compactWindow()) {
                    Box(modifier = Modifier.height(viewportHeight)) {
                        CountryListScreen(
                            state = populatedState().copy(searchQuery = query),
                            onAction = { action ->
                                if (action is CountryListAction.OnSearchQueryChange) {
                                    query = action.query
                                }
                            },
                        )
                    }
                }
            }
        }

        composeTestRule.onNode(hasSetTextAction()).performClick()
        composeTestRule.onNode(hasSetTextAction()).performTextInput("Ja")
        composeTestRule.onNode(hasSetTextAction()).assertIsFocused()

        // Simulate the IME reducing the viewport below the 400dp fallback threshold.
        viewportHeight = 400.dp
        composeTestRule.waitForIdle()

        // The field must not be replaced by a new composition while typing.
        composeTestRule.onNode(hasSetTextAction()).assertIsFocused()
        composeTestRule.onNode(hasSetTextAction()).performTextInput("pan")

        assertEquals("Japan", query)
    }

    @Test
    fun `populated list scrolls to final country in compact layout`() {
        var clickedCode: String? = null

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides compactWindow()) {
                    CountryListScreen(
                        state = populatedState(),
                        onAction = { action ->
                            if (action is CountryListAction.OnCountryClick) {
                                clickedCode = action.code
                            }
                        },
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("country_list")
            .performScrollToNode(hasTestTag("country_item_JP"))
        composeTestRule.onNodeWithTag("country_item_JP").assertIsDisplayed().performClick()

        assertEquals("JP", clickedCode)
    }

    @Test
    fun `populated grid scrolls to final country in medium layout`() {
        var clickedCode: String? = null

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides mediumWindow()) {
                    CountryListScreen(
                        state = populatedState(),
                        onAction = { action ->
                            if (action is CountryListAction.OnCountryClick) {
                                clickedCode = action.code
                            }
                        },
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("country_grid")
            .performScrollToNode(hasTestTag("country_item_JP"))
        composeTestRule.onNodeWithTag("country_item_JP").assertIsDisplayed().performClick()

        assertEquals("JP", clickedCode)
    }

    @Test
    fun `constrained height keeps search filters and results reachable`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides compactWindow()) {
                    Box(modifier = Modifier.height(320.dp)) {
                        CountryListScreen(state = populatedState(), onAction = {})
                    }
                }
            }
        }

        composeTestRule.onNode(hasSetTextAction()).assertExists()
        composeTestRule.onNodeWithText("Visited only").assertExists()

        composeTestRule.onNodeWithTag("country_list")
            .performScrollToNode(hasTestTag("country_item_JP"))
        composeTestRule.onNodeWithTag("country_item_JP").assertIsDisplayed()
    }
}
