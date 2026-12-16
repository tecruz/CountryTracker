package com.tecruz.countrytracker.features.countrydetail.presentation

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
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
import io.mockk.slot
import io.mockk.unmockkStatic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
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

/**
 * Ordered-write and notes-acknowledgement coverage for [CountryDetailViewModel].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CountryDetailWriteQueueTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var getCountryByCodeUseCase: GetCountryByCodeUseCase
    private lateinit var markCountryAsVisitedUseCase: MarkCountryAsVisitedUseCase
    private lateinit var markCountryAsUnvisitedUseCase: MarkCountryAsUnvisitedUseCase
    private lateinit var updateCountryNotesUseCase: UpdateCountryNotesUseCase
    private lateinit var updateCountryRatingUseCase: UpdateCountryRatingUseCase
    private lateinit var savedStateHandle: SavedStateHandle
    private lateinit var dispatcherProvider: DispatcherProvider
    private lateinit var travelWriteGate: TravelWriteGate
    private lateinit var viewModel: CountryDetailViewModel

    private val countryCode = "US"

    private val visitedCountry = Country(
        code = countryCode,
        name = "United States",
        region = "North America",
        visited = true,
        visitedDate = 1704067200000L,
        notes = "Existing notes",
        rating = 3,
        flagEmoji = "🇺🇸",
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
        savedStateHandle = SavedStateHandle(mapOf("countryCode" to countryCode))
        travelWriteGate = TravelWriteGate()
        dispatcherProvider = mockk {
            every { io } returns testDispatcher
            every { main } returns testDispatcher
            every { default } returns testDispatcher
            every { unconfined } returns testDispatcher
        }

        every { getCountryByCodeUseCase(countryCode, any()) } returns flowOf(visitedCountry)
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
        travelWriteGate,
    )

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
    fun `queued rating changes commit in action order`() = runTest {
        val started = mutableListOf<Int>()
        val completed = mutableListOf<Int>()
        val firstGate = CompletableDeferred<Unit>()
        coEvery { updateCountryRatingUseCase(any(), any()) } coAnswers {
            val rating = secondArg<Int>()
            started += rating
            if (rating == 1) firstGate.await()
            completed += rating
        }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateRating(1))
            viewModel.onAction(CountryDetailAction.OnUpdateRating(2))

            assertEquals("Second write must not start before the first completes", listOf(1), started)
            firstGate.complete(Unit)

            assertEquals(listOf(1, 2), started)
            assertEquals(listOf(1, 2), completed)
            cancelAndIgnoreRemainingEvents()
        }

        assertEquals("Final committed rating", 2, completed.last())
    }

    @Test
    fun `saving remains true until all accepted writes complete`() = runTest {
        val gates = listOf(CompletableDeferred<Unit>(), CompletableDeferred<Unit>())
        val started = mutableListOf<Int>()
        var call = 0
        coEvery { updateCountryRatingUseCase(any(), any()) } coAnswers {
            started += secondArg<Int>()
            gates[call++].await()
        }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateRating(1))
            viewModel.onAction(CountryDetailAction.OnUpdateRating(2))
            assertTrue(viewModel.state.value.isSaving)
            assertEquals("Second write must not start before the first gate", listOf(1), started)

            gates[0].complete(Unit)
            assertEquals(listOf(1, 2), started)
            assertTrue("Second write is still outstanding", viewModel.state.value.isSaving)

            gates[1].complete(Unit)
            assertFalse(viewModel.state.value.isSaving)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `failed write does not cancel subsequent writes`() = runTest {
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
        var call = 0
        coEvery { updateCountryNotesUseCase(any(), any()) } coAnswers {
            if (call++ == 0) error("disk failure")
        }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("draft", "submission-1"))
            val failed = awaitNotes { it is NotesSaveState.Failed }
            assertEquals("submission-1", (failed.notesSaveState as NotesSaveState.Failed).submissionId)
            assertEquals(
                UiText.StringResource(R.string.error_save_notes),
                (failed.notesSaveState as NotesSaveState.Failed).message,
            )

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("draft", "submission-2"))
            val saved = awaitNotes { it is NotesSaveState.Saved }
            assertEquals(
                "submission-2",
                (saved.notesSaveState as NotesSaveState.Saved).submissionId,
            )

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `successful notes save emits acknowledgement`() = runTest {
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("draft", "submission-1"))

            val saved = awaitNotes { it is NotesSaveState.Saved }
            assertEquals(
                "submission-1",
                (saved.notesSaveState as NotesSaveState.Saved).submissionId,
            )
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `saving identical notes still acknowledges success`() = runTest {
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateNotes(visitedCountry.notes, "submission-1"))

            val saved = awaitNotes { it is NotesSaveState.Saved }
            assertTrue(saved.notesSaveState is NotesSaveState.Saved)
            cancelAndIgnoreRemainingEvents()
        }

        coVerify { updateCountryNotesUseCase(countryCode, visitedCountry.notes) }
    }

    @Test
    fun `duplicate save while pending submits once and preserves the active save`() = runTest {
        val gate = CompletableDeferred<Unit>()
        coEvery { updateCountryNotesUseCase(any(), any()) } coAnswers { gate.await() }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("first", "submission-1"))
            viewModel.onAction(CountryDetailAction.OnUpdateNotes("second", "submission-2"))

            // The duplicate is not persisted and must not replace the active save:
            // Rejected(submission-2) would re-enable the dialog while submission-1 is
            // still being written.
            assertEquals(NotesSaveState.Saving, viewModel.state.value.notesSaveState)
            assertEquals("submission-1", viewModel.state.value.activeNotesSubmissionId)

            gate.complete(Unit)
            val saved = awaitNotes { it is NotesSaveState.Saved }
            assertEquals("submission-1", (saved.notesSaveState as NotesSaveState.Saved).submissionId)
            assertNull(saved.activeNotesSubmissionId)

            cancelAndIgnoreRemainingEvents()
        }

        coVerify(exactly = 1) { updateCountryNotesUseCase(any(), any()) }
        coVerify { updateCountryNotesUseCase(countryCode, "first") }
    }

    @Test
    fun `replayed submission token while pending is idempotent`() = runTest {
        val gate = CompletableDeferred<Unit>()
        coEvery { updateCountryNotesUseCase(any(), any()) } coAnswers { gate.await() }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("first", "submission-1"))
            viewModel.onAction(CountryDetailAction.OnUpdateNotes("edited again", "submission-1"))

            // Emitting Rejected(submission-1) would clear the screen's pending token
            // and make the later Saved(submission-1) acknowledgement be ignored.
            assertEquals(NotesSaveState.Saving, viewModel.state.value.notesSaveState)
            assertEquals("submission-1", viewModel.state.value.activeNotesSubmissionId)

            gate.complete(Unit)
            val saved = awaitNotes { it is NotesSaveState.Saved }
            assertEquals("submission-1", (saved.notesSaveState as NotesSaveState.Saved).submissionId)

            cancelAndIgnoreRemainingEvents()
        }

        coVerify(exactly = 1) { updateCountryNotesUseCase(any(), any()) }
        coVerify { updateCountryNotesUseCase(countryCode, "first") }
    }

    @Test
    fun `clearing the notes outcome keeps the active submission`() = runTest {
        val gate = CompletableDeferred<Unit>()
        coEvery { updateCountryNotesUseCase(any(), any()) } coAnswers { gate.await() }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("first", "submission-1"))
            viewModel.onAction(CountryDetailAction.OnClearNotesSaveState)

            assertEquals(NotesSaveState.Idle, viewModel.state.value.notesSaveState)
            assertEquals("submission-1", viewModel.state.value.activeNotesSubmissionId)

            gate.complete(Unit)
            val saved = awaitNotes { it is NotesSaveState.Saved }
            assertEquals("submission-1", (saved.notesSaveState as NotesSaveState.Saved).submissionId)
            assertNull(saved.activeNotesSubmissionId)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `note failure does not consume unrelated write errors`() = runTest {
        coEvery { updateCountryRatingUseCase(any(), any()) } throws IllegalStateException("rating failure")
        coEvery { updateCountryNotesUseCase(any(), any()) } throws IllegalStateException("notes failure")
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateRating(1))
            val ratingError = awaitIdle()
            assertNotNull(ratingError.error)

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("draft", "submission-1"))
            awaitNotes { it is NotesSaveState.Failed }

            viewModel.onAction(CountryDetailAction.OnClearNotesSaveState)
            val afterClear = awaitIdle()
            assertNotNull("Unrelated write error must survive", afterClear.error)

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `cancelled write is not a save failure and does not stop later writes`() = runTest {
        var call = 0
        coEvery { updateCountryNotesUseCase(any(), any()) } coAnswers {
            if (call++ == 0) throw CancellationException("cancelled")
        }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("first", "submission-1"))

            val cancelled = awaitNotes { it is NotesSaveState.Cancelled }
            assertEquals(
                "submission-1",
                (cancelled.notesSaveState as NotesSaveState.Cancelled).submissionId,
            )
            assertNull(cancelled.error)

            // The consumer must still process requests after an independently cancelled write.
            viewModel.onAction(CountryDetailAction.OnUpdateNotes("second", "submission-2"))
            val saved = awaitNotes { it is NotesSaveState.Saved }
            assertEquals(
                "submission-2",
                (saved.notesSaveState as NotesSaveState.Saved).submissionId,
            )
            coVerify { updateCountryNotesUseCase(countryCode, "second") }

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `notes save rejected after the visit is removed identifies the submission`() = runTest {
        val countryFlow = MutableStateFlow<Country?>(visitedCountry)
        every { getCountryByCodeUseCase(countryCode, any()) } returns countryFlow
        val gate = CompletableDeferred<Unit>()
        coEvery { updateCountryRatingUseCase(any(), any()) } coAnswers { gate.await() }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            // Occupy the FIFO consumer so the notes request is still queued when
            // the visit disappears; the request must then be rejected, not left pending.
            viewModel.onAction(CountryDetailAction.OnUpdateRating(1))
            viewModel.onAction(CountryDetailAction.OnUpdateNotes("draft", "submission-1"))
            countryFlow.value = visitedCountry.copy(visited = false, visitedDate = null)
            gate.complete(Unit)

            val rejected = awaitNotes { it is NotesSaveState.Rejected }
            assertEquals(
                "submission-1",
                (rejected.notesSaveState as NotesSaveState.Rejected).submissionId,
            )
            coVerify(exactly = 0) { updateCountryNotesUseCase(any(), any()) }

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `write affecting no rows is not acknowledged as saved`() = runTest {
        coEvery { updateCountryNotesUseCase(any(), any()) } throws
            IllegalStateException("Expected exactly one updated row but updated 0")
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateNotes("draft", "submission-1"))

            val state = awaitNotes { it is NotesSaveState.Failed }
            assertTrue(state.notesSaveState is NotesSaveState.Failed)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `write failure log names the operation without the notes draft`() = runTest {
        val logged = slot<String>()
        every { Log.e(any(), capture(logged)) } returns 0
        coEvery { updateCountryNotesUseCase(any(), any()) } throws IllegalStateException("disk failure")
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()
            viewModel.onAction(CountryDetailAction.OnUpdateNotes("private draft", "submission-1"))
            awaitNotes { it is NotesSaveState.Failed }
            cancelAndIgnoreRemainingEvents()
        }

        assertTrue(logged.captured.contains("UpdateNotes"))
        assertFalse(logged.captured.contains("private draft"))
    }

    @Test
    fun `write failure log does not expose rating or visit date`() = runTest {
        val messages = mutableListOf<String>()
        every { Log.e(any(), any()) } answers {
            messages += secondArg<String>()
            0
        }
        coEvery { updateCountryRatingUseCase(any(), any()) } throws IllegalStateException("disk failure")
        coEvery { markCountryAsVisitedUseCase.updateDate(any(), any()) } throws
            IllegalStateException("disk failure")
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()
            viewModel.onAction(CountryDetailAction.OnUpdateRating(4))
            awaitIdle()
            viewModel.onAction(CountryDetailAction.OnUpdateVisitDate(1704067200123L))
            awaitIdle()
            cancelAndIgnoreRemainingEvents()
        }

        assertEquals(
            listOf(
                "Write failed: UpdateRating (IllegalStateException)",
                "Write failed: UpdateVisitDate (IllegalStateException)",
            ),
            messages,
        )
    }

    @Test
    fun `buffered requests hold one queue lease until drained`() = runTest {
        val gate = CompletableDeferred<Unit>()
        coEvery { updateCountryRatingUseCase(any(), any()) } coAnswers { gate.await() }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()
            viewModel.onAction(CountryDetailAction.OnUpdateRating(1))
            viewModel.onAction(CountryDetailAction.OnUpdateRating(2))

            assertTrue(travelWriteGate.hasActiveEditingQueues)
            assertNull("Editing queue must block import", travelWriteGate.tryAcquireImport())

            gate.complete(Unit)
            awaitIdle()

            assertFalse(travelWriteGate.hasActiveEditingQueues)
            val importLease = travelWriteGate.tryAcquireImport()
            assertNotNull("Drained queue must release its lease", importLease)
            importLease!!.release()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `import-busy notes save fails with matching terminal state and keeps no active submission`() = runTest {
        val importLease = travelWriteGate.tryAcquireImport()!!
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()
            viewModel.onAction(CountryDetailAction.OnUpdateNotes("private draft", "submission-1"))

            val failed = awaitNotes { it is NotesSaveState.Failed }
            val saveState = failed.notesSaveState as NotesSaveState.Failed
            assertEquals("submission-1", saveState.submissionId)
            assertEquals(UiText.StringResource(R.string.transfer_import_busy), saveState.message)
            assertNull("Import-busy rejection must not establish an active submission", failed.activeNotesSubmissionId)
            assertFalse(failed.isSaving)
            cancelAndIgnoreRemainingEvents()
        }
        coVerify(exactly = 0) { updateCountryNotesUseCase(any(), any()) }

        importLease.release()
        viewModel.state.test {
            awaitItem()
            viewModel.onAction(CountryDetailAction.OnUpdateNotes("private draft", "submission-2"))
            val saved = awaitNotes { it is NotesSaveState.Saved }
            assertEquals("submission-2", (saved.notesSaveState as NotesSaveState.Saved).submissionId)
            assertNull(saved.activeNotesSubmissionId)
            cancelAndIgnoreRemainingEvents()
        }
        coVerify { updateCountryNotesUseCase(countryCode, "private draft") }
    }

    @Test
    fun `other edits during exclusive import report the existing error channel`() = runTest {
        val importLease = travelWriteGate.tryAcquireImport()!!
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()
            viewModel.onAction(CountryDetailAction.OnUpdateRating(3))

            val error = awaitIdle()
            assertEquals(UiText.StringResource(R.string.transfer_import_busy), error.error)
            assertFalse(error.isSaving)
            cancelAndIgnoreRemainingEvents()
        }
        coVerify(exactly = 0) { updateCountryRatingUseCase(any(), any()) }
        importLease.release()
    }

    @Test
    fun `consumer cancellation with buffered requests releases the queue lease`() = runTest {
        val gate = CompletableDeferred<Unit>()
        coEvery { updateCountryRatingUseCase(any(), any()) } coAnswers { gate.await() }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()
            viewModel.onAction(CountryDetailAction.OnUpdateRating(1))
            viewModel.onAction(CountryDetailAction.OnUpdateRating(2))
            assertTrue(travelWriteGate.hasActiveEditingQueues)

            viewModel.viewModelScope.cancel()

            assertFalse("Cancelled consumer must not leak ownership", travelWriteGate.hasActiveEditingQueues)
            val lease = travelWriteGate.tryAcquireImport()
            assertNotNull(lease)
            lease!!.release()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `consumer cancellation completes a buffered notes submission`() = runTest {
        val gate = CompletableDeferred<Unit>()
        coEvery { updateCountryRatingUseCase(any(), any()) } coAnswers { gate.await() }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()

            viewModel.onAction(CountryDetailAction.OnUpdateRating(1))
            viewModel.onAction(CountryDetailAction.OnUpdateNotes("draft", "submission-1"))
            assertEquals(NotesSaveState.Saving, viewModel.state.value.notesSaveState)
            assertEquals("submission-1", viewModel.state.value.activeNotesSubmissionId)

            viewModel.writeConsumerJob.cancel()

            val completed = awaitNotes { it is NotesSaveState.Cancelled }
            assertNull("Remaining notes token must be cleared", completed.activeNotesSubmissionId)
            assertEquals(
                "Buffered notes submission must receive its matching outcome",
                NotesSaveState.Cancelled("submission-1"),
                completed.notesSaveState,
            )
            assertFalse(completed.isSaving)
            assertFalse(travelWriteGate.hasActiveEditingQueues)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `admission after consumer termination is ignored`() = runTest {
        viewModel = createViewModel()
        viewModel.viewModelScope.cancel()

        viewModel.onAction(CountryDetailAction.OnUpdateRating(1))

        coVerify(exactly = 0) { updateCountryRatingUseCase(any(), any()) }
        assertFalse(travelWriteGate.hasActiveEditingQueues)
    }

    @Test
    fun `back with an empty queue navigates immediately`() = runTest {
        viewModel = createViewModel()

        viewModel.events.test {
            viewModel.onAction(CountryDetailAction.OnBackRequested)

            assertEquals(CountryDetailEvent.NavigateBack, awaitItem())
        }
    }

    @Test
    fun `back waits for every accepted write and navigates once`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val started = mutableListOf<Int>()
        coEvery { updateCountryRatingUseCase(any(), any()) } coAnswers {
            started += secondArg<Int>()
            gate.await()
        }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()
            viewModel.onAction(CountryDetailAction.OnUpdateRating(1))
            viewModel.onAction(CountryDetailAction.OnUpdateRating(2))

            viewModel.events.test {
                viewModel.onAction(CountryDetailAction.OnBackRequested)
                viewModel.onAction(CountryDetailAction.OnBackRequested)
                expectNoEvents()

                gate.complete(Unit)

                // One navigation for two requests, after both writes started in order.
                assertEquals(CountryDetailEvent.NavigateBack, awaitItem())
                expectNoEvents()
                assertEquals(listOf(1, 2), started)
            }
            cancelAndIgnoreRemainingEvents()
        }
        coVerify(exactly = 2) { updateCountryRatingUseCase(any(), any()) }
    }

    @Test
    fun `back is abandoned when a queued write fails so the error stays visible`() = runTest {
        val gate = CompletableDeferred<Unit>()
        coEvery { updateCountryRatingUseCase(any(), any()) } coAnswers {
            gate.await()
            error("write failed")
        }
        viewModel = createViewModel()

        viewModel.state.test {
            awaitItem()
            viewModel.onAction(CountryDetailAction.OnUpdateRating(1))

            viewModel.events.test {
                viewModel.onAction(CountryDetailAction.OnBackRequested)
                expectNoEvents()

                gate.complete(Unit)

                expectNoEvents()
            }
            assertNotNull("The failed write must remain visible", viewModel.state.value.error)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
