package com.tecruz.countrytracker.features.countrylist.presentation

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import com.tecruz.countrytracker.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Filtered viewport preservation through the real navigation back stack and
 * actual activity recreation, using the production host and catalog.
 *
 * Unlike [CountryListRestorationTest], these cases do not emulate saved state:
 * they return from a real detail destination and recreate the activity.
 */
@RunWith(RobolectricTestRunner::class)
class CountryListNavigationRestorationTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @After
    fun tearDown() {
        try {
            stopKoin()
        } catch (_: IllegalStateException) {
            // Koin may not have been started.
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w400dp-h800dp")
    fun filteredListPreservesViewportAfterDetailAndBack() {
        assertViewportSurvivesDetailNavigation("country_list")
    }

    @Test
    @Config(qualifiers = "en-rUS-w700dp-h900dp")
    fun filteredGridPreservesViewportAfterDetailAndBack() {
        assertViewportSurvivesDetailNavigation("country_grid")
    }

    @Test
    @Config(qualifiers = "en-rUS-w400dp-h800dp")
    fun filteredListPreservesViewportAfterActivityRecreation() {
        assertViewportSurvivesRecreation("country_list")
    }

    @Test
    @Config(qualifiers = "en-rUS-w700dp-h900dp")
    fun filteredGridPreservesViewportAfterActivityRecreation() {
        assertViewportSurvivesRecreation("country_grid")
    }

    /** Fails unless the production catalog has produced the requested results layout. */
    private fun waitForResults(tag: String) {
        composeTestRule.waitUntil(timeoutMillis = 30_000) {
            composeTestRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun filterChipRow() = composeTestRule
        .onAllNodes(hasScrollToIndexAction() and hasAnyDescendant(hasText("Visited only")))
        // The pager also contains the chips; the chip row is the inner, later one.
        .onLast()

    private fun selectRegion(name: String) {
        filterChipRow().performScrollToNode(hasText(name))
        composeTestRule.onNodeWithText(name).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(name).assertIsSelected()
    }

    /**
     * The chip row is a horizontal LazyRow, so a restored or narrow layout may
     * not have composed the region chip. Scrolling it back into view only
     * touches the filter row, never the results viewport being asserted.
     */
    private fun assertRegionSelected(name: String) {
        if (composeTestRule.onAllNodesWithText(name).fetchSemanticsNodes().isEmpty()) {
            filterChipRow().performScrollToNode(hasText(name))
        }
        composeTestRule.onNodeWithText(name).assertIsSelected()
    }

    private fun scrollPosition(tag: String): Float = composeTestRule.onNodeWithTag(tag)
        .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    /**
     * Index 36 of the English-sorted European catalog: Norway. The production
     * catalog has 52 European entries, so this is a deep result, not the end.
     */
    private val deepEuropeanCountryCode = "NO"

    /**
     * Selects Europe, scrolls to a deep index in the filtered results and leaves
     * a partial-row offset. Index 36 is the regression target: the production
     * catalog has 52 European entries, so it is not clamped to the end.
     */
    private fun prepareFilteredViewport(tag: String): VisibleAnchor {
        waitForResults(tag)
        selectRegion("Europe")

        composeTestRule.onNodeWithTag(tag).performScrollToIndex(36)
        composeTestRule.waitForIdle()
        composeTestRule.scrollBy(tag, 17f)

        val anchor = composeTestRule.firstVisibleCountry(tag)
        assertNotNull("expected a visible country anchor", anchor)
        assertTrue("expected a partial-row offset, got ${anchor!!.offset}", anchor.offset > 1f)
        val scroll = scrollPosition(tag)
        assertTrue("expected the viewport to move away from the top, got $scroll", scroll > 0f)
        assertEquals(
            "expected the deep European result at index 36 to be the first visible anchor",
            deepEuropeanCountryCode,
            anchor.code,
        )
        composeTestRule.onNodeWithTag("country_item_$deepEuropeanCountryCode")
            .assertIsDisplayed()
        return anchor
    }

    private fun assertViewportSurvivesDetailNavigation(tag: String) {
        val before = prepareFilteredViewport(tag)

        // Click an already-visible country: no additional scrolling.
        composeTestRule.onNodeWithTag("country_item_${before.code}")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitUntil(timeoutMillis = 30_000) {
            composeTestRule.onAllNodesWithContentDescription("Navigate back").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithContentDescription("Navigate back").performClick()

        waitForResults(tag)
        composeTestRule.waitForIdle()

        assertRegionSelected("Europe")
        composeTestRule.assertAnchorRestored(tag, before)
        composeTestRule.onNodeWithTag("country_item_$deepEuropeanCountryCode")
            .assertIsDisplayed()
    }

    private fun assertViewportSurvivesRecreation(tag: String) {
        val before = prepareFilteredViewport(tag)
        val original = composeTestRule.activity

        composeTestRule.activityRule.scenario.recreate()
        composeTestRule.waitForIdle()
        assertNotSame("activity was not recreated", original, composeTestRule.activity)

        waitForResults(tag)
        composeTestRule.waitForIdle()

        assertRegionSelected("Europe")
        composeTestRule.assertAnchorRestored(tag, before)
        composeTestRule.onNodeWithTag("country_item_$deepEuropeanCountryCode")
            .assertIsDisplayed()
    }
}
