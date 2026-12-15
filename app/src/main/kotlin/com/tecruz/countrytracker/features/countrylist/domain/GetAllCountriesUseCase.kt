package com.tecruz.countrytracker.features.countrylist.domain

import com.tecruz.countrytracker.core.domain.repository.CountryRepository
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import com.tecruz.countrytracker.features.countrylist.domain.model.toCountryListItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Use case for retrieving countries.
 * Encapsulates business logic and provides a single entry point for this operation.
 */
class GetAllCountriesUseCase(private val repository: CountryRepository) {

    /**
     * Single reactive snapshot of every country. Presentation layers apply
     * localized search, region, and visit filters to this canonical list.
     */
    fun getAllCountries(): Flow<List<CountryListItem>> = repository.getAllCountries()
        .map { countries -> countries.map { it.toCountryListItem() } }

    /** Existing repository-backed filtering, kept for current callers and integration tests. */
    operator fun invoke(query: String, region: String, showOnlyVisited: Boolean): Flow<List<CountryListItem>> =
        repository.getFilteredCountries(query, region, showOnlyVisited)
            .map { countries -> countries.map { it.toCountryListItem() } }

    /** Ensures the catalog is usable, retrying initialization when explicitly requested. */
    suspend fun ensureCatalogAvailable(retry: Boolean = false): Boolean = repository.ensureCatalogAvailable(retry)
}
