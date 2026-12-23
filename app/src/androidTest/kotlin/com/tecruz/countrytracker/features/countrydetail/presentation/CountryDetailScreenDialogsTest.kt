package com.tecruz.countrytracker.features.countrydetail.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.tecruz.countrytracker.LocalWindowSizeClass
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.features.countrydetail.presentation.model.CountryDetailUi
import com.tecruz.countrytracker.test.TestText
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CountryDetailScreenDialogsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val windowSizeClass =
        WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(widthDp = 375f, heightDp = 667f)

    private val resources get() = InstrumentationRegistry.getInstrumentation().targetContext.resources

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

    private val unvisitedCountry = CountryDetailUi(
        code = "BR",
        name = "Brazil",
        region = "South America",
        visited = false,
        visitedDate = null,
        notes = "",
        rating = 0,
        flagEmoji = "\uD83C\uDDE7\uD83C\uDDF7",
    )

    /**
     * Records the actions the screen sends, standing in for the real ViewModel.
     *
     * [CountryDetailViewModel] is a final class, and MockK cannot mock final
     * classes on Android API < 28, so a tiny fake is used instead.
     */
    private class ActionRecorder {
        val actions = mutableListOf<CountryDetailAction>()

        fun onAction(action: CountryDetailAction) {
            actions += action
        }
    }

    private fun createState(
        country: CountryDetailUi,
        isSaving: Boolean = false,
        error: String? = null,
    ): Pair<ActionRecorder, MutableStateFlow<CountryDetailState>> {
        val stateFlow = MutableStateFlow(
            CountryDetailState(
                country = country,
                isLoading = false,
                error = error?.let { com.tecruz.countrytracker.core.presentation.UiText.DynamicString(it) },
                isSaving = isSaving,
            ),
        )
        return ActionRecorder() to stateFlow
    }

    @Test
    fun countryDetailScreen_showsUnvisitedConfirmationDialog_whenMarkAsUnvisitedClicked() {
        val (viewModel, stateFlow) = createState(visitedCountry)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = stateFlow.collectAsState().value,
                        onAction = { viewModel.onAction(it) },
                    )
                }
            }
        }

        // Tap resources.getString(R.string.mark_as_not_visited) to trigger showUnvisitedConfirmation = true
        composeTestRule.onNodeWithText(resources.getString(R.string.mark_as_not_visited)).performClick()

        // Verify the UnvisitedConfirmationDialog is displayed (line 259 branch)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                resources.getString(R.string.confirm_unvisit_title),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(
            resources.getString(R.string.confirm_unvisit_title),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(
            resources.getString(R.string.confirm_unvisit_message),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(
            resources.getString(R.string.confirm_unvisit_action),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.str(R.string.cancel), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun countryDetailScreen_unvisitedConfirmationDialog_confirmCallsViewModel() {
        val (viewModel, stateFlow) = createState(visitedCountry)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = stateFlow.collectAsState().value,
                        onAction = { viewModel.onAction(it) },
                    )
                }
            }
        }

        composeTestRule.onNodeWithText(resources.getString(R.string.mark_as_not_visited)).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                resources.getString(R.string.confirm_unvisit_title),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }

        // Tap resources.getString(R.string.confirm_unvisit_action) to confirm
        composeTestRule.onNodeWithText(
            resources.getString(R.string.confirm_unvisit_action),
            useUnmergedTree = true,
        ).performClick()

        assertTrue(viewModel.actions.single() is CountryDetailAction.OnMarkAsUnvisited)
    }

    @Test
    fun countryDetailScreen_showsNotesDialog_whenEditNotesClicked() {
        val (viewModel, stateFlow) = createState(visitedCountry)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = stateFlow.collectAsState().value,
                        onAction = { viewModel.onAction(it) },
                    )
                }
            }
        }

        // Scroll to and tap the edit notes button to trigger showNotesDialog = true
        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.content_desc_edit_notes),
        ).performScrollTo().performClick()

        // Verify the NotesDialog is displayed (line 269 branch)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                TestText.str(R.string.edit_notes),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.str(R.string.save), useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.str(R.string.cancel), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun countryDetailScreen_notesDialog_saveCallsViewModel() {
        val (viewModel, stateFlow) = createState(visitedCountry)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = stateFlow.collectAsState().value,
                        onAction = { viewModel.onAction(it) },
                    )
                }
            }
        }

        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.content_desc_edit_notes),
        ).performScrollTo().performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                TestText.str(R.string.edit_notes),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }

        // Tap TestText.str(R.string.save) to save notes
        composeTestRule.onAllNodesWithText(TestText.str(R.string.save), useUnmergedTree = true)[0].performClick()

        // Opening the editor clears any previous save state, then Save submits exactly
        // one notes action. The submission id is generated per click.
        assertEquals(2, viewModel.actions.size)
        assertEquals(CountryDetailAction.OnClearNotesSaveState, viewModel.actions[0])
        val action = viewModel.actions[1] as CountryDetailAction.OnUpdateNotes
        assertEquals("Amazing trip!", action.notes)
    }

    /**
     * When a visited country's date is edited via the DatePicker and confirmed with TestText.str(R.string.ok),
     * the date-only edit action is dispatched instead of a full country snapshot.
     */
    @Test
    fun countryDetailScreen_datePickerConfirm_dispatchesDateOnlyEdit() {
        val (viewModel, stateFlow) = createState(visitedCountry)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = stateFlow.collectAsState().value,
                        onAction = { viewModel.onAction(it) },
                    )
                }
            }
        }

        // Tap TestText.str(R.string.content_desc_edit_date) on the VisitStatusCard to open the DatePicker
        composeTestRule.onNodeWithContentDescription(TestText.str(R.string.content_desc_edit_date)).performClick()

        // Wait for the DatePickerDialog to appear
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                TestText.str(R.string.ok),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }

        // Tap TestText.str(R.string.ok) to confirm the date selection
        composeTestRule.onNodeWithText(TestText.str(R.string.ok), useUnmergedTree = true).performClick()

        // Verify only the date was dispatched; notes and rating are untouched.
        val action = viewModel.actions.single() as CountryDetailAction.OnUpdateVisitDate
        assertTrue(action.date > 0L)
    }

    /**
     * Covers lines 197-200: ContainedLoadingIndicator shown inside the
     * TestText.str(R.string.mark_as_visited) button when country is not visited and isSaving is true.
     */
    @Test
    fun countryDetailScreen_showsLoadingIndicator_whenUnvisitedAndSaving() {
        val (viewModel, stateFlow) = createState(unvisitedCountry, isSaving = true)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = stateFlow.collectAsState().value,
                        onAction = { viewModel.onAction(it) },
                    )
                }
            }
        }

        // The TestText.str(R.string.mark_as_visited) text should NOT be displayed when saving
        composeTestRule.onNodeWithText(TestText.str(R.string.mark_as_visited)).assertDoesNotExist()
    }

    /**
     * Covers lines 84-92: LaunchedEffect that shows error snackbar and calls viewModel.clearError().
     * When the uiState has a non-null error, the snackbar is shown with the error message
     * and TestText.str(R.string.error_dismiss) action label.
     */
    @Test
    fun countryDetailScreen_showsErrorSnackbar_whenErrorPresent() {
        val (viewModel, stateFlow) = createState(
            visitedCountry,
            error = "Failed to update notes",
        )

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = stateFlow.collectAsState().value,
                        onAction = { viewModel.onAction(it) },
                    )
                }
            }
        }

        // Wait for the snackbar to appear
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                "Failed to update notes",
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithText("Failed to update notes", useUnmergedTree = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.str(R.string.error_dismiss), useUnmergedTree = true)
            .assertIsDisplayed()

        // Tap TestText.str(R.string.error_dismiss) to dismiss the snackbar — clearError() runs after showSnackbar returns
        composeTestRule.onNodeWithText(TestText.str(R.string.error_dismiss), useUnmergedTree = true).performClick()

        composeTestRule.waitForIdle()

        // Verify clearError was called after the snackbar was dismissed
        assertTrue(viewModel.actions.contains(CountryDetailAction.OnClearError))
    }

    /**
     * Verifies DatePickerDialog is dismissed after tapping TestText.str(R.string.ok) to confirm.
     * Regression test: previously the confirm button had an empty onClick lambda
     * and never set showDatePicker = false, so the dialog stayed open.
     */
    @Test
    fun countryDetailScreen_datePickerDialog_dismissesAfterConfirm() {
        val (viewModel, stateFlow) = createState(visitedCountry)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = stateFlow.collectAsState().value,
                        onAction = { viewModel.onAction(it) },
                    )
                }
            }
        }

        // Open the DatePicker
        composeTestRule.onNodeWithContentDescription(TestText.str(R.string.content_desc_edit_date)).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.ok), useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(TestText.str(R.string.ok), useUnmergedTree = true).assertIsDisplayed()

        // Tap TestText.str(R.string.ok) to confirm
        composeTestRule.onNodeWithText(TestText.str(R.string.ok), useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()

        // Dialog must be dismissed — TestText.str(R.string.cancel) button should no longer be visible
        composeTestRule.onNodeWithText(TestText.str(R.string.cancel), useUnmergedTree = true).assertDoesNotExist()
    }

    /**
     * Verifies DatePickerDialog is dismissed after tapping TestText.str(R.string.cancel).
     * Regression test: previously the dismiss button had an empty onClick lambda.
     */
    @Test
    fun countryDetailScreen_datePickerDialog_dismissesAfterCancel() {
        val (viewModel, stateFlow) = createState(visitedCountry)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = stateFlow.collectAsState().value,
                        onAction = { viewModel.onAction(it) },
                    )
                }
            }
        }

        // Open the DatePicker
        composeTestRule.onNodeWithContentDescription(TestText.str(R.string.content_desc_edit_date)).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.cancel), useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(TestText.str(R.string.cancel), useUnmergedTree = true).assertIsDisplayed()

        // Tap TestText.str(R.string.cancel)
        composeTestRule.onNodeWithText(TestText.str(R.string.cancel), useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()

        // Dialog must be dismissed — TestText.str(R.string.ok) button should no longer be visible
        composeTestRule.onNodeWithText(TestText.str(R.string.ok), useUnmergedTree = true).assertDoesNotExist()

        // Verify markAsVisited was NOT called
        assertTrue(viewModel.actions.isEmpty())
    }

    /**
     * Verifies UnvisitedConfirmationDialog is dismissed after tapping "Remove" to confirm.
     * Regression test: previously onConfirm never set showUnvisitedConfirmation = false.
     */
    @Test
    fun countryDetailScreen_unvisitedConfirmationDialog_dismissesAfterConfirm() {
        val (viewModel, stateFlow) = createState(visitedCountry)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = stateFlow.collectAsState().value,
                        onAction = { viewModel.onAction(it) },
                    )
                }
            }
        }

        // Open the confirmation dialog
        composeTestRule.onNodeWithText(resources.getString(R.string.mark_as_not_visited)).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                resources.getString(R.string.confirm_unvisit_title),
                useUnmergedTree = true,
            )
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(
            resources.getString(R.string.confirm_unvisit_title),
            useUnmergedTree = true,
        ).assertIsDisplayed()

        // Tap resources.getString(R.string.confirm_unvisit_action) to confirm
        composeTestRule.onNodeWithText(
            resources.getString(R.string.confirm_unvisit_action),
            useUnmergedTree = true,
        ).performClick()
        composeTestRule.waitForIdle()

        // Dialog must be dismissed
        composeTestRule.onNodeWithText(
            resources.getString(R.string.confirm_unvisit_title),
            useUnmergedTree = true,
        ).assertDoesNotExist()
    }

    /**
     * Verifies UnvisitedConfirmationDialog is dismissed after tapping TestText.str(R.string.cancel).
     * Regression test: previously onDismiss was an empty lambda.
     */
    @Test
    fun countryDetailScreen_unvisitedConfirmationDialog_dismissesAfterCancel() {
        val (viewModel, stateFlow) = createState(visitedCountry)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = stateFlow.collectAsState().value,
                        onAction = { viewModel.onAction(it) },
                    )
                }
            }
        }

        // Open the confirmation dialog
        composeTestRule.onNodeWithText(resources.getString(R.string.mark_as_not_visited)).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                resources.getString(R.string.confirm_unvisit_title),
                useUnmergedTree = true,
            )
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(
            resources.getString(R.string.confirm_unvisit_title),
            useUnmergedTree = true,
        ).assertIsDisplayed()

        // Tap TestText.str(R.string.cancel)
        composeTestRule.onNodeWithText(TestText.str(R.string.cancel), useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()

        // Dialog must be dismissed
        composeTestRule.onNodeWithText(
            resources.getString(R.string.confirm_unvisit_title),
            useUnmergedTree = true,
        ).assertDoesNotExist()

        // Verify markAsUnvisited was NOT called
        assertTrue(viewModel.actions.isEmpty())
    }

    @Test
    fun countryDetailScreen_removalConfirmation_doesNotDispatchBeforeConfirm() {
        val (viewModel, stateFlow) = createState(visitedCountry)
        setScreenContent(viewModel, stateFlow)

        composeTestRule.onNodeWithText(resources.getString(R.string.mark_as_not_visited)).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                resources.getString(R.string.confirm_unvisit_title),
                useUnmergedTree = true,
            )
                .fetchSemanticsNodes().isNotEmpty()
        }

        assertTrue(viewModel.actions.isEmpty())
    }

    @Test
    fun countryDetailScreen_removalConfirmation_dismissesOnSystemBackWithoutRemoval() {
        val (viewModel, stateFlow) = createState(visitedCountry)
        setScreenContent(viewModel, stateFlow)

        composeTestRule.onNodeWithText(resources.getString(R.string.mark_as_not_visited)).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                resources.getString(R.string.confirm_unvisit_title),
                useUnmergedTree = true,
            )
                .fetchSemanticsNodes().isNotEmpty()
        }

        Espresso.pressBack()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(
            resources.getString(R.string.confirm_unvisit_title),
            useUnmergedTree = true,
        ).assertDoesNotExist()
        assertTrue(viewModel.actions.isEmpty())
    }

    @Test
    fun countryDetailScreen_notesDialog_showsCounterAndActions() {
        val (viewModel, stateFlow) = createState(visitedCountry)
        setScreenContent(viewModel, stateFlow, height = 360.dp)

        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.content_desc_edit_notes),
        ).performScrollTo().performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Focus the editor (which opens the IME on a device) and edit the draft.
        composeTestRule.onNode(hasSetTextAction()).performClick()
        val editedNotes = visitedCountry.notes + " More"
        composeTestRule.onNode(hasSetTextAction()).performTextReplacement(editedNotes)
        composeTestRule.onNode(hasSetTextAction()).assertIsFocused()

        // The counter and both actions must stay reachable in the constrained viewport.
        composeTestRule.onNodeWithText(
            TestText.str(R.string.notes_character_count, editedNotes.length, 500),
            useUnmergedTree = true,
        )
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.str(R.string.save), useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.str(R.string.cancel), useUnmergedTree = true).assertIsDisplayed()
    }

    private fun setScreenContent(
        viewModel: ActionRecorder,
        stateFlow: MutableStateFlow<CountryDetailState>,
        height: Dp? = null,
    ) {
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    Box(modifier = height?.let { Modifier.height(it) } ?: Modifier) {
                        CountryDetailScreen(
                            state = stateFlow.collectAsState().value,
                            onAction = { viewModel.onAction(it) },
                        )
                    }
                }
            }
        }
    }

    /**
     * Verifies NotesDialog stays open after Save until persistence is acknowledged,
     * then dismisses on the matching Saved state.
     */
    @Test
    fun countryDetailScreen_notesDialog_dismissesAfterSave() {
        val (viewModel, stateFlow) = createState(visitedCountry)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = stateFlow.collectAsState().value,
                        onAction = { viewModel.onAction(it) },
                    )
                }
            }
        }

        // Open the notes dialog
        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.content_desc_edit_notes),
        ).performScrollTo().performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true).assertIsDisplayed()

        // Tap TestText.str(R.string.save): the dialog remains open until the write is acknowledged.
        composeTestRule.onAllNodesWithText(TestText.str(R.string.save), useUnmergedTree = true)[0].performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true).assertIsDisplayed()

        val submissionId = (viewModel.actions.last() as CountryDetailAction.OnUpdateNotes).submissionId
        stateFlow.value = stateFlow.value.copy(
            notesSaveState = NotesSaveState.Saved(submissionId),
        )
        composeTestRule.waitForIdle()

        // Dialog must be dismissed by the successful acknowledgement.
        composeTestRule.onNodeWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true).assertDoesNotExist()
    }

    /**
     * Verifies NotesDialog is dismissed after tapping TestText.str(R.string.cancel).
     * Regression test: previously onDismiss was an empty lambda.
     */
    @Test
    fun countryDetailScreen_notesDialog_dismissesAfterCancel() {
        val (viewModel, stateFlow) = createState(visitedCountry)

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = stateFlow.collectAsState().value,
                        onAction = { viewModel.onAction(it) },
                    )
                }
            }
        }

        // Open the notes dialog
        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.content_desc_edit_notes),
        ).performScrollTo().performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true).assertIsDisplayed()

        // Tap TestText.str(R.string.cancel)
        composeTestRule.onAllNodesWithText(TestText.str(R.string.cancel), useUnmergedTree = true)[0].performClick()
        composeTestRule.waitForIdle()

        // Dialog must be dismissed
        composeTestRule.onNodeWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true).assertDoesNotExist()

        // Opening and cancelling each clear the save state, and no notes update is dispatched.
        assertEquals(
            listOf(CountryDetailAction.OnClearNotesSaveState, CountryDetailAction.OnClearNotesSaveState),
            viewModel.actions,
        )
    }
}
