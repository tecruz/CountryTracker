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
 * Startup outcome of the initial reads, with the UiAutomator marker exposed by
 * the list screen. Exactly one marker is present at a time.
 */
enum class CountryListStartupResult(val marker: String) {
    /** At least one initial read failed, an error is pending, or the catalog is empty. */
    Error("country_list_error"),

    /** The screen is still waiting for a load, including the first composition. */
    Loading("country_list_loading"),

    /** Every initial read succeeded and the canonical catalog has content. */
    Ready("country_list_ready"),
}

/**
 * Three-state startup result evaluated in order: error, loading, ready.
 *
 * A failed read is an error even after its message is dismissed, and a
 * completed but empty canonical catalog is an error rather than a ready empty
 * list. Empty search or filtered results stay ready because the canonical
 * catalog is still present. Only [CountryListStartupResult.Ready] counts as a
 * successful startup for time to full display.
 */
val CountryListState.startupResult: CountryListStartupResult
    get() {
        val initialReads = listOf(
            catalogStatus,
            countriesStatus,
            statisticsStatus,
            visitedCodesStatus,
            regionsStatus,
        )
        return when {
            error != null || initialReads.any { it == DataReadStatus.Unavailable } ->
                CountryListStartupResult.Error
            isLoading || initialReads.any { it == DataReadStatus.Loading } ->
                CountryListStartupResult.Loading
            allCountries.isEmpty() -> CountryListStartupResult.Error
            else -> CountryListStartupResult.Ready
        }
    }
