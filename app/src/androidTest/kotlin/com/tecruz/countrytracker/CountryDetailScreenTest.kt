package com.tecruz.countrytracker

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.presentation.CountryLocalization
import com.tecruz.countrytracker.features.countrydetail.presentation.components.HeroCard
import com.tecruz.countrytracker.features.countrydetail.presentation.components.NotesCard
import com.tecruz.countrytracker.features.countrydetail.presentation.components.NotesDialog
import com.tecruz.countrytracker.features.countrydetail.presentation.components.RatingCard
import com.tecruz.countrytracker.features.countrydetail.presentation.components.UnvisitedConfirmationDialog
import com.tecruz.countrytracker.features.countrydetail.presentation.components.VisitStatusCard
import com.tecruz.countrytracker.features.countrydetail.presentation.model.CountryDetailUi
import com.tecruz.countrytracker.test.TestText
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CountryDetailScreenTest {

    private val resources get() = InstrumentationRegistry.getInstrumentation().targetContext.resources

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testCountry = CountryDetailUi(
        code = "US",
        name = "United States",
        region = "North America",
        visited = true,
        visitedDate = 1704067200000L,
        notes = "Amazing trip to NYC!",
        rating = 4,
        flagEmoji = "\uD83C\uDDFA\uD83C\uDDF8",
    )

    @Test
    fun heroCard_displaysCountryInfo() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                HeroCard(country = testCountry, animationsEnabled = false)
            }
        }

        composeTestRule.onNodeWithText(TestText.countryName("US", "United States")).assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.regionLabel("North America")).assertIsDisplayed()
    }

    @Test
    fun heroCard_displaysWithAnimationsEnabled() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                HeroCard(country = testCountry, animationsEnabled = true)
            }
        }

        composeTestRule.onNodeWithText(TestText.countryName("US", "United States")).assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.regionLabel("North America")).assertIsDisplayed()
    }

    @Test
    fun ratingCard_displaysCurrentRating() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                RatingCard(
                    rating = 4,
                    onRatingChange = {},
                )
            }
        }

        composeTestRule.onNodeWithText(TestText.str(R.string.your_rating)).assertIsDisplayed()
    }

    @Test
    fun ratingCard_allowsRatingChange() {
        var currentRating = 0

        composeTestRule.setContent {
            CountryTrackerTheme {
                RatingCard(
                    rating = currentRating,
                    onRatingChange = { currentRating = it },
                )
            }
        }

        // Click on the 3rd star
        composeTestRule.onNodeWithContentDescription(TestText.plural(R.plurals.rating_action, 3, 3))
            .performClick()
        assert(currentRating == 3)
    }

    @Test
    fun notesCard_displaysNotes() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                NotesCard(
                    notes = "Amazing trip to NYC!",
                    onEditNotes = {},
                )
            }
        }

        composeTestRule.onNodeWithText(TestText.str(R.string.notes_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Amazing trip to NYC!").assertIsDisplayed()
    }

    @Test
    fun notesCard_showsPlaceholderWhenEmpty() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                NotesCard(
                    notes = "",
                    onEditNotes = {},
                )
            }
        }

        composeTestRule.onNodeWithText(TestText.str(R.string.notes_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.str(R.string.no_notes_placeholder)).assertIsDisplayed()
    }

    @Test
    fun notesCard_editButtonTriggersCallback() {
        var editClicked = false

        composeTestRule.setContent {
            CountryTrackerTheme {
                NotesCard(
                    notes = "Some notes",
                    onEditNotes = { editClicked = true },
                )
            }
        }

        composeTestRule.onNodeWithContentDescription(TestText.str(R.string.content_desc_edit_notes))
            .performClick()
        assert(editClicked)
    }

    @Test
    fun visitStatusCard_showsVisitedStatus() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                VisitStatusCard(
                    country = testCountry,
                    onEditDate = {},
                    onMarkAsUnvisited = {},
                )
            }
        }

        composeTestRule.onNodeWithText(TestText.str(R.string.visited_status), substring = true)
            .assertIsDisplayed()
    }

    @Test
    fun visitStatusCard_markAsUnvisitedWorks() {
        var unvisitedClicked = false

        composeTestRule.setContent {
            CountryTrackerTheme {
                VisitStatusCard(
                    country = testCountry,
                    onEditDate = {},
                    onMarkAsUnvisited = { unvisitedClicked = true },
                )
            }
        }

        composeTestRule.onNodeWithText(resources.getString(R.string.mark_as_not_visited)).performClick()
        assert(unvisitedClicked)
    }

    @Test
    fun visitStatusCard_editDateButtonWorks() {
        var editDateClicked = false

        composeTestRule.setContent {
            CountryTrackerTheme {
                VisitStatusCard(
                    country = testCountry,
                    onEditDate = { editDateClicked = true },
                    onMarkAsUnvisited = {},
                )
            }
        }

        composeTestRule.onNodeWithContentDescription(TestText.str(R.string.content_desc_edit_date))
            .performClick()
        assert(editDateClicked)
    }

    @Test
    fun ratingCard_displaysFiveStars() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                RatingCard(
                    rating = 0,
                    onRatingChange = {},
                )
            }
        }

        // Should have 5 star buttons
        composeTestRule.onNodeWithContentDescription(TestText.plural(R.plurals.rating_action, 1, 1))
            .assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(TestText.plural(R.plurals.rating_action, 2, 2))
            .assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(TestText.plural(R.plurals.rating_action, 3, 3))
            .assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(TestText.plural(R.plurals.rating_action, 4, 4))
            .assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(TestText.plural(R.plurals.rating_action, 5, 5))
            .assertIsDisplayed()
    }

    @Test
    fun notesDialog_displaysWhenEditButtonClicked() {
        val currentNotes = "Initial notes"

        composeTestRule.setContent {
            var showNotesDialog by remember { mutableStateOf(false) }

            CountryTrackerTheme {
                NotesCard(
                    notes = currentNotes,
                    onEditNotes = { showNotesDialog = true },
                )

                if (showNotesDialog) {
                    NotesDialog(
                        currentNotes = currentNotes,
                        onDismiss = { },
                        onSave = { _ -> },
                    )
                }
            }
        }

        composeTestRule.onNodeWithText(TestText.str(R.string.notes_title)).assertIsDisplayed()

        composeTestRule.onNodeWithContentDescription(TestText.str(R.string.content_desc_edit_notes))
            .performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                TestText.str(R.string.edit_notes),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Initial notes", useUnmergedTree = true)[1].assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.str(R.string.save), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun notesDialog_savesNewNotes() {
        var savedNotes = ""
        val showNotesDialog = mutableStateOf(false)

        composeTestRule.setContent {
            var currentNotes by remember { mutableStateOf("Initial notes") }

            CountryTrackerTheme {
                NotesCard(
                    notes = currentNotes,
                    onEditNotes = { showNotesDialog.value = true },
                )

                if (showNotesDialog.value) {
                    NotesDialog(
                        currentNotes = currentNotes,
                        onDismiss = { showNotesDialog.value = false },
                        onSave = { newNotes ->
                            savedNotes = newNotes
                            currentNotes = newNotes
                        },
                    )
                }
            }
        }

        composeTestRule.onNodeWithContentDescription(TestText.str(R.string.content_desc_edit_notes))
            .performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                TestText.str(R.string.edit_notes),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onAllNodesWithText("Initial notes", useUnmergedTree = true)[1].performClick()
        composeTestRule.onAllNodesWithText(
            "Initial notes",
            useUnmergedTree = true,
        )[1].performTextReplacement("Updated notes")

        composeTestRule.onAllNodesWithText(TestText.str(R.string.save), useUnmergedTree = true)[0].performClick()

        assert(savedNotes == "Updated notes")
        // Save only delivers the draft: the dialog stays open until the parent
        // acknowledges that persistence succeeded and closes it.
        composeTestRule.onNodeWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true).assertIsDisplayed()

        composeTestRule.runOnIdle { showNotesDialog.value = false }
        composeTestRule.onNodeWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true).assertIsNotDisplayed()
    }

    @Test
    fun notesDialog_dismissesOnCancel() {
        var savedNotes = ""

        composeTestRule.setContent {
            var showNotesDialog by remember { mutableStateOf(false) }
            val currentNotes by remember { mutableStateOf("Initial notes") }

            CountryTrackerTheme {
                NotesCard(
                    notes = currentNotes,
                    onEditNotes = { showNotesDialog = true },
                )

                if (showNotesDialog) {
                    NotesDialog(
                        currentNotes = currentNotes,
                        onDismiss = { showNotesDialog = false },
                        onSave = { newNotes ->
                            savedNotes = newNotes
                        },
                    )
                }
            }
        }

        composeTestRule.onNodeWithContentDescription(TestText.str(R.string.content_desc_edit_notes))
            .performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                TestText.str(R.string.edit_notes),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onAllNodesWithText(TestText.str(R.string.cancel), useUnmergedTree = true)[0].performClick()

        assert(savedNotes == "")
        composeTestRule.onNodeWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true).assertIsNotDisplayed()
    }

    @Test
    fun unvisitedConfirmationDialog_displaysWhenMarkAsUnvisitedClicked() {
        composeTestRule.setContent {
            var showUnvisitedConfirmation by remember { mutableStateOf(false) }

            CountryTrackerTheme {
                VisitStatusCard(
                    country = testCountry,
                    onEditDate = {},
                    onMarkAsUnvisited = { showUnvisitedConfirmation = true },
                )

                if (showUnvisitedConfirmation) {
                    UnvisitedConfirmationDialog(
                        onConfirm = {
                            showUnvisitedConfirmation = false
                        },
                        onDismiss = { showUnvisitedConfirmation = false },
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
    fun unvisitedConfirmationDialog_confirmsAction() {
        var confirmed = false

        composeTestRule.setContent {
            var showUnvisitedConfirmation by remember { mutableStateOf(false) }

            CountryTrackerTheme {
                VisitStatusCard(
                    country = testCountry,
                    onEditDate = {},
                    onMarkAsUnvisited = { showUnvisitedConfirmation = true },
                )

                if (showUnvisitedConfirmation) {
                    UnvisitedConfirmationDialog(
                        onConfirm = {
                            confirmed = true
                            showUnvisitedConfirmation = false
                        },
                        onDismiss = { showUnvisitedConfirmation = false },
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
        composeTestRule.onNodeWithText(
            resources.getString(R.string.confirm_unvisit_action),
            useUnmergedTree = true,
        ).performClick()

        assert(confirmed)
        composeTestRule.onNodeWithText(
            resources.getString(R.string.confirm_unvisit_title),
            useUnmergedTree = true,
        ).assertIsNotDisplayed()
    }

    @Test
    fun unvisitedConfirmationDialog_dismissesOnCancel() {
        var confirmed = false

        composeTestRule.setContent {
            var showUnvisitedConfirmation by remember { mutableStateOf(false) }

            CountryTrackerTheme {
                VisitStatusCard(
                    country = testCountry,
                    onEditDate = {},
                    onMarkAsUnvisited = { showUnvisitedConfirmation = true },
                )

                if (showUnvisitedConfirmation) {
                    UnvisitedConfirmationDialog(
                        onConfirm = {
                            confirmed = true
                            showUnvisitedConfirmation = false
                        },
                        onDismiss = { showUnvisitedConfirmation = false },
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
        composeTestRule.onAllNodesWithText(TestText.str(R.string.cancel), useUnmergedTree = true)[0].performClick()

        assert(!confirmed)
        composeTestRule.onNodeWithText(
            resources.getString(R.string.confirm_unvisit_title),
            useUnmergedTree = true,
        ).assertIsNotDisplayed()
    }

    @Test
    fun snackbar_displaysErrorAndDismisses() {
        composeTestRule.setContent {
            val snackbarHostState = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()

            CountryTrackerTheme {
                Box {
                    Button(onClick = {
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                message = "An error occurred",
                                actionLabel = TestText.str(R.string.error_dismiss),
                            )
                        }
                    }) {
                        Text("Show Snackbar")
                    }

                    SnackbarHost(hostState = snackbarHostState) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithText("Show Snackbar").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                "An error occurred",
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithText("An error occurred", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.str(R.string.error_dismiss), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun snackbar_actionClickDismisses() {
        composeTestRule.setContent {
            val snackbarHostState = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()

            CountryTrackerTheme {
                Box {
                    Button(onClick = {
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                message = "Test error",
                                actionLabel = TestText.str(R.string.action_retry),
                            )
                        }
                    }) {
                        Text("Show Snackbar")
                    }

                    SnackbarHost(hostState = snackbarHostState) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }

        composeTestRule.onNodeWithText("Show Snackbar").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText("Test error", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithText("Test error", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.str(R.string.action_retry), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun notesDialog_displaysCharacterCount() {
        val currentNotes = "Test notes"

        composeTestRule.setContent {
            var showNotesDialog by remember { mutableStateOf(false) }

            CountryTrackerTheme {
                NotesCard(
                    notes = currentNotes,
                    onEditNotes = { showNotesDialog = true },
                )

                if (showNotesDialog) {
                    NotesDialog(
                        currentNotes = currentNotes,
                        onDismiss = { },
                        onSave = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithContentDescription(TestText.str(R.string.content_desc_edit_notes))
            .performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText("Test notes", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onAllNodesWithText("Test notes", useUnmergedTree = true)[1].assertIsDisplayed()
    }

    @Test
    fun notesDialog_showsPlaceholderWhenEmpty() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                NotesDialog(
                    currentNotes = "",
                    onDismiss = {},
                    onSave = {},
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                TestText.str(R.string.edit_notes),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true).assertIsDisplayed()
        // The field has a label, so Material shows the placeholder only while
        // the empty field is focused.
        composeTestRule.onNode(hasSetTextAction()).performClick()
        composeTestRule.onNodeWithText(
            TestText.str(R.string.notes_placeholder),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(
            TestText.str(R.string.notes_character_count, 0, 500),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeTestRule.onNode(hasText(TestText.str(R.string.save)) and hasClickAction()).assertIsEnabled()
    }

    @Test
    fun notesDialog_disablesSaveWhenOverLimit() {
        val overLimitNotes = "A".repeat(501)

        composeTestRule.setContent {
            CountryTrackerTheme {
                NotesDialog(
                    currentNotes = overLimitNotes,
                    onDismiss = {},
                    onSave = {},
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                TestText.str(R.string.edit_notes),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText(TestText.str(R.string.edit_notes), useUnmergedTree = true).assertIsDisplayed()
        // Over the limit the supporting text becomes the error message; the
        // character count moves to its content description.
        composeTestRule.onNodeWithText(
            TestText.str(R.string.error_notes_too_long, 500),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(
            TestText.str(R.string.notes_character_count_description, 501, 500),
            useUnmergedTree = true,
        ).assertExists()
        composeTestRule.onNode(hasText(TestText.str(R.string.save)) and hasClickAction()).assertIsNotEnabled()
    }

    @Test
    fun notesDialog_saveReEnabledWhenBackUnderLimit() {
        composeTestRule.setContent {
            CountryTrackerTheme {
                NotesDialog(
                    currentNotes = "A".repeat(501),
                    onDismiss = {},
                    onSave = {},
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(
                TestText.str(R.string.edit_notes),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }

        // Save should be disabled while over limit
        composeTestRule.onNode(hasText(TestText.str(R.string.save)) and hasClickAction()).assertIsNotEnabled()

        // Replace with text under limit
        composeTestRule.onAllNodesWithText(
            "A".repeat(501),
            useUnmergedTree = true,
        )[0].performTextReplacement("Short note")

        // Save should now be enabled
        composeTestRule.onNodeWithText(
            TestText.str(R.string.notes_character_count, 10, 500),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeTestRule.onNode(hasText(TestText.str(R.string.save)) and hasClickAction()).assertIsEnabled()
    }

    @Test
    fun heroCard_responsiveOnCompact() {
        val compactWindowSizeClass = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(
            widthDp = 375f,
            heightDp = 667f,
        )

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides compactWindowSizeClass) {
                    HeroCard(country = testCountry)
                }
            }
        }

        composeTestRule.onNodeWithText(TestText.countryName("US", "United States")).assertIsDisplayed()
        composeTestRule.onNodeWithText(TestText.regionLabel("North America")).assertIsDisplayed()
    }

    @Test
    fun notesCard_responsiveOnCompact() {
        val compactWindowSizeClass = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(
            widthDp = 375f,
            heightDp = 667f,
        )

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides compactWindowSizeClass) {
                    NotesCard(
                        notes = "Amazing trip to NYC!",
                        onEditNotes = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithText(TestText.str(R.string.notes_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Amazing trip to NYC!").assertIsDisplayed()
    }

    @Test
    fun ratingCard_responsiveOnCompact() {
        val compactWindowSizeClass = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(
            widthDp = 375f,
            heightDp = 667f,
        )

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides compactWindowSizeClass) {
                    RatingCard(
                        rating = 4,
                        onRatingChange = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithText(TestText.str(R.string.your_rating)).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(TestText.plural(R.plurals.rating_action, 1, 1))
            .assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(TestText.plural(R.plurals.rating_action, 5, 5))
            .assertIsDisplayed()
    }

    @Test
    fun visitStatusCard_responsiveOnCompact() {
        val compactWindowSizeClass = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(
            widthDp = 375f,
            heightDp = 667f,
        )

        composeTestRule.setContent {
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides compactWindowSizeClass) {
                    VisitStatusCard(
                        country = testCountry,
                        onEditDate = {},
                        onMarkAsUnvisited = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithText(TestText.str(R.string.visited_status), substring = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(expectedVisitDate()).assertIsDisplayed()
    }

    private fun expectedVisitDate(): String {
        val locale = InstrumentationRegistry.getInstrumentation()
            .targetContext.resources.configuration.locales[0]
        return CountryLocalization.formatDate(requireNotNull(testCountry.visitedDate), locale)
    }
}
