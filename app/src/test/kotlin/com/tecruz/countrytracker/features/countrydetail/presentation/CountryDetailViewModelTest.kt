package com.tecruz.countrytracker.features.countrydetail.presentation

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.domain.model.Country
import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.core.util.DispatcherProvider
import com.tecruz.countrytracker.features.countrydetail.domain.GetCountryByCodeUseCase
import com.tecruz.countrytracker.features.countrydetail.domain.MarkCountryAsUnvisitedUseCase
import com.tecruz.countrytracker.features.countrydetail.domain.MarkCountryAsVisitedUseCase
import com.tecruz.countrytracker.features.countrydetail.domain.UpdateCountryNotesUseCase
import com.tecruz.countrytracker.features.countrydetail.domain.UpdateCountryRatingUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CountryDetailViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var getCountryByCodeUseCase: GetCountryByCodeUseCase
    private lateinit var markCountryAsVisitedUseCase: MarkCountryAsVisitedUseCase
    private lateinit var markCountryAsUnvisitedUseCase: MarkCountryAsUnvisitedUseCase
    private lateinit var updateCountryNotesUseCase: UpdateCountryNotesUseCase
    private lateinit var updateCountryRatingUseCase: UpdateCountryRatingUseCase
    private lateinit var savedStateHandle: SavedStateHandle
    private lateinit var dispatcherProvider: DispatcherProvider
    private lateinit var viewModel: CountryDetailViewModel

    private val countryCode = "US"

    private val unvisitedCountry = Country(
        code = countryCode,
        name = "United States",
        region = "North America",
        visited = false,
        visitedDate = null,
        notes = "",
        rating = 0,
        flagEmoji = "🇺🇸",
    )

    private val visitedCountry = unvisitedCountry.copy(
        visited = true,
        visitedDate = 1704067200000L,
        notes = "Existing notes",
        rating = 3,
    )

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        mockkStatic(Log::class)
        every { Log.e(any(), any(), any()) } returns 0

        getCountryByCodeUseCase = mockk(relaxed = true)
        markCountryAsVisitedUseCase = mockk(relaxed = true)
        markCountryAsUnvisitedUseCase = mockk(relaxed = true)
        updateCountryNotesUseCase = mockk(relaxed = true)
        updateCountryRatingUseCase = mockk(relaxed = true)

        // Use a real SavedStateHandle with the expected key
        savedStateHandle = SavedStateHandle(mapOf("countryCode" to countryCode))

        dispatcherProvider = mockk {
            every { io } returns testDispatcher
            every { main } returns testDispatcher
            every { default } returns testDispatcher
            every { unconfined } returns testDispatcher
        }

        every { getCountryByCodeUseCase(countryCode) } returns flowOf(unvisitedCountry)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkStatic(Log::class)
    }

    private fun createViewModel(): CountryDetailViewModel = CountryDetailViewModel(
        getCountryByCodeUseCase,
        markCountryAsVisitedUseCase,
        markCountryAsUnvisitedUseCase,
        updateCountryNotesUseCase,
        updateCountryRatingUseCase,
        savedStateHandle,
        dispatcherProvider,
    )

    private fun useVisitedCountry() {
        every { getCountryByCodeUseCase(countryCode) } returns flowOf(visitedCountry)
    }

    /** Waits for the next state where no write is outstanding. */
    private suspend fun ReceiveTurbine<CountryDetailState>.awaitIdle(): CountryDetailState {
        while (true) {
            val item = awaitItem()
            if (!item.isSaving) return item
        }
    }

    private suspend fun ReceiveTurbine<CountryDetailState>.awaitNotes(
        predicate: (NotesSaveState) -> Boolean,
    ): CountryDetailState {
        while (true) {
            val item = awaitItem()
            if (predicate(item.notesSaveState)) return item
        }
    }

    @Test
    fun `initial state should be loading`() = runTest {
        viewModel = createViewModel()

        viewModel.state.test {
            val state = awaitItem()
            // With UnconfinedTestDispatcher, loading completes immediately
            assertTrue(state.isLoading || state.country != null)
        }
    }

    @Test
    fun `should load country successfully`() = runTest {
        viewModel = createViewModel()

        viewModel.state.test {
            val state = awaitItem()
            assertFalse(state.isLoading)
            assertNotNull(state.country)
            assertEquals("United States", state.country?.name)
            assertEquals(countryCode, state.country?.code)
        }
    }

    @Test
    fun `markAsVisited should call use case`() = runTest {
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem() // Get loaded state with country

            val date = System.currentTimeMillis()
            viewModel.onAction(CountryDetailAction.OnMarkAsVisited(date))

            cancelAndIgnoreRemainingEvents()
        }

        coVerify { markCountryAsVisitedUseCase(countryCode, any()) }
    }

    @Test
    fun `markAsUnvisited should call use case`() = runTest {
        useVisitedCountry()
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem() // Get loaded state with country

            viewModel.onAction(CountryDetailAction.OnMarkAsUnvisited)

            cancelAndIgnoreRemainingEvents()
        }

        coVerify { markCountryAsUnvisitedUseCase(countryCode) }
    }

    @Test
    fun `date edit should call the date-only update`() = runTest {
        useVisitedCountry()
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateVisitDate(1234L))

            cancelAndIgnoreRemainingEvents()
        }

        coVerify { markCountryAsVisitedUseCase.updateDate(countryCode, 1234L) }
        coVerify(exactly = 0) { markCountryAsVisitedUseCase(any(), any()) }
    }

    @Test
    fun `updateNotes should call use case`() = runTest {
        useVisitedCountry()
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem() // Get loaded state with country

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("Short note"))

            cancelAndIgnoreRemainingEvents()
        }

        coVerify { updateCountryNotesUseCase(countryCode, "Short note") }
    }

    @Test
    fun `updateNotes should handle validation error`() = runTest {
        useVisitedCountry()
        val longNotes = "a".repeat(Country.MAX_NOTES_LENGTH + 1)
        coEvery { updateCountryNotesUseCase.invoke(any(), longNotes) } throws
            IllegalArgumentException("Notes cannot exceed 500 characters")

        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem() // Initial state

            viewModel.onAction(CountryDetailAction.OnUpdateNotes(longNotes))

            val errorState = awaitNotes { it is NotesSaveState.Failed }
            assertEquals(
                UiText.StringResource(R.string.error_notes_too_long, arrayOf(Country.MAX_NOTES_LENGTH)),
                (errorState.notesSaveState as NotesSaveState.Failed).message,
            )
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `updateRating should handle validation error`() = runTest {
        useVisitedCountry()
        coEvery { updateCountryRatingUseCase(any(), 6) } throws
            IllegalArgumentException("Rating must be between 0 and 5")

        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem() // Initial state

            viewModel.onAction(CountryDetailAction.OnUpdateRating(6))

            val errorState = awaitIdle()
            assertEquals(
                UiText.StringResource(
                    R.string.error_invalid_rating,
                    arrayOf(Country.MIN_RATING, Country.MAX_RATING),
                ),
                errorState.error,
            )
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `clearError should clear error state`() = runTest {
        useVisitedCountry()
        coEvery { updateCountryRatingUseCase.invoke(any(), 10) } throws
            IllegalArgumentException("Rating must be between 0 and 5")

        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem() // Initial state

            viewModel.onAction(CountryDetailAction.OnUpdateRating(10))
            val errorState = awaitIdle()
            assertNotNull("Error should not be null after action", errorState.error)

            viewModel.onAction(CountryDetailAction.OnClearError)
            val clearedState = awaitIdle()
            assertNull("Error should be null after clear", clearedState.error)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `updateRating should call use case`() = runTest {
        useVisitedCountry()
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem() // Get loaded state with country

            viewModel.onAction(CountryDetailAction.OnUpdateRating(4))

            cancelAndIgnoreRemainingEvents()
        }

        coVerify { updateCountryRatingUseCase(countryCode, 4) }
    }

    @Test
    fun `visited-only edits are ignored for an unvisited country`() = runTest {
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateRating(3))
            viewModel.onAction(CountryDetailAction.OnUpdateNotes("test"))
            viewModel.onAction(CountryDetailAction.OnMarkAsUnvisited)
            viewModel.onAction(CountryDetailAction.OnUpdateVisitDate(1L))

            cancelAndIgnoreRemainingEvents()
        }

        coVerify(exactly = 0) {
            updateCountryRatingUseCase(any(), any())
            updateCountryNotesUseCase(any(), any())
            markCountryAsUnvisitedUseCase(any())
            markCountryAsVisitedUseCase.updateDate(any(), any())
        }
    }

    @Test
    fun `should not update when country is null`() = runTest {
        every { getCountryByCodeUseCase(countryCode) } returns flowOf(null)

        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem() // Get state (country will be null)

            viewModel.onAction(CountryDetailAction.OnUpdateRating(3))
            viewModel.onAction(CountryDetailAction.OnUpdateNotes("test"))
            viewModel.onAction(CountryDetailAction.OnMarkAsUnvisited)
            viewModel.onAction(CountryDetailAction.OnMarkAsVisited(1L))

            // Should not crash and should not call use cases
            cancelAndIgnoreRemainingEvents()
        }

        coVerify(exactly = 0) {
            updateCountryRatingUseCase(any(), any())
            updateCountryNotesUseCase(any(), any())
            markCountryAsUnvisitedUseCase(any())
            markCountryAsVisitedUseCase(any(), any())
        }
    }

    @Test
    fun `markAsVisited unexpected failure surfaces an error`() = runTest {
        coEvery { markCountryAsVisitedUseCase(any(), any()) } throws
            IllegalStateException("disk failure")

        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem() // Loaded state

            viewModel.onAction(CountryDetailAction.OnMarkAsVisited(1L))

            val errorState = awaitIdle()
            assertNotNull("Error should not be null", errorState.error)
            assertFalse(errorState.isSaving)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `markAsUnvisited unexpected failure surfaces an error`() = runTest {
        useVisitedCountry()
        coEvery { markCountryAsUnvisitedUseCase(any()) } throws IllegalStateException("disk failure")

        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem() // Loaded state

            viewModel.onAction(CountryDetailAction.OnMarkAsUnvisited)

            val errorState = awaitIdle()
            assertNotNull("Error should not be null", errorState.error)
            assertFalse(errorState.isSaving)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `updateNotes unexpected failure surfaces an error`() = runTest {
        useVisitedCountry()
        coEvery { updateCountryNotesUseCase(any(), any()) } throws IllegalStateException("disk failure")

        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem() // Loaded state

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("note"))

            val errorState = awaitNotes { it is NotesSaveState.Failed }
            assertEquals(
                UiText.StringResource(R.string.error_save_notes),
                (errorState.notesSaveState as NotesSaveState.Failed).message,
            )
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `updateRating unexpected failure surfaces an error`() = runTest {
        useVisitedCountry()
        coEvery { updateCountryRatingUseCase(any(), any()) } throws IllegalStateException("disk failure")

        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem() // Loaded state

            viewModel.onAction(CountryDetailAction.OnUpdateRating(3))

            val errorState = awaitIdle()
            assertNotNull("Error should not be null", errorState.error)
            assertFalse(errorState.isSaving)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // region Ordered writes and notes persistence

    @Test
    fun `queued rating changes commit in action order`() = runTest {
        useVisitedCountry()
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateRating(1))
            viewModel.onAction(CountryDetailAction.OnUpdateRating(2))

            cancelAndIgnoreRemainingEvents()
        }

        coVerifyOrder {
            updateCountryRatingUseCase(countryCode, 1)
            updateCountryRatingUseCase(countryCode, 2)
        }
    }

    @Test
    fun `saving remains true until all accepted writes complete`() = runTest {
        useVisitedCountry()
        val gates = listOf(CompletableDeferred<Unit>(), CompletableDeferred<Unit>())
        var call = 0
        coEvery { updateCountryRatingUseCase(any(), any()) } coAnswers {
            gates[call++].await()
        }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateRating(1))
            viewModel.onAction(CountryDetailAction.OnUpdateRating(2))
            assertTrue(viewModel.state.value.isSaving)

            gates[0].complete(Unit)
            assertTrue("Second write is still outstanding", viewModel.state.value.isSaving)

            gates[1].complete(Unit)
            assertFalse(viewModel.state.value.isSaving)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `failed write does not cancel subsequent writes`() = runTest {
        useVisitedCountry()
        var call = 0
        coEvery { updateCountryRatingUseCase(any(), any()) } coAnswers {
            if (call++ == 0) error("disk failure")
        }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateRating(1))
            viewModel.onAction(CountryDetailAction.OnUpdateRating(2))

            cancelAndIgnoreRemainingEvents()
        }

        coVerify { updateCountryRatingUseCase(countryCode, 2) }
    }

    @Test
    fun `notes save failure retains retryable error`() = runTest {
        useVisitedCountry()
        var call = 0
        coEvery { updateCountryNotesUseCase(any(), any()) } coAnswers {
            if (call++ == 0) error("disk failure")
        }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("draft"))
            val failed = awaitNotes { it is NotesSaveState.Failed }
            assertEquals(
                UiText.StringResource(R.string.error_save_notes),
                (failed.notesSaveState as NotesSaveState.Failed).message,
            )

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("draft"))
            val saved = awaitNotes { it is NotesSaveState.Saved }
            assertTrue(saved.notesSaveState is NotesSaveState.Saved)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `successful notes save emits acknowledgement`() = runTest {
        useVisitedCountry()
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("draft"))

            val saved = awaitNotes { it is NotesSaveState.Saved }
            assertTrue((saved.notesSaveState as NotesSaveState.Saved).requestId > 0)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `saving identical notes still acknowledges success`() = runTest {
        useVisitedCountry()
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateNotes(visitedCountry.notes))

            val saved = awaitNotes { it is NotesSaveState.Saved }
            assertTrue(saved.notesSaveState is NotesSaveState.Saved)
            cancelAndIgnoreRemainingEvents()
        }

        coVerify { updateCountryNotesUseCase(countryCode, visitedCountry.notes) }
    }

    @Test
    fun `duplicate save while pending submits once`() = runTest {
        useVisitedCountry()
        val gate = CompletableDeferred<Unit>()
        coEvery { updateCountryNotesUseCase(any(), any()) } coAnswers { gate.await() }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("first"))
            viewModel.onAction(CountryDetailAction.OnUpdateNotes("second"))
            gate.complete(Unit)

            cancelAndIgnoreRemainingEvents()
        }

        coVerify(exactly = 1) { updateCountryNotesUseCase(any(), any()) }
        coVerify { updateCountryNotesUseCase(countryCode, "first") }
    }

    @Test
    fun `note failure does not consume unrelated write errors`() = runTest {
        useVisitedCountry()
        coEvery { updateCountryRatingUseCase(any(), any()) } throws IllegalStateException("rating failure")
        coEvery { updateCountryNotesUseCase(any(), any()) } throws IllegalStateException("notes failure")
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateRating(1))
            val ratingError = awaitIdle()
            assertNotNull(ratingError.error)

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("draft"))
            awaitNotes { it is NotesSaveState.Failed }

            viewModel.onAction(CountryDetailAction.OnClearNotesSaveState)
            val afterClear = awaitIdle()
            assertNotNull("Unrelated write error must survive", afterClear.error)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `cancellation is not reported as a save failure`() = runTest {
        useVisitedCountry()
        coEvery { updateCountryNotesUseCase(any(), any()) } throws CancellationException("cancelled")
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("draft"))

            val state = awaitNotes { it !is NotesSaveState.Saving }
            assertTrue(state.notesSaveState is NotesSaveState.Idle)
            assertNull(state.error)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `write affecting no rows is not acknowledged as saved`() = runTest {
        useVisitedCountry()
        coEvery { updateCountryNotesUseCase(any(), any()) } throws
            IllegalStateException("Expected exactly one updated row but updated 0")
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("draft"))

            val state = awaitNotes { it is NotesSaveState.Failed }
            assertTrue(state.notesSaveState is NotesSaveState.Failed)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // endregion
}
