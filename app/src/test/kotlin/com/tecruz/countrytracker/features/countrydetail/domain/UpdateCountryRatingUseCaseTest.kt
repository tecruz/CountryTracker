package com.tecruz.countrytracker.features.countrydetail.domain

import com.tecruz.countrytracker.core.domain.model.Country
import com.tecruz.countrytracker.core.domain.repository.CountryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class UpdateCountryRatingUseCaseTest {

    private lateinit var repository: CountryRepository
    private lateinit var useCase: UpdateCountryRatingUseCase

    private val countryCode = "US"

    @Before
    fun setup() {
        repository = mockk()
        useCase = UpdateCountryRatingUseCase(repository)
    }

    @Test
    fun `invoke should persist rating for the requested code`() = runTest {
        val newRating = 4
        coEvery { repository.updateRating(countryCode, newRating) } returns Unit

        useCase(countryCode, newRating)

        coVerify(exactly = 1) { repository.updateRating(countryCode, newRating) }
    }

    @Test
    fun `invoke should accept minimum rating`() = runTest {
        coEvery { repository.updateRating(countryCode, Country.MIN_RATING) } returns Unit

        useCase(countryCode, Country.MIN_RATING)

        coVerify(exactly = 1) { repository.updateRating(countryCode, Country.MIN_RATING) }
    }

    @Test
    fun `invoke should accept mid-range rating`() = runTest {
        val midRangeRating = 2
        coEvery { repository.updateRating(countryCode, midRangeRating) } returns Unit

        useCase(countryCode, midRangeRating)

        coVerify(exactly = 1) { repository.updateRating(countryCode, midRangeRating) }
    }

    @Test
    fun `invoke should accept maximum rating`() = runTest {
        coEvery { repository.updateRating(countryCode, Country.MAX_RATING) } returns Unit

        useCase(countryCode, Country.MAX_RATING)

        coVerify(exactly = 1) { repository.updateRating(countryCode, Country.MAX_RATING) }
    }

    @Test
    fun `invoke should accept zero rating`() = runTest {
        coEvery { repository.updateRating(countryCode, 0) } returns Unit

        useCase(countryCode, 0)

        coVerify(exactly = 1) { repository.updateRating(countryCode, 0) }
    }

    @Test
    fun `invoke should reject negative rating`() = runTest {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                useCase(countryCode, -1)
            }
        }

        coVerify(exactly = 0) { repository.updateRating(any(), any()) }
    }

    @Test
    fun `invoke should reject rating above maximum`() = runTest {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                useCase(countryCode, Country.MAX_RATING + 1)
            }
        }

        coVerify(exactly = 0) { repository.updateRating(any(), any()) }
    }

    @Test
    fun `invoke should propagate repository exception`() = runTest {
        coEvery { repository.updateRating(any(), any()) } throws RuntimeException("Database error")

        var exception: Throwable? = null
        try {
            useCase(countryCode, 4)
        } catch (e: RuntimeException) {
            exception = e
        }

        assertNotNull(exception)
        assertEquals("Database error", exception!!.message)
    }
}
