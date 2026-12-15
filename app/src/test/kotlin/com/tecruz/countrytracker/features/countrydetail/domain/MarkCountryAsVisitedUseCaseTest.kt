package com.tecruz.countrytracker.features.countrydetail.domain

import com.tecruz.countrytracker.core.domain.model.Country
import com.tecruz.countrytracker.core.domain.repository.CountryRepository
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class MarkCountryAsVisitedUseCaseTest {

    private lateinit var repository: CountryRepository
    private lateinit var useCase: MarkCountryAsVisitedUseCase

    private val countryCode = "US"
    private val date = 1704067200000L

    @Before
    fun setup() {
        repository = mockk(relaxed = true)
        useCase = MarkCountryAsVisitedUseCase(repository)
    }

    @Test
    fun `invoke should create a visit for the requested code`() = runTest {
        useCase(countryCode, date)

        coVerify(exactly = 1) { repository.markAsVisited(countryCode, date) }
    }

    @Test
    fun `invoke with explicit values should delegate to the initial visit query`() = runTest {
        val notes = "Great trip!"
        val rating = 5

        useCase(countryCode, date, notes, rating)

        coVerify(exactly = 1) { repository.markAsVisited(countryCode, date, notes, rating) }
    }

    @Test
    fun `invoke should accept empty notes and zero rating`() = runTest {
        useCase(countryCode, date, "", 0)

        coVerify(exactly = 1) { repository.markAsVisited(countryCode, date, "", 0) }
    }

    @Test
    fun `invoke should accept empty notes with a non-zero rating`() = runTest {
        useCase(countryCode, date, "", 3)

        coVerify(exactly = 1) { repository.markAsVisited(countryCode, date, "", 3) }
    }

    @Test
    fun `invoke should accept non-empty notes with zero rating`() = runTest {
        useCase(countryCode, date, "Some notes", 0)

        coVerify(exactly = 1) { repository.markAsVisited(countryCode, date, "Some notes", 0) }
    }

    @Test
    fun `invoke should handle long notes at max length`() = runTest {
        val longNotes = "A".repeat(Country.MAX_NOTES_LENGTH)

        useCase(countryCode, date, longNotes, 4)

        coVerify(exactly = 1) { repository.markAsVisited(countryCode, date, longNotes, 4) }
    }

    @Test
    fun `invoke should handle maximum rating`() = runTest {
        useCase(countryCode, date, "Perfect!", Country.MAX_RATING)

        coVerify(exactly = 1) {
            repository.markAsVisited(countryCode, date, "Perfect!", Country.MAX_RATING)
        }
    }

    @Test
    fun `invoke should reject notes exceeding max length`() = runTest {
        val tooLongNotes = "A".repeat(Country.MAX_NOTES_LENGTH + 1)

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                useCase(countryCode, date, tooLongNotes, 3)
            }
        }

        coVerify(exactly = 0) { repository.markAsVisited(any(), any(), any(), any()) }
    }

    @Test
    fun `invoke should reject rating above max`() = runTest {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                useCase(countryCode, date, "Notes", Country.MAX_RATING + 1)
            }
        }

        coVerify(exactly = 0) { repository.markAsVisited(any(), any(), any(), any()) }
    }

    @Test
    fun `invoke should reject negative rating`() = runTest {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                useCase(countryCode, date, "Notes", -1)
            }
        }

        coVerify(exactly = 0) { repository.markAsVisited(any(), any(), any(), any()) }
    }

    @Test
    fun `invoke should reject zero date`() = runTest {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                useCase(countryCode, 0L)
            }
        }

        coVerify(exactly = 0) { repository.markAsVisited(any(), any()) }

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                useCase(countryCode, 0L, "Notes", 3)
            }
        }

        coVerify(exactly = 0) { repository.markAsVisited(any(), any(), any(), any()) }
    }

    @Test
    fun `invoke should reject negative date`() = runTest {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                useCase(countryCode, -1L, "Notes", 3)
            }
        }

        coVerify(exactly = 0) { repository.markAsVisited(any(), any(), any(), any()) }
    }

    @Test
    fun `updateDate should delegate to the date-only update`() = runTest {
        useCase.updateDate(countryCode, date)

        coVerify(exactly = 1) { repository.updateVisitDate(countryCode, date) }
    }

    @Test
    fun `updateDate should reject a non-positive date`() = runTest {
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { useCase.updateDate(countryCode, 0L) }
        }

        coVerify(exactly = 0) { repository.updateVisitDate(any(), any()) }
    }
}
