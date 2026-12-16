package com.tecruz.countrytracker.features.traveltransfer.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecruz.countrytracker.core.domain.Result
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportMode
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportPlanner
import com.tecruz.countrytracker.features.traveltransfer.domain.TransferError
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelDocument
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelImportPreview
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelRecordRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * MVI state machine for exporting and importing travel records.
 *
 * The saved state contains only a phase marker and, while a picker is
 * outstanding, its invocation identity. Documents, URIs, validated records,
 * notes and executable confirmations stay in memory and are discarded when an
 * operation completes or is abandoned.
 *
 * One outstanding picker request is accepted at a time. Its identity is
 * established synchronously before launch and a result is consumed exactly
 * once, so a late or duplicated callback from an earlier invocation can never
 * advance a newer one.
 */
class TravelTransferViewModel(
    private val repository: TravelRecordRepository,
    private val savedStateHandle: SavedStateHandle,
    private val planner: ImportPlanner = ImportPlanner(),
    private val newIdentity: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {

    private val _state = MutableStateFlow<TravelTransferState>(TravelTransferState.Idle)
    val state: StateFlow<TravelTransferState> = _state.asStateFlow()

    private val _events = Channel<TravelTransferEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    /** Synchronous single-flight guard for document work and apply. */
    private val operationRunning = AtomicBoolean(false)

    private var pendingPicker: PendingPicker? = null
    private var pendingApply: PendingApply? = null

    init {
        restore()
    }

    fun onAction(action: TravelTransferAction) {
        when (action) {
            TravelTransferAction.OnExportRequested -> onExportRequested()
            TravelTransferAction.OnExportConfirmed -> onExportConfirmed()
            TravelTransferAction.OnImportRequested -> onImportRequested()
            is TravelTransferAction.OnPickerResult -> onPickerResult(action)
            is TravelTransferAction.OnPickerLaunchFailed -> onPickerLaunchFailed(action)
            is TravelTransferAction.OnModeSelected -> onModeSelected(action.mode)
            TravelTransferAction.OnApply -> onApply()
            TravelTransferAction.OnReplaceConfirmed -> onReplaceConfirmed()
            TravelTransferAction.OnReplaceCancelled -> onReplaceCancelled()
            TravelTransferAction.OnDismiss -> dismiss()
            TravelTransferAction.OnStartAgain -> startAgain()
            TravelTransferAction.OnDismissOutcome -> if (_state.value.isTerminal()) {
                _state.value =
                    TravelTransferState.Idle
            }
        }
    }

    /** Retires a lost picker request and, for one, starts a fresh invocation. */
    private fun startAgain() {
        val kind = when (_state.value) {
            is TravelTransferState.AwaitingExportDocument -> PickerKind.EXPORT
            is TravelTransferState.AwaitingImportDocument -> PickerKind.IMPORT
            else -> null
        }
        abandon()
        if (kind != null) beginPicker(kind)
    }

    private fun onExportRequested() {
        if (_state.value !is TravelTransferState.Idle) return
        _state.value = TravelTransferState.ExportWarning
    }

    private fun onExportConfirmed() {
        if (_state.value !is TravelTransferState.ExportWarning) return
        beginPicker(PickerKind.EXPORT)
    }

    private fun onImportRequested() {
        if (_state.value !is TravelTransferState.Idle) return
        beginPicker(PickerKind.IMPORT)
    }

    /** Establishes the pending identity synchronously, then asks the host to launch. */
    private fun beginPicker(kind: PickerKind) {
        if (pendingPicker != null) return
        val identity = newIdentity()
        val pending = PendingPicker(kind, identity)
        pendingPicker = pending
        markAwaiting(pending)
        _state.value = when (kind) {
            PickerKind.EXPORT -> TravelTransferState.AwaitingExportDocument(identity)
            PickerKind.IMPORT -> TravelTransferState.AwaitingImportDocument(identity)
        }
        _events.trySend(
            when (kind) {
                PickerKind.EXPORT -> TravelTransferEvent.LaunchExportPicker(identity)
                PickerKind.IMPORT -> TravelTransferEvent.LaunchImportPicker(identity)
            },
        )
    }

    private fun onPickerResult(action: TravelTransferAction.OnPickerResult) {
        val pending = pendingPicker ?: return
        if (pending.kind != action.kind || pending.identity != action.identity) return
        // Consume before doing any work: a duplicate delivery of this callback
        // can no longer advance the next invocation.
        pendingPicker = null
        when (action.result) {
            TravelPickerResult.Cancelled -> {
                clearMarker()
                _state.value = TravelTransferState.Idle
            }
            is TravelPickerResult.Selected -> when (action.kind) {
                PickerKind.EXPORT -> startExport(action.result.location)
                PickerKind.IMPORT -> startImportRead(action.result.location)
            }
        }
    }

    private fun onPickerLaunchFailed(action: TravelTransferAction.OnPickerLaunchFailed) {
        val pending = pendingPicker ?: return
        if (pending.kind != action.kind || pending.identity != action.identity) return
        pendingPicker = null
        clearMarker()
        _state.value = TravelTransferState.Failed(
            TravelFailure.Error(TransferError.PickerUnavailable),
        )
    }

    // Unexpected failures at the operation boundary become an uncertain outcome. The
    // exception is intentionally dropped: provider messages may contain document details.
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun startExport(location: String) {
        if (!operationRunning.compareAndSet(false, true)) return
        markExporting()
        _state.value = TravelTransferState.Exporting
        viewModelScope.launch {
            try {
                when (val result = repository.export(TravelDocument(location))) {
                    is Result.Success -> {
                        clearMarker()
                        _state.value = TravelTransferState.ExportSucceeded
                    }
                    is Result.Failure -> {
                        clearMarker()
                        _state.value = TravelTransferState.Failed(TravelFailure.Error(result.error))
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (unexpected: Exception) {
                clearMarker()
                _state.value = TravelTransferState.Failed(
                    TravelFailure.Error(TransferError.UncertainCompletion),
                )
            } finally {
                operationRunning.set(false)
            }
        }
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun startImportRead(location: String) {
        if (!operationRunning.compareAndSet(false, true)) return
        // Reading, validation and preview are not durable phases; a process
        // death here loses the preview and requires reselection.
        clearMarker()
        _state.value = TravelTransferState.ReadingImport
        viewModelScope.launch {
            try {
                when (val result = repository.preview(TravelDocument(location))) {
                    is Result.Success -> {
                        val preview = result.data
                        _state.value = TravelTransferState.Preview(
                            preview = preview,
                            mode = ImportMode.MERGE,
                            plan = planner.plan(preview.records, preview.baseline, ImportMode.MERGE),
                            replaceWouldChange = planner
                                .plan(preview.records, preview.baseline, ImportMode.REPLACE)
                                .operations
                                .isNotEmpty(),
                        )
                    }
                    is Result.Failure -> {
                        _state.value = TravelTransferState.Failed(TravelFailure.Error(result.error))
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (unexpected: Exception) {
                _state.value = TravelTransferState.Failed(
                    TravelFailure.Error(TransferError.UncertainCompletion),
                )
            } finally {
                operationRunning.set(false)
            }
        }
    }

    private fun onModeSelected(mode: ImportMode) {
        val current = _state.value as? TravelTransferState.Preview ?: return
        if (current.mode == mode) return
        if (mode == ImportMode.REPLACE && !current.plan.replaceAllowed) return
        _state.value = current.copy(
            mode = mode,
            plan = planner.plan(current.preview.records, current.preview.baseline, mode),
        )
    }

    private fun onApply() {
        val current = _state.value as? TravelTransferState.Preview ?: return
        if (!current.plan.canApply) return
        when (current.mode) {
            ImportMode.MERGE -> startApply(current.preview, ImportMode.MERGE)
            ImportMode.REPLACE -> {
                if (!current.plan.replaceAllowed) return
                pendingApply = PendingApply(current.preview, ImportMode.REPLACE)
                _state.value = TravelTransferState.ConfirmReplace(
                    overwriteCount = current.plan.replacements.size,
                    removalCount = current.plan.removals.size,
                )
            }
        }
    }

    private fun onReplaceConfirmed() {
        if (_state.value !is TravelTransferState.ConfirmReplace) return
        val pending = pendingApply ?: return
        startApply(pending.preview, pending.mode)
    }

    private fun onReplaceCancelled() {
        val pending = pendingApply ?: return
        pendingApply = null
        showPreview(pending.preview, pending.mode)
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun startApply(preview: TravelImportPreview, mode: ImportMode) {
        if (!operationRunning.compareAndSet(false, true)) return
        // The marker is written before any write can start. A restored
        // marker is never replayed; it only tells the user to review.
        markApplying()
        _state.value = TravelTransferState.Applying
        viewModelScope.launch {
            try {
                when (val result = repository.apply(preview, mode)) {
                    is Result.Success -> {
                        val plan = planner.plan(preview.records, preview.baseline, mode)
                        clearMarker()
                        _state.value = TravelTransferState.ImportSucceeded(
                            added = plan.additions.size,
                            overwritten = plan.replacements.size,
                            removed = plan.removals.size,
                        )
                    }
                    is Result.Failure -> {
                        clearMarker()
                        _state.value = TravelTransferState.Failed(TravelFailure.Error(result.error))
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (unexpected: Exception) {
                clearMarker()
                _state.value = TravelTransferState.Failed(
                    TravelFailure.Error(TransferError.UncertainCompletion),
                )
            } finally {
                // Drops the retained validated records and executable confirmation.
                pendingApply = null
                operationRunning.set(false)
            }
        }
    }

    private fun dismiss() {
        when (val current = _state.value) {
            TravelTransferState.ExportWarning -> {
                clearMarker()
                _state.value = TravelTransferState.Idle
            }
            is TravelTransferState.AwaitingExportDocument,
            is TravelTransferState.AwaitingImportDocument,
            -> abandon()
            is TravelTransferState.Preview -> {
                clearMarker()
                _state.value = TravelTransferState.Idle
            }
            is TravelTransferState.ConfirmReplace -> onReplaceCancelled()
            TravelTransferState.ExportSucceeded,
            is TravelTransferState.ImportSucceeded,
            is TravelTransferState.Failed,
            -> _state.value = TravelTransferState.Idle
            // Progress states cannot be dismissed; apply must never be repeated.
            TravelTransferState.Idle,
            TravelTransferState.Exporting,
            TravelTransferState.ReadingImport,
            TravelTransferState.Applying,
            -> Unit
        }
    }

    private fun abandon() {
        if (_state.value is TravelTransferState.Applying) return
        pendingPicker = null
        pendingApply = null
        clearMarker()
        _state.value = TravelTransferState.Idle
    }

    private fun showPreview(preview: TravelImportPreview, mode: ImportMode) {
        _state.value = TravelTransferState.Preview(
            preview = preview,
            mode = mode,
            plan = planner.plan(preview.records, preview.baseline, mode),
            replaceWouldChange = planner
                .plan(preview.records, preview.baseline, ImportMode.REPLACE)
                .operations
                .isNotEmpty(),
        )
    }

    // region Saved state

    private fun restore() {
        when (savedStateHandle.get<String>(KEY_MARKER)) {
            MARKER_AWAITING_EXPORT,
            MARKER_AWAITING_IMPORT,
            -> {
                val marker = savedStateHandle.get<String>(KEY_MARKER)
                val identity = savedStateHandle.get<String>(KEY_IDENTITY)
                if (identity == null) {
                    clearMarker()
                    _state.value = TravelTransferState.Failed(
                        TravelFailure.Error(TransferError.UncertainCompletion),
                    )
                } else {
                    val kind = if (marker == MARKER_AWAITING_EXPORT) PickerKind.EXPORT else PickerKind.IMPORT
                    pendingPicker = PendingPicker(kind, identity)
                    _state.value = when (kind) {
                        PickerKind.EXPORT -> TravelTransferState.AwaitingExportDocument(identity, restored = true)
                        PickerKind.IMPORT -> TravelTransferState.AwaitingImportDocument(identity, restored = true)
                    }
                }
            }
            MARKER_EXPORTING -> {
                clearMarker()
                _state.value = TravelTransferState.Failed(
                    TravelFailure.Interrupted(TransferOperation.EXPORT),
                )
            }
            MARKER_APPLYING -> {
                clearMarker()
                _state.value = TravelTransferState.Failed(
                    TravelFailure.Interrupted(TransferOperation.IMPORT),
                )
            }
            else -> clearMarker()
        }
    }

    private fun markAwaiting(pending: PendingPicker) {
        savedStateHandle[KEY_MARKER] = when (pending.kind) {
            PickerKind.EXPORT -> MARKER_AWAITING_EXPORT
            PickerKind.IMPORT -> MARKER_AWAITING_IMPORT
        }
        savedStateHandle[KEY_IDENTITY] = pending.identity
    }

    private fun markExporting() {
        savedStateHandle[KEY_MARKER] = MARKER_EXPORTING
        savedStateHandle.remove<String>(KEY_IDENTITY)
    }

    private fun markApplying() {
        savedStateHandle[KEY_MARKER] = MARKER_APPLYING
        savedStateHandle.remove<String>(KEY_IDENTITY)
    }

    private fun clearMarker() {
        savedStateHandle[KEY_MARKER] = MARKER_IDLE
        savedStateHandle.remove<String>(KEY_IDENTITY)
    }

    // endregion

    private fun TravelTransferState.isTerminal(): Boolean = when (this) {
        TravelTransferState.ExportSucceeded,
        is TravelTransferState.ImportSucceeded,
        is TravelTransferState.Failed,
        -> true
        else -> false
    }

    private data class PendingApply(val preview: TravelImportPreview, val mode: ImportMode)

    companion object {
        internal const val KEY_MARKER = "travel_transfer_marker"
        internal const val KEY_IDENTITY = "travel_transfer_picker_identity"

        internal const val MARKER_IDLE = "idle"
        internal const val MARKER_AWAITING_EXPORT = "awaiting_export_picker"
        internal const val MARKER_AWAITING_IMPORT = "awaiting_import_picker"
        internal const val MARKER_EXPORTING = "exporting"
        internal const val MARKER_APPLYING = "applying"
    }
}
