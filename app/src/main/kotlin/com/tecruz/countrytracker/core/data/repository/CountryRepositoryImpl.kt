package com.tecruz.countrytracker.core.data.repository

import com.tecruz.countrytracker.core.data.database.CatalogAvailability
import com.tecruz.countrytracker.core.data.database.CountryDao
import com.tecruz.countrytracker.core.data.database.CountryDatabase
import com.tecruz.countrytracker.core.data.mapper.toCountry
import com.tecruz.countrytracker.core.domain.model.Country
import com.tecruz.countrytracker.core.domain.repository.CountryRepository
import com.tecruz.countrytracker.core.util.DispatcherProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Domain-facing catalog readiness check. */
fun interface CatalogReadiness {
    suspend fun ensureAvailable(retry: Boolean): Boolean
}

/**
 * Implementation of CountryRepository.
 */
class CountryRepositoryImpl(
    private val countryDao: CountryDao,
    private val catalogReadiness: CatalogReadiness = CatalogReadiness { true },
) : CountryRepository {

    override fun getVisitedCount(): Flow<Int> = countryDao.getVisitedCount()

    override fun getTotalCount(): Flow<Int> = countryDao.getTotalCount()

    override fun getAllRegions(): Flow<List<String>> = countryDao.getAllRegions()

    override fun getVisitedCountryCodes(): Flow<List<String>> = countryDao.getVisitedCountryCodes()

    override fun getAllCountries(): Flow<List<Country>> = countryDao.getAllCountries().map { entities ->
        entities.map { it.toCountry() }
    }

    override fun getFilteredCountries(query: String, region: String, showOnlyVisited: Boolean): Flow<List<Country>> =
        countryDao.getFilteredCountries(query, region, showOnlyVisited).map { entities ->
            entities.map { it.toCountry() }
        }

    override suspend fun getCountryByCode(code: String): Country? = countryDao.getCountryByCode(code)?.toCountry()

    override fun getCountryByCodeFlow(code: String, retryCatalog: Boolean): Flow<Country?> = flow {
        check(catalogReadiness.ensureAvailable(retryCatalog)) {
            "Country catalog is unavailable"
        }
        emitAll(countryDao.getCountryByCodeFlow(code).map { it?.toCountry() })
    }

    override suspend fun ensureCatalogAvailable(retry: Boolean): Boolean = catalogReadiness.ensureAvailable(retry)

    override suspend fun updateNotes(code: String, notes: String) {
        requireUpdatedRow(countryDao.updateNotes(code, notes))
    }

    override suspend fun updateRating(code: String, rating: Int) {
        requireUpdatedRow(countryDao.updateRating(code, rating))
    }

    override suspend fun markAsVisited(code: String, date: Long) {
        requireUpdatedRow(countryDao.markAsVisited(code, date))
    }

    override suspend fun markAsVisited(code: String, date: Long, notes: String, rating: Int) {
        requireUpdatedRow(countryDao.markAsVisited(code, date, notes, rating))
    }

    override suspend fun updateVisitDate(code: String, date: Long) {
        requireUpdatedRow(countryDao.updateVisitDate(code, date))
    }

    override suspend fun markAsUnvisited(code: String) {
        requireUpdatedRow(countryDao.markAsUnvisited(code))
    }

    /**
     * A conditional field update that matches no row means the country is missing or
     * no longer in the expected visit state; it must not be reported as a successful save.
     */
    private fun requireUpdatedRow(affectedRows: Int) {
        check(affectedRows == 1) { "Expected exactly one updated row but updated $affectedRows" }
    }
}

/**
 * Production readiness check: opens the database on IO and consults its catalog initializer.
 * A retry reattempts synchronization on the same open database.
 */
internal class CountryCatalogReadiness(
    private val database: CountryDatabase,
    private val dispatcherProvider: DispatcherProvider,
) : CatalogReadiness {
    override suspend fun ensureAvailable(retry: Boolean): Boolean = withContext(dispatcherProvider.io) {
        val sqlite = database.openHelper.writableDatabase
        database.catalogInitializer().ensureAvailable(sqlite, retry) != CatalogAvailability.Unavailable
    }
}
