package com.tecruz.countrytracker.features.countrydetail.presentation

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.tecruz.countrytracker.LocalWindowSizeClass
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.features.countrydetail.presentation.model.CountryDetailUi
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner

/**
 * Regression coverage for the notes editor while a submission is active: duplicates
 * and recreation must not replace the token or unlock the dialog before the original
 * acknowledgement arrives.
 */
@RunWith(RobolectricTestRunner::class)
class CountryDetailNotesSubmissionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val windowSizeClass = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(
        widthDp = 375f,
        heightDp = 667f,
    )

    private val actions = mutableListOf<CountryDetailAction>()

    private var screenState by mutableStateOf(CountryDetailState())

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

    private fun showScreenState(initial: CountryDetailState) {
        screenState = initial
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = screenState,
                        onAction = { actions += it },
                        onNavigateBack = {},
                    )
                }
            }
        }
    }

    private fun openNotesDialog() {
        composeTestRule.onNodeWithContentDescription("Edit notes").performScrollTo().performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText("Edit Notes", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `recreated editor stays locked to the pending submission and dismisses on its acknowledgement`() {
        val restorationTester = StateRestorationTester(composeTestRule)
        screenState = CountryDetailState(country = visitedCountry, isLoading = false)
        restorationTester.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = screenState,
                        onAction = { actions += it },
                        onNavigateBack = {},
                    )
                }
            }
        }
        openNotesDialog()
        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Pending across recreation")
        composeTestRule.onNodeWithText("Save", useUnmergedTree = true).performClick()
        val submission = actions.filterIsInstance<CountryDetailAction.OnUpdateNotes>().single().submissionId

        // The ViewModel survives recreation and is still persisting this submission.
        screenState = screenState.copy(
            notesSaveState = NotesSaveState.Saving,
            activeNotesSubmissionId = submission,
        )
        composeTestRule.waitForIdle()

        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        // The editor stays locked and keeps the original token, so a duplicate cannot
        // replace the acknowledgement that will actually arrive.
        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertExists()
        composeTestRule.onNode(hasText("Cancel") and hasClickAction()).assertIsNotEnabled()
        composeTestRule.onNodeWithContentDescription(string(R.string.content_desc_saving)).assertExists()

        screenState = screenState.copy(
            notesSaveState = NotesSaveState.Saved(submission),
            activeNotesSubmissionId = null,
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `clearing the save outcome does not unlock the editor while the submission is active`() {
        showScreenState(CountryDetailState(country = visitedCountry, isLoading = false))
        openNotesDialog()
        composeTestRule.onNodeWithText("Save", useUnmergedTree = true).performClick()
        val submission = actions.filterIsInstance<CountryDetailAction.OnUpdateNotes>().single().submissionId

        // The outcome can be cleared while the write is still active; the active
        // submission must keep the dialog locked.
        screenState = screenState.copy(
            notesSaveState = NotesSaveState.Idle,
            activeNotesSubmissionId = submission,
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNode(hasText("Cancel") and hasClickAction()).assertIsNotEnabled()
        composeTestRule.onNodeWithContentDescription(string(R.string.content_desc_saving)).assertExists()

        screenState = screenState.copy(
            notesSaveState = NotesSaveState.Saved(submission),
            activeNotesSubmissionId = null,
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertDoesNotExist()
    }
}
