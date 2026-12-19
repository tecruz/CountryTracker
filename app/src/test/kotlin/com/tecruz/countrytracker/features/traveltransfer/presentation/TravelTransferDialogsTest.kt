package com.tecruz.countrytracker.features.traveltransfer.presentation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportMode
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportPlanner
import com.tecruz.countrytracker.features.traveltransfer.domain.PersonalRecord
import com.tecruz.countrytracker.features.traveltransfer.domain.TransferError
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelImportPreview
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelRecord
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelSnapshot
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
class TravelTransferDialogsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule
    val koinResetRule = KoinResetRule()

    private val planner = ImportPlanner()
    private val actions = mutableListOf<TravelTransferAction>()

    private val countries = listOf(
        CountryListItem("PT", "Portugal", "Europe", true, "\uD83C\uDDF5\uD83C\uDDF9"),
        CountryListItem("JP", "Japan", "Asia", true, "\uD83C\uDDEF\uD83C\uDDF5"),
        CountryListItem("US", "United States", "North America", false, "\uD83C\uDDFA\uD83C\uDDF8"),
    )
    private val baseline = TravelSnapshot(
        listOf(
            PersonalRecord("JP", true, 200, "local-japan-secret", 4),
            PersonalRecord("PT", true, 100, "local-portugal-secret", 5),
            PersonalRecord("US", false, null, "", 0),
            PersonalRecord("XK", true, 300, "local-xk-secret", 2),
        ),
    )
    private val imported = listOf(
        TravelRecord("PT", 999, "imported-portugal-secret", 1),
        TravelRecord("US", 300, "imported-us-secret", 2),
    )
    private val preview = TravelImportPreview(imported, baseline)

    private fun previewState(mode: ImportMode = ImportMode.MERGE): TravelTransferState.Preview =
        TravelTransferState.Preview(
            preview = preview,
            mode = mode,
            mergePlan = planner.plan(imported, baseline, ImportMode.MERGE),
            replacePlan = planner.plan(imported, baseline, ImportMode.REPLACE),
        )

    private fun setContent(state: TravelTransferState, locale: Locale = Locale.ENGLISH, fontScale: Float = 1f) {
        actions.clear()
        composeTestRule.setContent {
            ProvideLocale(locale) {
                CountryTrackerTheme(darkTheme = false, dynamicColor = false) {
                    val density = LocalDensity.current
                    CompositionLocalProvider(
                        LocalDensity provides Density(density.density, fontScale),
                    ) {
                        TravelTransferDialogs(
                            state = state,
                            onAction = { actions += it },
                            allCountries = countries,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `export warning lists every privacy consequence before continuing`() {
        setContent(TravelTransferState.ExportWarning)

        composeTestRule.onNodeWithText("The file includes your visit dates, notes and ratings.")
            .assertExists()
        composeTestRule.onNodeWithText("It is not encrypted. Anyone with access can read it.")
            .assertExists()
        composeTestRule.onNodeWithText("A cloud storage provider may upload the file.")
            .assertExists()
        composeTestRule.onNodeWithText(
            "Removing visits, clearing app data or uninstalling the app will not delete exported files. " +
                "Delete unwanted copies separately.",
        ).assertExists()

        composeTestRule.onNodeWithText("Continue").performClick()
        assertEquals(listOf(TravelTransferAction.OnExportConfirmed), actions)
    }

    @Test
    fun `export warning can be cancelled without launching a picker`() {
        setContent(TravelTransferState.ExportWarning)

        composeTestRule.onNodeWithText("Cancel").performClick()

        assertEquals(listOf(TravelTransferAction.OnDismiss), actions)
    }

    @Test
    fun `restored picker request explains recovery and offers both actions`() {
        setContent(TravelTransferState.AwaitingExportDocument("identity", restored = true))

        composeTestRule.onNodeWithText(
            "The system picker may still be open. If it is not, start again or abandon this request.",
        ).assertExists()
        composeTestRule.onNodeWithText("Start again").performClick()
        composeTestRule.onNodeWithText("Abandon").performClick()

        assertEquals(
            listOf(TravelTransferAction.OnStartAgain, TravelTransferAction.OnDismiss),
            actions,
        )
    }

    @Test
    fun `preview defaults to merge and shows file counts`() {
        setContent(previewState())

        composeTestRule.onNodeWithText("2 records in the file").assertExists()
        composeTestRule.onNodeWithText("1 new visit").assertExists()
        composeTestRule.onNodeWithText("1 different visit").assertExists()
        composeTestRule.onNodeWithText("Merge").assertIsSelected()
        composeTestRule.onNodeWithText("Replace").assertIsNotSelected()
        composeTestRule.onNodeWithText("Import").assertIsEnabled()

        composeTestRule.onNodeWithText("Import").performClick()
        assertEquals(listOf(TravelTransferAction.OnApply), actions)
    }

    @Test
    fun `merge row is a selectable radio row`() {
        setContent(previewState())

        composeTestRule.onNodeWithText("Merge")
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.RadioButton),
            )
            .assertIsSelected()
    }

    @Test
    fun `replace selection recomputes the preview and stays actionable`() {
        setContent(previewState(ImportMode.REPLACE))

        composeTestRule.onNodeWithText("Replace").assertIsSelected()
        composeTestRule.onNodeWithText("1 visit will be overwritten").assertExists()
        composeTestRule.onNodeWithText("2 visits will be removed").assertExists()
        composeTestRule.onNodeWithText("Import").assertIsEnabled()
    }

    @Test
    fun `unknown codes disable replace with an explanation`() {
        val unknownPreview = TravelImportPreview(listOf(TravelRecord("ZZ", 1, "", 0)), baseline)
        setContent(
            TravelTransferState.Preview(
                preview = unknownPreview,
                mode = ImportMode.MERGE,
                mergePlan = planner.plan(unknownPreview.records, baseline, ImportMode.MERGE),
                replacePlan = planner.plan(unknownPreview.records, baseline, ImportMode.REPLACE),
            ),
        )

        composeTestRule.onNodeWithText("Replace").assertIsNotEnabled()
        composeTestRule.onNodeWithText(
            "Replace is unavailable because the file contains countries this device does not know.",
        ).assertExists()
    }

    @Test
    fun `empty file disables replace and apply with an explanation`() {
        val emptyPreview = TravelImportPreview(emptyList(), baseline)
        setContent(
            TravelTransferState.Preview(
                preview = emptyPreview,
                mode = ImportMode.MERGE,
                mergePlan = planner.plan(emptyList(), baseline, ImportMode.MERGE),
                replacePlan = planner.plan(emptyList(), baseline, ImportMode.REPLACE),
            ),
        )

        composeTestRule.onNodeWithText("0 records in the file").assertExists()
        composeTestRule.onNodeWithText("Replace").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Replace is unavailable because the file has no visits.")
            .assertExists()
        composeTestRule.onNodeWithText("Import").assertIsNotEnabled()
    }

    @Test
    fun `merge no-op explains that replace remains possible`() {
        val local = TravelSnapshot(listOf(PersonalRecord("PT", true, 100, "same", 1)))
        val conflict = TravelImportPreview(listOf(TravelRecord("PT", 999, "same", 1)), local)
        setContent(
            TravelTransferState.Preview(
                preview = conflict,
                mode = ImportMode.MERGE,
                mergePlan = planner.plan(conflict.records, local, ImportMode.MERGE),
                replacePlan = planner.plan(conflict.records, local, ImportMode.REPLACE),
            ),
        )

        composeTestRule.onNodeWithText(
            "Merge would not change anything. Replace can still overwrite or remove visits.",
        ).assertExists()
    }

    @Test
    fun `affected country names resolve from the catalog and fall back to the code`() {
        setContent(previewState(ImportMode.REPLACE))

        composeTestRule.onNodeWithText("Affected countries (3)").performScrollTo().performClick()

        composeTestRule.onNodeWithText("Portugal (PT)").assertExists()
        composeTestRule.onNodeWithText("Japan (JP)").assertExists()
        // XK is a persisted historical row but has no entry in this catalog snapshot.
        composeTestRule.onNodeWithText("XK (XK)").assertExists()
    }

    @Test
    fun `notes are never shown in the preview or affected list`() {
        setContent(previewState(ImportMode.REPLACE))
        composeTestRule.onNodeWithText("Affected countries (3)").performScrollTo().performClick()

        composeTestRule.onNodeWithText("imported-portugal-secret").assertDoesNotExist()
        composeTestRule.onNodeWithText("local-portugal-secret").assertDoesNotExist()
        composeTestRule.onNodeWithText("local-japan-secret").assertDoesNotExist()
        composeTestRule.onNodeWithText("local-xk-secret").assertDoesNotExist()
    }

    @Test
    fun `replace confirmation states exact counts and irreversibility`() {
        setContent(TravelTransferState.ConfirmReplace(overwriteCount = 3, removalCount = 2))

        composeTestRule.onNodeWithText("This will overwrite 3 visits and remove 2 visits.")
            .assertExists()
        composeTestRule.onNodeWithText(
            "Dates, notes and ratings may be irreversibly replaced or deleted. This cannot be undone.",
        ).assertExists()

        composeTestRule.onNodeWithText("Replace").performClick()
        assertEquals(listOf(TravelTransferAction.OnReplaceConfirmed), actions)
    }

    @Test
    fun `replace confirmation can return to the preview`() {
        setContent(TravelTransferState.ConfirmReplace(overwriteCount = 1, removalCount = 1))

        composeTestRule.onNodeWithText("Cancel").performClick()

        assertEquals(listOf(TravelTransferAction.OnReplaceCancelled), actions)
    }

    @Test
    fun `progress states are labelled`() {
        setContent(TravelTransferState.Exporting)

        composeTestRule.onNodeWithText("Exporting travel records…").assertExists()
        composeTestRule.onNodeWithText("Please wait").assertExists()
    }

    @Test
    fun `exporting progress can be cancelled`() {
        setContent(TravelTransferState.Exporting)

        composeTestRule.onNodeWithText("Cancel").performClick()

        assertEquals(listOf(TravelTransferAction.OnDismiss), actions)
    }

    @Test
    fun `applying progress has no dismiss action`() {
        setContent(TravelTransferState.Applying)

        composeTestRule.onNodeWithText("Importing travel records…").assertExists()
        composeTestRule.onNodeWithText("Cancel").assertDoesNotExist()
        composeTestRule.onNodeWithText("Import").assertDoesNotExist()
    }

    @Test
    fun `failure text is a polite live region`() {
        setContent(
            TravelTransferState.Failed(
                TravelFailure.Error(TransferError.InvalidJson),
            ),
        )

        composeTestRule.onNodeWithText("The file is not valid JSON.")
            .assertExists()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    @Test
    fun `interrupted export warns about the external file`() {
        setContent(
            TravelTransferState.Failed(
                TravelFailure.Interrupted(TransferOperation.EXPORT),
            ),
        )

        composeTestRule.onNodeWithText("The export was interrupted. The file may be incomplete.")
            .assertExists()
    }

    @Test
    fun `export success reports the encoded record count`() {
        setContent(TravelTransferState.ExportSucceeded(recordCount = 2))

        composeTestRule.onNodeWithText("2 travel records were exported.").assertExists()
    }

    @Test
    fun `export success uses the singular form`() {
        setContent(TravelTransferState.ExportSucceeded(recordCount = 1))

        composeTestRule.onNodeWithText("1 travel record was exported.").assertExists()
    }

    @Test
    fun `export failure after choosing a destination warns about the document`() {
        setContent(
            TravelTransferState.Failed(
                TravelFailure.Error(TransferError.DocumentWriteFailed),
                restart = TransferRestart.EXPORT,
                documentMayBeIncomplete = true,
            ),
        )

        composeTestRule.onNodeWithText("Could not write the document. The file may be incomplete.")
            .assertExists()
        composeTestRule.onNodeWithText(
            "An empty or incomplete document may remain at the chosen location. " +
                "Choose a fresh destination when you retry.",
        ).assertExists()
        composeTestRule.onNodeWithText("Start again").assertExists()
    }

    @Test
    fun `an uncertain apply offers review instead of replay`() {
        setContent(
            TravelTransferState.Failed(
                TravelFailure.Error(TransferError.UncertainCompletion),
            ),
        )

        composeTestRule.onNodeWithText("Start again").assertDoesNotExist()
        composeTestRule.onNodeWithText("Review records").performClick()
        assertEquals(listOf(TravelTransferAction.OnDismissOutcome), actions)
    }

    @Test
    fun `import success reports only counts`() {
        setContent(TravelTransferState.ImportSucceeded(added = 2, overwritten = 1, removed = 3))

        composeTestRule.onNodeWithText("Import complete").assertExists()
        composeTestRule.onNodeWithText("2 visits added").assertExists()
        composeTestRule.onNodeWithText("1 visit overwritten").assertExists()
        composeTestRule.onNodeWithText("3 visits removed").assertExists()
    }

    @Test
    @Config(qualifiers = "pt-rPT")
    fun `portuguese preview and warning are translated`() {
        setContent(previewState(ImportMode.REPLACE), locale = Locale.forLanguageTag("pt-PT"))

        composeTestRule.onNodeWithText("Rever importação").assertExists()
        composeTestRule.onNodeWithText("2 registos no ficheiro").assertExists()
        composeTestRule.onNodeWithText("Combinar").assertIsNotSelected()
        composeTestRule.onNodeWithText("Substituir").assertIsSelected()
        composeTestRule.onNodeWithText("1 visita será substituída").assertExists()
        composeTestRule.onNodeWithText("2 visitas serão removidas").assertExists()
        composeTestRule.onNodeWithText("Importar").assertIsEnabled()
    }

    @Test
    @Config(qualifiers = "w320dp-h480dp")
    fun `large font preview keeps counts modes and actions reachable`() {
        setContent(previewState(), fontScale = 2f)

        composeTestRule.onNodeWithText("2 records in the file").assertExists()
        composeTestRule.onNodeWithText("Merge").assertExists()
        composeTestRule.onNodeWithText("Import").assertExists()
        composeTestRule.onNodeWithText("Cancel").assertExists()
    }
}
