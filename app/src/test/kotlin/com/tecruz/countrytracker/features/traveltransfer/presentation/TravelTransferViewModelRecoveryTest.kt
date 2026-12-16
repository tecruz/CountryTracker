package com.tecruz.countrytracker.features.traveltransfer.presentation

import androidx.lifecycle.SavedStateHandle
import com.tecruz.countrytracker.core.domain.Result
import com.tecruz.countrytracker.core.util.DispatcherProvider
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportMode
import com.tecruz.countrytracker.features.traveltransfer.domain.PersonalRecord
import com.tecruz.countrytracker.features.traveltransfer.domain.TransferError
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
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Recovery, readiness and single-flight behavior of the transfer workflow,
 * split from the main state-machine suite to keep each test class focused.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TravelTransferViewModelRecoveryTest {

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
    fun `losing canonical readiness in preview discards it and requires reselection`() = runTest(testDispatcher) {
        coEvery { repository.preview(any()) } returns Result.Success(preview())
        val vm = viewModel()
        previewState(vm)
        assertTrue(vm.state.value is TravelTransferState.Preview)

        vm.onAction(TravelTransferAction.OnCanonicalReadinessChanged(false))

        val failed = vm.state.value as TravelTransferState.Failed
        assertEquals(TravelFailure.Error(TransferError.CatalogUnavailable), failed.failure)
        assertNull(failed.restart)
        vm.onAction(TravelTransferAction.OnApply)
        coVerify(exactly = 0) { repository.apply(any(), any()) }

        // Recovery alone never resurrects the discarded preview.
        vm.onAction(TravelTransferAction.OnCanonicalReadinessChanged(true))
        assertEquals(failed, vm.state.value)
        vm.onAction(TravelTransferAction.OnDismissOutcome)
        assertEquals(TravelTransferState.Idle, vm.state.value)
    }

    @Test
    fun `losing canonical readiness in replace confirmation discards the pending apply`() = runTest(testDispatcher) {
        coEvery { repository.preview(any()) } returns Result.Success(preview())
        val vm = viewModel()
        previewState(vm)
        vm.onAction(TravelTransferAction.OnModeSelected(ImportMode.REPLACE))
        vm.onAction(TravelTransferAction.OnApply)
        assertTrue(vm.state.value is TravelTransferState.ConfirmReplace)

        vm.onAction(TravelTransferAction.OnCanonicalReadinessChanged(false))

        val failed = vm.state.value as TravelTransferState.Failed
        assertEquals(TravelFailure.Error(TransferError.CatalogUnavailable), failed.failure)
        // The retained confirmation is gone: neither action can restore or submit it.
        vm.onAction(TravelTransferAction.OnReplaceCancelled)
        assertEquals(failed, vm.state.value)
        vm.onAction(TravelTransferAction.OnReplaceConfirmed)
        advanceUntilIdle()
        coVerify(exactly = 0) { repository.apply(any(), any()) }
    }

    @Test
    fun `a running apply cannot be cancelled dismissed or confirmed again`() = runTest(testDispatcher) {
        val gate = CompletableDeferred<Unit>()
        coEvery { repository.preview(any()) } returns Result.Success(preview())
        coEvery { repository.apply(any(), any()) } coAnswers {
            gate.await()
            Result.Success(Unit)
        }
        val vm = viewModel()
        previewState(vm)
        vm.onAction(TravelTransferAction.OnModeSelected(ImportMode.REPLACE))
        vm.onAction(TravelTransferAction.OnApply)
        vm.onAction(TravelTransferAction.OnReplaceConfirmed)
        runCurrent()
        assertEquals(TravelTransferState.Applying, vm.state.value)

        vm.onAction(TravelTransferAction.OnReplaceCancelled)
        vm.onAction(TravelTransferAction.OnDismiss)
        vm.onAction(TravelTransferAction.OnReplaceConfirmed)
        vm.onAction(TravelTransferAction.OnReplaceConfirmed)
        runCurrent()

        assertEquals(TravelTransferState.Applying, vm.state.value)
        coVerify(exactly = 1) { repository.apply(any(), ImportMode.REPLACE) }

        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue(vm.state.value is TravelTransferState.ImportSucceeded)
        coVerify(exactly = 1) { repository.apply(any(), ImportMode.REPLACE) }
    }

    @Test
    fun `a completed same-kind identity cannot accept a late duplicate`() = runTest(testDispatcher) {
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
        assertTrue(vm.state.value is TravelTransferState.ExportSucceeded)
        vm.onAction(TravelTransferAction.OnDismissOutcome)

        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        val second = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity

        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.EXPORT,
                first,
                TravelPickerResult.Selected("content://provider/a.json"),
            ),
        )

        assertEquals(TravelTransferState.AwaitingExportDocument(second), vm.state.value)
        coVerify(exactly = 1) { repository.export(any()) }
    }

    @Test
    fun `an abandoned same-kind identity cannot accept a late result`() = runTest(testDispatcher) {
        val vm = viewModel()
        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        val abandoned = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity
        vm.onAction(TravelTransferAction.OnDismiss)

        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        val pending = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity

        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.EXPORT,
                abandoned,
                TravelPickerResult.Selected("content://provider/a.json"),
            ),
        )
        assertEquals(TravelTransferState.AwaitingExportDocument(pending), vm.state.value)
        coVerify(exactly = 0) { repository.export(any()) }

        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.EXPORT,
                pending,
                TravelPickerResult.Selected("content://provider/b.json"),
            ),
        )
        advanceUntilIdle()
        coVerify(exactly = 1) { repository.export(any()) }
    }

    @Test
    fun `export success carries the encoded record count`() = runTest(testDispatcher) {
        coEvery { repository.export(any()) } returns Result.Success(7)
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

        assertEquals(TravelTransferState.ExportSucceeded(7), vm.state.value)
    }

    @Test
    fun `an export failure after choosing a destination warns about the document`() = runTest(testDispatcher) {
        coEvery { repository.export(any()) } returns Result.Failure(TransferError.EditInProgress)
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
        assertEquals(TravelFailure.Error(TransferError.EditInProgress), failed.failure)
        assertEquals(TransferRestart.EXPORT, failed.restart)
        assertTrue(failed.documentMayBeIncomplete)

        vm.onAction(TravelTransferAction.OnStartAgain)
        assertEquals(TravelTransferState.ExportWarning, vm.state.value)
    }

    @Test
    fun `start again after an import read failure opens a fresh import picker`() = runTest(testDispatcher) {
        coEvery { repository.preview(any()) } returns Result.Failure(TransferError.InvalidJson)
        val vm = viewModel()
        vm.onAction(TravelTransferAction.OnImportRequested)
        val first = (vm.state.value as TravelTransferState.AwaitingImportDocument).identity
        vm.onAction(
            TravelTransferAction.OnPickerResult(
                PickerKind.IMPORT,
                first,
                TravelPickerResult.Selected("content://provider/bad.json"),
            ),
        )
        advanceUntilIdle()
        val failed = vm.state.value as TravelTransferState.Failed
        assertEquals(TransferRestart.IMPORT, failed.restart)

        vm.onAction(TravelTransferAction.OnStartAgain)

        val second = (vm.state.value as TravelTransferState.AwaitingImportDocument).identity
        assertTrue(first != second)
    }

    @Test
    fun `an uncertain apply offers no replay`() = runTest(testDispatcher) {
        coEvery { repository.preview(any()) } returns Result.Success(preview())
        coEvery { repository.apply(any(), any()) } coAnswers {
            throw IllegalStateException("lost acknowledgement")
        }
        val vm = viewModel()
        previewState(vm)

        vm.onAction(TravelTransferAction.OnApply)
        advanceUntilIdle()

        val failed = vm.state.value as TravelTransferState.Failed
        assertEquals(TravelFailure.Error(TransferError.UncertainCompletion), failed.failure)
        assertNull(failed.restart)
        vm.onAction(TravelTransferAction.OnStartAgain)
        assertEquals(failed, vm.state.value)
        coVerify(exactly = 1) { repository.apply(any(), any()) }
    }

    @Test
    fun `import plans are computed on the default dispatcher`() = runTest(testDispatcher) {
        val defaultScheduler = TestCoroutineScheduler()
        val defaultDispatcher = StandardTestDispatcher(defaultScheduler)
        val customDispatchers = mockk<DispatcherProvider> {
            every { default } returns defaultDispatcher
            every { io } returns testDispatcher
            every { main } returns testDispatcher
        }
        coEvery { repository.preview(any()) } returns Result.Success(preview())
        val vm = TravelTransferViewModel(
            repository = repository,
            savedStateHandle = SavedStateHandle(),
            newIdentity = { "identity-${identityCounter++}" },
            dispatcherProvider = customDispatchers,
        )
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

        // The read finished but planning is still queued on the default dispatcher.
        assertEquals(TravelTransferState.ReadingImport, vm.state.value)
        defaultScheduler.advanceUntilIdle()
        advanceUntilIdle()
        assertTrue(vm.state.value is TravelTransferState.Preview)
    }

    @Test
    fun `an abandoned picker identity is persisted until its late result is consumed`() = runTest(testDispatcher) {
        val saved = SavedStateHandle()
        val vm = viewModel(saved)
        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        val abandoned = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity
        vm.onAction(TravelTransferAction.OnDismiss)

        val expected = listOf(PendingPicker(PickerKind.EXPORT, abandoned))
        assertEquals(expected, vm.abandonedPickers.value)

        // Recreation must keep the discard registration alive.
        val recreated = viewModel(saved)
        assertEquals(expected, recreated.abandonedPickers.value)

        recreated.onAction(TravelTransferAction.OnAbandonedPickerConsumed(PickerKind.EXPORT, abandoned))

        assertTrue(recreated.abandonedPickers.value.isEmpty())
        assertTrue(saved.get<ArrayList<String>>(TravelTransferViewModel.KEY_ABANDONED).orEmpty().isEmpty())
    }
}
