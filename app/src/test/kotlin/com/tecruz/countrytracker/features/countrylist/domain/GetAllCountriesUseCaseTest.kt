package com.tecruz.countrytracker.features.countrylist.domain

import app.cash.turbine.test
import com.tecruz.countrytracker.core.domain.model.Country
import com.tecruz.countrytracker.core.domain.repository.CountryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class GetAllCountriesUseCaseTest {

    private lateinit var repository: CountryRepository
    private lateinit var useCase: GetAllCountriesUseCase

    private val testCountries = listOf(
        Country("US", "United States", "North America", false, flagEmoji = "🇺🇸"),
        Country("FR", "France", "Europe", true, flagEmoji = "🇫🇷"),
    )

    @Before
    fun setup() {
        repository = mockk()
        useCase = GetAllCountriesUseCase(repository)
    }

    @Test
    fun `invoke should return countries from repository using filters`() = runTest {
        val filteredCountries = listOf(testCountries[1])
        every { repository.getFilteredCountries("France", "Europe", true) } returns flowOf(filteredCountries)

        useCase("France", "Europe", true).test {
            val result = awaitItem()
            assertEquals(1, result.size)
            assertEquals("France", result[0].name)
            awaitComplete()
        }

        verify { repository.getFilteredCountries("France", "Europe", true) }
    }

    @Test
    fun `invoke should return empty list when no countries`() = runTest {
        every { repository.getFilteredCountries(any(), any(), any()) } returns flowOf(emptyList())

        useCase("", "All", false).test {
            val result = awaitItem()
            assertEquals(0, result.size)
            awaitComplete()
        }

        verify { repository.getFilteredCountries("", "All", false) }
    }

    @Test
    fun `ensureCatalogAvailable delegates the initial check`() = runTest {
        coEvery { repository.ensureCatalogAvailable(false) } returns true

        val available = useCase.ensureCatalogAvailable()

        org.junit.Assert.assertTrue(available)
        coVerify(exactly = 1) { repository.ensureCatalogAvailable(false) }
    }

    @Test
    fun `ensureCatalogAvailable forwards an explicit retry`() = runTest {
        coEvery { repository.ensureCatalogAvailable(true) } returns false

        val available = useCase.ensureCatalogAvailable(retry = true)

        org.junit.Assert.assertFalse(available)
        coVerify(exactly = 1) { repository.ensureCatalogAvailable(true) }
    }

    @Test
    fun `getAllCountries maps the unfiltered repository snapshot`() = runTest {
        every { repository.getAllCountries() } returns flowOf(testCountries)

        useCase.getAllCountries().test {
            val result = awaitItem()
            assertEquals(listOf("United States", "France"), result.map { it.name })
            assertEquals(listOf("US", "FR"), result.map { it.code })
            awaitComplete()
        }

        verify { repository.getAllCountries() }
    }
}
