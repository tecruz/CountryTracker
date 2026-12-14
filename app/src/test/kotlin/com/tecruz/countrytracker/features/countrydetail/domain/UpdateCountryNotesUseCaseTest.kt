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

class UpdateCountryNotesUseCaseTest {

    private lateinit var repository: CountryRepository
    private lateinit var useCase: UpdateCountryNotesUseCase

    private val countryCode = "US"

    @Before
    fun setup() {
        repository = mockk()
        useCase = UpdateCountryNotesUseCase(repository)
    }

    @Test
    fun `invoke should persist notes for the requested code`() = runTest {
        val newNotes = "Great trip!"
        coEvery { repository.updateNotes(countryCode, newNotes) } returns Unit

        useCase(countryCode, newNotes)

        coVerify(exactly = 1) { repository.updateNotes(countryCode, newNotes) }
    }

    @Test
    fun `invoke should accept empty notes`() = runTest {
        coEvery { repository.updateNotes(countryCode, "") } returns Unit

        useCase(countryCode, "")

        coVerify(exactly = 1) { repository.updateNotes(countryCode, "") }
    }

    @Test
    fun `invoke should accept notes at max length boundary`() = runTest {
        val maxNotes = "A".repeat(Country.MAX_NOTES_LENGTH)
        coEvery { repository.updateNotes(countryCode, maxNotes) } returns Unit

        useCase(countryCode, maxNotes)

        coVerify(exactly = 1) { repository.updateNotes(countryCode, maxNotes) }
    }

    @Test
    fun `invoke should reject notes exceeding max length`() = runTest {
        val tooLongNotes = "A".repeat(Country.MAX_NOTES_LENGTH + 1)

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                useCase(countryCode, tooLongNotes)
            }
        }

        coVerify(exactly = 0) { repository.updateNotes(any(), any()) }
    }

    @Test
    fun `invoke should propagate repository exception`() = runTest {
        coEvery { repository.updateNotes(any(), any()) } throws RuntimeException("Database error")

        var exception: Throwable? = null
        try {
            useCase(countryCode, "New notes")
        } catch (e: RuntimeException) {
            exception = e
        }

        assertNotNull(exception)
        assertEquals("Database error", exception!!.message)
    }
}
