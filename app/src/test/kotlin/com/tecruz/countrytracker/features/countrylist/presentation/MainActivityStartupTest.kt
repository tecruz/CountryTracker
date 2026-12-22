package com.tecruz.countrytracker.features.countrylist.presentation

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsPropertiesAndroid
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import com.tecruz.countrytracker.MainActivity
import com.tecruz.countrytracker.core.presentation.MainViewModel
import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferEvent
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferState
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferViewModel
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

private const val LOADING_TAG = "country_list_loading"
private const val ERROR_TAG = "country_list_error"
private const val READY_TAG = "country_list_ready"
private val STARTUP_TAGS = listOf(LOADING_TAG, ERROR_TAG, READY_TAG)

private val TEST_COUNTRY = CountryListItem(
    code = "PT",
    name = "Portugal",
    region = "Europe",
    visited = false,
    flagEmoji = "🇵🇹",
)

private fun loadingState() = CountryListState(
    isLoading = true,
    catalogStatus = DataReadStatus.Loading,
    countriesStatus = DataReadStatus.Loading,
    statisticsStatus = DataReadStatus.Loading,
    visitedCodesStatus = DataReadStatus.Loading,
    regionsStatus = DataReadStatus.Loading,
)

private fun readyState(countries: List<CountryListItem> = listOf(TEST_COUNTRY), query: String = "") = CountryListState(
    countries = countries,
    allCountries = listOf(TEST_COUNTRY),
    isLoading = false,
    searchQuery = query,
    debouncedSearchQuery = query,
    catalogStatus = DataReadStatus.Ready,
    countriesStatus = DataReadStatus.Ready,
    statisticsStatus = DataReadStatus.Ready,
    visitedCodesStatus = DataReadStatus.Ready,
    regionsStatus = DataReadStatus.Ready,
)

private fun catalogFailureState() = CountryListState(
    isLoading = false,
    error = UiText.DynamicString("catalog failed"),
    catalogStatus = DataReadStatus.Unavailable,
    countriesStatus = DataReadStatus.Unavailable,
    statisticsStatus = DataReadStatus.Unavailable,
    visitedCodesStatus = DataReadStatus.Unavailable,
    regionsStatus = DataReadStatus.Unavailable,
)

private fun countryFailureState() = readyState(countries = emptyList()).copy(
    countriesStatus = DataReadStatus.Unavailable,
    error = UiText.DynamicString("countries failed"),
)

/**
 * Startup markers and full-display reporting through the real [MainActivity],
 * with the country list state controlled by Koin fakes installed before the
 * activity launches.
 */
@RunWith(RobolectricTestRunner::class)
class MainActivityStartupTest {

    private val state = MutableStateFlow(loadingState())
    private val mapState = MutableStateFlow(WorldMapState(status = DataReadStatus.Ready))
    private val events = MutableSharedFlow<CountryListEvent>(extraBufferCapacity = 4)
    private val fakeViewModel = mockk<CountryListViewModel>(relaxed = true)
    private val transferState = MutableStateFlow<TravelTransferState>(TravelTransferState.Idle)
    private val transferEvents = MutableSharedFlow<TravelTransferEvent>(extraBufferCapacity = 4)
    private val fakeTransferViewModel = mockk<TravelTransferViewModel>(relaxed = true)
    private val fakeMainViewModel = mockk<MainViewModel>(relaxed = true)

    private val testModule = module {
        viewModel { fakeMainViewModel }
        viewModel { fakeViewModel }
        viewModel { fakeTransferViewModel }
    }

    // The activity rule launches MainActivity, so the fakes must replace the
    // application's Koin instance before that inner rule runs.
    private val koinRule = object : ExternalResource() {
        override fun before() {
            stopKoin()
            startKoin { modules(testModule) }
        }

        override fun after() {
            stopKoin()
        }
    }

    private val composeTestRule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(koinRule).around(composeTestRule)

    init {
        // Splash initialization is already complete, so the real activity only
        // waits for the country list startup result.
        every { fakeMainViewModel.isInitialized } returns MutableStateFlow(true)
        every { fakeViewModel.state } returns state
        every { fakeViewModel.mapState } returns mapState
        every { fakeViewModel.events } returns events
        every { fakeTransferViewModel.state } returns transferState
        every { fakeTransferViewModel.abandonedPickers } returns MutableStateFlow(emptyList())
        every { fakeTransferViewModel.events } returns transferEvents
        every { fakeTransferViewModel.onAction(any()) } returns Unit
    }

    @Test
    fun `loading marker is exclusive and exported as a resource id by the activity`() {
        assertSingleMarker(LOADING_TAG)
        assertTagIsExportedAsResourceId(LOADING_TAG)
    }

    @Test
    fun `successful startup reports ready once and stays ready for empty search results`() {
        assertSingleMarker(LOADING_TAG)
        var fullyDrawnReports = 0
        composeTestRule.runOnUiThread {
            composeTestRule.activity.fullyDrawnReporter.addOnReportDrawnListener {
                fullyDrawnReports++
            }
        }

        state.value = readyState()
        composeTestRule.waitForIdle()
        assertSingleMarker(READY_TAG)
        composeTestRule.onNodeWithTag("country_item_PT").assertExists()

        // The reporter defers its callback until the next frame draw.
        idleMainLooperAndDraw()
        assertTrue(composeTestRule.activity.fullyDrawnReporter.isFullyDrawnReported)
        assertEquals(1, fullyDrawnReports)

        state.value = readyState(countries = emptyList(), query = "zzz")
        composeTestRule.waitForIdle()
        assertSingleMarker(READY_TAG)
        composeTestRule.onAllNodesWithTag("country_item_PT").assertCountEquals(0)
        idleMainLooperAndDraw()
        assertEquals(1, fullyDrawnReports)
    }

    @Test
    fun `catalog failure survives dismissal and never reports fully drawn`() {
        assertFailureNeverReportsFullyDrawn(catalogFailureState())
    }

    @Test
    fun `country failure survives dismissal and never reports fully drawn`() {
        assertFailureNeverReportsFullyDrawn(countryFailureState())
    }

    private fun assertFailureNeverReportsFullyDrawn(failure: CountryListState) {
        assertSingleMarker(LOADING_TAG)
        var fullyDrawnReports = 0
        composeTestRule.runOnUiThread {
            composeTestRule.activity.fullyDrawnReporter.addOnReportDrawnListener {
                fullyDrawnReports++
            }
        }

        state.value = failure
        composeTestRule.waitForIdle()
        assertSingleMarker(ERROR_TAG)

        // Dismissing the message must not hide the failed read behind a ready marker.
        state.value = failure.copy(error = null)
        composeTestRule.waitForIdle()
        assertSingleMarker(ERROR_TAG)

        // Even after a frame is delivered, a failed startup must not report completion.
        idleMainLooperAndDraw()
        assertFalse(composeTestRule.activity.fullyDrawnReporter.isFullyDrawnReported)
        assertEquals(0, fullyDrawnReports)
    }

    private fun idleMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * Drains the main looper and delivers the frame draw that a real device
     * performs. The fully-drawn reporter defers its callback to that draw, so
     * idling the looper alone would leave the report pending.
     */
    private fun idleMainLooperAndDraw() {
        idleMainLooper()
        composeTestRule.runOnUiThread {
            composeTestRule.activity.window.decorView.viewTreeObserver.dispatchOnDraw()
        }
        idleMainLooper()
    }

    /** Asserts the literal marker is present exactly once and no competing marker exists. */
    private fun assertSingleMarker(expected: String) {
        composeTestRule.onNodeWithTag(expected, useUnmergedTree = true).assertExists()
        STARTUP_TAGS.filter { it != expected }.forEach { competing ->
            composeTestRule.onAllNodesWithTag(competing, useUnmergedTree = true)
                .assertCountEquals(0)
        }
    }

    private fun assertTagIsExportedAsResourceId(tag: String) {
        val exportedAsResourceId = SemanticsMatcher.keyIsDefined(
            SemanticsPropertiesAndroid.TestTagsAsResourceId,
        )
        composeTestRule.onNodeWithTag(tag, useUnmergedTree = true)
            .assert(hasAnyAncestor(exportedAsResourceId))
    }
}
