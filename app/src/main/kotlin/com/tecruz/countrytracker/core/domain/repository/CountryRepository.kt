package com.tecruz.countrytracker.core.domain.repository

import com.tecruz.countrytracker.core.domain.model.Country
import kotlinx.coroutines.flow.Flow

/**
 * Unified repository interface for country data operations.
 */
interface CountryRepository {

    fun getVisitedCount(): Flow<Int>

    fun getTotalCount(): Flow<Int>

    fun getAllRegions(): Flow<List<String>>

    fun getVisitedCountryCodes(): Flow<List<String>>

    /** Every country, unfiltered. Callers derive search, region, and visit filters. */
    fun getAllCountries(): Flow<List<Country>>

    fun getFilteredCountries(query: String, region: String, showOnlyVisited: Boolean): Flow<List<Country>>

    suspend fun getCountryByCode(code: String): Country?

    fun getCountryByCodeFlow(code: String): Flow<Country?>

    suspend fun updateNotes(code: String, notes: String)

    suspend fun updateRating(code: String, rating: Int)

    suspend fun markAsVisited(code: String, date: Long)

    suspend fun markAsVisited(code: String, date: Long, notes: String, rating: Int)

    suspend fun updateVisitDate(code: String, date: Long)

    suspend fun markAsUnvisited(code: String)
}
