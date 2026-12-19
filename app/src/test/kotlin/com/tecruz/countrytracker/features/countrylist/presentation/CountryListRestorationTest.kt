package com.tecruz.countrytracker.features.countrylist.presentation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.tecruz.countrytracker.LocalWindowSizeClass
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.domain.model.Region
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem as CountryListItemModel

/** Scroll-position behavior across saved-state restoration and layout changes. */
@RunWith(RobolectricTestRunner::class)
class CountryListRestorationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() {
        try {
            stopKoin()
        } catch (_: IllegalStateException) {
            // Koin may not have been started.
        }
    }

    private fun compactWindow(): WindowSizeClass =
        WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 375f, heightDp = 667f)

    private fun mediumWindow(): WindowSizeClass =
        WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 700f, heightDp = 900f)

    private val entries = (1..55).map {
        CountryListItemModel("Q$it", "Country ${100 + it}", "Europe", false, "XX")
    }

    private fun populatedState() = CountryListState(
        countries = entries,
        allCountries = entries,
        totalCount = entries.size,
        allRegions = listOf(Region.EUROPE),
        isLoading = false,
        countriesStatus = DataReadStatus.Ready,
        statisticsStatus = DataReadStatus.Ready,
        visitedCodesStatus = DataReadStatus.Ready,
        regionsStatus = DataReadStatus.Ready,
    )

    @Test
    fun `restoring a filtered list keeps the scroll position through loading`() {
        assertFilteredRestorationKeepsPosition(tag = "country_list", window = compactWindow())
    }

    @Test
    fun `restoring a filtered grid keeps the scroll position through loading`() {
        assertFilteredRestorationKeepsPosition(tag = "country_grid", window = mediumWindow())
    }

    /**
     * The ViewModel's first state after restoration is a loading placeholder with
     * default filters. It must not be mistaken for the user changing the filter,
     * and the placeholder must not discard the restored position.
     */
    private fun assertFilteredRestorationKeepsPosition(tag: String, window: WindowSizeClass) {
        val ready = populatedState().copy(selectedRegion = Region.EUROPE)
        var state by mutableStateOf(ready)
        val restorationTester = StateRestorationTester(composeTestRule)

        restorationTester.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides window) {
                    CountryListScreen(state = state, onAction = {})
                }
            }
        }

        composeTestRule.onNodeWithTag(tag).performScrollToIndex(35)
        composeTestRule.waitForIdle()
        val before = scrollPosition(tag)
        assertTrue(before > 0f)

        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()
        state = CountryListState(isLoading = true)
        composeTestRule.waitForIdle()
        state = ready
        composeTestRule.waitForIdle()

        assertEquals(before, scrollPosition(tag), 1f)
    }

    private fun scrollPosition(tag: String): Float = composeTestRule.onNodeWithTag(tag)
        .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
}
