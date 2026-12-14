package com.tecruz.countrytracker.features.countrylist.presentation

import com.tecruz.countrytracker.core.domain.model.Region

sealed interface CountryListAction {
    data class OnSearchQueryChange(val query: String) : CountryListAction
    data class OnRegionSelect(val region: Region) : CountryListAction
    data object OnToggleShowOnlyVisited : CountryListAction
    data class OnCountryClick(val code: String) : CountryListAction
    data object OnClearError : CountryListAction
    data object OnRetry : CountryListAction
}
