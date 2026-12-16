package com.tecruz.countrytracker.features.traveltransfer.presentation

/**
 * One-shot effects that must happen exactly once from explicit user action.
 * They are never derived from restored state, so a recreated screen cannot
 * relaunch a picker by itself.
 */
sealed interface TravelTransferEvent {
    data class LaunchExportPicker(val identity: String) : TravelTransferEvent

    data class LaunchImportPicker(val identity: String) : TravelTransferEvent
}
