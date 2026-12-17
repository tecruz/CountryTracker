package com.tecruz.countrytracker.features.countrydetail.presentation

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.tecruz.countrytracker.LocalWindowSizeClass
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.domain.model.VisitDate
import com.tecruz.countrytracker.features.countrydetail.presentation.model.CountryDetailUi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import java.util.Calendar

/**
 * Visit-date and rating editing on [CountryDetailScreen], split from
 * CountryDetailScreenComposableTest so both classes stay focused.
 */
@RunWith(RobolectricTestRunner::class)
class CountryDetailVisitEditingTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val windowSizeClass = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(
        widthDp = 375f,
        heightDp = 667f,
    )

    private val actions = mutableListOf<CountryDetailAction>()

    private fun string(id: Int): String = ApplicationProvider.getApplicationContext<Context>().getString(id)

    private val visitedCountry = CountryDetailUi(
        code = "US",
        name = "United States",
        region = "North America",
        visited = true,
        visitedDate = 1704067200000L,
        notes = "Amazing trip!",
        rating = 4,
        flagEmoji = "\uD83C\uDDFA\uD83C\uDDF8",
    )

    @After
    fun tearDown() {
        try {
            stopKoin()
        } catch (_: IllegalStateException) {
            // Robolectric may have started Koin from the application.
        }
    }

    private fun setScreen(country: CountryDetailUi) {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = CountryDetailState(country = country, isLoading = false),
                        onAction = { actions += it },
                    )
                }
            }
        }
    }

    @Test
    fun `confirming an out-of-window date without a selection keeps the stored instant`() {
        val stored = VisitDate.utcMidnight(2101, Calendar.JANUARY, 1)
        setScreen(visitedCountry.copy(visitedDate = stored))

        composeTestRule.onNodeWithContentDescription(string(R.string.content_desc_edit_date))
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithText(string(R.string.ok)).performClick()
        composeTestRule.waitForIdle()

        assertTrue(
            "No date update expected, got ${actions.filterIsInstance<CountryDetailAction.OnUpdateVisitDate>()}",
            actions.none { it is CountryDetailAction.OnUpdateVisitDate },
        )
    }

    @Test
    fun `clearing the rating dispatches zero without removing the visit`() {
        setScreen(visitedCountry)

        composeTestRule.onNodeWithText(string(R.string.clear_rating)).performScrollTo().performClick()

        assertEquals(
            listOf(CountryDetailAction.OnUpdateRating(0)),
            actions.filterIsInstance<CountryDetailAction.OnUpdateRating>(),
        )
    }

    @Test
    fun `clear rating is hidden when no rating is set`() {
        setScreen(visitedCountry.copy(rating = 0))

        composeTestRule.onNodeWithText(string(R.string.clear_rating)).assertDoesNotExist()
    }
}
