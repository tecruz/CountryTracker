package com.tecruz.countrytracker.features.traveltransfer.presentation

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.tecruz.countrytracker.core.domain.Result
import com.tecruz.countrytracker.core.util.DispatcherProvider
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportMode
import com.tecruz.countrytracker.features.traveltransfer.domain.PersonalRecord
import com.tecruz.countrytracker.features.traveltransfer.domain.TransferError
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelDocument
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelImportPreview
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelRecord
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelRecordRepository
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelSnapshot
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TravelTransferViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val dispatchers = mockk<DispatcherProvider> {
        every { default } returns testDispatcher
        every { io } returns testDispatcher
        every { main } returns testDispatcher
    }
    private val repository = mockk<TravelRecordRepository>()

    private val localJp = PersonalRecord("JP", true, 200, "japan", 4)
    private val localPt = PersonalRecord("PT", true, 100, "local", 5)
    private val localUs = PersonalRecord("US", false, null, "", 0)
    private val baseline = TravelSnapshot(listOf(localJp, localPt, localUs))
    private val importedPt = TravelRecord("PT", 999, "file", 1)
    private val importedUs = TravelRecord("US", 300, "new", 2)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        coEvery { repository.export(any()) } returns Result.Success(1)
        coEvery { repository.apply(any(), any()) } returns Result.Success(Unit)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun preview(records: List<TravelRecord> = listOf(importedPt, importedUs)) =
        TravelImportPreview(records, baseline)

    private fun viewModel(savedStateHandle: SavedStateHandle = SavedStateHandle()) = TravelTransferViewModel(
        repository = repository,
        savedStateHandle = savedStateHandle,
        newIdentity = { "identity-${identityCounter++}" },
        dispatcherProvider = dispatchers,
    )

    private var identityCounter = 0

    @Test
    fun `initial state is idle and no marker is saved`() {
        val saved = SavedStateHandle()
        val vm = viewModel(saved)
        assertEquals(TravelTransferState.Idle, vm.state.value)
        assertEquals(TravelTransferViewModel.MARKER_IDLE, saved.get<String>(TravelTransferViewModel.KEY_MARKER))
        assertNull(saved.get<String>(TravelTransferViewModel.KEY_IDENTITY))
    }

    @Test
    fun `cancelling a slow export reports an interrupted export and ignores the late result`() =
        runTest(testDispatcher) {
            val gate = CompletableDeferred<Unit>()
            coEvery { repository.export(any()) } coAnswers {
                gate.await()
                Result.Success(1)
            }
            val saved = SavedStateHandle()
            val vm = viewModel(saved)
            vm.onAction(TravelTransferAction.OnExportRequested)
            vm.onAction(TravelTransferAction.OnExportConfirmed)
            val identity = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity
            vm.onAction(
                TravelTransferAction.OnPickerResult(
                    PickerKind.EXPORT,
                    identity,
                    TravelPickerResult.Selected("content://document"),
                ),
            )
            assertEquals(TravelTransferState.Exporting, vm.state.value)
            advanceUntilIdle()

            vm.onAction(TravelTransferAction.OnDismiss)

            val failed = vm.state.value as TravelTransferState.Failed
            assertEquals(TravelFailure.Interrupted(TransferOperation.EXPORT), failed.failure)
            assertEquals(TransferRestart.EXPORT, failed.restart)
            assertTrue(failed.documentMayBeIncomplete)
            assertEquals(
                TravelTransferViewModel.MARKER_IDLE,
                saved.get<String>(TravelTransferViewModel.KEY_MARKER),
            )

            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(failed, vm.state.value)
        }

    @Test
    fun `a new export starts after the previous one was cancelled`() = runTest(testDispatcher) {
        val gate = CompletableDeferred<Unit>()
        coEvery { repository.export(any()) } coAnswers {
            gate.await()
            Result.Success(1)
        }
        val vm = viewModel()
        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        val identity = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity
        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.EXPORT,
                identity,
                TravelPickerResult.Selected("content://document"),
            ),
        )
        assertEquals(TravelTransferState.Exporting, vm.state.value)
        advanceUntilIdle()

        vm.onAction(TravelTransferAction.OnDismiss)
        assertTrue(vm.state.value is TravelTransferState.Failed)
        gate.complete(Unit)
        advanceUntilIdle()
        vm.onAction(TravelTransferAction.OnDismiss)
        assertEquals(TravelTransferState.Idle, vm.state.value)

        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        val secondIdentity = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity
        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.EXPORT,
                secondIdentity,
                TravelPickerResult.Selected("content://document"),
            ),
        )
        advanceUntilIdle()

        assertEquals(TravelTransferState.ExportSucceeded(1), vm.state.value)
    }

    @Test
    fun `a late export failure does not clear a newer transfer marker`() = runTest(testDispatcher) {
        val saved = SavedStateHandle()
        val secondRun = CompletableDeferred<Unit>()
        lateinit var vm: TravelTransferViewModel
        var calls = 0
        coEvery { repository.export(any()) } coAnswers {
            if (calls++ == 0) {
                // Cancel this export and start a second one before returning late.
                vm.onAction(TravelTransferAction.OnDismiss)
                vm.onAction(TravelTransferAction.OnDismiss)
                vm.onAction(TravelTransferAction.OnExportRequested)
                vm.onAction(TravelTransferAction.OnExportConfirmed)
                val next = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity
                vm.onAction(
                    TravelTransferAction.OnPickerResult(
                        PickerKind.EXPORT,
                        next,
                        TravelPickerResult.Selected("content://second"),
                    ),
                )
                Result.Failure(TransferError.DocumentWriteFailed)
            } else {
                secondRun.await()
                Result.Success(1)
            }
        }
        vm = viewModel(saved)
        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        val identity = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity
        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.EXPORT,
                identity,
                TravelPickerResult.Selected("content://first"),
            ),
        )
        advanceUntilIdle()

        assertEquals(
            TravelTransferViewModel.MARKER_EXPORTING,
            saved.get<String>(TravelTransferViewModel.KEY_MARKER),
        )
        secondRun.complete(Unit)
        advanceUntilIdle()
    }

    @Test
    fun `export request shows the privacy warning before launching anything`() = runTest(testDispatcher) {
        val vm = viewModel()
        vm.onAction(TravelTransferAction.OnExportRequested)
        assertEquals(TravelTransferState.ExportWarning, vm.state.value)
    }

    @Test
    fun `export continues with a synchronous pending identity and saved marker`() = runTest(testDispatcher) {
        val saved = SavedStateHandle()
        val vm = viewModel(saved)
        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)

        val awaiting = vm.state.value as TravelTransferState.AwaitingExportDocument
        assertEquals("identity-0", awaiting.identity)
        assertFalse(awaiting.restored)
        assertEquals(
            TravelTransferViewModel.MARKER_AWAITING_EXPORT,
            saved.get<String>(TravelTransferViewModel.KEY_MARKER),
        )
        assertEquals("identity-0", saved.get<String>(TravelTransferViewModel.KEY_IDENTITY))
        vm.events.test {
            assertEquals(TravelTransferEvent.LaunchExportPicker("identity-0"), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `picker cancellation returns to idle without error or mutation`() = runTest(testDispatcher) {
        val saved = SavedStateHandle()
        val vm = viewModel(saved)
        vm.onAction(TravelTransferAction.OnImportRequested)
        val identity = (vm.state.value as TravelTransferState.AwaitingImportDocument).identity

        vm.onAction(
            TravelTransferAction.OnPickerResult(PickerKind.IMPORT, identity, TravelPickerResult.Cancelled),
        )

        assertEquals(TravelTransferState.Idle, vm.state.value)
        assertEquals(TravelTransferViewModel.MARKER_IDLE, saved.get<String>(TravelTransferViewModel.KEY_MARKER))
        coVerify(exactly = 0) { repository.preview(any()) }
    }

    @Test
    fun `picker launch failure is reported and retires the identity`() = runTest(testDispatcher) {
        val vm = viewModel()
        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        val identity = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity

        vm.onAction(TravelTransferAction.OnPickerLaunchFailed(PickerKind.EXPORT, identity))
        val failed = vm.state.value as TravelTransferState.Failed

        assertEquals(TravelFailure.Error(TransferError.PickerUnavailable), failed.failure)
        // A duplicate failure for the same identity is stale.
        vm.onAction(TravelTransferAction.OnPickerLaunchFailed(PickerKind.EXPORT, identity))
        assertEquals(failed, vm.state.value)
    }

    @Test
    fun `export writes the selected document and clears the marker`() = runTest(testDispatcher) {
        val saved = SavedStateHandle()
        val vm = viewModel(saved)
        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        val identity = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity

        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.EXPORT,
                identity,
                TravelPickerResult.Selected("content://provider/export.json"),
            ),
        )
        advanceUntilIdle()

        assertEquals(TravelTransferState.ExportSucceeded(1), vm.state.value)
        assertEquals(TravelTransferViewModel.MARKER_IDLE, saved.get<String>(TravelTransferViewModel.KEY_MARKER))
        coVerify(exactly = 1) { repository.export(TravelDocument("content://provider/export.json")) }
    }

    @Test
    fun `export failure keeps a typed error`() = runTest(testDispatcher) {
        coEvery { repository.export(any()) } returns Result.Failure(TransferError.DocumentWriteFailed)
        val vm = viewModel()
        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        val identity = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity

        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.EXPORT,
                identity,
                TravelPickerResult.Selected("content://provider/export.json"),
            ),
        )
        advanceUntilIdle()

        val failed = vm.state.value as TravelTransferState.Failed
        assertEquals(TravelFailure.Error(TransferError.DocumentWriteFailed), failed.failure)
    }

    @Test
    fun `import preview defaults to merge`() = runTest(testDispatcher) {
        coEvery { repository.preview(any()) } returns Result.Success(preview())
        val vm = viewModel()
        vm.onAction(TravelTransferAction.OnImportRequested)
        val identity = (vm.state.value as TravelTransferState.AwaitingImportDocument).identity

        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.IMPORT,
                identity,
                TravelPickerResult.Selected("content://provider/import.json"),
            ),
        )
        advanceUntilIdle()

        val state = vm.state.value as TravelTransferState.Preview
        assertEquals(ImportMode.MERGE, state.mode)
        assertEquals(2, state.fileRecordCount)
        assertEquals(1, state.plan.additions.size)
        assertEquals(1, state.plan.conflicts.size)
        assertEquals(1, state.plan.operations.size)
        assertTrue(state.replaceWouldChange)
    }

    @Test
    fun `selecting replace recomputes overwrites and removals`() = runTest(testDispatcher) {
        coEvery { repository.preview(any()) } returns Result.Success(preview())
        val vm = viewModel()
        previewState(vm)

        vm.onAction(TravelTransferAction.OnModeSelected(ImportMode.REPLACE))

        val state = vm.state.value as TravelTransferState.Preview
        assertEquals(ImportMode.REPLACE, state.mode)
        assertEquals(1, state.plan.replacements.size)
        assertEquals(1, state.plan.removals.size)
    }

    @Test
    fun `unknown codes keep replace unselectable`() = runTest(testDispatcher) {
        coEvery { repository.preview(any()) } returns Result.Success(preview(listOf(TravelRecord("ZZ", 1, "", 0))))
        val vm = viewModel()
        previewState(vm)

        vm.onAction(TravelTransferAction.OnModeSelected(ImportMode.REPLACE))

        val state = vm.state.value as TravelTransferState.Preview
        assertEquals(ImportMode.MERGE, state.mode)
        assertFalse(state.plan.replaceAllowed)
        assertFalse(state.plan.canApply)
    }

    @Test
    fun `empty file disables replace and apply`() = runTest(testDispatcher) {
        coEvery { repository.preview(any()) } returns Result.Success(preview(emptyList()))
        val vm = viewModel()
        previewState(vm)

        val state = vm.state.value as TravelTransferState.Preview
        assertEquals(0, state.fileRecordCount)
        assertFalse(state.plan.replaceAllowed)
        assertFalse(state.plan.canApply)
    }

    @Test
    fun `replace requires a second confirmation before any write`() = runTest(testDispatcher) {
        coEvery { repository.preview(any()) } returns Result.Success(preview())
        val vm = viewModel()
        previewState(vm)
        vm.onAction(TravelTransferAction.OnModeSelected(ImportMode.REPLACE))

        vm.onAction(TravelTransferAction.OnApply)

        val confirm = vm.state.value as TravelTransferState.ConfirmReplace
        assertEquals(1, confirm.overwriteCount)
        assertEquals(1, confirm.removalCount)
        coVerify(exactly = 0) { repository.apply(any(), any()) }

        vm.onAction(TravelTransferAction.OnReplaceConfirmed)
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.apply(any(), ImportMode.REPLACE) }
        val success = vm.state.value as TravelTransferState.ImportSucceeded
        assertEquals(1, success.overwritten)
        assertEquals(1, success.removed)
    }

    @Test
    fun `cancelling the replace confirmation returns to the preview without writes`() = runTest(testDispatcher) {
        coEvery { repository.preview(any()) } returns Result.Success(preview())
        val vm = viewModel()
        previewState(vm)
        vm.onAction(TravelTransferAction.OnModeSelected(ImportMode.REPLACE))
        vm.onAction(TravelTransferAction.OnApply)

        vm.onAction(TravelTransferAction.OnReplaceCancelled)

        assertTrue(vm.state.value is TravelTransferState.Preview)
        coVerify(exactly = 0) { repository.apply(any(), any()) }
    }

    @Test
    fun `merge applies once even when both taps arrive as preview is published`() = runTest(testDispatcher) {
        coEvery { repository.preview(any()) } returns Result.Success(preview())
        val vm = viewModel()

        // Resume inline inside the StateFlow publication, before the producer can run
        // any further cleanup. Waiting for the scheduler to drain first hides the race.
        val taps = launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.state.first { it is TravelTransferState.Preview }
            vm.onAction(TravelTransferAction.OnApply)
            vm.onAction(TravelTransferAction.OnApply)
        }
        previewState(vm)
        assertTrue(taps.isCompleted)

        coVerify(exactly = 1) { repository.apply(any(), ImportMode.MERGE) }
        val success = vm.state.value as TravelTransferState.ImportSucceeded
        assertEquals(1, success.added)
        assertEquals(0, success.overwritten)
        assertEquals(0, success.removed)
    }

    @Test
    fun `apply failure is terminal and never retried automatically`() = runTest(testDispatcher) {
        coEvery { repository.preview(any()) } returns Result.Success(preview())
        coEvery { repository.apply(any(), any()) } returns Result.Failure(TransferError.DataChanged)
        val vm = viewModel()
        previewState(vm)

        vm.onAction(TravelTransferAction.OnApply)
        advanceUntilIdle()

        val failed = vm.state.value as TravelTransferState.Failed
        assertEquals(TravelFailure.Error(TransferError.DataChanged), failed.failure)
        coVerify(exactly = 1) { repository.apply(any(), any()) }
    }

    @Test
    fun `dismissing a preview performs no write`() = runTest(testDispatcher) {
        coEvery { repository.preview(any()) } returns Result.Success(preview())
        val vm = viewModel()
        previewState(vm)

        vm.onAction(TravelTransferAction.OnDismiss)

        assertEquals(TravelTransferState.Idle, vm.state.value)
        coVerify(exactly = 0) { repository.apply(any(), any()) }
    }

    @Test
    fun `a completed identity cannot accept a late duplicate`() = runTest(testDispatcher) {
        val vm = viewModel()
        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        val first = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity
        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.EXPORT,
                first,
                TravelPickerResult.Selected("content://provider/a.json"),
            ),
        )
        advanceUntilIdle()
        vm.onAction(TravelTransferAction.OnDismissOutcome)

        vm.onAction(TravelTransferAction.OnImportRequested)
        val second = (vm.state.value as TravelTransferState.AwaitingImportDocument).identity

        // A late duplicate of the completed export arrives while the import is pending.
        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.EXPORT,
                first,
                TravelPickerResult.Selected("content://provider/a.json"),
            ),
        )

        assertEquals(TravelTransferState.AwaitingImportDocument(second), vm.state.value)
        coVerify(exactly = 1) { repository.export(any()) }
        coVerify(exactly = 0) { repository.preview(any()) }
    }

    @Test
    fun `an abandoned identity cannot accept a late result`() = runTest(testDispatcher) {
        val vm = viewModel()
        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        val abandoned = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity
        vm.onAction(TravelTransferAction.OnDismiss)

        vm.onAction(TravelTransferAction.OnImportRequested)
        val pending = (vm.state.value as TravelTransferState.AwaitingImportDocument).identity

        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.EXPORT,
                abandoned,
                TravelPickerResult.Selected("content://provider/a.json"),
            ),
        )

        assertEquals(TravelTransferState.AwaitingImportDocument(pending), vm.state.value)
        coVerify(exactly = 0) { repository.export(any()) }
    }

    @Test
    fun `restored awaiting picker keeps its identity for a matching result`() = runTest(testDispatcher) {
        val saved = SavedStateHandle(
            mapOf(
                TravelTransferViewModel.KEY_MARKER to TravelTransferViewModel.MARKER_AWAITING_IMPORT,
                TravelTransferViewModel.KEY_IDENTITY to "restored-identity",
            ),
        )
        coEvery { repository.preview(any()) } returns Result.Success(preview())
        val vm = viewModel(saved)

        val restored = vm.state.value as TravelTransferState.AwaitingImportDocument
        assertEquals("restored-identity", restored.identity)
        assertTrue(restored.restored)

        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.IMPORT,
                "restored-identity",
                TravelPickerResult.Selected("content://provider/import.json"),
            ),
        )
        advanceUntilIdle()

        assertTrue(vm.state.value is TravelTransferState.Preview)
    }

    @Test
    fun `restored exporting marker warns and is never replayed`() = runTest(testDispatcher) {
        val saved = SavedStateHandle(
            mapOf(TravelTransferViewModel.KEY_MARKER to TravelTransferViewModel.MARKER_EXPORTING),
        )
        val vm = viewModel(saved)

        val failed = vm.state.value as TravelTransferState.Failed
        assertEquals(TravelFailure.Interrupted(TransferOperation.EXPORT), failed.failure)
        assertEquals(TravelTransferViewModel.MARKER_IDLE, saved.get<String>(TravelTransferViewModel.KEY_MARKER))
        coVerify(exactly = 0) { repository.export(any()) }
    }

    @Test
    fun `restored applying marker warns and is never replayed`() = runTest(testDispatcher) {
        val saved = SavedStateHandle(
            mapOf(TravelTransferViewModel.KEY_MARKER to TravelTransferViewModel.MARKER_APPLYING),
        )
        val vm = viewModel(saved)

        val failed = vm.state.value as TravelTransferState.Failed
        assertEquals(TravelFailure.Interrupted(TransferOperation.IMPORT), failed.failure)
        assertEquals(TravelTransferViewModel.MARKER_IDLE, saved.get<String>(TravelTransferViewModel.KEY_MARKER))
        coVerify(exactly = 0) { repository.apply(any(), any()) }
    }

    @Test
    fun `a preview lost to process death requires reselection`() = runTest(testDispatcher) {
        coEvery { repository.preview(any()) } returns Result.Success(preview())
        val saved = SavedStateHandle()
        val first = viewModel(saved)
        previewState(first)
        assertTrue(first.state.value is TravelTransferState.Preview)

        // Recreating the ViewModel from the saved state cannot restore the in-memory preview.
        val recreated = viewModel(saved)
        assertEquals(TravelTransferState.Idle, recreated.state.value)
    }

    @Test
    fun `saved state never contains document payloads`() = runTest(testDispatcher) {
        coEvery { repository.preview(any()) } returns Result.Success(preview())
        val saved = SavedStateHandle()
        val vm = viewModel(saved)
        previewState(vm)

        assertEquals(
            setOf(TravelTransferViewModel.KEY_MARKER),
            saved.keys(),
        )
        assertEquals(TravelTransferViewModel.MARKER_IDLE, saved.get<String>(TravelTransferViewModel.KEY_MARKER))
    }

    @Test
    fun `start again retires the old identity and begins a new request`() = runTest(testDispatcher) {
        val vm = viewModel()
        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        val first = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity

        vm.onAction(TravelTransferAction.OnStartAgain)

        val second = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity
        assertTrue(first != second)
        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.EXPORT,
                first,
                TravelPickerResult.Selected("content://provider/a.json"),
            ),
        )
        assertEquals(TravelTransferState.AwaitingExportDocument(second), vm.state.value)
        coVerify(exactly = 0) { repository.export(any()) }
    }

    @Test
    fun `import read failure is terminal`() = runTest(testDispatcher) {
        coEvery { repository.preview(any()) } returns Result.Failure(TransferError.InvalidJson)
        val vm = viewModel()
        vm.onAction(TravelTransferAction.OnImportRequested)
        val identity = (vm.state.value as TravelTransferState.AwaitingImportDocument).identity
        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.IMPORT,
                identity,
                TravelPickerResult.Selected("content://provider/bad.json"),
            ),
        )
        advanceUntilIdle()

        val failed = vm.state.value as TravelTransferState.Failed
        assertEquals(TravelFailure.Error(TransferError.InvalidJson), failed.failure)
    }

    private suspend fun TestScope.previewState(vm: TravelTransferViewModel) {
        vm.onAction(TravelTransferAction.OnImportRequested)
        val identity = (vm.state.value as TravelTransferState.AwaitingImportDocument).identity
        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.IMPORT,
                identity,
                TravelPickerResult.Selected("content://provider/import.json"),
            ),
        )
        advanceUntilIdle()
    }

    @Test
    fun `events expose no launch for a restored awaiting state`() = runTest(testDispatcher) {
        val saved = SavedStateHandle(
            mapOf(
                TravelTransferViewModel.KEY_MARKER to TravelTransferViewModel.MARKER_AWAITING_EXPORT,
                TravelTransferViewModel.KEY_IDENTITY to "restored-identity",
            ),
        )
        val vm = viewModel(saved)

        // The channel is empty: restoring never relaunches the picker automatically.
        assertNull(withTimeoutOrNull(1) { vm.events.first() })
    }
}
