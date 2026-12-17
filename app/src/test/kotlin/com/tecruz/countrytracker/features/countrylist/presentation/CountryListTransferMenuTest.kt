package com.tecruz.countrytracker.features.countrylist.presentation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.tecruz.countrytracker.LocalWindowSizeClass
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import com.tecruz.countrytracker.test.KoinResetRule
import com.tecruz.countrytracker.test.ProvideLocale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class CountryListTransferMenuTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule
    val koinResetRule = KoinResetRule()

    private val compactWindow = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(
        widthDp = 375f,
        heightDp = 667f,
    )

    private val state = CountryListState(
        countries = listOf(
            CountryListItem("PT", "Portugal", "Europe", true, "\uD83C\uDDF5\uD83C\uDDF9"),
            CountryListItem("US", "United States", "North America", false, "\uD83C\uDDFA\uD83C\uDDF8"),
        ),
        allCountries = listOf(
            CountryListItem("PT", "Portugal", "Europe", true, "\uD83C\uDDF5\uD83C\uDDF9"),
            CountryListItem("US", "United States", "North America", false, "\uD83C\uDDFA\uD83C\uDDF8"),
        ),
        visitedCountryCodes = setOf("PT"),
        visitedCount = 1,
        totalCount = 2,
        percentage = 50,
        isLoading = false,
        allRegions = emptyList(),
        countriesStatus = DataReadStatus.Ready,
        statisticsStatus = DataReadStatus.Ready,
        visitedCodesStatus = DataReadStatus.Ready,
        regionsStatus = DataReadStatus.Ready,
        catalogStatus = DataReadStatus.Ready,
    )

    private fun setContent(
        transferEnabled: Boolean = true,
        locale: Locale = Locale.ENGLISH,
        fontScale: Float = 1f,
        onExport: () -> Unit = {},
        onImport: () -> Unit = {},
        onPrivacyPolicy: () -> Unit = {},
    ) {
        composeTestRule.setContent {
            ProvideLocale(locale) {
                CountryTrackerTheme(darkTheme = false, dynamicColor = false) {
                    val density = LocalDensity.current
                    CompositionLocalProvider(
                        LocalWindowSizeClass provides compactWindow,
                        LocalDensity provides Density(density.density, fontScale),
                    ) {
                        CountryListScreen(
                            state = state,
                            onAction = {},
                            modifier = Modifier,
                            transferEnabled = transferEnabled,
                            onExportClick = onExport,
                            onImportClick = onImport,
                            onPrivacyPolicyClick = onPrivacyPolicy,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `overflow menu is reachable on the countries tab`() {
        setContent()

        composeTestRule.onNodeWithContentDescription("More options").assertIsDisplayed().performClick()

        composeTestRule.onNodeWithText("Export travel records").assertIsDisplayed()
        composeTestRule.onNodeWithText("Import travel records").assertIsDisplayed()
    }

    @Test
    fun `overflow menu is reachable on the map tab`() {
        setContent()

        composeTestRule.onNodeWithText("Map").performClick()

        composeTestRule.onNodeWithContentDescription("More options").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("Export travel records").assertIsDisplayed()
        composeTestRule.onNodeWithText("Import travel records").assertIsDisplayed()
    }

    @Test
    fun `transfer actions are disabled while the list is not ready`() {
        setContent(transferEnabled = false)

        composeTestRule.onNodeWithContentDescription("More options").performClick()

        composeTestRule.onNodeWithText("Export travel records").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Import travel records").assertIsNotEnabled()
    }

    @Test
    fun `enabled actions dispatch export and import`() {
        var exported = 0
        var imported = 0
        setContent(onExport = { exported++ }, onImport = { imported++ })

        composeTestRule.onNodeWithContentDescription("More options").performClick()
        composeTestRule.onNodeWithText("Export travel records").assertIsEnabled().performClick()
        assertEquals(1, exported)

        composeTestRule.onNodeWithContentDescription("More options").performClick()
        composeTestRule.onNodeWithText("Import travel records").performClick()
        assertEquals(1, imported)
    }

    @Test
    fun `privacy policy stays available while transfer is disabled`() {
        var opened = 0
        setContent(transferEnabled = false, onPrivacyPolicy = { opened++ })

        composeTestRule.onNodeWithContentDescription("More options").performClick()

        composeTestRule.onNodeWithText("Privacy policy").assertIsEnabled().performClick()
        assertEquals(1, opened)
    }

    @Test
    @Config(qualifiers = "pt-rPT")
    fun `portuguese menu labels are translated`() {
        setContent(locale = Locale.forLanguageTag("pt-PT"))

        composeTestRule.onNodeWithContentDescription("Mais opções").performClick()

        composeTestRule.onNodeWithText("Exportar registos de viagem").assertExists()
        composeTestRule.onNodeWithText("Importar registos de viagem").assertExists()
        composeTestRule.onNodeWithText("Política de privacidade").assertExists()
    }

    @Test
    @Config(qualifiers = "w240dp-h640dp")
    fun `narrow app bar keeps the title and overflow accessible`() {
        setContent()

        composeTestRule.onNodeWithText("Country Tracker").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("More options").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land")
    fun `short landscape keeps the overflow menu usable`() {
        setContent()

        composeTestRule.onNodeWithContentDescription("More options").performClick()
        composeTestRule.onNodeWithText("Export travel records").assertExists()
        composeTestRule.onNodeWithText("Import travel records").assertExists()
    }

    @Test
    fun `large font keeps the overflow menu usable`() {
        setContent(fontScale = 2f)

        composeTestRule.onNodeWithContentDescription("More options").performClick()
        composeTestRule.onNodeWithText("Export travel records").assertExists()
        composeTestRule.onNodeWithText("Import travel records").assertExists()
    }
}
