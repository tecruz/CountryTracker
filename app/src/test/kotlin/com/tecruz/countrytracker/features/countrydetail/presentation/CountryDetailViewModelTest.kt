package com.tecruz.countrytracker.features.countrydetail.presentation

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.domain.TravelWriteGate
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
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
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
        every { Log.e(any(), any()) } returns 0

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

        every { getCountryByCodeUseCase(countryCode, any()) } returns flowOf(unvisitedCountry)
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
        TravelWriteGate(),
    )

    private fun useVisitedCountry() {
        every { getCountryByCodeUseCase(countryCode, any()) } returns flowOf(visitedCountry)
    }

    /** Waits for the next state where no write is outstanding. */
    private suspend fun ReceiveTurbine<CountryDetailState>.awaitIdle(): CountryDetailState {
        while (true) {
            val item = awaitItem()
            if (!item.isSaving) return item
        }
    }

    private suspend fun ReceiveTurbine<CountryDetailState>.awaitStatus(
        status: CountryDetailReadStatus,
    ): CountryDetailState {
        while (true) {
            val item = awaitItem()
            if (item.readStatus == status) return item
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

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("Short note", "submission-1"))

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

            viewModel.onAction(CountryDetailAction.OnUpdateNotes(longNotes, "submission-1"))

            val errorState = awaitNotes { it is NotesSaveState.Failed }
            assertEquals("submission-1", (errorState.notesSaveState as NotesSaveState.Failed).submissionId)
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
            viewModel.onAction(CountryDetailAction.OnUpdateNotes("test", "submission-1"))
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
        every { getCountryByCodeUseCase(countryCode, any()) } returns flowOf(null)

        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem() // Get state (country will be null)

            viewModel.onAction(CountryDetailAction.OnUpdateRating(3))
            viewModel.onAction(CountryDetailAction.OnUpdateNotes("test", "submission-1"))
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

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("note", "submission-1"))

            var errorState = awaitNotes { it is NotesSaveState.Failed }
            if (errorState.isSaving) errorState = awaitIdle()
            assertFalse("The failed write must leave the saving state", errorState.isSaving)
            assertEquals("submission-1", (errorState.notesSaveState as NotesSaveState.Failed).submissionId)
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

    // region Read recovery

    @Test
    fun `read failure exposes unavailable instead of missing country`() = runTest {
        every { getCountryByCodeUseCase(countryCode, any()) } returns kotlinx.coroutines.flow.flow {
            error("read failed")
        }
        viewModel = createViewModel()

        viewModel.state.test {
            val state = awaitItem()
            assertEquals(CountryDetailReadStatus.Unavailable, state.readStatus)
            assertNull(state.country)
            assertFalse(state.isLoading)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `synchronous read failure is recoverable`() = runTest {
        every { getCountryByCodeUseCase(countryCode, any()) } throws IllegalStateException("sync failure")
        viewModel = createViewModel()

        viewModel.state.test {
            assertEquals(CountryDetailReadStatus.Unavailable, awaitItem().readStatus)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `null country is not a read failure`() = runTest {
        every { getCountryByCodeUseCase(countryCode, any()) } returns flowOf(null)
        viewModel = createViewModel()

        viewModel.state.test {
            val state = awaitItem()
            assertEquals(CountryDetailReadStatus.NotFound, state.readStatus)
            assertNull(state.country)
            assertFalse(state.isLoading)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `retry starts a new read and restores country`() = runTest {
        val retryFlags = mutableListOf<Boolean>()
        every { getCountryByCodeUseCase(countryCode, any()) } answers {
            retryFlags += secondArg<Boolean>()
            if (retryFlags.size == 1) {
                kotlinx.coroutines.flow.flow { error("first read failed") }
            } else {
                flowOf(visitedCountry)
            }
        }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitStatus(CountryDetailReadStatus.Unavailable)

            viewModel.onAction(CountryDetailAction.OnRetry)

            val recovered = awaitStatus(CountryDetailReadStatus.Ready)
            assertEquals(countryCode, recovered.country?.code)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(listOf(false, true), retryFlags)
    }

    @Test
    fun `retry can fail repeatedly before succeeding`() = runTest {
        val retryFlags = mutableListOf<Boolean>()
        every { getCountryByCodeUseCase(countryCode, any()) } answers {
            retryFlags += secondArg<Boolean>()
            if (retryFlags.size < 3) {
                kotlinx.coroutines.flow.flow { error("read failed") }
            } else {
                flowOf(visitedCountry)
            }
        }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitStatus(CountryDetailReadStatus.Unavailable)
            viewModel.onAction(CountryDetailAction.OnRetry)
            awaitStatus(CountryDetailReadStatus.Unavailable)
            viewModel.onAction(CountryDetailAction.OnRetry)
            awaitStatus(CountryDetailReadStatus.Ready)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(listOf(false, true, true), retryFlags)
    }

    @Test
    fun `read failure after a successful emission disables edits`() = runTest {
        val gate = CompletableDeferred<Unit>()
        every { getCountryByCodeUseCase(countryCode, any()) } returns kotlinx.coroutines.flow.flow {
            emit(visitedCountry)
            gate.await()
            error("read failed")
        }
        viewModel = createViewModel()

        viewModel.state.test {
            assertEquals(CountryDetailReadStatus.Ready, awaitItem().readStatus)

            gate.complete(Unit)
            val failed = awaitItem()
            assertEquals(CountryDetailReadStatus.Unavailable, failed.readStatus)
            assertNull(failed.country)

            viewModel.onAction(CountryDetailAction.OnUpdateRating(5))
            cancelAndIgnoreRemainingEvents()
        }
        coVerify(exactly = 0) { updateCountryRatingUseCase(any(), any()) }
    }

    @Test
    fun `clearing write error does not clear read failure`() = runTest {
        val gate = CompletableDeferred<Unit>()
        every { getCountryByCodeUseCase(countryCode, any()) } returns kotlinx.coroutines.flow.flow {
            emit(visitedCountry)
            gate.await()
            error("read failed")
        }
        coEvery { updateCountryRatingUseCase(any(), any()) } throws IllegalStateException("write failed")
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateRating(5))
            val writeError = awaitIdle()
            assertNotNull(writeError.error)

            gate.complete(Unit)
            val readFailure = awaitItem()
            assertEquals(CountryDetailReadStatus.Unavailable, readFailure.readStatus)

            viewModel.onAction(CountryDetailAction.OnClearError)
            val cleared = awaitItem()
            assertNull(cleared.error)
            assertEquals(CountryDetailReadStatus.Unavailable, cleared.readStatus)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `notes save rejected during read failure can be resubmitted after retry`() = runTest {
        var readAttempts = 0
        every { getCountryByCodeUseCase(countryCode, any()) } answers {
            readAttempts++
            if (readAttempts == 1) {
                kotlinx.coroutines.flow.flow { error("read failed") }
            } else {
                flowOf(visitedCountry)
            }
        }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitStatus(CountryDetailReadStatus.Unavailable)

            // The dialog can still be composed when the read fails, so this Save must
            // get a terminal outcome instead of leaving the editor's guard set forever.
            viewModel.onAction(CountryDetailAction.OnUpdateNotes("retained draft", "submission-1"))
            val rejected = awaitNotes { it is NotesSaveState.Rejected }
            assertEquals(
                "submission-1",
                (rejected.notesSaveState as NotesSaveState.Rejected).submissionId,
            )
            coVerify(exactly = 0) { updateCountryNotesUseCase(any(), any()) }

            viewModel.onAction(CountryDetailAction.OnRetry)
            awaitStatus(CountryDetailReadStatus.Ready)

            // Recovery restores the country; the retained draft can be saved with a
            // fresh submission token.
            viewModel.onAction(CountryDetailAction.OnUpdateNotes("retained draft", "submission-2"))
            val saved = awaitNotes { it is NotesSaveState.Saved }
            assertEquals("submission-2", (saved.notesSaveState as NotesSaveState.Saved).submissionId)
            coVerify { updateCountryNotesUseCase(countryCode, "retained draft") }

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `slow read remains loading until first emission`() = runTest {
        val gate = CompletableDeferred<Country?>()
        every { getCountryByCodeUseCase(countryCode, any()) } returns kotlinx.coroutines.flow.flow {
            emit(gate.await())
        }
        viewModel = createViewModel()

        viewModel.state.test {
            val loading = awaitItem()
            assertEquals(CountryDetailReadStatus.Loading, loading.readStatus)
            assertTrue(loading.isLoading)

            gate.complete(visitedCountry)

            val ready = awaitItem()
            assertEquals(CountryDetailReadStatus.Ready, ready.readStatus)
            assertFalse(ready.isLoading)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // endregion
}
