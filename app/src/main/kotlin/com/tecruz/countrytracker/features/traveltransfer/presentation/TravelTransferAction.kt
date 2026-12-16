package com.tecruz.countrytracker.features.traveltransfer.presentation

import com.tecruz.countrytracker.features.traveltransfer.domain.ImportMode

/** A picker outcome without any Android type, so the ViewModel stays JVM-testable. */
sealed interface TravelPickerResult {
    data class Selected(val location: String) : TravelPickerResult

    data object Cancelled : TravelPickerResult
}

sealed interface TravelTransferAction {
    /** Overflow → Export travel records. Shows the privacy warning first. */
    data object OnExportRequested : TravelTransferAction

    /** The privacy warning was explicitly accepted. */
    data object OnExportConfirmed : TravelTransferAction

    /** Overflow → Import travel records. Opens the source picker. */
    data object OnImportRequested : TravelTransferAction

    /** A picker callback carrying the identity it was registered for. */
    data class OnPickerResult(val kind: PickerKind, val identity: String, val result: TravelPickerResult) :
        TravelTransferAction

    /** A late result for an abandoned invocation was consumed and can be forgotten. */
    data class OnAbandonedPickerConsumed(val kind: PickerKind, val identity: String) : TravelTransferAction

    /** The system picker Activity could not be launched. */
    data class OnPickerLaunchFailed(val kind: PickerKind, val identity: String) : TravelTransferAction

    /** Changes only the preview mode. */
    data class OnModeSelected(val mode: ImportMode) : TravelTransferAction

    /**
     * Canonical catalog/country data became available or unavailable.
     * Loss invalidates a preview or pending destructive confirmation.
     */
    data class OnCanonicalReadinessChanged(val available: Boolean) : TravelTransferAction

    /** Merge applies directly; Replace moves to its destructive confirmation. */
    data object OnApply : TravelTransferAction

    data object OnReplaceConfirmed : TravelTransferAction

    data object OnReplaceCancelled : TravelTransferAction

    /** Cancel, Back or dismissal of the current step. */
    data object OnDismiss : TravelTransferAction

    /** Explicit abandonment of a lost or restored picker request. */
    data object OnStartAgain : TravelTransferAction

    /** Closes a terminal outcome. */
    data object OnDismissOutcome : TravelTransferAction
}
