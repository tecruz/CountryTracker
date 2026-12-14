package com.tecruz.countrytracker.features.countrydetail.presentation

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.domain.model.Country
import com.tecruz.countrytracker.features.countrydetail.presentation.components.NotesDialog
import com.tecruz.countrytracker.features.countrydetail.presentation.components.NotesDialogContent
import com.tecruz.countrytracker.test.KoinResetRule
import com.tecruz.countrytracker.test.ProvideLocale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * Focused Compose coverage for the notes dialog boundaries, restoration,
 * localisation and constrained layouts. The dialog body is constrained
 * directly because a separate dialog window would ignore the test bounds.
 */
@RunWith(RobolectricTestRunner::class)
class NotesDialogTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule
    val koinResetRule = KoinResetRule()

    @Test
    fun `exactly five hundred characters can be saved`() {
        val draft = "a".repeat(Country.MAX_NOTES_LENGTH)
        var saved: String? = null
        setDialog(onSave = { saved = it })

        composeTestRule.onNode(hasSetTextAction()).performTextReplacement(draft)

        composeTestRule.onNodeWithText("500 / 500", useUnmergedTree = true).assertExists()
        saveButton().assertIsEnabled().performClick()
        assertEquals(draft, saved)
    }

    @Test
    fun `over limit draft is retained with an error and disabled save`() {
        val draft = "a".repeat(Country.MAX_NOTES_LENGTH + 1)
        setDialog()

        composeTestRule.onNode(hasSetTextAction()).performTextReplacement(draft)

        composeTestRule.onNode(hasSetTextAction()).assert(hasText(draft))
        composeTestRule.onNodeWithText("Notes cannot exceed 500 characters", useUnmergedTree = true)
            .assertExists()
        composeTestRule.onNodeWithContentDescription("501 of 500 characters used", useUnmergedTree = true)
            .assertExists()
        saveButton().assertIsNotEnabled()
    }

    @Test
    fun `reducing an over limit draft clears the error and re-enables save`() {
        val maxLength = Country.MAX_NOTES_LENGTH
        setDialog()

        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("a".repeat(maxLength + 1))
        saveButton().assertIsNotEnabled()

        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("a".repeat(maxLength))

        composeTestRule.onNodeWithText("Notes cannot exceed 500 characters", useUnmergedTree = true)
            .assertDoesNotExist()
        composeTestRule.onNodeWithText("500 / 500", useUnmergedTree = true).assertExists()
        saveButton().assertIsEnabled()
    }

    @Test
    fun `valid draft survives saved instance restoration`() {
        val restorationTester = StateRestorationTester(composeTestRule)
        restorationTester.setContent {
            CountryTrackerTheme(darkTheme = false, dynamicColor = false) {
                NotesDialog(currentNotes = "", onDismiss = {}, onSave = {})
            }
        }

        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Restored draft")
        restorationTester.emulateSavedInstanceStateRestore()

        composeTestRule.onNode(hasSetTextAction()).assert(hasText("Restored draft"))
        composeTestRule.onNodeWithText("14 / 500", useUnmergedTree = true).assertExists()
        saveButton().assertIsEnabled()
    }

    @Test
    fun `over limit draft survives saved instance restoration`() {
        val draft = "a".repeat(Country.MAX_NOTES_LENGTH + 1)
        val restorationTester = StateRestorationTester(composeTestRule)
        restorationTester.setContent {
            CountryTrackerTheme(darkTheme = false, dynamicColor = false) {
                NotesDialog(currentNotes = "", onDismiss = {}, onSave = {})
            }
        }

        composeTestRule.onNode(hasSetTextAction()).performTextReplacement(draft)
        restorationTester.emulateSavedInstanceStateRestore()

        composeTestRule.onNode(hasSetTextAction()).assert(hasText(draft))
        composeTestRule.onNodeWithText("Notes cannot exceed 500 characters", useUnmergedTree = true)
            .assertExists()
        composeTestRule.onNodeWithContentDescription("501 of 500 characters used", useUnmergedTree = true)
            .assertExists()
        saveButton().assertIsNotEnabled()
    }

    @Test
    fun `cancel dismisses without saving the edited draft`() {
        var dismissed = false
        var saved: String? = null
        setDialog(onDismiss = { dismissed = true }, onSave = { saved = it })

        composeTestRule.onNode(hasSetTextAction()).performTextReplacement("Unsaved draft")
        cancelButton().performClick()

        assertTrue(dismissed)
        assertNull(saved)
    }

    @Test
    fun `focused empty editor exposes its label and placeholder`() {
        setDialog()

        composeTestRule.onNode(hasSetTextAction()).performClick()

        composeTestRule.onNodeWithText("Notes", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithText("Write your memories here…", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land")
    fun `short landscape keeps the editor supporting text and actions usable`() {
        setDialog(width = 560.dp, height = 240.dp)

        composeTestRule.onNode(hasSetTextAction()).assertHeightIsAtLeast(1.dp)
        composeTestRule.onNodeWithText("0 / 500", useUnmergedTree = true).assertIsDisplayed()
        saveButton().assertIsDisplayed().assertIsEnabled()
        cancelButton().assertIsDisplayed()
    }

    @Test
    fun `english at two hundred percent keeps valid and invalid drafts usable`() {
        setDialog(fontScale = 2f, width = 320.dp, height = 240.dp)

        composeTestRule.onNode(hasSetTextAction()).performScrollTo()
            .performTextReplacement("a".repeat(Country.MAX_NOTES_LENGTH + 1))

        composeTestRule.onNodeWithText("Notes cannot exceed 500 characters", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        saveButton().performScrollTo().assertIsDisplayed().assertIsNotEnabled()

        composeTestRule.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("Short")

        composeTestRule.onNodeWithText("5 / 500", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        saveButton().performScrollTo().assertIsDisplayed().assertIsEnabled()
    }

    @Test
    fun `portuguese at two hundred percent keeps the error and both actions reachable`() {
        var dismissed = false
        setDialog(
            locale = Locale.forLanguageTag("pt-PT"),
            fontScale = 2f,
            width = 320.dp,
            height = 240.dp,
            onDismiss = { dismissed = true },
        )

        composeTestRule.onNode(hasSetTextAction()).performScrollTo()
            .performTextReplacement("a".repeat(Country.MAX_NOTES_LENGTH + 1))

        composeTestRule.onNodeWithText("As notas não podem exceder 500 caracteres", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNode(hasText("Guardar") and hasClickAction())
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsNotEnabled()
        composeTestRule.onNode(hasText("Cancelar") and hasClickAction())
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        assertTrue(dismissed)
    }

    @Test
    fun `portuguese at two hundred percent reaches actions when wrapped content overflows the estimate`() {
        var dismissed = false
        // The one-line height estimate fits at this size, but the translated
        // title, validation message and actions wrap past it.
        setDialog(
            locale = Locale.forLanguageTag("pt-PT"),
            fontScale = 2f,
            width = 320.dp,
            height = 340.dp,
            onDismiss = { dismissed = true },
        )

        composeTestRule.onNode(hasSetTextAction()).performScrollTo()
            .performTextReplacement("a".repeat(Country.MAX_NOTES_LENGTH + 1))

        composeTestRule.onNodeWithText("As notas não podem exceder 500 caracteres", useUnmergedTree = true)
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNode(hasText("Guardar") and hasClickAction())
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsNotEnabled()
        composeTestRule.onNode(hasText("Cancelar") and hasClickAction())
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        assertTrue(dismissed)
    }

    @Test
    fun `long multiline draft scrolls inside the editor while actions stay operable`() {
        val draft = (1..40).joinToString("\n") { "Line $it" }
        var saved: String? = null
        setDialog(height = 320.dp, onSave = { saved = it })

        val editor = composeTestRule.onNode(hasSetTextAction())
        editor.performTextReplacement(draft)

        val editorHeight = editor.fetchSemanticsNode().boundsInRoot.height
        assertTrue(editorHeight < with(composeTestRule.density) { 300.dp.toPx() })

        val scrollByOffset = editor.fetchSemanticsNode().config[SemanticsActions.ScrollByOffset]
        // The scroll action animates, so drive it with a frame clock that
        // advances instead of waiting on the Robolectric main looper.
        val frameClock = AdvancingFrameClock()
        // The editor follows the caret, so pin it to the end first and then
        // verify the scroll offset really moves in both directions.
        runBlocking(frameClock) { scrollByOffset(Offset(0f, 10_000f)) }
        val scrolledUp = runBlocking(frameClock) { scrollByOffset(Offset(0f, -200f)) }
        assertTrue("editor should scroll up", scrolledUp.y < 0f)
        val scrolledDown = runBlocking(frameClock) { scrollByOffset(Offset(0f, 200f)) }
        assertTrue("editor should scroll down", scrolledDown.y > 0f)

        composeTestRule.waitForIdle()
        saveButton().assertIsDisplayed().performClick()
        assertEquals(draft, saved)
    }

    private fun saveButton() = composeTestRule.onNode(hasText("Save") and hasClickAction())

    private fun cancelButton() = composeTestRule.onNode(hasText("Cancel") and hasClickAction())

    private fun setDialog(
        currentNotes: String = "",
        locale: Locale = Locale.ENGLISH,
        fontScale: Float = 1f,
        width: Dp = 320.dp,
        height: Dp = 400.dp,
        onDismiss: () -> Unit = {},
        onSave: (String) -> Unit = {},
    ) {
        composeTestRule.setContent {
            ProvideLocale(locale) {
                CountryTrackerTheme(darkTheme = false, dynamicColor = false) {
                    val density = LocalDensity.current
                    CompositionLocalProvider(
                        LocalDensity provides Density(density.density, fontScale),
                    ) {
                        StatefulDialog(
                            currentNotes = currentNotes,
                            onDismiss = onDismiss,
                            onSave = onSave,
                            modifier = Modifier.width(width).height(height),
                        )
                    }
                }
            }
        }
    }
}

/** Advances 16ms per frame so scroll animations can finish without a real clock. */
private class AdvancingFrameClock : MonotonicFrameClock {
    private var frameTimeNanos = 0L

    override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
        frameTimeNanos += 16_000_000L
        return onFrame(frameTimeNanos)
    }
}

@Composable
private fun StatefulDialog(
    currentNotes: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Matches the production contract: the draft initializes once per editing
    // session instead of being keyed to the persisted notes.
    var notes by rememberSaveable { mutableStateOf(currentNotes) }
    NotesDialogContent(
        notes = notes,
        onNotesChange = { notes = it },
        onDismiss = onDismiss,
        onSave = { onSave(notes) },
        modifier = modifier,
    )
}
