package com.tecruz.countrytracker.features.countrylist.presentation

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.tecruz.countrytracker.LocalWindowSizeClass
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import com.tecruz.countrytracker.features.countrylist.presentation.components.worldmap.model.CountryPathData
import com.tecruz.countrytracker.test.ProvideLocale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class MapAccessibilityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val compactWindow = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(
        widthDp = 375f,
        heightDp = 667f,
    )

    private val unitedStates = CountryListItem(
        "US",
        "United States",
        "North America",
        false,
        "\uD83C\uDDFA\uD83C\uDDF8",
    )
    private val france = CountryListItem("FR", "France", "Europe", true, "\uD83C\uDDEB\uD83C\uDDF7")
    private val um = CountryListItem(
        "UM",
        "U.S. Minor Outlying Islands",
        "Oceania",
        false,
        "\uD83C\uDDFA\uD83C\uDDF2",
    )
    private val gibraltar = CountryListItem(
        "GI",
        "Gibraltar",
        "Europe",
        false,
        "\uD83C\uDDEC\uD83C\uDDEE",
    )

    private fun mappedPath(code: String): CountryPathData {
        val bounds = Rect(0f, 0f, 10f, 10f)
        val path = Path().apply { addRect(bounds) }
        return CountryPathData(code, path, bounds)
    }

    private val mappedPaths: List<CountryPathData>
        get() = listOf(mappedPath("US"), mappedPath("FR"))

    @After
    fun tearDown() {
        try {
            stopKoin()
        } catch (_: IllegalStateException) {
            // Robolectric may have started Koin from the application.
        }
    }

    @Test
    fun `empty map summary has a localized zero state without ISO codes`() {
        showMap(visitedCodes = emptySet())

        composeTestRule.onNodeWithContentDescription("World map with no visited countries")
            .assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("US", substring = true).assertDoesNotExist()
    }

    @Test
    fun `map summary uses the singular form`() {
        showMap(visitedCodes = setOf("US"))

        composeTestRule.onNodeWithContentDescription("World map with 1 visited country")
            .assertIsDisplayed()
    }

    @Test
    fun `map summary uses the plural form`() {
        showMap(visitedCodes = setOf("US", "FR"))

        composeTestRule.onNodeWithContentDescription("World map with 2 visited countries")
            .assertIsDisplayed()
    }

    @Test
    fun `empty map summary is localized in Portuguese`() {
        showMap(visitedCodes = emptySet(), locale = Locale.forLanguageTag("pt-PT"))

        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionEquals("Mapa-múndi sem países visitados")
    }

    @Test
    fun `two mapped visits are announced in Portuguese`() {
        showMap(visitedCodes = setOf("US", "FR"), locale = Locale.forLanguageTag("pt-PT"))

        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionEquals("Mapa-múndi com 2 países visitados")
    }

    @Test
    fun `unmapped visit is announced separately from highlights`() {
        showMap(
            visitedCodes = setOf("UM"),
            countries = emptyList(),
            allCountries = listOf(um),
        )

        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionEquals(
                "World map: 1 country visited. 0 countries highlighted.",
            )
    }

    @Test
    fun `unmapped visit is announced separately from highlights in Portuguese`() {
        showMap(
            visitedCodes = setOf("UM"),
            countries = emptyList(),
            allCountries = listOf(um),
            locale = Locale.forLanguageTag("pt-PT"),
        )

        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionEquals("Mapa-múndi: 1 país visitado. 0 países destacados.")
        composeTestRule.onNodeWithText(
            "1 país visitado não tem contorno e aparece apenas na lista de países",
        ).assertExists()
    }

    @Test
    fun `mapped and unmapped visits announce both counts`() {
        showMap(
            visitedCodes = setOf("US", "UM"),
            allCountries = listOf(unitedStates, um),
        )

        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionEquals(
                "World map: 2 countries visited. 1 country highlighted.",
            )
    }

    @Test
    fun `mapped and unmapped visits announce both counts in Portuguese`() {
        showMap(
            visitedCodes = setOf("US", "UM"),
            allCountries = listOf(unitedStates, um),
            locale = Locale.forLanguageTag("pt-PT"),
        )

        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionEquals("Mapa-múndi: 2 países visitados. 1 país destacado.")
    }

    @Test
    fun `two mapped and one unmapped visit announce both counts`() {
        showMap(
            visitedCodes = setOf("US", "FR", "UM"),
            allCountries = listOf(unitedStates, france, um),
        )

        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionEquals(
                "World map: 3 countries visited. 2 countries highlighted.",
            )
    }

    @Test
    fun `two mapped and one unmapped visit announce both counts in Portuguese`() {
        showMap(
            visitedCodes = setOf("US", "FR", "UM"),
            allCountries = listOf(unitedStates, france, um),
            locale = Locale.forLanguageTag("pt-PT"),
        )

        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionEquals("Mapa-múndi: 3 países visitados. 2 países destacados.")
    }

    @Test
    fun `country list expands and contains countries hidden by filters`() {
        showMap(
            visitedCodes = setOf("FR"),
            countries = emptyList(),
            allCountries = listOf(unitedStates, france),
        )

        composeTestRule.onNodeWithText("Show country list").performClick()

        composeTestRule.onNodeWithText("All countries").assertIsDisplayed()
        composeTestRule.onNodeWithText("France").assertExists()
        composeTestRule.onNodeWithText("United States").assertExists()
    }

    @Test
    fun `expanded country row exposes visit state as merged text`() {
        showMap(
            visitedCodes = setOf("FR"),
            allCountries = listOf(unitedStates, france),
        )

        composeTestRule.onNodeWithText("Show country list").performClick()

        composeTestRule.onNodeWithTag("map_country_FR")
            .assert(hasText("Visited", substring = true))
        composeTestRule.onNodeWithTag("map_country_US")
            .assert(hasText("Not visited", substring = true))
    }

    @Test
    fun `statistics remain reachable by scrolling on compact`() {
        showMap(visitedCodes = setOf("FR"))

        composeTestRule.onNodeWithContentDescription("1 country visited")
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("2 countries total")
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("0% complete")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `expanded state survives recomposition`() {
        showMap(
            visitedCodes = setOf("FR"),
            allCountries = listOf(unitedStates, france),
        )

        composeTestRule.onNodeWithText("Show country list").performClick()
        composeTestRule.onNodeWithText("Hide country list").assertIsDisplayed()
        composeTestRule.onNodeWithText("All countries").assertIsDisplayed()
    }

    @Test
    fun `list stays available when map geometry fails`() {
        showMap(
            visitedCodes = setOf("FR"),
            allCountries = listOf(unitedStates, france),
            mapState = WorldMapState(status = DataReadStatus.Unavailable),
        )

        composeTestRule.onNodeWithTag("world_map").assertDoesNotExist()
        composeTestRule.onNodeWithText("Show country list").performClick()
        composeTestRule.onNodeWithText("France").assertExists()
    }

    @Test
    fun `unavailable visit data is not shown as an unvisited map`() {
        showMap(
            visitedCodes = emptySet(),
            allCountries = listOf(unitedStates, france),
            visitedCodesStatus = DataReadStatus.Unavailable,
        )

        composeTestRule.onNodeWithTag("world_map").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("World map with no visited countries")
            .assertDoesNotExist()
        composeTestRule.onNodeWithText("Show country list").performClick()
        composeTestRule.onNodeWithText("France").assertExists()
    }

    @Test
    fun `tracked country without an outline is still listed with an explanation`() {
        showMap(
            visitedCodes = emptySet(),
            countries = emptyList(),
            allCountries = listOf(um),
        )

        composeTestRule.onNodeWithText("Show country list").performClick()

        composeTestRule.onNodeWithTag("map_country_UM").assertExists()
        composeTestRule.onNodeWithText("This country has no outline on the map").assertExists()
    }

    @Test
    fun `ready map with empty geometry reports a tracked visit as zero highlights`() {
        showMap(
            visitedCodes = setOf("US"),
            mapState = WorldMapState(status = DataReadStatus.Ready, paths = emptyList()),
        )

        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionEquals(
                "World map: 1 country visited. 0 countries highlighted.",
            )
    }

    @Test
    fun `visited country without an outline remains represented outside the canvas`() {
        showMap(
            visitedCodes = setOf("UM"),
            countries = emptyList(),
            allCountries = listOf(unitedStates, france, um),
        )

        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionEquals(
                "World map: 1 country visited. 0 countries highlighted.",
            )
        composeTestRule.onNodeWithText(
            "1 visited country has no outline and is shown only in the country list",
        ).performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithText("Show country list").performClick()

        composeTestRule.onNodeWithTag("map_country_UM")
            .assert(hasText("Visited", substring = true))
        composeTestRule.onNodeWithText("This country has no outline on the map").assertExists()
        composeTestRule.onNodeWithContentDescription("1 country visited")
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("3 countries total")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `Gibraltar visit is tracked without a highlighted outline`() {
        showMap(
            visitedCodes = setOf("GI"),
            countries = emptyList(),
            allCountries = listOf(gibraltar),
        )

        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionEquals(
                "World map: 1 country visited. 0 countries highlighted.",
            )
        composeTestRule.onNodeWithText(
            "1 visited country has no outline and is shown only in the country list",
        ).performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithText("Show country list").performClick()

        composeTestRule.onNodeWithTag("map_country_GI")
            .assert(hasText("Visited", substring = true))
        composeTestRule.onNodeWithText("This country has no outline on the map").assertExists()
        composeTestRule.onNodeWithContentDescription("1 country visited")
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("1 country total")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `Gibraltar and US Minor Outlying Islands remain tracked without highlights`() {
        showMap(
            visitedCodes = setOf("GI", "UM"),
            countries = emptyList(),
            allCountries = listOf(gibraltar, um),
        )

        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionEquals(
                "World map: 2 countries visited. 0 countries highlighted.",
            )
        composeTestRule.onNodeWithText(
            "2 visited countries have no outline and are shown only in the country list",
        ).performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithText("Show country list").performClick()

        composeTestRule.onNodeWithTag("map_country_GI")
            .assert(hasText("Visited", substring = true))
            .assert(hasText("This country has no outline on the map", substring = true))
        composeTestRule.onNodeWithTag("map_country_UM")
            .assert(hasText("Visited", substring = true))
            .assert(hasText("This country has no outline on the map", substring = true))
        composeTestRule.onNodeWithContentDescription("2 countries visited")
            .performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("2 countries total")
            .performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w412dp-h850dp-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `outline notice does not squeeze the country list toggle`() {
        showMap(
            visitedCodes = setOf("UM"),
            countries = emptyList(),
            allCountries = listOf(unitedStates, france, um),
        )

        // The notice is long; it must sit below the legend row instead of
        // consuming the toggle's width in the side-by-side layout.
        composeTestRule.onNodeWithText("Show country list").assertWidthIsAtLeast(48.dp)
    }

    @Test
    @Config(qualifiers = "w412dp-h850dp-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `outline notice does not squeeze the Portuguese country list toggle`() {
        showMap(
            visitedCodes = setOf("UM"),
            countries = emptyList(),
            allCountries = listOf(unitedStates, france, um),
            locale = Locale.forLanguageTag("pt-PT"),
        )

        composeTestRule.onNodeWithText("Mostrar lista de países").assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun `country row navigates to details`() {
        var clickedCode: String? = null
        showMap(
            visitedCodes = setOf("FR"),
            allCountries = listOf(unitedStates, france),
            onAction = { action ->
                if (action is CountryListAction.OnCountryClick) clickedCode = action.code
            },
        )

        composeTestRule.onNodeWithText("Show country list").performClick()
        composeTestRule.onNodeWithText("France").performSemanticsAction(SemanticsActions.OnClick)

        assertEquals("FR", clickedCode)
    }

    @Test
    fun `Portuguese map summary toggle and list are localized`() {
        val portuguese = Locale.forLanguageTag("pt-PT")
        showMap(visitedCodes = setOf("US"), locale = portuguese)

        composeTestRule.onNodeWithContentDescription("Mapa-múndi com 1 país visitado")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Mostrar lista de países").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Ocultar lista de países").assertExists()
        composeTestRule.onNodeWithText("Todos os países").assertExists()
    }

    @Test
    fun `toggle exposes expanded and collapsed state separately from its action`() {
        showMap(visitedCodes = setOf("FR"))

        assertEquals(
            "Country list collapsed",
            composeTestRule.onNodeWithText("Show country list").fetchSemanticsNode()
                .config[SemanticsProperties.StateDescription],
        )

        composeTestRule.onNodeWithText("Show country list").performClick()

        assertEquals(
            "Country list expanded",
            composeTestRule.onNodeWithText("Hide country list").fetchSemanticsNode()
                .config[SemanticsProperties.StateDescription],
        )
    }

    @Test
    fun `failed country read shows failure and retry instead of an empty list`() {
        var retried = false
        showMap(
            visitedCodes = setOf("FR"),
            countriesStatus = DataReadStatus.Unavailable,
            onAction = { action ->
                if (action is CountryListAction.OnRetry) retried = true
            },
        )

        composeTestRule.onNodeWithText("Show country list").performClick()
        composeTestRule.onNodeWithText("Failed to load countries").assertExists()
        composeTestRule.onNodeWithText("Retry").performScrollTo().performClick()
        assertTrue(retried)
    }

    @Test
    fun `map toggle remains reachable at two hundred percent in Portuguese`() {
        showMap(
            visitedCodes = setOf("FR"),
            locale = Locale.forLanguageTag("pt-PT"),
            fontScale = 2f,
        )

        composeTestRule.onNodeWithText("Mostrar lista de países")
            .performScrollTo()
            .assertIsDisplayed()
            .assertWidthIsAtLeast(1.dp)
    }

    @Test
    fun `legend and accessible list toggle remain discoverable in the dark theme`() {
        showMap(visitedCodes = setOf("FR"), darkTheme = true)

        composeTestRule.onNodeWithText("Visited").assertExists()
        composeTestRule.onNodeWithText("Not visited").assertExists()
        composeTestRule.onNodeWithText("Show country list").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `visited and unvisited rows remain distinguishable in the dark theme`() {
        showMap(
            visitedCodes = setOf("FR"),
            allCountries = listOf(unitedStates, france),
            darkTheme = true,
        )

        composeTestRule.onNodeWithText("Show country list").performClick()

        composeTestRule.onNodeWithTag("map_country_FR")
            .assert(hasText("Visited", substring = true))
        composeTestRule.onNodeWithTag("map_country_US")
            .assert(hasText("Not visited", substring = true))
    }

    @Test
    fun `both sources of visited state are honoured in the dark theme`() {
        // France is visited on the model; the United States is only in the
        // global visited-code set.
        showMap(
            visitedCodes = setOf("US"),
            allCountries = listOf(unitedStates, france),
            darkTheme = true,
        )

        composeTestRule.onNodeWithText("Show country list").performClick()

        composeTestRule.onNodeWithTag("map_country_FR")
            .assert(hasText("Visited", substring = true))
        composeTestRule.onNodeWithTag("map_country_US")
            .assert(hasText("Visited", substring = true))
    }

    @Test
    fun `Portuguese labels remain available in the dark theme`() {
        showMap(
            visitedCodes = setOf("US"),
            locale = Locale.forLanguageTag("pt-PT"),
            darkTheme = true,
        )

        composeTestRule.onNodeWithContentDescription("Mapa-múndi com 1 país visitado")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Mostrar lista de países")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `retry remains actionable in the dark theme`() {
        var retried = false
        showMap(
            visitedCodes = setOf("FR"),
            countriesStatus = DataReadStatus.Unavailable,
            darkTheme = true,
            onAction = { action ->
                if (action is CountryListAction.OnRetry) retried = true
            },
        )

        composeTestRule.onNodeWithText("Show country list").performClick()
        composeTestRule.onNodeWithText("Retry").performScrollTo().performClick()
        assertTrue(retried)
    }

    private fun showMap(
        visitedCodes: Set<String>,
        countries: List<CountryListItem> = listOf(france),
        allCountries: List<CountryListItem> = listOf(unitedStates, france),
        visitedCodesStatus: DataReadStatus = DataReadStatus.Ready,
        mapState: WorldMapState = WorldMapState(
            status = DataReadStatus.Ready,
            paths = mappedPaths,
        ),
        countriesStatus: DataReadStatus = DataReadStatus.Ready,
        locale: Locale = Locale.ENGLISH,
        fontScale: Float = 1f,
        darkTheme: Boolean = false,
        onAction: (CountryListAction) -> Unit = {},
    ) {
        composeTestRule.setContent {
            ProvideLocale(locale) {
                CountryTrackerTheme(darkTheme = darkTheme) {
                    val density = LocalDensity.current
                    CompositionLocalProvider(
                        LocalWindowSizeClass provides compactWindow,
                        LocalDensity provides Density(density.density, fontScale),
                    ) {
                        CountryListScreen(
                            state = CountryListState(
                                isLoading = false,
                                countries = countries,
                                allCountries = allCountries,
                                visitedCountryCodes = visitedCodes,
                                visitedCodesStatus = visitedCodesStatus,
                                statisticsStatus = DataReadStatus.Ready,
                                countriesStatus = countriesStatus,
                                regionsStatus = DataReadStatus.Ready,
                                totalCount = allCountries.size,
                                visitedCount = visitedCodes.size,
                            ),
                            onAction = onAction,
                            mapState = mapState,
                        )
                    }
                }
            }
        }
        composeTestRule.onNodeWithText(localizedString(locale, R.string.tab_map)).performClick()
    }

    private fun localizedString(locale: Locale, id: Int): String {
        val application = RuntimeEnvironment.getApplication()
        val configuration = Configuration(application.resources.configuration).apply {
            setLocale(locale)
        }
        return application.createConfigurationContext(configuration).getString(id)
    }
}
