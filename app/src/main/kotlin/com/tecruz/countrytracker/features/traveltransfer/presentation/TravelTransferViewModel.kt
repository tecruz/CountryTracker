package com.tecruz.countrytracker.features.traveltransfer.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tecruz.countrytracker.core.domain.Result
import com.tecruz.countrytracker.core.util.DispatcherProvider
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportMode
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportPlan
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportPlanner
import com.tecruz.countrytracker.features.traveltransfer.domain.TransferError
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelDocument
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelImportPreview
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelRecordRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * MVI state machine for exporting and importing travel records.
 *
 * The saved state contains only a phase marker, while a picker is outstanding
 * its invocation identity, and a bounded list of abandoned picker identities
 * that still need a discard callback. Documents, URIs, validated records,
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
    private val dispatcherProvider: DispatcherProvider = DispatcherProvider(),
) : ViewModel() {

    private val _state = MutableStateFlow<TravelTransferState>(TravelTransferState.Idle)
    val state: StateFlow<TravelTransferState> = _state.asStateFlow()

    private val _events = Channel<TravelTransferEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    /**
     * Bounded identities of abandoned in-flight pickers whose callbacks must be
     * kept in discard mode, including after activity recreation, so a late
     * document result is consumed instead of retained in the registry's saved
     * state. The oldest identity is dropped (and its registration retired by
     * the host) once [MAX_RETAINED_ABANDONED] is exceeded.
     */
    private val _abandonedPickers = MutableStateFlow<List<PendingPicker>>(emptyList())
    val abandonedPickers: StateFlow<List<PendingPicker>> = _abandonedPickers.asStateFlow()

    /** Synchronous single-flight guard for document work and apply. */
    private val operationRunning = AtomicBoolean(false)

    /**
     * Identifies the operation that currently owns [operationRunning]. Releasing a
     * guard only succeeds for its own generation, so a late `finally` from an older
     * operation can never clear the guard of its successor.
     */
    private val operationGeneration = AtomicLong(0)

    /**
     * Canonical catalog/country availability as of the last host update.
     * A loss invalidates any retained preview or destructive confirmation.
     */
    private var canonicalDataAvailable = true

    private var pendingPicker: PendingPicker? = null
    private var pendingApply: TravelTransferState.Preview? = null

    /** The in-flight document operation, or the apply that must not be cancelled. */
    private var operationJob: Job? = null

    init {
        restore()
    }

    fun onAction(action: TravelTransferAction) {
        when (action) {
            is TravelTransferAction.OnPickerResult -> onPickerResult(action)
            is TravelTransferAction.OnAbandonedPickerConsumed ->
                onAbandonedPickerConsumed(action.kind, action.identity)
            is TravelTransferAction.OnPickerLaunchFailed -> onPickerLaunchFailed(action)
            else -> onWorkflowAction(action)
        }
    }

    private fun onWorkflowAction(action: TravelTransferAction) {
        when (action) {
            TravelTransferAction.OnExportRequested -> onExportRequested()
            TravelTransferAction.OnExportConfirmed -> onExportConfirmed()
            TravelTransferAction.OnImportRequested -> onImportRequested()
            is TravelTransferAction.OnModeSelected -> onModeSelected(action.mode)
            is TravelTransferAction.OnCanonicalReadinessChanged ->
                onCanonicalReadinessChanged(action.available)
            TravelTransferAction.OnApply -> onApply()
            TravelTransferAction.OnReplaceConfirmed -> onReplaceConfirmed()
            TravelTransferAction.OnReplaceCancelled -> onReplaceCancelled()
            TravelTransferAction.OnDismiss -> dismiss()
            TravelTransferAction.OnStartAgain -> startAgain()
            TravelTransferAction.OnDismissOutcome -> dismissOutcome()
            // Picker callbacks are handled before this dispatch.
            else -> Unit
        }
    }

    private fun dismissOutcome() {
        if (_state.value.isTerminal()) _state.value = TravelTransferState.Idle
    }

    /**
     * Restarts the workflow that failed, always from an explicit interaction.
     * An uncertain apply outcome cannot be replayed, so it has no restart.
     */
    private fun startAgain() {
        when (val current = _state.value) {
            is TravelTransferState.AwaitingExportDocument -> {
                abandon()
                beginPicker(PickerKind.EXPORT)
            }
            is TravelTransferState.AwaitingImportDocument -> {
                abandon()
                beginPicker(PickerKind.IMPORT)
            }
            is TravelTransferState.Failed -> when (current.restart) {
                TransferRestart.EXPORT -> {
                    abandon()
                    // Export always shows the privacy warning again.
                    _state.value = TravelTransferState.ExportWarning
                }
                TransferRestart.IMPORT -> {
                    abandon()
                    beginPicker(PickerKind.IMPORT)
                }
                null -> Unit
            }
            else -> Unit
        }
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
            restart = when (action.kind) {
                PickerKind.EXPORT -> TransferRestart.EXPORT
                PickerKind.IMPORT -> TransferRestart.IMPORT
            },
        )
    }

    /**
     * Canonical data loss invalidates a retained preview or destructive confirmation.
     * The records are discarded and the user must recover, then select the file again.
     */
    private fun onCanonicalReadinessChanged(available: Boolean) {
        val wasAvailable = canonicalDataAvailable
        canonicalDataAvailable = available
        if (wasAvailable && !available) invalidateForReadinessLoss()
    }

    private fun invalidateForReadinessLoss() {
        val current = _state.value
        if (current !is TravelTransferState.Preview && current !is TravelTransferState.ConfirmReplace) return
        pendingApply = null
        clearMarker()
        // No restart: the user must wait for recovery and select the file again.
        _state.value = TravelTransferState.Failed(
            TravelFailure.Error(TransferError.CatalogUnavailable),
        )
    }

    /**
     * Starts one document operation. The generation it returns releases only its own
     * guard; null means another operation is already running.
     */
    private fun beginOperation(): Long? {
        if (!operationRunning.compareAndSet(false, true)) return null
        return operationGeneration.incrementAndGet()
    }

    /** Idempotent release that never clears a newer operation's guard. */
    private fun endOperation(generation: Long) {
        if (operationGeneration.get() == generation) operationRunning.set(false)
    }

    /**
     * Clears the recovery marker only when the outcome still belongs to the current
     * operation. A late result from a cancelled attempt must not erase the marker of
     * a newer transfer, which would weaken process-death recovery for that transfer.
     */
    private fun clearMarkerIfCurrent(generation: Long) {
        if (operationGeneration.get() == generation) clearMarker()
    }

    /**
     * Publishes a terminal state after freeing the guard. An action sent immediately
     * after observing the state therefore cannot be dropped by the operation that
     * produced it.
     */
    private fun publishOutcome(generation: Long, state: TravelTransferState) {
        val stillCurrent = operationGeneration.get() == generation
        endOperation(generation)
        // A cancelled operation must not publish its late result over the outcome
        // that cancellation already reported.
        if (stillCurrent) _state.value = state
    }

    /**
     * Stops a document operation that has not committed anything yet. Apply is never
     * cancellable from the UI: it may already be inside the Room transaction.
     */
    private fun cancelOperation(operation: TransferOperation) {
        val cancellable = when (operation) {
            TransferOperation.EXPORT -> _state.value is TravelTransferState.Exporting
            TransferOperation.IMPORT -> _state.value is TravelTransferState.ReadingImport
        }
        if (!cancellable) return
        // Bump first: a late completion from the cancelled attempt sees a newer
        // generation and cannot clear the guard or publish a result.
        operationGeneration.incrementAndGet()
        // The cancelled attempt's own release can no longer match the generation,
        // so the guard is freed here; otherwise no later transfer could ever start.
        operationRunning.set(false)
        operationJob?.cancel()
        operationJob = null
        clearMarker()
        _state.value = TravelTransferState.Failed(
            TravelFailure.Interrupted(operation),
            restart = when (operation) {
                TransferOperation.EXPORT -> TransferRestart.EXPORT
                TransferOperation.IMPORT -> TransferRestart.IMPORT
            },
            // An export destination may already have been created or truncated.
            documentMayBeIncomplete = operation == TransferOperation.EXPORT,
        )
    }

    // Unexpected failures at the operation boundary become an uncertain outcome. The
    // exception is intentionally dropped: provider messages may contain document details.
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun startExport(location: String) {
        val generation = beginOperation() ?: return
        markExporting()
        _state.value = TravelTransferState.Exporting
        operationJob = viewModelScope.launch {
            try {
                when (val result = repository.export(TravelDocument(location))) {
                    is Result.Success -> {
                        clearMarkerIfCurrent(generation)
                        publishOutcome(generation, TravelTransferState.ExportSucceeded(result.data))
                    }
                    is Result.Failure -> {
                        clearMarkerIfCurrent(generation)
                        publishOutcome(
                            generation,
                            TravelTransferState.Failed(
                                TravelFailure.Error(result.error),
                                restart = TransferRestart.EXPORT,
                                // The picker may already have created the destination document.
                                documentMayBeIncomplete = true,
                            ),
                        )
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (unexpected: Exception) {
                clearMarkerIfCurrent(generation)
                publishOutcome(
                    generation,
                    TravelTransferState.Failed(
                        TravelFailure.Error(TransferError.UncertainCompletion),
                        restart = TransferRestart.EXPORT,
                        documentMayBeIncomplete = true,
                    ),
                )
            } finally {
                endOperation(generation)
                if (operationJob === coroutineContext[Job]) operationJob = null
            }
        }
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun startImportRead(location: String) {
        val generation = beginOperation() ?: return
        // Reading, validation and preview are not durable phases; a process
        // death here loses the preview and requires reselection.
        clearMarker()
        _state.value = TravelTransferState.ReadingImport
        operationJob = viewModelScope.launch {
            try {
                when (val result = repository.preview(TravelDocument(location))) {
                    is Result.Success -> publishPreview(result.data, generation)
                    is Result.Failure -> publishOutcome(generation, importFailure(result.error))
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (unexpected: Exception) {
                publishOutcome(
                    generation,
                    TravelTransferState.Failed(
                        TravelFailure.Error(TransferError.UncertainCompletion),
                        restart = TransferRestart.IMPORT,
                    ),
                )
            } finally {
                endOperation(generation)
                if (operationJob === coroutineContext[Job]) operationJob = null
            }
        }
    }

    /** Both immutable plans are built once on the default dispatcher. */
    private suspend fun publishPreview(preview: TravelImportPreview, generation: Long) {
        val plans = withContext(dispatcherProvider.default) {
            PreviewPlans(
                merge = planner.plan(preview.records, preview.baseline, ImportMode.MERGE),
                replace = planner.plan(preview.records, preview.baseline, ImportMode.REPLACE),
            )
        }
        publishOutcome(
            generation,
            if (!canonicalDataAvailable) {
                // Canonical data was lost while planning: require recovery and reselection.
                TravelTransferState.Failed(TravelFailure.Error(TransferError.CatalogUnavailable))
            } else {
                TravelTransferState.Preview(
                    preview = preview,
                    mode = ImportMode.MERGE,
                    mergePlan = plans.merge,
                    replacePlan = plans.replace,
                )
            },
        )
    }

    private fun importFailure(error: TransferError): TravelTransferState.Failed = TravelTransferState.Failed(
        TravelFailure.Error(error),
        // An unavailable catalog must recover before the file is selected again.
        restart = if (error == TransferError.CatalogUnavailable) null else TransferRestart.IMPORT,
    )

    private fun onModeSelected(mode: ImportMode) {
        val current = _state.value as? TravelTransferState.Preview ?: return
        if (current.mode == mode) return
        if (mode == ImportMode.REPLACE && !current.replacePlan.replaceAllowed) return
        // Both plans were computed once when the preview was created.
        _state.value = current.copy(mode = mode)
    }

    private fun onApply() {
        val current = _state.value as? TravelTransferState.Preview ?: return
        if (!canonicalDataAvailable) {
            invalidateForReadinessLoss()
            return
        }
        if (!current.plan.canApply) return
        when (current.mode) {
            ImportMode.MERGE -> startApply(current.preview, ImportMode.MERGE, current.mergePlan)
            ImportMode.REPLACE -> {
                if (!current.replacePlan.replaceAllowed) return
                pendingApply = current
                _state.value = TravelTransferState.ConfirmReplace(
                    overwriteCount = current.replacePlan.replacements.size,
                    removalCount = current.replacePlan.removals.size,
                )
            }
        }
    }

    private fun onReplaceConfirmed() {
        if (_state.value !is TravelTransferState.ConfirmReplace) return
        val pending = pendingApply ?: return
        // Consume synchronously: a repeated confirmation can never start a second apply.
        pendingApply = null
        if (!canonicalDataAvailable) {
            invalidateForReadinessLoss()
            return
        }
        startApply(pending.preview, ImportMode.REPLACE, pending.replacePlan)
    }

    private fun onReplaceCancelled() {
        // Only the destructive confirmation can return to the preview; an apply in
        // progress can never be dismissed or replaced by an older preview.
        if (_state.value !is TravelTransferState.ConfirmReplace) return
        val pending = pendingApply ?: return
        pendingApply = null
        _state.value = pending
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun startApply(preview: TravelImportPreview, mode: ImportMode, plan: ImportPlan) {
        val generation = beginOperation() ?: return
        // The marker is written before any write can start. A restored
        // marker is never replayed; it only tells the user to review.
        markApplying()
        _state.value = TravelTransferState.Applying
        operationJob = viewModelScope.launch {
            try {
                when (val result = repository.apply(preview, mode)) {
                    is Result.Success -> {
                        clearMarkerIfCurrent(generation)
                        // Counts come from the confirmed plan, not a recomputation.
                        publishOutcome(
                            generation,
                            TravelTransferState.ImportSucceeded(
                                added = plan.additions.size,
                                overwritten = plan.replacements.size,
                                removed = plan.removals.size,
                            ),
                        )
                    }
                    is Result.Failure -> {
                        clearMarkerIfCurrent(generation)
                        publishOutcome(
                            generation,
                            TravelTransferState.Failed(
                                TravelFailure.Error(result.error),
                                restart = TransferRestart.IMPORT,
                            ),
                        )
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (unexpected: Exception) {
                clearMarkerIfCurrent(generation)
                // An uncertain apply may already have committed: never offer a replay.
                publishOutcome(
                    generation,
                    TravelTransferState.Failed(
                        TravelFailure.Error(TransferError.UncertainCompletion),
                    ),
                )
            } finally {
                // Drops the retained validated records and executable confirmation.
                pendingApply = null
                endOperation(generation)
                if (operationJob === coroutineContext[Job]) operationJob = null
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
            is TravelTransferState.ExportSucceeded,
            is TravelTransferState.ImportSucceeded,
            is TravelTransferState.Failed,
            -> _state.value = TravelTransferState.Idle
            // Progress for a read or export can be cancelled; apply cannot, because it
            // may already be committing the Room transaction.
            TravelTransferState.Idle,
            TravelTransferState.Applying,
            -> Unit
            TravelTransferState.Exporting -> cancelOperation(TransferOperation.EXPORT)
            TravelTransferState.ReadingImport -> cancelOperation(TransferOperation.IMPORT)
        }
    }

    private fun abandon() {
        if (_state.value is TravelTransferState.Applying) return
        _state.value.awaitingPicker?.let { retainAbandoned(it) }
        pendingPicker = null
        pendingApply = null
        clearMarker()
        _state.value = TravelTransferState.Idle
    }

    private fun retainAbandoned(pending: PendingPicker) {
        val current = _abandonedPickers.value
        if (pending in current) return
        _abandonedPickers.value = (current + pending).takeLast(MAX_RETAINED_ABANDONED)
        persistAbandoned()
    }

    private fun onAbandonedPickerConsumed(kind: PickerKind, identity: String) {
        val pending = PendingPicker(kind, identity)
        if (pending !in _abandonedPickers.value) return
        _abandonedPickers.value = _abandonedPickers.value - pending
        persistAbandoned()
    }

    private fun persistAbandoned() {
        savedStateHandle[KEY_ABANDONED] = ArrayList(
            _abandonedPickers.value.map { "${it.kind.name}:${it.identity}" },
        )
    }

    // region Saved state

    private fun restore() {
        restoreAbandoned()
        when (savedStateHandle.get<String>(KEY_MARKER)) {
            MARKER_AWAITING_EXPORT,
            MARKER_AWAITING_IMPORT,
            -> restoreAwaitingPicker()
            MARKER_EXPORTING -> {
                clearMarker()
                _state.value = TravelTransferState.Failed(
                    TravelFailure.Interrupted(TransferOperation.EXPORT),
                    restart = TransferRestart.EXPORT,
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

    private fun restoreAbandoned() {
        val restored = savedStateHandle.get<ArrayList<String>>(KEY_ABANDONED)
            .orEmpty()
            .mapNotNull(::decodeAbandoned)
        val bounded = restored.takeLast(MAX_RETAINED_ABANDONED)
        _abandonedPickers.value = bounded
        // Old saved states may predate the bound.
        if (bounded.size != restored.size) persistAbandoned()
    }

    private fun decodeAbandoned(encoded: String): PendingPicker? {
        val separator = encoded.indexOf(':')
        if (separator <= 0) return null
        val kind = PickerKind.entries.firstOrNull { it.name == encoded.substring(0, separator) }
            ?: return null
        return PendingPicker(kind, encoded.substring(separator + 1))
    }

    private fun restoreAwaitingPicker() {
        val marker = savedStateHandle.get<String>(KEY_MARKER)
        val identity = savedStateHandle.get<String>(KEY_IDENTITY)
        if (identity == null) {
            clearMarker()
            _state.value = TravelTransferState.Failed(
                TravelFailure.Error(TransferError.UncertainCompletion),
            )
            return
        }
        val kind = if (marker == MARKER_AWAITING_EXPORT) PickerKind.EXPORT else PickerKind.IMPORT
        pendingPicker = PendingPicker(kind, identity)
        _state.value = when (kind) {
            PickerKind.EXPORT -> TravelTransferState.AwaitingExportDocument(identity, restored = true)
            PickerKind.IMPORT -> TravelTransferState.AwaitingImportDocument(identity, restored = true)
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
        is TravelTransferState.ExportSucceeded,
        is TravelTransferState.ImportSucceeded,
        is TravelTransferState.Failed,
        -> true
        else -> false
    }

    private data class PreviewPlans(val merge: ImportPlan, val replace: ImportPlan)

    companion object {
        internal const val KEY_MARKER = "travel_transfer_marker"
        internal const val KEY_IDENTITY = "travel_transfer_picker_identity"
        internal const val KEY_ABANDONED = "travel_transfer_abandoned_pickers"

        /** At most one lost picker registration is retained across recreation. */
        internal const val MAX_RETAINED_ABANDONED = 1

        internal const val MARKER_IDLE = "idle"
        internal const val MARKER_AWAITING_EXPORT = "awaiting_export_picker"
        internal const val MARKER_AWAITING_IMPORT = "awaiting_import_picker"
        internal const val MARKER_EXPORTING = "exporting"
        internal const val MARKER_APPLYING = "applying"
    }
}
