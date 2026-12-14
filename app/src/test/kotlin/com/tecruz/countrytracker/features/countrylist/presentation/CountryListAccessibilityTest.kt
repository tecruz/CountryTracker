package com.tecruz.countrytracker.features.countrylist.presentation

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.tecruz.countrytracker.LocalWindowSizeClass
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import com.tecruz.countrytracker.features.countrylist.presentation.components.CountryListItem
import com.tecruz.countrytracker.features.countrylist.presentation.components.FilterChips
import com.tecruz.countrytracker.features.countrylist.presentation.components.SearchBar
import com.tecruz.countrytracker.test.ProvideLocale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class CountryListAccessibilityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() {
        try {
            stopKoin()
        } catch (_: IllegalStateException) {
            // Robolectric may have started Koin from the application.
        }
    }

    @Test
    fun `search field has a persistent name and an independently labeled clear action`() {
        var query = "Japão"
        composeTestRule.setContent {
            CountryTrackerTheme {
                SearchBar(query = query, onQueryChange = { query = it })
            }
        }

        composeTestRule.onNodeWithContentDescription("Search countries").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Clear search").performClick()
        assertEquals("", query)
    }

    @Test
    fun `selected filter chips expose selected state`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                FilterChips(
                    allRegions = listOf(Region.EUROPE, Region.ASIA),
                    selectedRegion = Region.EUROPE,
                    showOnlyVisited = true,
                    onToggleVisited = {},
                    onRegionSelect = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Visited only").assertIsSelected()
        composeTestRule.onNodeWithText("Europe").assertIsSelected()
        composeTestRule.onNodeWithText("Asia").assertIsDisplayed()
    }

    @Test
    fun `country row is one actionable node with explicit visit state`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CountryListItem(
                    country = CountryListItem("JP", "Japan", "Asia", false, "\uD83C\uDDEF\uD83C\uDDF5"),
                    onClick = {},
                )
            }
        }

        val row = composeTestRule.onNodeWithContentDescription("Japan, Asia, Not visited")
        row.assertIsDisplayed()
        row.assertHasClickAction()
        row.assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun `long country name remains rendered at default font scale`() {
        val longName = "United Kingdom of Great Britain and Northern Ireland"
        composeTestRule.setContent {
            CountryTrackerTheme {
                CountryListItem(
                    country = CountryListItem("ZZ", longName, "Europe", true, "\uD83C\uDDEC\uD83C\uDDE7"),
                    onClick = {},
                )
            }
        }

        composeTestRule.onNodeWithContentDescription(longName, substring = true)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun `long country name remains rendered at two hundred percent font scale`() {
        val longName = "República Democrática de São Tomé e Príncipe e Ilhas Adjacentes"
        composeTestRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                CountryTrackerTheme {
                    CountryListItem(
                        country = CountryListItem("ZZ", longName, "Europe", false, "\uD83C\uDDF5\uD83C\uDDF9"),
                        onClick = {},
                    )
                }
            }
        }

        val row = composeTestRule.onNodeWithContentDescription(longName, substring = true)
        row.assertIsDisplayed()
        row.assertHeightIsAtLeast(48.dp)

        val rowBounds = row.fetchSemanticsNode().boundsInRoot
        val rootBounds = composeTestRule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "The row must not overflow horizontally",
            rowBounds.left >= rootBounds.left && rowBounds.right <= rootBounds.right,
        )

        // The text layout must be non-empty and the card must grow to make
        // room for it rather than clipping it to the minimum row height.
        val layouts = mutableListOf<TextLayoutResult>()
        composeTestRule.onNodeWithText(longName, useUnmergedTree = true)
            .assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertTrue("The text layout must have a size", layout.size.width > 0 && layout.size.height > 0)
        assertTrue("The text must occupy at least one line", layout.lineCount >= 1)
        row.assertHeightIsAtLeast(120.dp)
    }

    @Test
    fun `Portuguese search and filters expose translated labels`() {
        composeTestRule.setContent {
            ProvideLocale(Locale.forLanguageTag("pt-PT")) {
                CountryTrackerTheme {
                    Column {
                        SearchBar(query = "Japão", onQueryChange = {})
                        FilterChips(
                            allRegions = listOf(Region.EUROPE),
                            selectedRegion = Region.EUROPE,
                            showOnlyVisited = true,
                            onToggleVisited = {},
                            onRegionSelect = {},
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("Pesquisar países").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Limpar pesquisa").assertIsDisplayed()
        composeTestRule.onNodeWithText("Apenas visitados").assertIsSelected()
        composeTestRule.onNodeWithText("Europa").assertIsSelected()
    }

    @Test
    fun `long list remains reachable at two hundred percent font scale`() {
        val manyCountries = (1..30).map {
            CountryListItem("C$it", "Country $it", "Europe", false, "\uD83C\uDFF3")
        }
        val compactWindow = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(
            widthDp = 375f,
            heightDp = 667f,
        )

        composeTestRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 2f),
                LocalWindowSizeClass provides compactWindow,
            ) {
                ProvideLocale(Locale.forLanguageTag("pt-PT")) {
                    CountryTrackerTheme {
                        CountryListScreen(
                            state = CountryListState(
                                isLoading = false,
                                countries = manyCountries,
                                allCountries = manyCountries,
                                totalCount = manyCountries.size,
                                countriesStatus = DataReadStatus.Ready,
                                statisticsStatus = DataReadStatus.Ready,
                                visitedCodesStatus = DataReadStatus.Ready,
                                regionsStatus = DataReadStatus.Ready,
                            ),
                            onAction = {},
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithTag("country_list")
            .performScrollToNode(hasTestTag("country_item_C30"))
        composeTestRule.onNodeWithTag("country_item_C30").assertIsDisplayed()
    }
}
