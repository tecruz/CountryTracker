package com.tecruz.countrytracker

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.features.countrydetail.presentation.CountryDetailAction
import com.tecruz.countrytracker.features.countrydetail.presentation.CountryDetailScreen
import com.tecruz.countrytracker.features.countrydetail.presentation.CountryDetailState
import com.tecruz.countrytracker.features.countrydetail.presentation.components.NotesDialog
import com.tecruz.countrytracker.features.countrydetail.presentation.model.CountryDetailUi
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import com.tecruz.countrytracker.features.countrylist.presentation.CountryListAction
import com.tecruz.countrytracker.features.countrylist.presentation.CountryListScreen
import com.tecruz.countrytracker.features.countrylist.presentation.CountryListState
import com.tecruz.countrytracker.features.countrylist.presentation.DataReadStatus
import com.tecruz.countrytracker.features.countrylist.presentation.components.CountryListItem
import com.tecruz.countrytracker.features.countrylist.presentation.components.StatsCard
import com.tecruz.countrytracker.test.TestText
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T060-T064: End-to-end adaptive layout tests.
 * Tests screen size transitions and edge cases across all breakpoints.
 */
@RunWith(AndroidJUnit4::class)
class AdaptiveLayoutE2ETest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val compactWindowSizeClass =
        WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 375f, heightDp = 667f)
    private val mediumWindowSizeClass =
        WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 700f, heightDp = 900f)
    private val expandedWindowSizeClass =
        WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 900f, heightDp = 1200f)

    private val testCountry = CountryListItem(
        code = "BR",
        name = TestText.countryName("BR", "Brazil"),
        region = "South America",
        visited = true,
        flagEmoji = "\uD83C\uDDE7\uD83C\uDDF7",
    )

    @Test
    fun endToEnd_compactToMediumTransition() {
        var windowSizeClass by mutableStateOf(compactWindowSizeClass)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    Box(modifier = Modifier.width(if (windowSizeClass == compactWindowSizeClass) 375.dp else 700.dp)) {
                        StatsCard(
                            visitedCount = 5,
                            totalCount = 75,
                            percentage = 7,
                        )
                    }
                }
            }
        }

        // Compact state
        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.visited_country_count, 5, 5),
        ).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.total_country_count, 75, 75),
        ).assertIsDisplayed()

        // Transition to medium
        windowSizeClass = mediumWindowSizeClass
        composeTestRule.waitForIdle()

        // Data preserved
        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.visited_country_count, 5, 5),
        ).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.plural(R.plurals.total_country_count, 75, 75),
        ).assertIsDisplayed()
    }

    @Test
    fun endToEnd_mediumToExpandedTransition() {
        var windowSizeClass by mutableStateOf(mediumWindowSizeClass)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    Box(modifier = Modifier.width(if (windowSizeClass == mediumWindowSizeClass) 700.dp else 900.dp)) {
                        CountryListItem(
                            country = testCountry,
                            onClick = {},
                        )
                    }
                }
            }
        }

        // Medium state. The row is one merged node, so its description
        // carries the country name and visit state together.
        composeTestRule.onNodeWithContentDescription(
            TestText.countryName("BR", "Brazil"),
            substring = true,
        ).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.content_desc_visited),
            substring = true,
        ).assertIsDisplayed()

        // Transition to expanded
        windowSizeClass = expandedWindowSizeClass
        composeTestRule.waitForIdle()

        // Content preserved
        composeTestRule.onNodeWithContentDescription(
            TestText.countryName("BR", "Brazil"),
            substring = true,
        ).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.content_desc_visited),
            substring = true,
        ).assertIsDisplayed()
    }

    @Test
    fun endToEnd_expandedToCompactTransition() {
        var windowSizeClass by mutableStateOf(expandedWindowSizeClass)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    Box(modifier = Modifier.width(if (windowSizeClass == expandedWindowSizeClass) 900.dp else 375.dp)) {
                        CountryListItem(
                            country = testCountry,
                            onClick = {},
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithContentDescription(
            TestText.countryName("BR", "Brazil"),
            substring = true,
        ).assertIsDisplayed()

        // Transition to compact (e.g., multi-window)
        windowSizeClass = compactWindowSizeClass
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithContentDescription(
            TestText.countryName("BR", "Brazil"),
            substring = true,
        ).assertIsDisplayed()
    }

    @Test
    fun endToEnd_fullCycleCompactMediumExpandedAndBack() {
        var windowSizeClass by mutableStateOf(compactWindowSizeClass)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    val width = when (windowSizeClass) {
                        compactWindowSizeClass -> 375.dp
                        mediumWindowSizeClass -> 700.dp
                        else -> 900.dp
                    }
                    Box(modifier = Modifier.width(width)) {
                        StatsCard(
                            visitedCount = 42,
                            totalCount = 75,
                            percentage = 56,
                        )
                    }
                }
            }
        }

        val visitedDescription = InstrumentationRegistry.getInstrumentation().targetContext.resources
            .getQuantityString(R.plurals.visited_country_count, 42, 42)

        // Compact
        composeTestRule.onNodeWithContentDescription(visitedDescription).assertIsDisplayed()

        // To medium
        windowSizeClass = mediumWindowSizeClass
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription(visitedDescription).assertIsDisplayed()

        // To expanded
        windowSizeClass = expandedWindowSizeClass
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription(visitedDescription).assertIsDisplayed()

        // Back to compact
        windowSizeClass = compactWindowSizeClass
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription(visitedDescription).assertIsDisplayed()
    }

    // --- Representative screen state across size transitions ---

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
            region = "Western Europe",
            visited = true,
            flagEmoji = "\uD83C\uDDEB\uD83C\uDDF7",
        ),
        CountryListItem(
            code = "JP",
            name = "Japan",
            region = "East Asia",
            visited = false,
            flagEmoji = "\uD83C\uDDEF\uD83C\uDDF5",
        ),
    )

    private val detailCountry = CountryDetailUi(
        code = "JP",
        name = "Japan",
        region = TestText.regionLabel("Asia"),
        visited = true,
        visitedDate = 1704067200000L,
        notes = "Beautiful temples and amazing food!",
        rating = 5,
        flagEmoji = "\uD83C\uDDEF\uD83C\uDDF5",
    )

    private fun listState(
        searchQuery: String = "Ja",
        selectedRegion: Region = Region.ASIA,
        showOnlyVisited: Boolean = true,
    ) = CountryListState(
        countries = screenCountries,
        allCountries = screenCountries,
        visitedCountryCodes = screenCountries.filter { it.visited }.map { it.code }.toSet(),
        visitedCount = screenCountries.count { it.visited },
        totalCount = screenCountries.size,
        percentage = screenCountries.count { it.visited } * 100 / screenCountries.size,
        selectedRegion = selectedRegion,
        searchQuery = searchQuery,
        debouncedSearchQuery = searchQuery,
        showOnlyVisited = showOnlyVisited,
        allRegions = listOf(Region.ASIA, Region.EUROPE, Region.NORTH_AMERICA),
        isLoading = false,
        countriesStatus = DataReadStatus.Ready,
        statisticsStatus = DataReadStatus.Ready,
        visitedCodesStatus = DataReadStatus.Ready,
        regionsStatus = DataReadStatus.Ready,
    )

    @Test
    fun endToEnd_sizeTransitions_preserveSearchAndFilters() {
        var windowSizeClass by mutableStateOf(compactWindowSizeClass)
        var searchQuery by mutableStateOf("Ja")
        var selectedRegion by mutableStateOf(Region.ALL)
        var showOnlyVisited by mutableStateOf(false)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryListScreen(
                        state = listState(
                            searchQuery = searchQuery,
                            selectedRegion = selectedRegion,
                            showOnlyVisited = showOnlyVisited,
                        ),
                        onAction = { action ->
                            when (action) {
                                is CountryListAction.OnSearchQueryChange -> searchQuery = action.query
                                is CountryListAction.OnRegionSelect -> selectedRegion = action.region
                                CountryListAction.OnToggleShowOnlyVisited -> showOnlyVisited = !showOnlyVisited
                                else -> Unit
                            }
                        },
                    )
                }
            }
        }

        // Drive the filters through the UI rather than supplying constant state.
        composeTestRule.onNodeWithText(TestText.str(R.string.filter_visited_only)).performClick()
        composeTestRule.onNode(hasText(TestText.regionLabel("Asia")) and hasClickAction()).performClick()

        fun assertFilterState() {
            composeTestRule.onNode(hasSetTextAction() and hasText("Ja")).assertExists()
            composeTestRule.onNodeWithText(TestText.str(R.string.filter_visited_only)).assertIsSelected()
            composeTestRule.onNode(hasText(TestText.regionLabel("Asia")) and hasClickAction()).assertIsSelected()
        }

        assertFilterState()

        windowSizeClass = mediumWindowSizeClass
        composeTestRule.waitForIdle()
        assertFilterState()

        windowSizeClass = expandedWindowSizeClass
        composeTestRule.waitForIdle()
        assertFilterState()

        // Complete the cycle back to compact.
        windowSizeClass = compactWindowSizeClass
        composeTestRule.waitForIdle()
        assertFilterState()
    }

    @Test
    fun endToEnd_sizeTransitions_keepFinalCountryReachable() {
        var windowSizeClass by mutableStateOf(compactWindowSizeClass)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryListScreen(
                        state = listState(searchQuery = "", selectedRegion = Region.ALL, showOnlyVisited = false),
                        onAction = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("country_list")
            .performScrollToNode(hasTestTag("country_item_JP"))
        composeTestRule.onNodeWithTag("country_item_JP").assertIsDisplayed()

        windowSizeClass = mediumWindowSizeClass
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("country_grid")
            .performScrollToNode(hasTestTag("country_item_JP"))
        composeTestRule.onNodeWithTag("country_item_JP").assertIsDisplayed()

        windowSizeClass = expandedWindowSizeClass
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("country_grid")
            .performScrollToNode(hasTestTag("country_item_JP"))
        composeTestRule.onNodeWithTag("country_item_JP").assertIsDisplayed()
    }

    @Test
    fun endToEnd_sizeTransition_keepsConfirmationOpenWithoutRemoval() {
        var windowSizeClass by mutableStateOf(compactWindowSizeClass)
        val actions = mutableListOf<CountryDetailAction>()

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = CountryDetailState(country = detailCountry, isLoading = false),
                        onAction = { actions += it },
                    )
                }
            }
        }

        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        val markAsNotVisited = resources.getString(R.string.mark_as_not_visited)
        val removeVisitTitle = resources.getString(R.string.confirm_unvisit_title)

        composeTestRule.onNodeWithText(markAsNotVisited).performScrollTo().performClick()
        composeTestRule.onNodeWithText(removeVisitTitle, useUnmergedTree = true).assertIsDisplayed()

        windowSizeClass = expandedWindowSizeClass
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(removeVisitTitle, useUnmergedTree = true).assertIsDisplayed()
        assertTrue(actions.isEmpty())
    }

    @Test
    fun endToEnd_notesDraftRestoredDuringRecreation() {
        val restorationTester = StateRestorationTester(composeTestRule)
        restorationTester.setContent {
            CountryTrackerTheme {
                NotesDialog(
                    currentNotes = "Original notes",
                    onDismiss = {},
                    onSave = {},
                )
            }
        }

        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Draft survives recreation")
        restorationTester.emulateSavedInstanceStateRestore()

        composeTestRule.onNodeWithText("Draft survives recreation", useUnmergedTree = true).assertExists()
    }
}
