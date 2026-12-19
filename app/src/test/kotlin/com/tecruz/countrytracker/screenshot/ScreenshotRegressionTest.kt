package com.tecruz.countrytracker.screenshot

import android.content.Context
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.github.takahirom.roborazzi.captureRoboImage
import com.tecruz.countrytracker.LocalWindowSizeClass
import com.tecruz.countrytracker.core.data.datasource.WorldMapPathData
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.util.SvgPathParser
import com.tecruz.countrytracker.features.countrydetail.presentation.CountryDetailScreen
import com.tecruz.countrytracker.features.countrydetail.presentation.CountryDetailState
import com.tecruz.countrytracker.features.countrydetail.presentation.components.NotesDialogContent
import com.tecruz.countrytracker.features.countrydetail.presentation.model.CountryDetailUi
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import com.tecruz.countrytracker.features.countrylist.presentation.CountryListScreen
import com.tecruz.countrytracker.features.countrylist.presentation.CountryListState
import com.tecruz.countrytracker.features.countrylist.presentation.DataReadStatus
import com.tecruz.countrytracker.features.countrylist.presentation.components.worldmap.WorldMapCanvas
import com.tecruz.countrytracker.features.countrylist.presentation.components.worldmap.model.CountryPathData
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportMode
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportPlanner
import com.tecruz.countrytracker.features.traveltransfer.domain.PersonalRecord
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelImportPreview
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelRecord
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelSnapshot
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferDialogs
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferState
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Deterministic screenshot regression tests for the main screens.
 *
 * Locale, density, SDK, theme, data and animation are pinned. Goldens are only
 * committed after the owner approves them, and must be recorded on Linux CI:
 * Robolectric's native rendering differs between host operating systems. Until a
 * golden exists its case is skipped, so pending approvals never fail a PR.
 * Recording writes candidates to `app/build/outputs/roborazzi/candidates/`.
 *
 * Record on Linux: `./gradlew recordRoborazziDebug --tests '*ScreenshotRegressionTest*'`
 * Verify: `./gradlew verifyRoborazziDebug --tests '*ScreenshotRegressionTest*'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ScreenshotRegressionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @After
    fun tearDown() {
        stopKoin()
    }

    private fun capture(name: String) {
        val (recording, output) = approvedOutput(name)
        composeTestRule.onRoot().captureRoboImage(output.path)
    }

    /** Dialogs live in their own window, so they are captured through the dialog node. */
    private fun captureDialog(name: String) {
        val (_, output) = approvedOutput(name)
        composeTestRule.onNode(isDialog()).captureRoboImage(output.path)
    }

    private fun approvedOutput(name: String): Pair<Boolean, File> {
        val golden = File("src/test/screenshots/$name.png")
        val recording = System.getProperty("roborazzi.test.record") == "true"
        // An approved baseline that disappears must fail, not silently remove coverage.
        if (!recording && name in APPROVED_GOLDENS) {
            check(golden.exists()) {
                "Approved screenshot '$name' is missing. Restore it, or remove it from APPROVED_GOLDENS after review."
            }
        }
        assumeTrue("Baseline $name awaits owner approval", recording || golden.exists())
        // Recording never writes into the source tree: candidates are reviewed first,
        // and only an approved image is copied to the golden path.
        val output = if (recording) File("build/outputs/roborazzi/candidates/$name.png") else golden
        output.parentFile?.mkdirs()
        return recording to output
    }

    private fun show(
        widthDp: Float = 360f,
        heightDp: Float = 640f,
        darkTheme: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        val windowSizeClass = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(
            widthDp = widthDp,
            heightDp = heightDp,
        )
        composeTestRule.setContent {
            // Fixed (non-dynamic) colours keep the rendering independent of the device.
            CountryTrackerTheme(darkTheme = darkTheme, dynamicColor = false) {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    content()
                }
            }
        }
    }

    private val countries = listOf(
        CountryListItem("PT", "Portugal", "Europe", true, "\uD83C\uDDF5\uD83C\uDDF9"),
        CountryListItem("JP", "Japan", "Asia", true, "\uD83C\uDDEF\uD83C\uDDF5"),
        CountryListItem("US", "United States", "North America", false, "\uD83C\uDDFA\uD83C\uDDF8"),
    )

    private fun listState() = CountryListState(
        countries = countries,
        allCountries = countries,
        visitedCountryCodes = setOf("PT", "JP"),
        visitedCount = 2,
        totalCount = 3,
        percentage = 67,
        isLoading = false,
        countriesStatus = DataReadStatus.Ready,
        statisticsStatus = DataReadStatus.Ready,
        visitedCodesStatus = DataReadStatus.Ready,
        regionsStatus = DataReadStatus.Ready,
    )

    private val visitedDetail = CountryDetailUi(
        code = "PT",
        name = "Portugal",
        region = "Europe",
        visited = true,
        visitedDate = 1_704_067_200_000L,
        notes = "Lisboa e S\u00E3o Miguel",
        rating = 5,
        flagEmoji = "\uD83C\uDDF5\uD83C\uDDF9",
    )

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun countryListCompact() {
        show(widthDp = 360f) {
            CountryListScreen(state = listState(), onAction = {})
        }
        capture("country_list_compact")
    }

    @Test
    @Config(qualifiers = "w1100dp-h800dp-xhdpi")
    fun countryListExpanded() {
        show(widthDp = 1100f, heightDp = 800f) {
            CountryListScreen(state = listState(), onAction = {})
        }
        capture("country_list_expanded")
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun countryListCompactDark() {
        show(widthDp = 360f, darkTheme = true) {
            CountryListScreen(state = listState(), onAction = {})
        }
        capture("country_list_compact_dark")
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun countryDetailVisited() {
        show(widthDp = 360f) {
            CountryDetailScreen(
                state = CountryDetailState(country = visitedDetail, isLoading = false),
                onAction = {},
            )
        }
        capture("country_detail_visited")
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun countryDetailUnvisited() {
        show(widthDp = 360f) {
            CountryDetailScreen(
                state = CountryDetailState(
                    country = visitedDetail.copy(
                        code = "BR",
                        name = "Brazil",
                        region = "South America",
                        visited = false,
                        visitedDate = null,
                        notes = "",
                        rating = 0,
                        flagEmoji = "\uD83C\uDDE7\uD83C\uDDF7",
                    ),
                    isLoading = false,
                ),
                onAction = {},
            )
        }
        capture("country_detail_unvisited")
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-xhdpi")
    fun notesDialogShortLandscape() {
        show(widthDp = 640f, heightDp = 360f) {
            NotesDialogContent(
                notes = "Lisboa e S\u00E3o Miguel",
                onNotesChange = {},
                onDismiss = {},
                onSave = {},
            )
        }
        capture("notes_dialog_short_landscape")
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun worldMapWithVisits() {
        // Parsing the full map asset is expensive; skip it until the baseline is
        // approved. Once it is listed in APPROVED_GOLDENS this passes, so a
        // deleted golden fails in approvedOutput instead of skipping silently.
        assumeTrue(
            "Baseline world_map_visited awaits owner approval",
            System.getProperty("roborazzi.test.record") == "true" ||
                "world_map_visited" in APPROVED_GOLDENS ||
                File("src/test/screenshots/world_map_visited.png").exists(),
        )
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorldMapPathData.loadCountryPaths(context)
        val paths = WorldMapPathData.countryPaths.map { (code, svg) ->
            val path = SvgPathParser.parse(svg)
            CountryPathData(code, path, path.getBounds())
        }
        show {
            WorldMapCanvas(
                visitedCountryCodes = setOf("PT", "JP", "BR"),
                countryPaths = paths,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f),
            )
        }
        capture("world_map_visited")
    }

    private val transferCountries = listOf(
        CountryListItem("PT", "Portugal", "Europe", true, "\uD83C\uDDF5\uD83C\uDDF9"),
        CountryListItem("JP", "Japan", "Asia", true, "\uD83C\uDDEF\uD83C\uDDF5"),
        CountryListItem("US", "United States", "North America", false, "\uD83C\uDDFA\uD83C\uDDF8"),
    )

    private fun importPreviewState(): TravelTransferState.Preview {
        val planner = ImportPlanner()
        val baseline = TravelSnapshot(
            listOf(
                PersonalRecord("JP", true, 200, "local notes", 4),
                PersonalRecord("PT", true, 100, "local notes", 5),
                PersonalRecord("US", false, null, "", 0),
            ),
        )
        val imported = listOf(
            TravelRecord("PT", 999, "imported notes", 1),
            TravelRecord("US", 300, "new visit", 2),
        )
        val preview = TravelImportPreview(imported, baseline)
        return TravelTransferState.Preview(
            preview = preview,
            mode = ImportMode.MERGE,
            mergePlan = planner.plan(imported, baseline, ImportMode.MERGE),
            replacePlan = planner.plan(imported, baseline, ImportMode.REPLACE),
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun importPreview() {
        show {
            TravelTransferDialogs(
                state = importPreviewState(),
                onAction = {},
                allCountries = transferCountries,
            )
        }
        captureDialog("import_preview")
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun confirmReplace() {
        show {
            TravelTransferDialogs(
                state = TravelTransferState.ConfirmReplace(overwriteCount = 1, removalCount = 1),
                onAction = {},
                allCountries = transferCountries,
            )
        }
        captureDialog("confirm_replace")
    }

    private companion object {
        /** Owner-approved baselines; a missing file is a failure, not a skip. */
        val APPROVED_GOLDENS = setOf(
            "country_list_compact",
            "country_list_expanded",
            "country_list_compact_dark",
            "country_detail_visited",
            "country_detail_unvisited",
            "world_map_visited",
            "notes_dialog_short_landscape",
            "import_preview",
            "confirm_replace",
        )
    }
}
