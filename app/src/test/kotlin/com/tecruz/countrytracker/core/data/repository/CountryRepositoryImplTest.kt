package com.tecruz.countrytracker.core.data.repository

import app.cash.turbine.test
import com.tecruz.countrytracker.core.data.database.CountryDao
import com.tecruz.countrytracker.core.data.database.CountryEntity
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CountryRepositoryImplTest {

    private lateinit var dao: CountryDao
    private lateinit var repository: CountryRepositoryImpl

    private val testEntities = listOf(
        CountryEntity("US", "United States", "North America", false, null, "", 0, "🇺🇸"),
        CountryEntity("FR", "France", "Europe", true, 1704067200000L, "Great trip!", 5, "🇫🇷"),
    )

    @Before
    fun setup() {
        dao = mockk(relaxed = true)
        repository = CountryRepositoryImpl(dao)
    }

    @Test
    fun `getFilteredCountries should return mapped countries from dao`() = runTest {
        every { dao.getFilteredCountries("France", "Europe", true) } returns flowOf(listOf(testEntities[1]))

        repository.getFilteredCountries("France", "Europe", true).test {
            val result = awaitItem()
            assertEquals(1, result.size)
            assertEquals("France", result[0].name)
            assertEquals("FR", result[0].code)
            assertTrue(result[0].visited)
            awaitComplete()
        }
    }

    @Test
    fun `getAllCountries should return every mapped country from dao`() = runTest {
        every { dao.getAllCountries() } returns flowOf(testEntities)

        repository.getAllCountries().test {
            val result = awaitItem()
            assertEquals(2, result.size)
            assertEquals(listOf("US", "FR"), result.map { it.code })
            assertEquals("France", result[1].name)
            awaitComplete()
        }
    }

    @Test
    fun `getVisitedCount should return count`() = runTest {
        every { dao.getVisitedCount() } returns flowOf(10)

        repository.getVisitedCount().test {
            assertEquals(10, awaitItem())
            awaitComplete()
        }
    }

    @Test
    fun `getTotalCount should return count`() = runTest {
        every { dao.getTotalCount() } returns flowOf(100)

        repository.getTotalCount().test {
            assertEquals(100, awaitItem())
            awaitComplete()
        }
    }

    @Test
    fun `getAllRegions should return regions`() = runTest {
        every { dao.getAllRegions() } returns flowOf(listOf("Europe", "Asia", "North America"))

        repository.getAllRegions().test {
            val result = awaitItem()
            assertEquals(3, result.size)
            assertTrue(result.contains("Europe"))
            awaitComplete()
        }
    }

    @Test
    fun `getVisitedCountryCodes should return codes`() = runTest {
        every { dao.getVisitedCountryCodes() } returns flowOf(listOf("FR", "BR"))

        repository.getVisitedCountryCodes().test {
            val result = awaitItem()
            assertEquals(2, result.size)
            assertTrue(result.contains("FR"))
            assertTrue(result.contains("BR"))
            awaitComplete()
        }
    }

    @Test
    fun `getCountryByCode should return mapped country when found`() = runTest {
        coEvery { dao.getCountryByCode("FR") } returns testEntities[1]

        val result = repository.getCountryByCode("FR")

        assertEquals("France", result?.name)
        assertEquals("FR", result?.code)
    }

    @Test
    fun `getCountryByCode should return null when not found`() = runTest {
        coEvery { dao.getCountryByCode("XX") } returns null

        val result = repository.getCountryByCode("XX")

        assertNull(result)
    }

    @Test
    fun `updateNotes delegates to the dao field update`() = runTest {
        coEvery { dao.updateNotes("PT", "Nice place") } returns 1

        repository.updateNotes("PT", "Nice place")

        coVerify(exactly = 1) { dao.updateNotes("PT", "Nice place") }
    }

    @Test
    fun `updateRating delegates to the dao field update`() = runTest {
        coEvery { dao.updateRating("PT", 4) } returns 1

        repository.updateRating("PT", 4)

        coVerify(exactly = 1) { dao.updateRating("PT", 4) }
    }

    @Test
    fun `markAsVisited delegates to the creation query`() = runTest {
        coEvery { dao.markAsVisited("PT", 123456789L) } returns 1

        repository.markAsVisited("PT", 123456789L)

        coVerify(exactly = 1) { dao.markAsVisited("PT", 123456789L) }
    }

    @Test
    fun `markAsVisited with explicit values delegates to the initial visit query`() = runTest {
        coEvery { dao.markAsVisited("PT", 123456789L, "Nice place", 4) } returns 1

        repository.markAsVisited("PT", 123456789L, "Nice place", 4)

        coVerify(exactly = 1) { dao.markAsVisited("PT", 123456789L, "Nice place", 4) }
    }

    @Test
    fun `updateVisitDate delegates to the date-only update`() = runTest {
        coEvery { dao.updateVisitDate("PT", 123456789L) } returns 1

        repository.updateVisitDate("PT", 123456789L)

        coVerify(exactly = 1) { dao.updateVisitDate("PT", 123456789L) }
    }

    @Test
    fun `markAsUnvisited delegates to the atomic removal query`() = runTest {
        coEvery { dao.markAsUnvisited("FR") } returns 1

        repository.markAsUnvisited("FR")

        coVerify(exactly = 1) { dao.markAsUnvisited("FR") }
        coVerify(exactly = 0) { dao.deleteCountry(any()) }
        coVerify(exactly = 0) { dao.deleteAllCountries() }
    }

    @Test
    fun `a field update affecting no rows is a failed operation`() = runTest {
        coEvery { dao.updateNotes("XX", "notes") } returns 0

        assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking { repository.updateNotes("XX", "notes") }
        }
    }

    @Test
    fun catalogReadinessAcceptsExistingData() = runTest {
        val repositoryWithReadiness = CountryRepositoryImpl(dao) { true }

        assertTrue(repositoryWithReadiness.ensureCatalogAvailable())
    }

    @Test
    fun catalogReadinessReturnsFalseForFailedInitialLoad() = runTest {
        val repositoryWithReadiness = CountryRepositoryImpl(dao) { false }

        assertFalse(repositoryWithReadiness.ensureCatalogAvailable())
    }

    @Test
    fun retryRequestsCatalogReload() = runTest {
        var requestedRetry: Boolean? = null
        val repositoryWithReadiness = CountryRepositoryImpl(dao) { retry ->
            requestedRetry = retry
            true
        }

        repositoryWithReadiness.ensureCatalogAvailable(retry = true)

        assertEquals(true, requestedRetry)
    }

    @Test
    fun failedInitialCatalogIsNotReportedAsMissingCountry() = runTest {
        val repositoryWithReadiness = CountryRepositoryImpl(dao) { false }

        assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking { repositoryWithReadiness.getCountryByCodeFlow("XX").first() }
        }
        coVerify(exactly = 0) { dao.getCountryByCodeFlow("XX") }
    }

    @Test
    fun `database exceptions from field updates are propagated`() = runTest {
        coEvery { dao.updateRating("PT", 4) } throws RuntimeException("Database error")

        val error = assertThrows(RuntimeException::class.java) {
            kotlinx.coroutines.runBlocking { repository.updateRating("PT", 4) }
        }

        assertEquals("Database error", error.message)
    }
}
