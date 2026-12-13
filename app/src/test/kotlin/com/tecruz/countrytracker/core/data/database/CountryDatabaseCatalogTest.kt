package com.tecruz.countrytracker.core.data.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.tecruz.countrytracker.core.data.repository.CountryRepositoryImpl
import com.tecruz.countrytracker.features.countrylist.domain.GetCountryStatisticsUseCase
import com.tecruz.countrytracker.test.KoinResetRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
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
        database = CountryDatabase.build(context, TEST_DATABASE)
        dao = database.countryDao()
    }

    @After
    fun tearDown() {
        database.close()
        context.deleteDatabase(TEST_DATABASE)
    }

    @Test
    fun freshInstallationPopulatesCatalogWithDefaults() = runTest {
        val rows = dao.getAllCountries().first()

        assertEquals(245, rows.size)
        assertTrue(rows.all { !it.visited })
        assertTrue(rows.all { it.visitedDate == null })
        assertTrue(rows.all { it.notes.isEmpty() })
        assertTrue(rows.all { it.rating == 0 })
    }

    @Test
    fun reopeningRefreshesMetadataAndPreservesPersonalData() = runTest {
        val visitDate = 1704067200123L
        val notes = "Café in São Paulo\nSecond visit — traveler's notes 🌎"
        dao.updateCountry(
            dao.getCountryByCode("US")!!.copy(
                visited = true,
                visitedDate = visitDate,
                notes = notes,
                rating = 5,
            ),
        )
        dao.updateCountry(
            dao.getCountryByCode("US")!!.copy(
                name = "Old name",
                region = "Old region",
                flagEmoji = "🏳️",
            ),
        )
        dao.deleteCountry(dao.getCountryByCode("FR")!!)

        database.close()
        database = CountryDatabase.build(context, TEST_DATABASE)
        dao = database.countryDao()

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
        val statistics = GetCountryStatisticsUseCase(CountryRepositoryImpl(dao))

        var stats = statistics().first()
        assertEquals(0, stats.visitedCount)
        assertEquals(245, stats.totalCount)

        dao.getAllCountries().first().take(49).forEach { country ->
            dao.updateCountry(
                country.copy(visited = true, visitedDate = 1L, notes = "visited", rating = 1),
            )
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

    private companion object {
        const val TEST_DATABASE = "country-database-catalog-test"
    }
}
