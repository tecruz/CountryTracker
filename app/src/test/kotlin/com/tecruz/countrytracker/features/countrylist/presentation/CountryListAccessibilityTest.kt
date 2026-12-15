package com.tecruz.countrytracker.features.countrylist.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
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
import org.robolectric.annotation.Config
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

    @Test
    fun `narrow visited country displays checkmark`() {
        val density = composeTestRule.showCountryCard(visitedJapan, width = 240.dp)

        composeTestRule.assertStackedLayout(JAPAN_FLAG, "Japan")
        composeTestRule.assertVisitedIndicatorFullyVisible("country_item_JP", density)
        composeTestRule.onNodeWithContentDescription("Japan, Asia, Visited").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp")
    fun `large font visited country displays unclipped checkmark`() {
        val density = composeTestRule.showCountryCard(visitedJapan, width = 360.dp, fontScale = 2f)

        composeTestRule.assertStackedLayout(JAPAN_FLAG, "Japan")
        composeTestRule.assertVisitedIndicatorFullyVisible("country_item_JP", density)
    }

    @Test
    fun `narrow visited country displays unclipped checkmark at two hundred percent font scale`() {
        val longName = "República Democrática de São Tomé e Príncipe e Ilhas Adjacentes"
        val country = CountryListItem("ZZ", longName, "Europe", true, PORTUGAL_FLAG)

        val density = composeTestRule.showCountryCard(country, width = 240.dp, fontScale = 2f)

        composeTestRule.assertStackedLayout(PORTUGAL_FLAG, longName)
        composeTestRule.assertVisitedIndicatorFullyVisible("country_item_ZZ", density)

        // boundsInRoot is clipped to ancestor bounds, so compare unclipped
        // bounds instead: content that overflows would still be wider than
        // its container here.
        val cardBounds = composeTestRule.onNodeWithTag("country_item_ZZ")
            .fetchSemanticsNode().unclippedBounds
        val rootBounds = composeTestRule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "The card must not overflow horizontally",
            cardBounds.left >= rootBounds.left && cardBounds.right <= rootBounds.right,
        )

        val nameBounds = composeTestRule.onNodeWithText(longName, useUnmergedTree = true)
            .fetchSemanticsNode().unclippedBounds
        assertTrue(
            "The country name must not overflow the card horizontally",
            nameBounds.left >= cardBounds.left && nameBounds.right <= cardBounds.right,
        )
    }

    @Test
    fun `stacked unvisited country does not display checkmark`() {
        composeTestRule.showCountryCard(visitedJapan.copy(visited = false), width = 240.dp)

        composeTestRule.assertStackedLayout(JAPAN_FLAG, "Japan")
        composeTestRule.onNodeWithTag(VISITED_INDICATOR_TAG, useUnmergedTree = true)
            .assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Japan, Asia, Not visited").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp")
    fun `horizontal visited country retains checkmark`() {
        val density = composeTestRule.showCountryCard(visitedJapan, width = 360.dp)

        composeTestRule.assertHorizontalLayout(JAPAN_FLAG, "Japan")
        composeTestRule.assertVisitedIndicatorFullyVisible("country_item_JP", density)
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp")
    fun `horizontal unvisited country does not display checkmark`() {
        composeTestRule.showCountryCard(visitedJapan.copy(visited = false), width = 360.dp)

        composeTestRule.assertHorizontalLayout(JAPAN_FLAG, "Japan")
        composeTestRule.onNodeWithTag(VISITED_INDICATOR_TAG, useUnmergedTree = true)
            .assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Japan, Asia, Not visited").assertIsDisplayed()
    }

    @Test
    fun `search accepts and clears a query in the dark theme`() {
        val query = mutableStateOf("")
        composeTestRule.setContent {
            CountryTrackerTheme(darkTheme = true, dynamicColor = false) {
                SearchBar(query = query.value, onQueryChange = { query.value = it })
            }
        }

        composeTestRule.onNodeWithContentDescription("Search countries").performTextInput("Japan")
        assertEquals("Japan", query.value)

        composeTestRule.onNodeWithContentDescription("Clear search").performClick()
        assertEquals("", query.value)
    }

    @Test
    fun `selected and unselected chips keep their state in the dark theme`() {
        composeTestRule.setContent {
            CountryTrackerTheme(darkTheme = true, dynamicColor = false) {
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
        composeTestRule.onNodeWithText("Asia").assertIsNotSelected()
    }

    @Test
    fun `visited and unvisited cards expose distinct descriptions in the dark theme`() {
        composeTestRule.setContent {
            CountryTrackerTheme(darkTheme = true, dynamicColor = false) {
                Column {
                    CountryListItem(
                        country = CountryListItem("FR", "France", "Europe", true, "\uD83C\uDDEB\uD83C\uDDF7"),
                        onClick = {},
                    )
                    CountryListItem(
                        country = CountryListItem("JP", "Japan", "Asia", false, "\uD83C\uDDEF\uD83C\uDDF5"),
                        onClick = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithContentDescription("France, Europe, Visited").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Japan, Asia, Not visited").assertIsDisplayed()
    }

    @Test
    fun `stacked visited country exposes one localized accessibility action`() {
        var clicks = 0
        val density = composeTestRule.showCountryCard(
            visitedJapan,
            width = 240.dp,
            fontScale = 2f,
            locale = Locale.forLanguageTag("pt-PT"),
            onClick = { clicks++ },
        )

        composeTestRule.assertStackedLayout(JAPAN_FLAG, "Japão")
        val card = composeTestRule.onNodeWithContentDescription("Japão, Ásia, Visitado")
        card.assertIsDisplayed()
        card.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        val onClick = card.fetchSemanticsNode().config[SemanticsActions.OnClick]
        assertEquals("Abrir detalhes de Japão", onClick.label)
        composeTestRule.onAllNodes(hasClickAction()).assertCountEquals(1)

        card.performClick()
        assertEquals(1, clicks)

        composeTestRule.assertVisitedIndicatorFullyVisible("country_item_JP", density)
        val indicator = composeTestRule.onNodeWithTag(VISITED_INDICATOR_TAG, useUnmergedTree = true)
        indicator.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        indicator.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
    }

    @Test
    fun `country navigation stays functional in the dark theme`() {
        var clickedCode: String? = null
        val country = CountryListItem("JP", "Japan", "Asia", false, "\uD83C\uDDEF\uD83C\uDDF5")
        val compactWindow = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(
            widthDp = 375f,
            heightDp = 667f,
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalWindowSizeClass provides compactWindow) {
                CountryTrackerTheme(darkTheme = true, dynamicColor = false) {
                    CountryListScreen(
                        state = CountryListState(
                            isLoading = false,
                            countries = listOf(country),
                            allCountries = listOf(country),
                            totalCount = 1,
                            countriesStatus = DataReadStatus.Ready,
                            statisticsStatus = DataReadStatus.Ready,
                            visitedCodesStatus = DataReadStatus.Ready,
                            regionsStatus = DataReadStatus.Ready,
                        ),
                        onAction = { action ->
                            if (action is CountryListAction.OnCountryClick) clickedCode = action.code
                        },
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("country_item_JP").performClick()
        assertEquals("JP", clickedCode)
    }
}

private const val VISITED_INDICATOR_TAG = "country_visited_indicator"
private const val JAPAN_FLAG = "\uD83C\uDDEF\uD83C\uDDF5"
private const val PORTUGAL_FLAG = "\uD83C\uDDF5\uD83C\uDDF9"

private val visitedJapan = CountryListItem("JP", "Japan", "Asia", true, JAPAN_FLAG)

private fun ComposeContentTestRule.showCountryCard(
    country: CountryListItem,
    width: Dp,
    fontScale: Float = 1f,
    locale: Locale = Locale.ENGLISH,
    onClick: () -> Unit = {},
): Float {
    var densityValue = 1f
    setContent {
        val density = LocalDensity.current
        densityValue = density.density
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = fontScale)) {
            ProvideLocale(locale) {
                CountryTrackerTheme {
                    Box(modifier = Modifier.width(width)) {
                        CountryListItem(country = country, onClick = onClick)
                    }
                }
            }
        }
    }
    return densityValue
}

private fun ComposeContentTestRule.assertVisitedIndicatorFullyVisible(cardTag: String, density: Float) {
    val indicators = onAllNodesWithTag(VISITED_INDICATOR_TAG, useUnmergedTree = true)
    indicators.assertCountEquals(1)
    val indicator = indicators[0]
    indicator.assertIsDisplayed()

    val bounds = indicator.fetchSemanticsNode().boundsInRoot
    val expectedSize = 28f * density
    assertEquals("Indicator width", expectedSize, bounds.width, 1.5f)
    assertEquals("Indicator height", expectedSize, bounds.height, 1.5f)

    val cardBounds = onNodeWithTag(cardTag).fetchSemanticsNode().boundsInRoot
    val rootBounds = onRoot().fetchSemanticsNode().boundsInRoot
    assertContains(cardBounds, bounds, "card")
    assertContains(rootBounds, bounds, "root")
}

private fun ComposeContentTestRule.assertStackedLayout(flag: String, name: String) {
    val flagBounds = onNodeWithText(flag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    val nameBounds = onNodeWithText(name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    assertTrue(
        "The country name must start below the flag in the stacked layout",
        nameBounds.top >= flagBounds.bottom,
    )
}

private fun ComposeContentTestRule.assertHorizontalLayout(flag: String, name: String) {
    val flagBounds = onNodeWithText(flag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    val nameBounds = onNodeWithText(name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    assertTrue(
        "The flag and the country name must share a row in the horizontal layout",
        flagBounds.right <= nameBounds.left,
    )
}

private val SemanticsNode.unclippedBounds: Rect
    get() = Rect(positionInRoot, size.toSize())

private fun assertContains(outer: Rect, inner: Rect, label: String) {
    val tolerance = 0.5f
    assertTrue(
        "The indicator $inner must be fully contained in the $label bounds $outer",
        inner.left >= outer.left - tolerance &&
            inner.top >= outer.top - tolerance &&
            inner.right <= outer.right + tolerance &&
            inner.bottom <= outer.bottom + tolerance,
    )
}
