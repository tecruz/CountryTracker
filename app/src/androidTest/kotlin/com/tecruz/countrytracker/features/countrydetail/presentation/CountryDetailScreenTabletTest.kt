package com.tecruz.countrytracker.features.countrydetail.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.tecruz.countrytracker.LocalWindowSizeClass
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.features.countrydetail.presentation.components.HeroCard
import com.tecruz.countrytracker.features.countrydetail.presentation.components.NotesCard
import com.tecruz.countrytracker.features.countrydetail.presentation.components.RatingCard
import com.tecruz.countrytracker.features.countrydetail.presentation.model.CountryDetailUi
import com.tecruz.countrytracker.test.TestText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T032: UI test for CountryDetailScreen on medium screen (600dp).
 * T033: UI test for CountryDetailScreen on large screen (840dp).
 * Verifies detail components display correctly at tablet sizes.
 */
@RunWith(AndroidJUnit4::class)
class CountryDetailScreenTabletTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val mediumWindowSizeClass =
        WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 700f, heightDp = 900f)
    private val expandedWindowSizeClass =
        WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 900f, heightDp = 1200f)

    private val testCountry = CountryDetailUi(
        code = "JP",
        name = TestText.countryName("JP", "Japan"),
        region = TestText.regionLabel("Asia"),
        visited = true,
        visitedDate = 1704067200000L,
        notes = "Beautiful temples and amazing food!",
        rating = 5,
        flagEmoji = "\uD83C\uDDEF\uD83C\uDDF5",
    )

    @Test
    fun heroCard_displaysOnMediumScreen() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides mediumWindowSizeClass) {
                    Box(modifier = Modifier.width(700.dp)) {
                        HeroCard(country = testCountry)
                    }
                }
            }
        }

        composeTestRule.onNodeWithText(TestText.countryName("JP", "Japan")).assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.regionLabel("Asia")).assertIsDisplayed()
    }

    @Test
    fun heroCard_displaysOnExpandedScreen() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides expandedWindowSizeClass) {
                    Box(modifier = Modifier.width(900.dp)) {
                        HeroCard(country = testCountry)
                    }
                }
            }
        }

        composeTestRule.onNodeWithText(TestText.countryName("JP", "Japan")).assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.regionLabel("Asia")).assertIsDisplayed()
    }

    @Test
    fun notesCard_displaysOnMediumScreen() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides mediumWindowSizeClass) {
                    Box(modifier = Modifier.width(700.dp)) {
                        NotesCard(
                            notes = testCountry.notes,
                            onEditNotes = {},
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithText("Beautiful temples and amazing food!").assertIsDisplayed()
    }

    @Test
    fun ratingCard_displaysOnExpandedScreen() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides expandedWindowSizeClass) {
                    Box(modifier = Modifier.width(900.dp)) {
                        RatingCard(
                            rating = 5,
                            onRatingChange = {},
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithText(TestText.str(R.string.your_rating)).assertIsDisplayed()
    }

    // --- Full-screen adaptive cases ---

    private fun setFullScreen(windowSizeClass: WindowSizeClass, height: Dp? = null) {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    Box(modifier = height?.let { Modifier.height(it) } ?: Modifier) {
                        CountryDetailScreen(
                            state = CountryDetailState(country = testCountry, isLoading = false),
                            onAction = {},
                        )
                    }
                }
            }
        }
    }

    @Test
    fun countryDetailScreen_mediumLayoutScrollsToNotesAndRating() {
        setFullScreen(mediumWindowSizeClass)

        composeTestRule.onNodeWithText(TestText.str(R.string.your_rating)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.str(R.string.notes_title)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun countryDetailScreen_removalConfirmationOpensAndDismisses() {
        setFullScreen(mediumWindowSizeClass)

        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        composeTestRule.onNodeWithText(resources.getString(R.string.mark_as_not_visited))
            .performScrollTo().performClick()
        composeTestRule.onNodeWithText(resources.getString(R.string.confirm_unvisit_title)).assertIsDisplayed()

        composeTestRule.onNodeWithText(resources.getString(R.string.cancel)).performClick()
        composeTestRule.onNodeWithText(resources.getString(R.string.confirm_unvisit_title)).assertDoesNotExist()
    }

    @Test
    fun countryDetailScreen_notesDialogSaveAndCancelRemainReachable() {
        setFullScreen(expandedWindowSizeClass)

        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.content_desc_edit_notes),
        ).performScrollTo().performClick()
        composeTestRule.onNodeWithText(TestText.str(R.string.save), useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.str(R.string.cancel), useUnmergedTree = true).assertIsDisplayed()

        composeTestRule.onNodeWithText(TestText.str(R.string.cancel), useUnmergedTree = true).performClick()
        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun countryDetailScreen_shortLandscapeHeightRemainsUsable() {
        val landscapeWindowSizeClass =
            WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 900f, heightDp = 360f)
        setFullScreen(landscapeWindowSizeClass, height = 360.dp)

        // TestText.countryName("JP", "Japan") exists in both the app bar and the hero card, so assert the
        // unique app-bar back action and hero region instead. Use the actual
        // accessibility label: a wrong label makes assertIsDisplayed report the
        // node as "not displayed" because it fetches nodes non-strictly.
        val backDescription = InstrumentationRegistry.getInstrumentation()
            .targetContext.getString(R.string.content_desc_back)
        composeTestRule.onNodeWithContentDescription(backDescription).assertIsDisplayed()

        // At 360dp the hero card can extend below the fold once system bars and
        // content padding are applied, so verify it is reachable by scrolling.
        composeTestRule.onNodeWithText(TestText.regionLabel("Asia")).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(
            InstrumentationRegistry.getInstrumentation().targetContext
                .getString(R.string.mark_as_not_visited),
        ).performScrollTo().assertIsDisplayed()
    }
}
