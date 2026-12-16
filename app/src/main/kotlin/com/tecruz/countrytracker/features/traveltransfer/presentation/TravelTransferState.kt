package com.tecruz.countrytracker.features.traveltransfer.presentation

import com.tecruz.countrytracker.features.traveltransfer.domain.ImportMode
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportPlan
import com.tecruz.countrytracker.features.traveltransfer.domain.TransferError
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelImportPreview

/** Which Storage Access Framework contract an outstanding request belongs to. */
enum class PickerKind {
    EXPORT,
    IMPORT,
}

/** One outstanding picker request, identified by an invocation-unique identity. */
data class PendingPicker(val kind: PickerKind, val identity: String)

/** The two operations whose interruption cannot be proven harmless. */
enum class TransferOperation {
    EXPORT,
    IMPORT,
}

/** A workflow that can be restarted safely from explicit user interaction. */
enum class TransferRestart {
    EXPORT,
    IMPORT,
}

/** A terminal failure, either a typed transfer error or an interrupted operation. */
sealed interface TravelFailure {
    data class Error(val error: TransferError) : TravelFailure

    data class Interrupted(val operation: TransferOperation) : TravelFailure
}

/**
 * Immutable user-facing state of the travel-record transfer workflow.
 *
 * It never contains a document URI and never survives process death: only the
 * non-sensitive markers in [TravelTransferViewModel]'s saved state do.
 */
sealed interface TravelTransferState {
    /** Nothing is pending; the entry point is available. */
    data object Idle : TravelTransferState

    /** The export privacy warning is shown before any picker opens. */
    data object ExportWarning : TravelTransferState

    /** An export destination picker is (or may still be) outstanding. */
    data class AwaitingExportDocument(val identity: String, val restored: Boolean = false) : TravelTransferState

    /** The destination is known and the document is being written. */
    data object Exporting : TravelTransferState

    /** A source document picker is (or may still be) outstanding. */
    data class AwaitingImportDocument(val identity: String, val restored: Boolean = false) : TravelTransferState

    /** The selected document is being read, validated and planned. */
    data object ReadingImport : TravelTransferState

    /** A validated preview with the currently selected mode and both precomputed plans. */
    data class Preview(
        val preview: TravelImportPreview,
        val mode: ImportMode,
        val mergePlan: ImportPlan,
        val replacePlan: ImportPlan,
    ) : TravelTransferState {
        val plan: ImportPlan get() = if (mode == ImportMode.MERGE) mergePlan else replacePlan

        /** True when Replace would overwrite or remove something even if Merge would not. */
        val replaceWouldChange: Boolean get() = replacePlan.operations.isNotEmpty()
        val fileRecordCount: Int get() = preview.records.size
    }

    /** Destructive Replace confirmation carrying only the counts to display. */
    data class ConfirmReplace(val overwriteCount: Int, val removalCount: Int) : TravelTransferState

    /** The confirmed plan is being applied. Dismissal is disabled. */
    data object Applying : TravelTransferState

    /** The export finished after encoding [recordCount] records. */
    data class ExportSucceeded(val recordCount: Int) : TravelTransferState

    /** The import committed. Only counts are retained, never records or notes. */
    data class ImportSucceeded(val added: Int, val overwritten: Int, val removed: Int) : TravelTransferState

    /**
     * The operation ended without a usable result.
     *
     * [restart] is the workflow an explicit "start again" may begin, or null when replaying
     * could repeat an uncertain apply. [documentMayBeIncomplete] warns that a destination
     * was already chosen, so an empty or partial external document may remain.
     */
    data class Failed(
        val failure: TravelFailure,
        val restart: TransferRestart? = null,
        val documentMayBeIncomplete: Boolean = false,
    ) : TravelTransferState

    /** True while a transfer dialog or operation owns the entry point. */
    val isTransferActive: Boolean get() = this !is Idle

    /** The outstanding picker request, when this state is waiting for one. */
    val awaitingPicker: PendingPicker?
        get() = when (this) {
            is AwaitingExportDocument -> PendingPicker(PickerKind.EXPORT, identity)
            is AwaitingImportDocument -> PendingPicker(PickerKind.IMPORT, identity)
            else -> null
        }
}
