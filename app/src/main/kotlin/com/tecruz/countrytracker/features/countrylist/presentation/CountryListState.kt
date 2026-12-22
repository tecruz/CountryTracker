package com.tecruz.countrytracker.features.countrylist.presentation

import androidx.compose.runtime.Stable
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem

@Stable
data class CountryListState(
    val countries: List<CountryListItem> = emptyList(),
    /** Canonical snapshot before search, region, or visited filtering. Used by the map alternative. */
    val allCountries: List<CountryListItem> = emptyList(),
    val visitedCountryCodes: Set<String> = emptySet(),
    val visitedCount: Int = 0,
    val totalCount: Int = 0,
    val percentage: Int = 0,
    val selectedRegion: Region = Region.ALL,
    val searchQuery: String = "",
    val debouncedSearchQuery: String = "",
    val showOnlyVisited: Boolean = false,
    val isLoading: Boolean = true,
    val allRegions: List<Region> = emptyList(),
    val error: UiText? = null,
    val countriesStatus: DataReadStatus = DataReadStatus.Loading,
    val statisticsStatus: DataReadStatus = DataReadStatus.Loading,
    val visitedCodesStatus: DataReadStatus = DataReadStatus.Loading,
    val regionsStatus: DataReadStatus = DataReadStatus.Loading,
    val catalogStatus: DataReadStatus = DataReadStatus.Ready,
)

/**
 * True once every initial read has settled, whether it succeeded or failed.
 * Used to report time to full display for startup benchmarks: content is no
 * longer waiting to load even when an error state is shown.
 */
val CountryListState.initialReadsSettled: Boolean
    get() = catalogStatus != DataReadStatus.Loading &&
        countriesStatus != DataReadStatus.Loading &&
        statisticsStatus != DataReadStatus.Loading &&
        visitedCodesStatus != DataReadStatus.Loading &&
        regionsStatus != DataReadStatus.Loading
