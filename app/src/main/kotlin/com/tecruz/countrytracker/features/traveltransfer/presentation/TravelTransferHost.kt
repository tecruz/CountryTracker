package com.tecruz.countrytracker.features.traveltransfer.presentation

import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Suggested export name using the local calendar date and locale-independent digits. */
internal fun exportFileName(nowMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
    // SimpleDateFormat exists on API 24; Locale.US keeps ASCII digits in every locale.
    val format = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    format.timeZone = timeZone
    return "country-tracker-${format.format(Date(nowMillis))}.json"
}

/**
 * Destination-scoped owner of the SAF launcher registrations and the transfer
 * dialogs. It lives at the list destination, outside pager pages, menus and
 * dialogs, so its registrations survive tab and dialog changes.
 */
@Composable
fun TravelTransferHost(
    state: TravelTransferState,
    events: Flow<TravelTransferEvent>,
    onAction: (TravelTransferAction) -> Unit,
    allCountries: List<CountryListItem>,
    modifier: Modifier = Modifier,
    nowMillis: () -> Long = { System.currentTimeMillis() },
) {
    val registryOwner = LocalActivityResultRegistryOwner.current
    val latestOnAction by rememberUpdatedState(onAction)
    if (registryOwner != null) {
        val registry = registryOwner.activityResultRegistry
        val coordinator = remember(registry) {
            TravelPickerCoordinator(
                registry = registry,
                onResult = { kind, identity, result ->
                    latestOnAction(
                        TravelTransferAction.OnPickerResult(kind, identity, result),
                    )
                },
                onLaunchFailure = { kind, identity ->
                    latestOnAction(TravelTransferAction.OnPickerLaunchFailed(kind, identity))
                },
            )
        }
        val awaiting = state.awaitingPicker

        DisposableEffect(coordinator) {
            onDispose { coordinator.unregisterAll() }
        }
        DisposableEffect(awaiting?.identity) {
            if (awaiting != null) coordinator.register(awaiting.kind, awaiting.identity)
            onDispose {
                if (awaiting != null) coordinator.unregister(awaiting.identity)
            }
        }
        LaunchedEffect(events, coordinator) {
            events.collect { event ->
                when (event) {
                    is TravelTransferEvent.LaunchExportPicker -> coordinator.launch(
                        PickerKind.EXPORT,
                        event.identity,
                        exportFileName(nowMillis()),
                    )
                    is TravelTransferEvent.LaunchImportPicker -> coordinator.launch(
                        PickerKind.IMPORT,
                        event.identity,
                        suggestedName = "",
                    )
                }
            }
        }
    }

    TravelTransferDialogs(
        state = state,
        onAction = onAction,
        allCountries = allCountries,
        modifier = modifier,
    )
}
