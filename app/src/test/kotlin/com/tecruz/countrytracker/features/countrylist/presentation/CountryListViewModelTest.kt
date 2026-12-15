package com.tecruz.countrytracker.features.countrylist.presentation

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.domain.Result
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.features.countrylist.domain.GetAllCountriesUseCase
import com.tecruz.countrytracker.features.countrylist.domain.GetAllRegionsUseCase
import com.tecruz.countrytracker.features.countrylist.domain.GetCountryStatisticsUseCase
import com.tecruz.countrytracker.features.countrylist.domain.GetVisitedCountryCodesUseCase
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryStatistics
import com.tecruz.countrytracker.features.countrylist.presentation.components.worldmap.WorldMapGeometryLoader
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CountryListViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var getAllCountriesUseCase: GetAllCountriesUseCase
    private lateinit var getCountryStatisticsUseCase: GetCountryStatisticsUseCase
    private lateinit var getAllRegionsUseCase: GetAllRegionsUseCase
    private lateinit var getVisitedCountryCodesUseCase: GetVisitedCountryCodesUseCase
    private lateinit var worldMapGeometryLoader: WorldMapGeometryLoader
    private lateinit var savedStateHandle: SavedStateHandle
    private lateinit var viewModel: CountryListViewModel

    private val testCountries = listOf(
        CountryListItem("US", "United States", "North America", false, "\uD83C\uDDFA\uD83C\uDDF8"),
        CountryListItem("FR", "France", "Europe", true, "\uD83C\uDDEB\uD83C\uDDF7"),
        CountryListItem("JP", "Japan", "Asia", false, "\uD83C\uDDEF\uD83C\uDDF5"),
        CountryListItem("BR", "Brazil", "South America", true, "\uD83C\uDDE7\uD83C\uDDF7"),
    )

    private val testStatistics = CountryStatistics(
        visitedCount = 2,
        totalCount = 4,
        percentage = 50,
    )

    private val testRegions = listOf("Asia", "Europe", "North America", "South America")
    private val testVisitedCodes = setOf("FR", "BR")

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)

        getAllCountriesUseCase = mockk()
        getCountryStatisticsUseCase = mockk()
        getAllRegionsUseCase = mockk()
        getVisitedCountryCodesUseCase = mockk()
        worldMapGeometryLoader = mockk()
        savedStateHandle = SavedStateHandle()

        // Default behavior for mocks
        coEvery { getAllCountriesUseCase.ensureCatalogAvailable(any()) } returns true
        every { getAllCountriesUseCase.getAllCountries() } returns flowOf(testCountries)
        every { getCountryStatisticsUseCase() } returns flowOf(testStatistics)
        every { getAllRegionsUseCase() } returns flowOf(testRegions)
        every { getVisitedCountryCodesUseCase() } returns flowOf(testVisitedCodes)
        coEvery { worldMapGeometryLoader.load() } returns Result.Success(emptyList())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun initViewModel() {
        viewModel = CountryListViewModel(
            getAllCountriesUseCase,
            getCountryStatisticsUseCase,
            getAllRegionsUseCase,
            getVisitedCountryCodesUseCase,
            worldMapGeometryLoader,
            savedStateHandle,
        )
    }

    @Test
    fun `initial state should be loading`() = runTest(testDispatcher) {
        initViewModel()
        val state = viewModel.state.value
        assertTrue(state.isLoading)
    }

    @Test
    fun `should load countries successfully`() = runTest(testDispatcher) {
        initViewModel()
        val state = viewModel.state.first { !it.isLoading }

        assertEquals(4, state.countries.size)
        assertEquals(4, state.allCountries.size)
        assertEquals(2, state.visitedCount)
        assertEquals(4, state.totalCount)
        assertEquals(50, state.percentage)
        assertEquals(
            listOf(Region.ASIA, Region.EUROPE, Region.NORTH_AMERICA, Region.SOUTH_AMERICA),
            state.allRegions,
        )
        assertEquals(testVisitedCodes, state.visitedCountryCodes)
    }

    @Test
    fun `search query updates immediately and the country snapshot after debounce`() = runTest(testDispatcher) {
        initViewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        runCurrent()
        val query = "france"

        viewModel.onAction(CountryListAction.OnSearchQueryChange(query))
        val immediate = viewModel.state.first { it.searchQuery == query }

        assertEquals("", immediate.debouncedSearchQuery)
        assertEquals(4, immediate.countries.size)

        advanceTimeBy(301)
        runCurrent()

        assertEquals(query, viewModel.state.value.debouncedSearchQuery)
        // The canonical snapshot is not re-queried for text search.
        assertEquals(4, viewModel.state.value.countries.size)
        verify(exactly = 1) { getAllCountriesUseCase.getAllCountries() }
    }

    @Test
    fun `region selection filters the canonical snapshot locally`() = runTest(testDispatcher) {
        initViewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        runCurrent()

        viewModel.onAction(CountryListAction.OnRegionSelect(Region.EUROPE))
        val state = viewModel.state.first { it.selectedRegion == Region.EUROPE }

        assertEquals(listOf("France"), state.countries.map { it.name })
        assertEquals(4, state.allCountries.size)
    }

    @Test
    fun `visited-only selection filters the canonical snapshot locally`() = runTest(testDispatcher) {
        initViewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        runCurrent()

        viewModel.onAction(CountryListAction.OnToggleShowOnlyVisited)
        val state = viewModel.state.first { it.showOnlyVisited }

        assertTrue(state.showOnlyVisited)
        assertEquals(2, state.countries.size)
        assertTrue(state.countries.all { it.visited })
    }

    @Test
    fun `legacy saved region values are normalized and new selections persist stable ids`() = runTest(testDispatcher) {
        savedStateHandle = SavedStateHandle(mapOf("selected_region" to "North America"))
        initViewModel()

        val restored = viewModel.state.first { it.selectedRegion == Region.NORTH_AMERICA }
        assertEquals(listOf("United States"), restored.countries.map { it.name })

        viewModel.onAction(CountryListAction.OnRegionSelect(Region.EUROPE))
        val selected = viewModel.state.first { it.selectedRegion == Region.EUROPE }

        assertEquals("europe", savedStateHandle.get<String>("selected_region"))
        assertEquals(listOf("France"), selected.countries.map { it.name })
    }

    @Test
    fun `legacy all sentinel restores the unfiltered list`() = runTest(testDispatcher) {
        savedStateHandle = SavedStateHandle(
            mapOf(
                "selected_region" to "All",
                "search_query" to "fra",
                "show_only_visited" to true,
            ),
        )
        initViewModel()

        val state = viewModel.state.first {
            it.selectedRegion == Region.ALL && it.searchQuery == "fra" && it.showOnlyVisited
        }

        assertEquals(Region.ALL, state.selectedRegion)
        assertEquals("fra", state.searchQuery)
        assertTrue(state.showOnlyVisited)
        assertEquals(listOf("France", "Brazil"), state.countries.map { it.name })
    }

    @Test
    fun `should navigate on country click`() = runTest(testDispatcher) {
        initViewModel()
        viewModel.onAction(CountryListAction.OnCountryClick("US"))

        viewModel.events.test {
            val event = awaitItem()
            assertTrue(event is CountryListEvent.NavigateToDetail)
        }
    }

    @Test
    fun `country fetch failure is surfaced as an error state`() = runTest(testDispatcher) {
        every { getAllCountriesUseCase.getAllCountries() } returns
            flow { throw IllegalStateException("network down") }

        initViewModel()

        val state = viewModel.state.first { it.error != null }

        assertFalse(state.isLoading)
        assertEquals(DataReadStatus.Unavailable, state.countriesStatus)
        assertTrue(state.countries.isEmpty())
        assertEquals(UiText.StringResource(R.string.error_load_countries), state.error)
    }

    @Test
    fun `statistics failure is not presented as zero visited countries`() = runTest(testDispatcher) {
        every { getCountryStatisticsUseCase() } returns flow { throw IllegalStateException("stats") }

        initViewModel()

        val state = viewModel.state.first { it.statisticsStatus == DataReadStatus.Unavailable }

        assertFalse(state.isLoading)
        assertEquals(UiText.StringResource(R.string.error_load_statistics), state.error)
        assertEquals(DataReadStatus.Ready, state.countriesStatus)
        assertEquals(testCountries, state.countries)
    }

    @Test
    fun `visited codes failure is not presented as no countries visited`() = runTest(testDispatcher) {
        every { getVisitedCountryCodesUseCase() } returns flow { throw IllegalStateException("visited") }

        initViewModel()

        val state = viewModel.state.first { it.visitedCodesStatus == DataReadStatus.Unavailable }

        assertEquals(UiText.StringResource(R.string.error_load_visited), state.error)
        assertEquals(DataReadStatus.Ready, state.countriesStatus)
        assertEquals(testCountries, state.countries)
    }

    @Test
    fun `regions failure is not presented as a successful empty region list`() = runTest(testDispatcher) {
        every { getAllRegionsUseCase() } returns flow { throw IllegalStateException("regions") }

        initViewModel()

        val state = viewModel.state.first { it.regionsStatus == DataReadStatus.Unavailable }

        assertEquals(UiText.StringResource(R.string.error_load_regions), state.error)
        assertEquals(DataReadStatus.Ready, state.countriesStatus)
        assertEquals(testCountries, state.countries)
    }

    @Test
    fun `clear error removes the snackbar message and keeps the failed read`() = runTest(testDispatcher) {
        every { getAllCountriesUseCase.getAllCountries() } returns
            flow { throw IllegalStateException("boom") }

        initViewModel()
        viewModel.state.first { it.error != null }

        viewModel.onAction(CountryListAction.OnClearError)
        advanceUntilIdle()

        assertNull(viewModel.state.value.error)
        assertEquals(DataReadStatus.Unavailable, viewModel.state.value.countriesStatus)
    }
}
