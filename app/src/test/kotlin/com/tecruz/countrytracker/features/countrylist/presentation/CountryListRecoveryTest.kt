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
import com.tecruz.countrytracker.features.countrylist.presentation.components.worldmap.WorldMapFailure
import com.tecruz.countrytracker.features.countrylist.presentation.components.worldmap.WorldMapGeometryLoader
import io.mockk.coEvery
import io.mockk.coVerify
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
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CountryListRecoveryTest {

    private val testDispatcher = StandardTestDispatcher()
    private val getAllCountriesUseCase = mockk<GetAllCountriesUseCase>()
    private val getCountryStatisticsUseCase = mockk<GetCountryStatisticsUseCase>()
    private val getAllRegionsUseCase = mockk<GetAllRegionsUseCase>()
    private val getVisitedCountryCodesUseCase = mockk<GetVisitedCountryCodesUseCase>()
    private val worldMapGeometryLoader = mockk<WorldMapGeometryLoader>()

    private val france = CountryListItem("FR", "France", "Europe", true, "\uD83C\uDDEB\uD83C\uDDF7")
    private val countries = listOf(
        CountryListItem("US", "United States", "North America", false, "\uD83C\uDDFA\uD83C\uDDF8"),
        france,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        coEvery { getAllCountriesUseCase.ensureCatalogAvailable(any()) } returns true
        every { getAllCountriesUseCase.getAllCountries() } returns flowOf(countries)
        every { getCountryStatisticsUseCase() } returns flowOf(CountryStatistics(1, 2, 50))
        every { getAllRegionsUseCase() } returns flowOf(listOf("Europe", "North America"))
        every { getVisitedCountryCodesUseCase() } returns flowOf(setOf("FR"))
        coEvery { worldMapGeometryLoader.load() } returns Result.Success(emptyList())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `an empty country list is a successful empty result`() = runTest(testDispatcher) {
        every { getAllCountriesUseCase.getAllCountries() } returns flowOf(emptyList())
        val viewModel = viewModel()

        val state = viewModel.state.first { !it.isLoading }

        assertEquals(DataReadStatus.Ready, state.countriesStatus)
        assertEquals(DataReadStatus.Ready, state.catalogStatus)
        assertTrue(state.countries.isEmpty())
        assertNull(state.error)
    }

    @Test
    fun `retry recovers a failed country read and keeps filters`() = runTest(testDispatcher) {
        var attempts = 0
        every { getAllCountriesUseCase.getAllCountries() } answers {
            flow {
                attempts += 1
                if (attempts == 1) {
                    error("database")
                }
                emit(countries)
            }
        }
        val savedStateHandle = SavedStateHandle(
            mapOf(
                "search_query" to "fra",
                "selected_region" to "Europe",
                "show_only_visited" to true,
            ),
        )
        val viewModel = viewModel(savedStateHandle)

        val failed = viewModel.state.first { it.countriesStatus == DataReadStatus.Unavailable }
        assertEquals("fra", failed.searchQuery)
        assertEquals(Region.EUROPE, failed.selectedRegion)
        assertTrue(failed.showOnlyVisited)
        assertEquals(UiText.StringResource(R.string.error_load_countries), failed.error)

        viewModel.onAction(CountryListAction.OnRetry)
        val recovered = viewModel.state.first {
            it.countriesStatus == DataReadStatus.Ready && it.countries.isNotEmpty()
        }

        assertEquals(listOf(france), recovered.countries)
        assertNull(recovered.error)
        assertEquals("fra", recovered.searchQuery)
        assertEquals(Region.EUROPE, recovered.selectedRegion)
        assertTrue(recovered.showOnlyVisited)
        assertEquals("fra", savedStateHandle.get<String>("search_query"))
        assertEquals("europe", savedStateHandle.get<String>("selected_region"))
        assertEquals(true, savedStateHandle.get<Boolean>("show_only_visited"))
    }

    @Test
    fun `filters saved before process death are restored into the next read`() = runTest(testDispatcher) {
        val savedStateHandle = SavedStateHandle(
            mapOf(
                "search_query" to "fra",
                "selected_region" to "Europe",
                "show_only_visited" to true,
            ),
        )
        val viewModel = viewModel(savedStateHandle)

        val state = viewModel.state.first { !it.isLoading }

        assertEquals("fra", state.searchQuery)
        assertEquals(Region.EUROPE, state.selectedRegion)
        assertTrue(state.showOnlyVisited)
        assertEquals(listOf(france), state.countries)
        verify { getAllCountriesUseCase.getAllCountries() }
    }

    @Test
    fun `filters saved in Portuguese restore after switching to English`() = runTest(testDispatcher) {
        val savedStateHandle = SavedStateHandle(
            mapOf(
                "search_query" to "japao",
                "selected_region" to "europe",
                "show_only_visited" to true,
            ),
        )

        // The first process runs in Portuguese; the next process starts in
        // English with the same saved state.
        val portuguese = viewModel(savedStateHandle)
        val first = portuguese.state.first { !it.isLoading }
        val english = viewModel(savedStateHandle)
        val restored = english.state.first { !it.isLoading }

        listOf(first, restored).forEach { state ->
            assertEquals("japao", state.searchQuery)
            assertEquals(Region.EUROPE, state.selectedRegion)
            assertTrue(state.showOnlyVisited)
            assertEquals(listOf(france), state.countries)
        }
        assertEquals("europe", savedStateHandle.get<String>("selected_region"))
        assertEquals(true, savedStateHandle.get<Boolean>("show_only_visited"))
    }

    @Test
    fun `changing region filters the single snapshot without another country read`() = runTest(testDispatcher) {
        val viewModel = viewModel()

        viewModel.onAction(CountryListAction.OnRegionSelect(Region.EUROPE))
        val europe = viewModel.state.first { it.selectedRegion == Region.EUROPE }
        assertEquals(listOf(france), europe.countries)

        viewModel.onAction(CountryListAction.OnRegionSelect(Region.ASIA))
        val asia = viewModel.state.first { it.selectedRegion == Region.ASIA }

        assertTrue(asia.countries.isEmpty())
        verify(exactly = 1) { getAllCountriesUseCase.getAllCountries() }
    }

    @Test
    fun `map asset failure is reported and retry loads the geometry`() = runTest(testDispatcher) {
        var attempts = 0
        coEvery { worldMapGeometryLoader.load() } coAnswers {
            attempts += 1
            if (attempts == 1) {
                Result.Failure(WorldMapFailure.AssetReadFailed)
            } else {
                Result.Success(emptyList())
            }
        }
        val viewModel = viewModel()

        viewModel.mapState.test {
            assertEquals(DataReadStatus.Loading, awaitItem().status)
            val failed = awaitItem()
            assertEquals(DataReadStatus.Unavailable, failed.status)
            assertEquals(UiText.StringResource(R.string.error_load_map), failed.error)
            assertTrue(failed.paths.isEmpty())

            viewModel.onAction(CountryListAction.OnRetry)
            assertEquals(DataReadStatus.Loading, awaitItem().status)
            val recovered = awaitItem()
            assertEquals(DataReadStatus.Ready, recovered.status)
            assertNull(recovered.error)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `map parse failure uses the parse message`() = runTest(testDispatcher) {
        coEvery { worldMapGeometryLoader.load() } returns Result.Failure(WorldMapFailure.PathParseFailed)
        val viewModel = viewModel()

        val failed = viewModel.mapState.first { it.status == DataReadStatus.Unavailable }

        assertEquals(UiText.StringResource(R.string.error_parse_map), failed.error)
        coVerify(exactly = 1) { worldMapGeometryLoader.load() }
    }

    // region Catalog recovery

    @Test
    fun `failed initial catalog is unavailable rather than empty`() = runTest(testDispatcher) {
        coEvery { getAllCountriesUseCase.ensureCatalogAvailable(any()) } returns false
        val viewModel = viewModel()

        val state = viewModel.state.first { !it.isLoading }

        assertEquals(DataReadStatus.Unavailable, state.catalogStatus)
        assertEquals(DataReadStatus.Unavailable, state.countriesStatus)
        assertEquals(DataReadStatus.Unavailable, state.statisticsStatus)
        assertEquals(DataReadStatus.Unavailable, state.regionsStatus)
        assertEquals(DataReadStatus.Unavailable, state.visitedCodesStatus)
        assertEquals(UiText.StringResource(R.string.error_load_catalog), state.error)
        assertTrue(state.countries.isEmpty())
        // The four database-backed streams must not start collecting.
        verify(exactly = 0) { getAllCountriesUseCase.getAllCountries() }
    }

    @Test
    fun `catalog retry reloads data and preserves filters`() = runTest(testDispatcher) {
        var attempts = 0
        coEvery { getAllCountriesUseCase.ensureCatalogAvailable(any()) } answers {
            attempts++
            firstArg<Boolean>()
        }
        val savedStateHandle = SavedStateHandle(
            mapOf(
                "search_query" to "fra",
                "selected_region" to "Europe",
                "show_only_visited" to true,
            ),
        )
        val viewModel = viewModel(savedStateHandle)

        val failed = viewModel.state.first { it.catalogStatus == DataReadStatus.Unavailable }
        assertEquals("fra", failed.searchQuery)
        assertEquals(Region.EUROPE, failed.selectedRegion)
        assertTrue(failed.showOnlyVisited)

        viewModel.onAction(CountryListAction.OnRetry)
        val recovered = viewModel.state.first { it.catalogStatus == DataReadStatus.Ready }

        assertEquals(2, attempts)
        assertEquals(listOf(france), recovered.countries)
        assertNull(recovered.error)
        assertEquals("fra", recovered.searchQuery)
        assertEquals(Region.EUROPE, recovered.selectedRegion)
        assertTrue(recovered.showOnlyVisited)
    }

    @Test
    fun `repeated catalog failures remain retryable`() = runTest(testDispatcher) {
        var attempts = 0
        coEvery { getAllCountriesUseCase.ensureCatalogAvailable(any()) } answers {
            attempts++
            attempts >= 3
        }
        val viewModel = viewModel()

        viewModel.state.first { it.catalogStatus == DataReadStatus.Unavailable }
        viewModel.onAction(CountryListAction.OnRetry)
        runCurrent()
        viewModel.onAction(CountryListAction.OnRetry)
        val recovered = viewModel.state.first { it.catalogStatus == DataReadStatus.Ready }

        assertEquals(3, attempts)
        assertEquals(2, recovered.countries.size)
    }

    @Test
    fun `throwing catalog readiness is a recoverable catalog failure`() = runTest(testDispatcher) {
        var attempts = 0
        coEvery { getAllCountriesUseCase.ensureCatalogAvailable(any()) } answers {
            attempts++
            if (attempts == 1) error("database open failed")
            true
        }
        val viewModel = viewModel()

        val failed = viewModel.state.first { !it.isLoading }
        assertEquals(DataReadStatus.Unavailable, failed.catalogStatus)
        assertEquals(UiText.StringResource(R.string.error_load_catalog), failed.error)
        assertTrue(failed.countries.isEmpty())
        verify(exactly = 0) { getAllCountriesUseCase.getAllCountries() }

        viewModel.onAction(CountryListAction.OnRetry)
        val recovered = viewModel.state.first { it.catalogStatus == DataReadStatus.Ready }

        assertEquals(2, attempts)
        assertEquals(countries, recovered.countries)
        assertNull(recovered.error)
    }

    @Test
    fun `failed catalog does not expose zero statistics`() = runTest(testDispatcher) {
        coEvery { getAllCountriesUseCase.ensureCatalogAvailable(any()) } returns false
        val viewModel = viewModel()

        val state = viewModel.state.first { !it.isLoading }

        assertEquals(DataReadStatus.Unavailable, state.statisticsStatus)
        assertEquals(DataReadStatus.Unavailable, state.visitedCodesStatus)
        assertNull(state.allCountries.firstOrNull())
    }

    @Test
    fun `catalog readiness is checked once per read generation`() = runTest(testDispatcher) {
        var attempts = 0
        coEvery { getAllCountriesUseCase.ensureCatalogAvailable(any()) } answers {
            attempts++
            attempts > 1
        }
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        runCurrent()

        coVerify(exactly = 1) { getAllCountriesUseCase.ensureCatalogAvailable(false) }

        viewModel.onAction(CountryListAction.OnRetry)
        runCurrent()

        coVerify(exactly = 2) { getAllCountriesUseCase.ensureCatalogAvailable(any()) }
        coVerify(exactly = 1) { getAllCountriesUseCase.ensureCatalogAvailable(true) }
    }

    @Test
    fun `search changes do not retry catalog initialization`() = runTest(testDispatcher) {
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }
        runCurrent()

        viewModel.onAction(CountryListAction.OnSearchQueryChange("fra"))
        runCurrent()

        coVerify(exactly = 1) { getAllCountriesUseCase.ensureCatalogAvailable(any()) }
    }

    // endregion

    private fun viewModel(savedStateHandle: SavedStateHandle = SavedStateHandle()) = CountryListViewModel(
        getAllCountriesUseCase,
        getCountryStatisticsUseCase,
        getAllRegionsUseCase,
        getVisitedCountryCodesUseCase,
        worldMapGeometryLoader,
        savedStateHandle,
    )
}
