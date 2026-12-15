package com.tecruz.countrytracker.core.data.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.tecruz.countrytracker.core.data.datasource.CountryDataLoader
import com.tecruz.countrytracker.core.data.repository.CountryCatalogReadiness
import com.tecruz.countrytracker.core.data.repository.CountryRepositoryImpl
import com.tecruz.countrytracker.core.util.DispatcherProvider
import com.tecruz.countrytracker.features.countrylist.domain.GetCountryStatisticsUseCase
import com.tecruz.countrytracker.test.KoinResetRule
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Exercises database initialization and reopening through the production catalog callback
 * against an isolated file-backed database.
 */
@RunWith(RobolectricTestRunner::class)
class CountryDatabaseCatalogTest {

    @get:Rule
    val koinResetRule = KoinResetRule()

    private lateinit var context: Context
    private lateinit var database: CountryDatabase
    private lateinit var dao: CountryDao

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(TEST_DATABASE)
        context.deleteDatabase(OTHER_DATABASE)
    }

    @After
    fun tearDown() {
        if (::database.isInitialized) {
            database.close()
        }
        context.deleteDatabase(TEST_DATABASE)
        context.deleteDatabase(OTHER_DATABASE)
    }

    private fun openDatabase(
        name: String = TEST_DATABASE,
        loadCountries: () -> List<CountryEntity> = {
            CountryDataLoader.loadCountriesFromAssets(context)
        },
    ): CountryDatabase {
        if (::database.isInitialized) {
            database.close()
        }
        database = CountryDatabase.build(context, name, loadCountries)
        dao = database.countryDao()
        return database
    }

    private fun availability(retry: Boolean = false): CatalogAvailability =
        database.catalogInitializer().ensureAvailable(database.openHelper.writableDatabase, retry)

    private fun catalog(vararg codes: String): List<CountryEntity> = codes.map { code ->
        CountryEntity(
            code = code,
            name = "Name $code",
            region = "Europe",
            flagEmoji = "🏳️",
        )
    }

    @Test
    fun freshInstallationPopulatesCatalogWithDefaults() = runTest {
        openDatabase()

        val rows = dao.getAllCountries().first()

        assertEquals(245, rows.size)
        assertTrue(rows.all { !it.visited })
        assertTrue(rows.all { it.visitedDate == null })
        assertTrue(rows.all { it.notes.isEmpty() })
        assertTrue(rows.all { it.rating == 0 })
        assertEquals(CatalogAvailability.Ready, availability())
    }

    @Test
    fun reopeningRefreshesMetadataAndPreservesPersonalData() = runTest {
        openDatabase()
        val visitDate = 1704067200123L
        val notes = "Café in São Paulo\nSecond visit — traveler's notes 🌎"
        dao.markAsVisited("US", visitDate, notes, 5)
        dao.insertCountry(
            dao.getCountryByCode("US")!!.copy(
                name = "Old name",
                region = "Old region",
                flagEmoji = "🏳️",
            ),
        )
        dao.deleteCountry(dao.getCountryByCode("FR")!!)

        openDatabase()

        val refreshed = dao.getCountryByCode("US")!!
        assertEquals("United States", refreshed.name)
        assertEquals("North America", refreshed.region)
        assertEquals("🇺🇸", refreshed.flagEmoji)
        assertTrue(refreshed.visited)
        assertEquals(visitDate, refreshed.visitedDate)
        assertEquals(notes, refreshed.notes)
        assertEquals(5, refreshed.rating)
        assertNotNull(dao.getCountryByCode("FR"))
        assertEquals(245, dao.getAllCountries().first().size)
    }

    @Test
    fun statisticsUsePersistedCatalogRowsAsDenominator() = runTest {
        openDatabase()
        val statistics = GetCountryStatisticsUseCase(CountryRepositoryImpl(dao))

        var stats = statistics().first()
        assertEquals(0, stats.visitedCount)
        assertEquals(245, stats.totalCount)

        dao.getAllCountries().first().take(49).forEach { country ->
            dao.markAsVisited(country.code, 1L, "visited", 1)
        }

        stats = statistics().first()
        assertEquals(49, stats.visitedCount)
        assertEquals(245, stats.totalCount)
        assertEquals(20, stats.percentage)

        dao.insertCountry(
            CountryEntity(
                code = "ZZ",
                name = "Retained legacy entry",
                region = "Legacy",
                flagEmoji = "🏳️",
            ),
        )

        stats = statistics().first()
        assertEquals(49, stats.visitedCount)
        assertEquals(246, stats.totalCount)
    }

    @Test
    fun failedFirstOpenReportsUnavailable() = runTest {
        openDatabase { emptyList() }

        assertEquals(CatalogAvailability.Unavailable, availability())
        assertEquals(0, dao.getAllCountries().first().size)
    }

    @Test
    fun emptyFirstInstallCanRetryWithoutReopeningDatabase() = runTest {
        var attempts = 0
        openDatabase {
            attempts++
            if (attempts == 1) emptyList() else catalog("AA", "BB")
        }
        val instance = database

        assertEquals(CatalogAvailability.Unavailable, availability())
        assertEquals(CatalogAvailability.Ready, availability(retry = true))

        val rows = dao.getAllCountries().first()
        assertEquals(listOf("AA", "BB"), rows.map { it.code })
        assertTrue(rows.all { !it.visited && it.visitedDate == null && it.notes == "" && it.rating == 0 })
        assertTrue(instance === database)
    }

    @Test
    fun productionReadinessAdapterRetriesThenStreamsReactiveUpdates() = runTest {
        var attempts = 0
        openDatabase {
            attempts++
            if (attempts == 1) emptyList() else catalog("AA")
        }
        val dispatchers = mockk<DispatcherProvider> {
            every { io } returns Dispatchers.Unconfined
        }
        val repository = CountryRepositoryImpl(dao, CountryCatalogReadiness(database, dispatchers))

        assertFalse("Initial catalog failure is reported", repository.ensureCatalogAvailable())

        val initialRead = runCatching { repository.getCountryByCodeFlow("AA").first() }
        assertTrue(
            "A failed catalog must not be presented as a missing country",
            initialRead.exceptionOrNull() is IllegalStateException,
        )

        assertTrue("Explicit retry recovers", repository.ensureCatalogAvailable(retry = true))
        assertEquals(2, attempts)

        repository.getCountryByCodeFlow("AA").map { it?.name }.test {
            assertEquals("Name AA", awaitItem())

            dao.insertCountry(dao.getCountryByCode("AA")!!.copy(name = "Updated name"))

            assertEquals("Updated name", awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun detailReadRetriesUnavailableCatalogDirectlyThenStreamsReactiveUpdates() = runTest {
        var attempts = 0
        openDatabase {
            attempts++
            if (attempts == 1) emptyList() else catalog("AA")
        }
        val dispatchers = mockk<DispatcherProvider> {
            every { io } returns Dispatchers.Unconfined
        }
        val repository = CountryRepositoryImpl(dao, CountryCatalogReadiness(database, dispatchers))

        assertEquals("Initial catalog failure is recorded", CatalogAvailability.Unavailable, availability())

        // The detail read retries the catalog itself; it does not rely on a list readiness call.
        repository.getCountryByCodeFlow("AA", retryCatalog = true).map { it?.name }.test {
            assertEquals("Name AA", awaitItem())
            assertEquals(2, attempts)

            dao.insertCountry(dao.getCountryByCode("AA")!!.copy(name = "Updated name"))

            assertEquals("Updated name", awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun repeatedFailedRetriesDoNotCreatePartialCatalog() = runTest {
        openDatabase { emptyList() }

        assertEquals(CatalogAvailability.Unavailable, availability())
        assertEquals(CatalogAvailability.Unavailable, availability(retry = true))
        assertEquals(CatalogAvailability.Unavailable, availability(retry = true))

        assertEquals(0, dao.getAllCountries().first().size)
    }

    @Test
    fun failedRefreshKeepsExistingDatabaseAvailable() = runTest {
        openDatabase()
        assertEquals(245, dao.getAllCountries().first().size)

        openDatabase { emptyList() }

        assertEquals(CatalogAvailability.ExistingData, availability())
        assertEquals(CatalogAvailability.ExistingData, availability(retry = true))
        assertEquals(245, dao.getAllCountries().first().size)
        assertNotNull(dao.getCountryByCode("US"))
    }

    @Test
    fun failedRefreshPreservesVisitedDateNotesAndRating() = runTest {
        openDatabase()
        val visitDate = 1704067200123L
        dao.markAsVisited("US", visitDate, "Kept notes", 5)

        openDatabase { emptyList() }
        assertEquals(CatalogAvailability.ExistingData, availability())

        val row = dao.getCountryByCode("US")!!
        assertTrue(row.visited)
        assertEquals(visitDate, row.visitedDate)
        assertEquals("Kept notes", row.notes)
        assertEquals(5, row.rating)
    }

    @Test
    fun malformedCatalogSourceKeepsExistingDatabaseAndPersonalFields() = runTest {
        openDatabase()
        val visitDate = 1704067200123L
        dao.markAsVisited("US", visitDate, "Kept notes", 5)
        assertEquals(245, dao.getAllCountries().first().size)

        // A malformed Unicode escape surfaces from the parser as NumberFormatException.
        openDatabase { throw NumberFormatException("Invalid \\u escape") }

        assertEquals(CatalogAvailability.ExistingData, availability())
        val row = dao.getCountryByCode("US")!!
        assertTrue(row.visited)
        assertEquals(visitDate, row.visitedDate)
        assertEquals("Kept notes", row.notes)
        assertEquals(5, row.rating)
        assertEquals(245, dao.getAllCountries().first().size)
    }

    @Test
    fun failedRefreshPreservesLegacyRows() = runTest {
        openDatabase()
        dao.insertCountry(
            CountryEntity(
                code = "ZZ",
                name = "Legacy",
                region = "Legacy",
                visited = true,
                visitedDate = 42L,
                notes = "legacy notes",
                rating = 2,
                flagEmoji = "🏳️",
            ),
        )

        openDatabase { emptyList() }
        assertEquals(CatalogAvailability.ExistingData, availability())

        val legacy = dao.getCountryByCode("ZZ")!!
        assertEquals("Legacy", legacy.name)
        assertTrue(legacy.visited)
        assertEquals(42L, legacy.visitedDate)
        assertEquals("legacy notes", legacy.notes)
        assertEquals(2, legacy.rating)
    }

    @Test
    fun successfulRetryPopulatesCatalogWithPersonalDefaults() = runTest {
        var attempts = 0
        openDatabase {
            attempts++
            if (attempts == 1) emptyList() else catalog("AA", "BB")
        }

        assertEquals(CatalogAvailability.Unavailable, availability())
        assertEquals(CatalogAvailability.Ready, availability(retry = true))

        val rows = dao.getAllCountries().first()
        assertEquals(2, rows.size)
        assertTrue(rows.all { !it.visited })
        assertTrue(rows.all { it.visitedDate == null })
        assertTrue(rows.all { it.notes.isEmpty() })
        assertTrue(rows.all { it.rating == 0 })
    }

    @Test
    fun retryDoesNotReapplyAnAlreadyRecoveredCatalog() = runTest {
        var attempts = 0
        openDatabase {
            attempts++
            if (attempts == 1) emptyList() else catalog("AA")
        }

        assertEquals(CatalogAvailability.Unavailable, availability())
        assertEquals(CatalogAvailability.Ready, availability(retry = true))
        assertEquals(CatalogAvailability.Ready, availability(retry = true))

        assertEquals(2, attempts)
    }

    @Test
    fun databaseInstancesDoNotShareCatalogFailureState() = runTest {
        openDatabase { emptyList() }
        assertEquals(CatalogAvailability.Unavailable, availability())

        openDatabase(name = OTHER_DATABASE) { catalog("AA") }

        assertEquals(CatalogAvailability.Ready, availability())
        assertEquals(1, dao.getAllCountries().first().size)
    }

    private companion object {
        const val TEST_DATABASE = "country-database-catalog-test"
        const val OTHER_DATABASE = "country-database-catalog-test-other"
    }
}
