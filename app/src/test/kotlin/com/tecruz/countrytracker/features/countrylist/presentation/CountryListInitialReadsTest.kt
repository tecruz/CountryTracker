package com.tecruz.countrytracker.features.countrylist.presentation

import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Unit tests for [CountryListState.startupResult], the three-state signal that
 * drives both the startup marker and time to full display for startup
 * benchmarks.
 */
class CountryListInitialReadsTest {

    private val country = CountryListItem(
        code = "PT",
        name = "Portugal",
        region = "Europe",
        visited = false,
        flagEmoji = "🇵🇹",
    )

    private val ready = CountryListState(
        countries = listOf(country),
        allCountries = listOf(country),
        isLoading = false,
        catalogStatus = DataReadStatus.Ready,
        countriesStatus = DataReadStatus.Ready,
        statisticsStatus = DataReadStatus.Ready,
        visitedCodesStatus = DataReadStatus.Ready,
        regionsStatus = DataReadStatus.Ready,
    )

    @Test
    fun `default state is loading`() {
        assertEquals(CountryListStartupResult.Loading, CountryListState().startupResult)
        assertEquals("country_list_loading", CountryListState().startupResult.marker)
    }

    @Test
    fun `each individual read keeps startup loading`() {
        val states = listOf(
            ready.copy(catalogStatus = DataReadStatus.Loading),
            ready.copy(countriesStatus = DataReadStatus.Loading),
            ready.copy(statisticsStatus = DataReadStatus.Loading),
            ready.copy(visitedCodesStatus = DataReadStatus.Loading),
            ready.copy(regionsStatus = DataReadStatus.Loading),
        )

        states.forEach {
            assertEquals(CountryListStartupResult.Loading, it.startupResult)
            assertEquals("country_list_loading", it.startupResult.marker)
        }
    }

    @Test
    fun `isLoading keeps startup loading even when every read is ready`() {
        assertEquals(
            CountryListStartupResult.Loading,
            ready.copy(isLoading = true).startupResult,
        )
    }

    @Test
    fun `each individual unavailable read reports error`() {
        val states = listOf(
            ready.copy(catalogStatus = DataReadStatus.Unavailable),
            ready.copy(countriesStatus = DataReadStatus.Unavailable),
            ready.copy(statisticsStatus = DataReadStatus.Unavailable),
            ready.copy(visitedCodesStatus = DataReadStatus.Unavailable),
            ready.copy(regionsStatus = DataReadStatus.Unavailable),
        )

        states.forEach {
            assertEquals(CountryListStartupResult.Error, it.startupResult)
            assertEquals("country_list_error", it.startupResult.marker)
        }
    }

    @Test
    fun `a failure mixed with a loading read reports error`() {
        assertEquals(
            CountryListStartupResult.Error,
            ready.copy(
                catalogStatus = DataReadStatus.Unavailable,
                countriesStatus = DataReadStatus.Loading,
            ).startupResult,
        )
        assertEquals(
            CountryListStartupResult.Error,
            ready.copy(
                statisticsStatus = DataReadStatus.Loading,
                regionsStatus = DataReadStatus.Unavailable,
            ).startupResult,
        )
    }

    @Test
    fun `dismissing the error cannot hide a failed read`() {
        val failed = ready.copy(
            countriesStatus = DataReadStatus.Unavailable,
            error = UiText.DynamicString("countries failed"),
        )

        assertEquals(CountryListStartupResult.Error, failed.startupResult)
        assertEquals(CountryListStartupResult.Error, failed.copy(error = null).startupResult)
    }

    @Test
    fun `an explicit error reports error even when every read is ready`() {
        assertEquals(
            CountryListStartupResult.Error,
            ready.copy(error = UiText.DynamicString("startup failed")).startupResult,
        )
    }

    @Test
    fun `a completed but empty canonical catalog reports error`() {
        assertEquals(
            CountryListStartupResult.Error,
            ready.copy(countries = emptyList(), allCountries = emptyList()).startupResult,
        )
        assertEquals(
            CountryListStartupResult.Error,
            ready.copy(allCountries = emptyList()).startupResult,
        )
        // The catalog is only judged once the reads have completed.
        assertEquals(
            CountryListStartupResult.Loading,
            ready.copy(allCountries = emptyList(), isLoading = true).startupResult,
        )
    }

    @Test
    fun `successfully loaded content is ready`() {
        assertEquals(CountryListStartupResult.Ready, ready.startupResult)
        assertEquals("country_list_ready", ready.startupResult.marker)
    }

    @Test
    fun `empty search or filtered results stay ready`() {
        assertEquals(
            CountryListStartupResult.Ready,
            ready.copy(
                countries = emptyList(),
                searchQuery = "zzz",
                debouncedSearchQuery = "zzz",
            ).startupResult,
        )
        assertEquals(
            CountryListStartupResult.Ready,
            ready.copy(countries = emptyList(), showOnlyVisited = true).startupResult,
        )
    }
}
