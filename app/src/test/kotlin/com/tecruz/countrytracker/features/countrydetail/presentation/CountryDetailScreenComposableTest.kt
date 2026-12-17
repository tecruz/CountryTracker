package com.tecruz.countrytracker.features.countrydetail.presentation

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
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
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.tecruz.countrytracker.LocalWindowSizeClass
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.domain.model.VisitDate
import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.features.countrydetail.presentation.components.NotesDialog
import com.tecruz.countrytracker.features.countrydetail.presentation.model.CountryDetailUi
import java.util.Calendar
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regression coverage for the visit-removal confirmation and notes editing flows on
 * [CountryDetailScreen].
 */
@RunWith(RobolectricTestRunner::class)
class CountryDetailScreenComposableTest {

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

    private val unvisitedCountry = visitedCountry.copy(
        code = "BR",
        name = "Brazil",
        region = "South America",
        visited = false,
        visitedDate = null,
        notes = "",
        rating = 0,
        flagEmoji = "\uD83C\uDDE7\uD83C\uDDF7",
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

    private fun showScreenState(initial: CountryDetailState) {
        screenState = initial
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = screenState,
                        onAction = { actions += it },
                    )
                }
            }
        }
    }

    private fun openRemovalConfirmation() {
        composeTestRule.onNodeWithText(string(R.string.mark_as_not_visited)).performScrollTo().performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(string(R.string.confirm_unvisit_title))
                .fetchSemanticsNodes().isNotEmpty()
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
    fun `removeVisit opens confirmation without dispatching action`() {
        setScreen(visitedCountry)

        openRemovalConfirmation()

        composeTestRule.onNodeWithText(string(R.string.confirm_unvisit_title)).assertIsDisplayed()
        assertTrue(actions.isEmpty())
    }

    @Test
    fun `removeVisit warning explains permanent data loss`() {
        setScreen(visitedCountry)

        openRemovalConfirmation()

        composeTestRule.onNodeWithText(string(R.string.confirm_unvisit_message)).assertIsDisplayed()
    }

    @Test
    fun `removeVisit cancel does not dispatch action`() {
        setScreen(visitedCountry)

        openRemovalConfirmation()
        composeTestRule.onNodeWithText(string(R.string.cancel), useUnmergedTree = true).performClick()

        composeTestRule.onNodeWithText(string(R.string.confirm_unvisit_title)).assertDoesNotExist()
        composeTestRule.onNodeWithText(string(R.string.mark_as_not_visited)).assertIsDisplayed()
        assertTrue(actions.none { it is CountryDetailAction.OnMarkAsUnvisited })
    }

    @Test
    fun `removeVisit confirm dispatches exactly once`() {
        setScreen(visitedCountry)

        openRemovalConfirmation()
        composeTestRule.onNodeWithText(string(R.string.confirm_unvisit_action), useUnmergedTree = true)
            .performClick()

        assertEquals(1, actions.count { it is CountryDetailAction.OnMarkAsUnvisited })
        composeTestRule.onNodeWithText(string(R.string.confirm_unvisit_title)).assertDoesNotExist()
    }

    @Test
    fun `removeVisit confirmation closes when country becomes unvisited`() {
        var country by mutableStateOf(visitedCountry)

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

        openRemovalConfirmation()

        // The visit can disappear while the dialog is open (e.g. restored state or a
        // concurrent update), so the confirmation must not remain actionable.
        country = visitedCountry.copy(
            visited = false,
            visitedDate = null,
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(string(R.string.confirm_unvisit_title)).assertDoesNotExist()
        assertTrue(actions.none { it is CountryDetailAction.OnMarkAsUnvisited })
    }

    @Test
    fun `removeVisit unvisited country has no removal action`() {
        setScreen(unvisitedCountry)

        composeTestRule.onNodeWithText(string(R.string.mark_as_not_visited)).assertDoesNotExist()
        composeTestRule.onNodeWithText(string(R.string.mark_as_visited)).assertIsDisplayed()
    }

    @Test
    fun `notesDialog cancel discards draft`() {
        setScreen(visitedCountry)
        openNotesDialog()

        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Discarded draft")
        composeTestRule.onNodeWithText("Cancel", useUnmergedTree = true).performClick()

        assertTrue(actions.none { it is CountryDetailAction.OnUpdateNotes })
    }

    @Test
    fun `notesDialog save dispatches edited text`() {
        setScreen(visitedCountry)
        openNotesDialog()

        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Edited notes")
        composeTestRule.onNodeWithText("Save", useUnmergedTree = true).performClick()

        val notesActions = actions.filterIsInstance<CountryDetailAction.OnUpdateNotes>()
        assertEquals(1, notesActions.size)
        assertEquals("Edited notes", notesActions.single().notes)
    }

    @Test
    fun `notesDialog over limit disables save`() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                NotesDialog(
                    currentNotes = "A".repeat(501),
                    onDismiss = {},
                    onSave = { actions += CountryDetailAction.OnUpdateNotes(it, "submission-1") },
                )
            }
        }

        composeTestRule.onNode(hasText("Save") and hasClickAction()).assertIsNotEnabled()
    }

    @Test
    fun `notesDialog restoration preserves draft`() {
        val restorationTester = StateRestorationTester(composeTestRule)
        restorationTester.setContent {
            CountryTrackerTheme {
                NotesDialog(
                    currentNotes = "Original notes",
                    onDismiss = {},
                    onSave = {},
                )
            }
        }

        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Unsaved draft")
        restorationTester.emulateSavedInstanceStateRestore()

        composeTestRule.onNodeWithText("Unsaved draft", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `notesDialog remains open while saving`() {
        showScreenState(CountryDetailState(country = visitedCountry, isLoading = false))
        openNotesDialog()

        screenState = screenState.copy(notesSaveState = NotesSaveState.Saving)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithContentDescription(string(R.string.content_desc_saving)).assertExists()
        composeTestRule.onNode(hasText("Cancel") and hasClickAction()).assertIsNotEnabled()
    }

    @Test
    fun `failed notes save keeps exact draft and displays inline error`() {
        showScreenState(CountryDetailState(country = visitedCountry, isLoading = false))
        openNotesDialog()
        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("My retained draft")

        screenState = screenState.copy(
            notesSaveState = NotesSaveState.Failed(
                "submission-1",
                UiText.StringResource(R.string.error_save_notes),
            ),
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("My retained draft", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithText(string(R.string.error_save_notes), useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `retry saves retained draft and closes only on success`() {
        showScreenState(CountryDetailState(country = visitedCountry, isLoading = false))
        openNotesDialog()
        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Retry me")
        composeTestRule.onNodeWithText("Save", useUnmergedTree = true).performClick()

        val firstSubmission = actions.filterIsInstance<CountryDetailAction.OnUpdateNotes>().single()
        screenState = screenState.copy(
            notesSaveState = NotesSaveState.Failed(
                firstSubmission.submissionId,
                UiText.StringResource(R.string.error_save_notes),
            ),
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithText("Save", useUnmergedTree = true).performClick()

        val submitted = actions.filterIsInstance<CountryDetailAction.OnUpdateNotes>()
        assertEquals(2, submitted.size)
        assertTrue(submitted.all { it.notes == "Retry me" })
        assertTrue(submitted[0].submissionId != submitted[1].submissionId)

        // A stale acknowledgement from the first submission must not close the second.
        screenState = screenState.copy(
            notesSaveState = NotesSaveState.Saved(submitted[0].submissionId),
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertExists()

        screenState = screenState.copy(
            notesSaveState = NotesSaveState.Saved(submitted[1].submissionId),
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `identical consecutive failures release the guard without a rendered saving state`() {
        showScreenState(CountryDetailState(country = visitedCountry, isLoading = false))
        openNotesDialog()
        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Retry after identical failures")

        val failure = UiText.StringResource(R.string.error_save_notes)

        // First attempt fails.
        composeTestRule.onNodeWithText("Save", useUnmergedTree = true).performClick()
        val first = actions.filterIsInstance<CountryDetailAction.OnUpdateNotes>().single()
        screenState = screenState.copy(
            notesSaveState = NotesSaveState.Failed(first.submissionId, failure),
        )
        composeTestRule.waitForIdle()

        // The retry fails with the same message, and Saving is never rendered in between.
        composeTestRule.onNodeWithText("Save", useUnmergedTree = true).performClick()
        val second = actions.filterIsInstance<CountryDetailAction.OnUpdateNotes>().last()
        assertTrue(first.submissionId != second.submissionId)
        screenState = screenState.copy(
            notesSaveState = NotesSaveState.Failed(second.submissionId, failure),
        )
        composeTestRule.waitForIdle()

        // The second failure must release the guard even though the outcome text is identical.
        composeTestRule.onNodeWithText("Save", useUnmergedTree = true).performClick()
        val submitted = actions.filterIsInstance<CountryDetailAction.OnUpdateNotes>()
        assertEquals(3, submitted.size)
        val third = submitted.last()
        assertTrue(third.submissionId != second.submissionId)

        screenState = screenState.copy(notesSaveState = NotesSaveState.Saved(third.submissionId))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `unrelated country emission does not reset draft`() {
        showScreenState(CountryDetailState(country = visitedCountry, isLoading = false))
        openNotesDialog()
        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Draft stays")

        screenState = screenState.copy(country = visitedCountry.copy(notes = "Persisted from Room"))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Draft stays", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `recreated notes editor ignores an acknowledgement from the previous process`() {
        val restorationTester = StateRestorationTester(composeTestRule)
        screenState = CountryDetailState(country = visitedCountry, isLoading = false)
        restorationTester.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = screenState,
                        onAction = { actions += it },
                    )
                }
            }
        }
        composeTestRule.onNodeWithContentDescription("Edit notes").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Draft across recreation")
        composeTestRule.onNodeWithText("Save", useUnmergedTree = true).performClick()
        val firstSubmission = actions.filterIsInstance<CountryDetailAction.OnUpdateNotes>().single()
            .submissionId

        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        // The editor, its draft and its pending submission token survive recreation.
        composeTestRule.onNodeWithText("Draft across recreation", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithText("Save", useUnmergedTree = true).performClick()
        val secondSubmission = actions.filterIsInstance<CountryDetailAction.OnUpdateNotes>().last()
            .submissionId
        assertTrue(firstSubmission != secondSubmission)

        // A delayed acknowledgement for the pre-recreation submission must be ignored.
        screenState = screenState.copy(notesSaveState = NotesSaveState.Saved(firstSubmission))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertExists()

        screenState = screenState.copy(notesSaveState = NotesSaveState.Saved(secondSubmission))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `recreated notes editor dismisses on the original acknowledgement without resubmitting`() {
        val restorationTester = StateRestorationTester(composeTestRule)
        screenState = CountryDetailState(country = visitedCountry, isLoading = false)
        restorationTester.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    CountryDetailScreen(
                        state = screenState,
                        onAction = { actions += it },
                    )
                }
            }
        }
        composeTestRule.onNodeWithContentDescription("Edit notes").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Draft across recreation")
        composeTestRule.onNodeWithText("Save", useUnmergedTree = true).performClick()
        val submission = actions.filterIsInstance<CountryDetailAction.OnUpdateNotes>().single().submissionId

        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()

        // Without resubmitting, the restored pending token still matches the
        // acknowledgement of the original request, so the editor closes.
        screenState = screenState.copy(notesSaveState = NotesSaveState.Saved(submission))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `duplicate save before saving state is accepted once and its acknowledgement closes editor`() {
        showScreenState(CountryDetailState(country = visitedCountry, isLoading = false))
        openNotesDialog()

        // The first click locks the editor synchronously, so the Save label is
        // already replaced by the saving indicator before the ViewModel's Saving
        // state reaches composition. A second click on that same confirm button
        // must still be ignored by the in-flight guard.
        composeTestRule.onNodeWithText("Save", useUnmergedTree = true).performClick()
        composeTestRule.onNode(
            hasClickAction() and hasAnyDescendant(
                hasContentDescription(string(R.string.content_desc_saving)),
            ),
            useUnmergedTree = true,
        ).performClick()
        composeTestRule.waitForIdle()

        val submissions = actions.filterIsInstance<CountryDetailAction.OnUpdateNotes>()
        assertEquals(1, submissions.size)
        val accepted = submissions.single().submissionId

        screenState = screenState.copy(notesSaveState = NotesSaveState.Saved(accepted))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `successful save without changed persisted text closes dialog`() {
        showScreenState(CountryDetailState(country = visitedCountry, isLoading = false))
        openNotesDialog()
        composeTestRule.onNodeWithText("Save", useUnmergedTree = true).performClick()
        val submissionId = actions.filterIsInstance<CountryDetailAction.OnUpdateNotes>().single().submissionId

        screenState = screenState.copy(notesSaveState = NotesSaveState.Saved(submissionId))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `failed draft survives state restoration`() {
        val restorationTester = StateRestorationTester(composeTestRule)
        restorationTester.setContent {
            CountryTrackerTheme {
                NotesDialog(
                    currentNotes = "Original notes",
                    onDismiss = {},
                    onSave = {},
                    saveError = UiText.StringResource(R.string.error_save_notes),
                )
            }
        }

        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Unsaved failed draft")
        restorationTester.emulateSavedInstanceStateRestore()

        composeTestRule.onNodeWithText("Unsaved failed draft", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithText(string(R.string.error_save_notes), useUnmergedTree = true).assertExists()
    }

    @Test
    fun `cancel after failure discards draft`() {
        showScreenState(CountryDetailState(country = visitedCountry, isLoading = false))
        openNotesDialog()
        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Discarded failed draft")
        screenState = screenState.copy(
            notesSaveState = NotesSaveState.Failed(
                "submission-1",
                UiText.StringResource(R.string.error_save_notes),
            ),
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Cancel", useUnmergedTree = true).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertDoesNotExist()
        assertTrue(actions.contains(CountryDetailAction.OnClearNotesSaveState))

        screenState = screenState.copy(notesSaveState = NotesSaveState.Idle)
        composeTestRule.onNodeWithContentDescription("Edit notes").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNode(hasSetTextAction()).assert(hasText("Amazing trip!"))
        composeTestRule.onNode(hasSetTextAction()).assert(!hasText("Discarded failed draft"))
    }

    @Test
    fun `reopening editor does not consume old save success`() {
        showScreenState(CountryDetailState(country = visitedCountry, isLoading = false))
        openNotesDialog()
        composeTestRule.onNodeWithText("Save", useUnmergedTree = true).performClick()
        val submissionId = actions.filterIsInstance<CountryDetailAction.OnUpdateNotes>().single().submissionId
        screenState = screenState.copy(notesSaveState = NotesSaveState.Saved(submissionId))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertDoesNotExist()

        // The old Saved state is still present in this fixture when the editor is reopened.
        composeTestRule.onNodeWithContentDescription("Edit notes").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `removed visit closes obsolete editor`() {
        showScreenState(CountryDetailState(country = visitedCountry, isLoading = false))
        openNotesDialog()

        screenState = screenState.copy(
            country = visitedCountry.copy(visited = false, visitedDate = null),
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertDoesNotExist()
        assertTrue(actions.contains(CountryDetailAction.OnClearNotesSaveState))
    }

    // region Read recovery

    @Test
    fun `read failure displays retry and back`() {
        showScreenState(
            CountryDetailState(
                country = null,
                isLoading = false,
                readStatus = CountryDetailReadStatus.Unavailable,
            ),
        )

        composeTestRule.onNodeWithText(string(R.string.error_load_country)).assertExists()
        composeTestRule.onNodeWithText(string(R.string.action_retry)).assertExists()
        composeTestRule.onNodeWithText(string(R.string.content_desc_back)).assertExists()
        composeTestRule.onNodeWithText(string(R.string.error_country_not_found)).assertDoesNotExist()
    }

    @Test
    fun `retry dispatches exactly one retry action`() {
        showScreenState(
            CountryDetailState(
                country = null,
                isLoading = false,
                readStatus = CountryDetailReadStatus.Unavailable,
            ),
        )

        composeTestRule.onNodeWithText(string(R.string.action_retry)).performClick()

        assertEquals(1, actions.count { it is CountryDetailAction.OnRetry })
    }

    @Test
    fun `toolbar back requests navigation through the view model`() {
        setScreen(visitedCountry)

        composeTestRule.onNodeWithContentDescription(string(R.string.content_desc_back)).performClick()

        // The ViewModel drains accepted writes before it emits NavigateBack.
        assertEquals(1, actions.count { it is CountryDetailAction.OnBackRequested })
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

    @Test
    fun `missing country displays back without retry`() {
        showScreenState(
            CountryDetailState(
                country = null,
                isLoading = false,
                readStatus = CountryDetailReadStatus.NotFound,
            ),
        )

        composeTestRule.onNodeWithText(string(R.string.error_country_not_found)).assertExists()
        composeTestRule.onNodeWithText(string(R.string.action_retry)).assertDoesNotExist()
        composeTestRule.onNodeWithText(string(R.string.content_desc_back)).assertExists()
    }

    @Test
    fun `successful retry replaces failure with country content`() {
        showScreenState(
            CountryDetailState(
                country = null,
                isLoading = false,
                readStatus = CountryDetailReadStatus.Unavailable,
            ),
        )
        composeTestRule.onNodeWithText(string(R.string.error_load_country)).assertExists()

        screenState = CountryDetailState(
            country = visitedCountry,
            isLoading = false,
            readStatus = CountryDetailReadStatus.Ready,
        )
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(string(R.string.error_load_country)).assertDoesNotExist()
        composeTestRule.onNodeWithText(visitedCountry.region).assertExists()
    }

    @Test
    @Config(qualifiers = "w900dp-h360dp-land")
    fun `read failure actions remain reachable in short landscape`() {
        val landscapeWindowSizeClass = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(
            widthDp = 900f,
            heightDp = 360f,
        )
        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides landscapeWindowSizeClass) {
                    Box(modifier = Modifier.height(360.dp)) {
                        CountryDetailScreen(
                            state = CountryDetailState(
                                country = null,
                                isLoading = false,
                                readStatus = CountryDetailReadStatus.Unavailable,
                            ),
                            onAction = { actions += it },
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithText(string(R.string.action_retry)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.content_desc_back)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `notes draft survives a read failure and is restored after retry`() {
        showScreenState(
            CountryDetailState(
                country = visitedCountry,
                isLoading = false,
                readStatus = CountryDetailReadStatus.Ready,
            ),
        )
        openNotesDialog()
        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Draft kept through failure")

        screenState = CountryDetailState(
            country = null,
            isLoading = false,
            readStatus = CountryDetailReadStatus.Unavailable,
        )
        composeTestRule.waitForIdle()

        // The editor must not cover the recovery actions while the read is unavailable.
        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithText(string(R.string.error_load_country)).assertExists()
        composeTestRule.onNodeWithText(string(R.string.action_retry)).performClick()
        assertTrue(actions.any { it is CountryDetailAction.OnRetry })

        screenState = CountryDetailState(
            country = visitedCountry,
            isLoading = false,
            readStatus = CountryDetailReadStatus.Ready,
        )
        composeTestRule.waitForIdle()

        // A successful recovery restores the editor with the typed draft intact.
        composeTestRule.onNodeWithText("Edit Notes", useUnmergedTree = true).assertExists()
        composeTestRule.onNode(hasSetTextAction()).assert(hasText("Draft kept through failure"))
    }

    // endregion

    @Test
    @Config(qualifiers = "w900dp-h360dp-land")
    fun `short landscape keeps app bar hero and removal action reachable`() {
        val landscapeWindowSizeClass = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(
            widthDp = 900f,
            heightDp = 360f,
        )

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides landscapeWindowSizeClass) {
                    Box(modifier = Modifier.height(360.dp)) {
                        CountryDetailScreen(
                            state = CountryDetailState(country = visitedCountry, isLoading = false),
                            onAction = { actions += it },
                        )
                    }
                }
            }
        }

        // Mirrors the instrumented short-landscape test: the app bar must stay
        // visible, while the hero and the removal action must remain reachable
        // through the scrollable content.
        val backDescription = ApplicationProvider.getApplicationContext<Context>()
            .getString(R.string.content_desc_back)
        composeTestRule.onNodeWithContentDescription(backDescription).assertIsDisplayed()
        composeTestRule.onNodeWithText(visitedCountry.region).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.mark_as_not_visited)).performScrollTo().assertIsDisplayed()
    }
}
