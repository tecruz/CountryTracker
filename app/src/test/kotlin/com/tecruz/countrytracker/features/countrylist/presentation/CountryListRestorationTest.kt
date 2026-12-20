package com.tecruz.countrytracker.features.countrylist.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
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
import org.robolectric.annotation.Config
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem as CountryListItemModel

/**
 * Scroll-position behavior across the real saved-state restoration sequence.
 *
 * Process recreation starts with the ViewModel's loading placeholder
 * ([CountryListState.isLoading] with [DataReadStatus.Loading] catalog status);
 * the restored filters and populated countries arrive afterwards. These tests
 * reproduce that order and exercise both the standard and constrained-height
 * layouts, including a layout switch during recreation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp")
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
        CountryListItemModel(
            code = "Q$it",
            name = "Country ${100 + it}",
            region = if (it % 3 == 0) "Asia" else "Europe",
            visited = it % 4 == 0,
            flagEmoji = "XX",
        )
    }

    private fun populatedState(region: Region = Region.ALL) = CountryListState(
        countries = entries,
        allCountries = entries,
        visitedCountryCodes = entries.filter { it.visited }.map { it.code }.toSet(),
        visitedCount = entries.count { it.visited },
        totalCount = entries.size,
        allRegions = listOf(Region.EUROPE, Region.ASIA),
        selectedRegion = region,
        isLoading = false,
        countriesStatus = DataReadStatus.Ready,
        statisticsStatus = DataReadStatus.Ready,
        visitedCodesStatus = DataReadStatus.Ready,
        regionsStatus = DataReadStatus.Ready,
        catalogStatus = DataReadStatus.Ready,
    )

    private fun loadingState() = CountryListState(
        isLoading = true,
        catalogStatus = DataReadStatus.Loading,
    )

    /**
     * Models cold process death: the source composition has already been
     * composed with its populated state and layout. During the restore only the
     * newly created composition observes the loading placeholder and the
     * destination layout; the source is never re-composed with them.
     */
    private class ScenarioState(
        initial: CountryListState,
        initialConstrained: Boolean,
        private val placeholder: CountryListState,
    ) {
        var value by mutableStateOf(initial)
            private set
        var constrained by mutableStateOf(initialConstrained)
            private set

        // Plain flags: changing them must not recompose the source composition,
        // which has already been composed and is about to be saved.
        private var restoring = false
        private var pendingConstrained = false

        // Incremented after the restore so the new composition re-reads the
        // real state even when the restored value equals the source value.
        private var generation by mutableStateOf(0)
        val coldReadStates = mutableListOf<CountryListState>()

        fun beginRestore(targetConstrained: Boolean) {
            restoring = true
            pendingConstrained = targetConstrained
        }

        fun endRestore() {
            restoring = false
            constrained = pendingConstrained
            generation++
        }

        fun readState(): CountryListState {
            generation
            val current = value
            val result = if (restoring) placeholder else current
            if (restoring) coldReadStates += result
            return result
        }

        fun readConstrained(): Boolean {
            generation
            val current = constrained
            return if (restoring) pendingConstrained else current
        }

        fun setState(state: CountryListState) {
            value = state
        }
    }

    private data class Scenario(val tester: StateRestorationTester, val state: ScenarioState)

    private fun setScenario(
        window: WindowSizeClass,
        startConstrained: Boolean,
        initial: CountryListState = populatedState(),
    ): Scenario {
        val holder = ScenarioState(initial, startConstrained, loadingState())
        val tester = StateRestorationTester(composeTestRule)
        tester.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides window) {
                    val state = holder.readState()
                    val constrained = holder.readConstrained()
                    Box(
                        modifier = if (constrained) {
                            Modifier.height(300.dp)
                        } else {
                            Modifier.fillMaxSize()
                        },
                    ) {
                        CountryListScreen(
                            state = state,
                            onAction = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        return Scenario(tester, holder)
    }

    /** The production loading placeholder must be the first restored composition. */
    private fun recreate(scenario: Scenario, constrained: Boolean, restored: CountryListState) {
        scenario.state.beginRestore(constrained)
        scenario.tester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()
        scenario.state.endRestore()
        composeTestRule.waitForIdle()
        scenario.state.setState(restored)
        composeTestRule.waitForIdle()
    }

    private fun scrollPosition(tag: String): Float = composeTestRule.onNodeWithTag(tag)
        .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun scrollBy(tag: String, pixels: Float) {
        composeTestRule.onNodeWithTag(tag)
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, pixels) }
        composeTestRule.waitForIdle()
    }

    private data class VisibleAnchor(val code: String, val offset: Float)

    /**
     * The first country intersecting the viewport and its lazy offset: positive
     * when the row starts above the viewport, negative when a header occupies
     * the top. This distinguishes "the country is merely visible" from "the
     * country is the anchor at the expected position".
     */
    private fun firstVisibleCountry(tag: String): VisibleAnchor? {
        val viewport = composeTestRule.onNodeWithTag(tag).fetchSemanticsNode()
        val viewportCoordinates = viewport.layoutInfo.coordinates
        val nodes = composeTestRule.onAllNodes(
            SemanticsMatcher("is a country row") { node ->
                runCatching { node.config[SemanticsProperties.TestTag] }.getOrNull()
                    ?.startsWith("country_item_") == true
            },
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        val candidates = nodes.mapNotNull { node ->
            val code = runCatching { node.config[SemanticsProperties.TestTag] }.getOrNull()
                ?.removePrefix("country_item_") ?: return@mapNotNull null
            // Unclipped bounds relative to the list viewport: a partially
            // scrolled row keeps its real (negative) top instead of being
            // clamped to the viewport edge.
            val bounds = viewportCoordinates.localBoundingBoxOf(
                node.layoutInfo.coordinates,
                clipBounds = false,
            )
            Triple(code, bounds.top, bounds.left)
        }
        if (candidates.isEmpty()) return null
        val above = candidates.filter { it.second <= 0.5f }
        val chosen = if (above.isNotEmpty()) {
            val lowestLine = above.maxOf { it.second }
            above.filter { it.second == lowestLine }.minBy { it.third }
        } else {
            val firstLine = candidates.minOf { it.second }
            candidates.filter { it.second == firstLine }.minBy { it.third }
        }
        return VisibleAnchor(chosen.first, -chosen.second)
    }

    private fun assertAnchorRestored(tag: String, before: VisibleAnchor) {
        val after = firstVisibleCountry(tag)
        assertTrue("no visible country after restoration", after != null)
        assertEquals(before.code, after!!.code)
        // A country anchor is country-relative: switching layouts moves its
        // item index but must preserve the pixel offset within that row.
        assertEquals(before.offset, after.offset, 1f)
    }

    @Test
    fun `restoring a filtered list keeps the scroll position through cold loading`() {
        val tag = "country_list"
        val filtered = populatedState(region = Region.EUROPE)
        val scenario = setScenario(compactWindow(), startConstrained = false, initial = filtered)
        composeTestRule.onNodeWithTag(tag).performScrollToIndex(20)
        composeTestRule.waitForIdle()
        scrollBy(tag, 17f)
        val before = firstVisibleCountry(tag)
        assertTrue("expected a visible country", before != null)

        recreate(scenario, constrained = false, restored = filtered)

        assertAnchorRestored(tag, before!!)
    }

    @Test
    fun `restoring a filtered grid keeps the scroll position through cold loading`() {
        val tag = "country_grid"
        val filtered = populatedState(region = Region.EUROPE)
        val scenario = setScenario(mediumWindow(), startConstrained = false, initial = filtered)
        composeTestRule.onNodeWithTag(tag).performScrollToIndex(20)
        composeTestRule.waitForIdle()
        scrollBy(tag, 17f)
        val before = firstVisibleCountry(tag)
        assertTrue("expected a visible country", before != null)

        recreate(scenario, constrained = false, restored = filtered)

        assertAnchorRestored(tag, before!!)
    }

    @Test
    fun `constrained layout keeps the scroll position through cold loading`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = true)
        composeTestRule.onNodeWithTag(tag).performScrollToIndex(35)
        composeTestRule.waitForIdle()
        scrollBy(tag, 19f)
        val before = firstVisibleCountry(tag)
        assertTrue("expected a visible country", before != null)
        assertTrue("expected a partial-row offset, got ${before!!.offset}", before.offset > 1f)

        recreate(scenario, constrained = true, restored = populatedState())

        assertAnchorRestored(tag, before)
    }

    @Test
    fun `standard to constrained recreation keeps the country anchor`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = false)
        composeTestRule.onNodeWithTag(tag).performScrollToIndex(35)
        composeTestRule.waitForIdle()
        scrollBy(tag, 19f)
        val before = firstVisibleCountry(tag)
        assertTrue("expected a visible country", before != null)
        assertTrue("expected a partial-row offset, got ${before!!.offset}", before.offset > 1f)

        recreate(scenario, constrained = true, restored = populatedState())

        assertAnchorRestored(tag, before)
    }

    @Test
    fun `constrained to standard recreation keeps the country anchor`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = true)
        composeTestRule.onNodeWithTag(tag).performScrollToIndex(35)
        composeTestRule.waitForIdle()
        scrollBy(tag, 19f)
        val before = firstVisibleCountry(tag)
        assertTrue("expected a visible country", before != null)
        assertTrue("expected a partial-row offset, got ${before!!.offset}", before.offset > 1f)

        recreate(scenario, constrained = false, restored = populatedState())

        assertAnchorRestored(tag, before)
    }

    @Test
    fun `deep nonzero offset in the list is restored`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = false)
        composeTestRule.onNodeWithTag(tag).performScrollToIndex(40)
        composeTestRule.waitForIdle()
        scrollBy(tag, 23f)
        val before = firstVisibleCountry(tag)
        assertTrue("expected a visible country", before != null)
        assertTrue(
            "expected a partial-row offset, got ${before!!.offset} for ${before.code} " +
                "(scroll ${scrollPosition(tag)})",
            before.offset > 1f,
        )

        recreate(scenario, constrained = false, restored = populatedState())

        assertAnchorRestored(tag, before)
    }

    @Test
    fun `deep nonzero offset in the grid is restored`() {
        val tag = "country_grid"
        val scenario = setScenario(mediumWindow(), startConstrained = false)
        composeTestRule.onNodeWithTag(tag).performScrollToIndex(40)
        composeTestRule.waitForIdle()
        scrollBy(tag, 23f)
        val before = firstVisibleCountry(tag)
        assertTrue("expected a visible country", before != null)
        assertTrue(
            "expected a partial-row offset, got ${before!!.offset} for ${before.code} " +
                "(scroll ${scrollPosition(tag)})",
            before.offset > 1f,
        )

        recreate(scenario, constrained = false, restored = populatedState())

        assertAnchorRestored(tag, before)
    }

    @Test
    fun `nonzero offset at index zero is restored`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = false)
        scrollBy(tag, 1f)
        val before = scrollPosition(tag)
        assertTrue("expected a nonzero offset at the top, got $before", before > 0f)

        recreate(scenario, constrained = false, restored = populatedState())

        assertEquals(before, scrollPosition(tag), 0.5f)
    }

    @Test
    fun `first country partial offset is restored in the constrained layout`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = true)
        composeTestRule.onNodeWithTag(tag).performScrollToIndex(1)
        composeTestRule.waitForIdle()
        scrollBy(tag, 23f)
        val before = firstVisibleCountry(tag)
        assertTrue("expected a visible country", before != null)
        assertEquals("Q1", before!!.code)
        assertTrue("expected a partial first-country offset, got ${before.offset}", before.offset > 1f)

        recreate(scenario, constrained = true, restored = populatedState())

        assertAnchorRestored(tag, before)
    }

    @Test
    fun `first country partial offset survives standard to constrained recreation`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = false)
        scrollBy(tag, 23f)
        val before = firstVisibleCountry(tag)
        assertTrue("expected a visible country", before != null)
        assertEquals("Q1", before!!.code)
        assertTrue("expected a partial first-country offset, got ${before.offset}", before.offset > 1f)

        recreate(scenario, constrained = true, restored = populatedState())

        assertAnchorRestored(tag, before)
    }

    @Test
    fun `partial header offset is restored in the constrained layout`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = true)
        scrollBy(tag, 12f)
        val before = scrollPosition(tag)
        assertTrue("expected a partially scrolled header", before > 0f)

        recreate(scenario, constrained = true, restored = populatedState())

        assertEquals(before, scrollPosition(tag), 1f)
    }

    @Test
    fun `header offset is not applied to the first country row`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = true)
        // A small scroll leaves the constrained header as the anchor.
        scrollBy(tag, 12f)
        val headerOffset = scrollPosition(tag)
        assertTrue("expected a partially scrolled header", headerOffset > 0f)

        recreate(scenario, constrained = false, restored = populatedState())

        assertEquals("a header offset must not move the country list", 0f, scrollPosition(tag), 1f)
        val anchor = firstVisibleCountry(tag)
        assertEquals("Q1", anchor?.code)
    }

    @Test
    fun `standard top anchor keeps the header visible in the constrained layout`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = false)
        assertEquals(0f, scrollPosition(tag), 1f)

        recreate(scenario, constrained = true, restored = populatedState())

        assertEquals("the leading header must remain visible", 0f, scrollPosition(tag), 1f)
    }

    @Test
    fun `same-layout placeholder recovery restores the anchor again`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = false)
        composeTestRule.onNodeWithTag(tag).performScrollToIndex(35)
        composeTestRule.waitForIdle()
        scrollBy(tag, 13f)
        val before = firstVisibleCountry(tag)
        assertTrue("expected a visible country", before != null)

        scenario.state.setState(loadingState())
        composeTestRule.waitForIdle()
        scenario.state.setState(populatedState())
        composeTestRule.waitForIdle()

        assertAnchorRestored(tag, before!!)
    }

    @Test
    fun `same-layout placeholder recovery in the constrained layout restores the anchor again`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = true)
        composeTestRule.onNodeWithTag(tag).performScrollToIndex(35)
        composeTestRule.waitForIdle()
        scrollBy(tag, 13f)
        val before = firstVisibleCountry(tag)
        assertTrue("expected a visible country", before != null)

        // The constrained grid retains its leading header item while the
        // placeholder content can clamp the lazy state; the pending anchor must
        // survive that clamp and be consumed once authoritative countries return.
        scenario.state.setState(loadingState())
        composeTestRule.waitForIdle()
        scenario.state.setState(populatedState())
        composeTestRule.waitForIdle()

        assertAnchorRestored(tag, before!!)
    }

    @Test
    fun `empty authoritative content recovery restores the anchor again`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = false)
        composeTestRule.onNodeWithTag(tag).performScrollToIndex(35)
        composeTestRule.waitForIdle()
        scrollBy(tag, 13f)
        val before = firstVisibleCountry(tag)
        assertTrue("expected a visible country", before != null)

        scenario.state.setState(
            populatedState().copy(
                countries = emptyList(),
                allCountries = emptyList(),
                countriesStatus = DataReadStatus.Unavailable,
            ),
        )
        composeTestRule.waitForIdle()
        scenario.state.setState(populatedState())
        composeTestRule.waitForIdle()

        assertAnchorRestored(tag, before!!)
    }

    @Test
    fun `cold recreation composes the loading placeholder before restored content`() {
        val scenario = setScenario(compactWindow(), startConstrained = false)
        composeTestRule.onNodeWithTag("country_list").performScrollToIndex(35)
        composeTestRule.waitForIdle()

        recreate(scenario, constrained = false, restored = populatedState())

        assertTrue("the destination composition never read the placeholder", scenario.state.coldReadStates.isNotEmpty())
        assertTrue(
            "the destination composition was not loading: ${scenario.state.coldReadStates}",
            scenario.state.coldReadStates.all { it.isLoading },
        )
    }

    @Test
    fun `restored region filter is applied after cold loading`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = false)
        composeTestRule.onNodeWithTag(tag).performScrollToIndex(35)
        composeTestRule.waitForIdle()

        recreate(scenario, constrained = false, restored = populatedState(region = Region.EUROPE))

        // Q1 is in Europe; Q3 is in Asia and must be filtered out.
        composeTestRule.onNodeWithTag("country_item_Q1").assertExists()
        composeTestRule.onNodeWithTag("country_item_Q3").assertDoesNotExist()
    }

    @Test
    fun `query change after restoration resets to the top`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = false)
        composeTestRule.onNodeWithTag(tag).performScrollToIndex(35)
        composeTestRule.waitForIdle()
        assertTrue(scrollPosition(tag) > 0f)
        recreate(scenario, constrained = false, restored = populatedState())

        scenario.state.setState(populatedState().copy(searchQuery = "Q5", debouncedSearchQuery = "Q5"))
        composeTestRule.waitForIdle()

        assertEquals(0f, scrollPosition(tag), 1f)
    }

    @Test
    fun `region change after restoration resets to the top`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = false)
        composeTestRule.onNodeWithTag(tag).performScrollToIndex(35)
        composeTestRule.waitForIdle()
        assertTrue(scrollPosition(tag) > 0f)
        recreate(scenario, constrained = false, restored = populatedState())

        scenario.state.setState(populatedState(region = Region.ASIA))
        composeTestRule.waitForIdle()

        assertEquals(0f, scrollPosition(tag), 1f)
    }

    @Test
    fun `visited-only change after restoration resets to the top`() {
        val tag = "country_list"
        val scenario = setScenario(compactWindow(), startConstrained = false)
        composeTestRule.onNodeWithTag(tag).performScrollToIndex(35)
        composeTestRule.waitForIdle()
        assertTrue(scrollPosition(tag) > 0f)
        recreate(scenario, constrained = false, restored = populatedState())

        scenario.state.setState(populatedState().copy(showOnlyVisited = true))
        composeTestRule.waitForIdle()

        assertEquals(0f, scrollPosition(tag), 1f)
    }
}
