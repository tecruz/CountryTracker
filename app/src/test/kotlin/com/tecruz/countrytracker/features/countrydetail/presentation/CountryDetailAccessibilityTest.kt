package com.tecruz.countrytracker.features.countrydetail.presentation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.tecruz.countrytracker.LocalWindowSizeClass
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.domain.model.Country
import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.features.countrydetail.presentation.components.NotesDialog
import com.tecruz.countrytracker.features.countrydetail.presentation.model.CountryDetailUi
import com.tecruz.countrytracker.test.ProvideLocale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class CountryDetailAccessibilityTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val compactWindow = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(
        widthDp = 375f,
        heightDp = 667f,
    )

    private val visitedCountry = CountryDetailUi(
        code = "FR",
        name = "France",
        region = "Europe",
        visited = true,
        visitedDate = 1_704_067_200_000L,
        notes = "Bom vinho",
        rating = 0,
        flagEmoji = "\uD83C\uDDEB\uD83C\uDDF7",
    )

    private val unvisitedCountry = visitedCountry.copy(
        code = "JP",
        name = "Japan",
        region = "Asia",
        visited = false,
        visitedDate = null,
        notes = "",
    )

    @After
    fun tearDown() {
        try {
            stopKoin()
        } catch (_: IllegalStateException) {
            // Robolectric may have started Koin from the application.
        }
    }

    @Test
    fun `only the chosen rating is selected and actions use plural labels`() {
        var changedRating: Int? = null
        showDetail(
            country = visitedCountry.copy(rating = 3),
            onAction = { action ->
                if (action is CountryDetailAction.OnUpdateRating) changedRating = action.rating
            },
        )

        composeTestRule.onNodeWithContentDescription("Rate 3 stars").assertIsSelected()
        composeTestRule.onNodeWithContentDescription("Rate 1 star").assertIsNotSelected()
        composeTestRule.onNodeWithContentDescription("Rate 5 stars").assertIsNotSelected()

        composeTestRule.onNodeWithContentDescription("Rate 5 stars").performScrollTo().performClick()
        assertEquals(5, changedRating)
    }

    @Test
    fun `unrated country exposes the unrated state`() {
        showDetail(country = visitedCountry.copy(rating = 0))

        composeTestRule.onNodeWithText("Not rated").assertExists()
        composeTestRule.onNodeWithContentDescription("Rate 1 star").assertIsNotSelected()
    }

    @Test
    fun `visit status and removal confirmation expose independent actions`() {
        var unvisited = false
        showDetail(
            country = visitedCountry,
            onAction = { action ->
                if (action is CountryDetailAction.OnMarkAsUnvisited) unvisited = true
            },
        )

        val resources = RuntimeEnvironment.getApplication().resources
        val markAsNotVisited = resources.getString(R.string.mark_as_not_visited)
        val removeVisitTitle = resources.getString(R.string.confirm_unvisit_title)

        composeTestRule.onNodeWithText(markAsNotVisited).performScrollTo().performClick()
        composeTestRule.onNodeWithText(removeVisitTitle).assertExists()
        composeTestRule.onNodeWithText(resources.getString(R.string.cancel)).performClick()
        composeTestRule.onNodeWithText(removeVisitTitle).assertDoesNotExist()

        composeTestRule.onNodeWithText(markAsNotVisited).performScrollTo().performClick()
        composeTestRule.onNodeWithText(resources.getString(R.string.confirm_unvisit_action)).performClick()
        assertEquals(true, unvisited)
    }

    @Test
    fun `notes dialog labels the field and blocks an over-limit save`() {
        showDetail(country = visitedCountry)

        composeTestRule.onNodeWithContentDescription("Edit notes").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Edit Notes").assertExists()
        composeTestRule.onNode(hasSetTextAction())
            .assert(hasText("Notes", substring = true))
            .assert(hasText("9 / 500", substring = true))

        composeTestRule.onNode(hasSetTextAction())
            .performTextReplacement("a".repeat(Country.MAX_NOTES_LENGTH + 1))

        composeTestRule.onNodeWithText("Notes cannot exceed 500 characters").assertExists()
        composeTestRule.onNodeWithText("Save").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Cancel").performClick()
        composeTestRule.onNodeWithText("Edit Notes").assertDoesNotExist()
    }

    @Test
    fun `notes dialog shows the placeholder once the empty field is focused`() {
        showDetail(country = visitedCountry.copy(notes = ""))

        composeTestRule.onNodeWithContentDescription("Edit notes").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Edit Notes").assertExists()

        composeTestRule.onNode(hasSetTextAction()).performClick()
        composeTestRule.onNodeWithText("Write your memories here…", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun `notes dialog saves a valid draft`() {
        var savedNotes: String? = null
        showDetail(
            country = visitedCountry,
            onAction = { action ->
                if (action is CountryDetailAction.OnUpdateNotes) savedNotes = action.notes
            },
        )

        composeTestRule.onNodeWithContentDescription("Edit notes").performScrollTo().performClick()
        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Memórias de Lisboa")
        composeTestRule.onNodeWithText("Save").assertIsEnabled().performClick()

        assertEquals("Memórias de Lisboa", savedNotes)
    }

    @Test
    fun `unvisited country opens the date picker from the visit action`() {
        showDetail(country = unvisitedCountry)

        composeTestRule.onNodeWithText("Mark as Visited").performScrollTo().performClick()

        composeTestRule.onNodeWithText("OK").assertExists()
        composeTestRule.onNodeWithText("Cancel").assertExists()
    }

    @Test
    fun `Portuguese labels are exposed across rating visit and notes`() {
        showDetail(
            country = visitedCountry.copy(rating = 3),
            locale = Locale.forLanguageTag("pt-PT"),
        )

        composeTestRule.onNodeWithText("A sua avaliação").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Avaliar com 3 estrelas").assertIsSelected()
        composeTestRule.onNodeWithText("Visitado", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Editar notas").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Notas").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `Portuguese visit status stays readable at two hundred percent`() {
        showDetail(
            country = visitedCountry,
            locale = Locale.forLanguageTag("pt-PT"),
            fontScale = 2f,
        )

        composeTestRule.onNodeWithText("Visitado", substring = true).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Marcar como não visitado").performScrollTo()
            .assertIsDisplayed()
            .assertWidthIsAtLeast(1.dp)
    }

    @Test
    fun `saving notes exposes the saving label and blocks dismissal`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                NotesDialog(
                    currentNotes = "Existing notes",
                    onDismiss = {},
                    onSave = {},
                    isSaving = true,
                )
            }
        }

        composeTestRule.onNodeWithContentDescription("Saving").assertExists()
        composeTestRule.onNodeWithText("Cancel").assertIsNotEnabled()
    }

    @Test
    fun `failed notes save is announced politely`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                NotesDialog(
                    currentNotes = "Existing notes",
                    onDismiss = {},
                    onSave = {},
                    saveError = UiText.StringResource(R.string.error_save_notes),
                )
            }
        }

        val message = RuntimeEnvironment.getApplication().getString(R.string.error_save_notes)
        composeTestRule.onNodeWithText(message).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite),
        )
    }

    @Test
    @Config(qualifiers = "pt-rPT")
    fun `Portuguese notes failure is localized`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                NotesDialog(
                    currentNotes = "Notas existentes",
                    onDismiss = {},
                    onSave = {},
                    saveError = UiText.StringResource(R.string.error_save_notes),
                )
            }
        }

        composeTestRule.onNodeWithText("Não foi possível guardar as suas notas. Tente novamente.")
            .assertExists()
    }

    @Test
    @Config(qualifiers = "pt-rPT")
    fun `Portuguese read failure exposes localized retry and back`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides compactWindow) {
                    CountryDetailScreen(
                        state = CountryDetailState(
                            country = null,
                            isLoading = false,
                            readStatus = CountryDetailReadStatus.Unavailable,
                        ),
                        onAction = {},
                        onNavigateBack = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("Não foi possível carregar os detalhes do país").assertExists()
        composeTestRule.onNodeWithText("Tentar novamente").assertExists()
        composeTestRule.onNodeWithText("Voltar").assertExists()
    }

    @Test
    @Config(qualifiers = "pt-rPT")
    fun `missing country uses distinct localized text`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides compactWindow) {
                    CountryDetailScreen(
                        state = CountryDetailState(
                            country = null,
                            isLoading = false,
                            readStatus = CountryDetailReadStatus.NotFound,
                        ),
                        onAction = {},
                        onNavigateBack = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("País não encontrado").assertExists()
        composeTestRule.onNodeWithText("Tentar novamente").assertDoesNotExist()
    }

    private fun showDetail(
        country: CountryDetailUi,
        locale: Locale = Locale.ENGLISH,
        fontScale: Float = 1f,
        onAction: (CountryDetailAction) -> Unit = {},
    ) {
        composeTestRule.setContent {
            ProvideLocale(locale) {
                CountryTrackerTheme {
                    val density = LocalDensity.current
                    CompositionLocalProvider(
                        LocalWindowSizeClass provides compactWindow,
                        LocalDensity provides Density(density.density, fontScale),
                    ) {
                        CountryDetailScreen(
                            state = CountryDetailState(country = country, isLoading = false),
                            onAction = onAction,
                            onNavigateBack = {},
                        )
                    }
                }
            }
        }
    }
}
