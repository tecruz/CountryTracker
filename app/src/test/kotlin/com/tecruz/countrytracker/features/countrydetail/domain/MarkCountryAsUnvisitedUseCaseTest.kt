package com.tecruz.countrytracker.features.countrydetail.domain

import com.tecruz.countrytracker.core.domain.repository.CountryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test

class MarkCountryAsUnvisitedUseCaseTest {

    private lateinit var repository: CountryRepository
    private lateinit var useCase: MarkCountryAsUnvisitedUseCase

    private val countryCode = "FR"

    @Before
    fun setup() {
        repository = mockk()
        useCase = MarkCountryAsUnvisitedUseCase(repository)
    }

    @Test
    fun `invoke should delegate to repository markAsUnvisited with the country code`() = runTest {
        coEvery { repository.markAsUnvisited(countryCode) } returns Unit

        useCase(countryCode)

        coVerify(exactly = 1) { repository.markAsUnvisited(countryCode) }
    }

    @Test
    fun `invoke should propagate repository exception`() = runTest {
        coEvery { repository.markAsUnvisited(any()) } throws RuntimeException("Database error")

        var exception: Throwable? = null
        try {
            useCase(countryCode)
        } catch (e: RuntimeException) {
            exception = e
        }

        assertNotNull(exception)
        assertEquals("Database error", exception!!.message)
    }
}
