package com.tecruz.countrytracker.features.traveltransfer.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.presentation.CountryLocalization
import com.tecruz.countrytracker.core.presentation.currentLocale
import com.tecruz.countrytracker.core.presentation.rememberCountryNameOverrides
import com.tecruz.countrytracker.core.presentation.resolve
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportMode

/**
 * All transfer dialogs for one state. Kept separate from the picker host so
 * the workflows can be tested directly with a state and an action callback.
 */
@Composable
fun TravelTransferDialogs(
    state: TravelTransferState,
    onAction: (TravelTransferAction) -> Unit,
    allCountries: List<CountryListItem>,
    modifier: Modifier = Modifier,
) {
    when (state) {
        TravelTransferState.Idle -> Unit
        TravelTransferState.ExportWarning -> ExportWarningDialog(onAction, modifier)
        is TravelTransferState.AwaitingExportDocument -> PickerWaitingDialog(state, onAction, modifier)
        TravelTransferState.Exporting -> ProgressDialog(
            label = stringResource(R.string.transfer_exporting),
            modifier = modifier,
            onCancel = { onAction(TravelTransferAction.OnDismiss) },
        )
        is TravelTransferState.AwaitingImportDocument -> PickerWaitingDialog(state, onAction, modifier)
        TravelTransferState.ReadingImport -> ProgressDialog(
            label = stringResource(R.string.transfer_reading),
            modifier = modifier,
            onCancel = { onAction(TravelTransferAction.OnDismiss) },
        )
        is TravelTransferState.Preview -> ImportPreviewDialog(state, allCountries, onAction, modifier)
        is TravelTransferState.ConfirmReplace -> ConfirmReplaceDialog(state, onAction, modifier)
        TravelTransferState.Applying -> ProgressDialog(
            label = stringResource(R.string.transfer_applying),
            modifier = modifier,
        )
        is TravelTransferState.ExportSucceeded -> OutcomeDialog(
            title = stringResource(R.string.transfer_export_success_title),
            message = pluralStringResource(
                R.plurals.transfer_export_success_count,
                state.recordCount,
                state.recordCount,
            ),
            onAction = onAction,
            modifier = modifier,
        )
        is TravelTransferState.ImportSucceeded -> ImportSuccessDialog(state, onAction, modifier)
        is TravelTransferState.Failed -> FailureDialog(state, onAction, modifier)
    }
}

@Composable
private fun ExportWarningDialog(onAction: (TravelTransferAction) -> Unit, modifier: Modifier) {
    TransferAlertDialog(
        title = stringResource(R.string.transfer_export_warning_title),
        onDismissRequest = { onAction(TravelTransferAction.OnDismiss) },
        modifier = modifier,
        confirmButton = {
            TextButton(
                onClick = { onAction(TravelTransferAction.OnExportConfirmed) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.transfer_export_continue))
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onAction(TravelTransferAction.OnDismiss) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.cancel))
            }
        },
    ) {
        WarningParagraph(R.string.transfer_export_warning_includes)
        WarningParagraph(R.string.transfer_export_warning_not_encrypted)
        WarningParagraph(R.string.transfer_export_warning_cloud)
        WarningParagraph(R.string.transfer_export_warning_retention)
    }
}

@Composable
private fun PickerWaitingDialog(
    state: TravelTransferState,
    onAction: (TravelTransferAction) -> Unit,
    modifier: Modifier,
) {
    val restored = when (state) {
        is TravelTransferState.AwaitingExportDocument -> state.restored
        is TravelTransferState.AwaitingImportDocument -> state.restored
        else -> false
    }
    TransferAlertDialog(
        title = stringResource(R.string.transfer_picker_title),
        onDismissRequest = { onAction(TravelTransferAction.OnDismiss) },
        modifier = modifier,
        confirmButton = {
            TextButton(
                onClick = { onAction(TravelTransferAction.OnStartAgain) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.transfer_start_again))
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onAction(TravelTransferAction.OnDismiss) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.transfer_abandon))
            }
        },
    ) {
        Text(
            stringResource(
                if (restored) {
                    R.string.transfer_awaiting_picker_restored
                } else {
                    R.string.transfer_awaiting_picker
                },
            ),
        )
    }
}

@Composable
private fun ImportPreviewDialog(
    state: TravelTransferState.Preview,
    allCountries: List<CountryListItem>,
    onAction: (TravelTransferAction) -> Unit,
    modifier: Modifier,
) {
    val plan = state.plan
    val mergeSelected = state.mode == ImportMode.MERGE
    TransferAlertDialog(
        title = stringResource(R.string.transfer_preview_title),
        onDismissRequest = { onAction(TravelTransferAction.OnDismiss) },
        modifier = modifier,
        confirmButton = {
            TextButton(
                onClick = { onAction(TravelTransferAction.OnApply) },
                enabled = plan.canApply,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.transfer_apply))
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onAction(TravelTransferAction.OnDismiss) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.cancel))
            }
        },
    ) {
        CountLine(
            pluralStringResource(
                R.plurals.transfer_records_in_file,
                state.fileRecordCount,
                state.fileRecordCount,
            ),
        )
        CountLine(
            pluralStringResource(R.plurals.transfer_new_visits, plan.additions.size, plan.additions.size),
        )
        CountLine(
            pluralStringResource(
                R.plurals.transfer_different_visits,
                plan.conflicts.size,
                plan.conflicts.size,
            ),
        )
        CountLine(
            pluralStringResource(
                R.plurals.transfer_identical_visits,
                plan.identical.size,
                plan.identical.size,
            ),
        )
        if (plan.unknownCodes.isNotEmpty()) {
            CountLine(
                pluralStringResource(
                    R.plurals.transfer_unknown_countries,
                    plan.unknownCodes.size,
                    plan.unknownCodes.size,
                ),
            )
        }
        if (state.mode == ImportMode.REPLACE && plan.replaceAllowed) {
            CountLine(
                pluralStringResource(
                    R.plurals.transfer_overwrite_visits,
                    plan.replacements.size,
                    plan.replacements.size,
                ),
            )
            CountLine(
                pluralStringResource(R.plurals.transfer_remove_visits, plan.removals.size, plan.removals.size),
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        ModeRow(
            selected = mergeSelected,
            enabled = true,
            label = stringResource(R.string.transfer_mode_merge),
            description = stringResource(R.string.transfer_mode_merge_description),
            onSelect = { onAction(TravelTransferAction.OnModeSelected(ImportMode.MERGE)) },
        )
        ModeRow(
            selected = !mergeSelected,
            enabled = plan.replaceAllowed,
            label = stringResource(R.string.transfer_mode_replace),
            description = stringResource(R.string.transfer_mode_replace_description),
            onSelect = { onAction(TravelTransferAction.OnModeSelected(ImportMode.REPLACE)) },
        )
        if (!plan.replaceAllowed) {
            Text(
                text = stringResource(
                    if (state.fileRecordCount == 0) {
                        R.string.transfer_replace_unavailable_empty
                    } else {
                        R.string.transfer_replace_unavailable_unknown
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (mergeSelected && plan.operations.isEmpty() && state.replaceWouldChange) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.transfer_merge_no_changes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        AffectedCountries(
            codes = (plan.conflicts.map { it.imported.code } + plan.removals.map { it.code })
                .distinct()
                .sorted(),
            allCountries = allCountries,
        )
    }
}

@Composable
private fun AffectedCountries(codes: List<String>, allCountries: List<CountryListItem>) {
    if (codes.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    val locale = currentLocale()
    val overrides = rememberCountryNameOverrides()
    val names = remember(allCountries, locale, overrides) {
        allCountries.associate { country ->
            country.code to CountryLocalization.displayName(
                country.code,
                country.name,
                locale,
                overrides,
            )
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
    TextButton(
        onClick = { expanded = !expanded },
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Text(
            stringResource(
                if (expanded) R.string.transfer_hide_affected else R.string.transfer_show_affected,
                codes.size,
            ),
        )
    }
    if (expanded) {
        Column {
            codes.forEach { code ->
                Text(
                    text = "${names[code] ?: code} ($code)",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun ConfirmReplaceDialog(
    state: TravelTransferState.ConfirmReplace,
    onAction: (TravelTransferAction) -> Unit,
    modifier: Modifier,
) {
    val overwrite = pluralStringResource(
        R.plurals.transfer_overwrite_count,
        state.overwriteCount,
        state.overwriteCount,
    )
    val removal = pluralStringResource(
        R.plurals.transfer_remove_count,
        state.removalCount,
        state.removalCount,
    )
    TransferAlertDialog(
        title = stringResource(R.string.transfer_confirm_replace_title),
        onDismissRequest = { onAction(TravelTransferAction.OnReplaceCancelled) },
        modifier = modifier,
        confirmButton = {
            TextButton(
                onClick = { onAction(TravelTransferAction.OnReplaceConfirmed) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.transfer_mode_replace))
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onAction(TravelTransferAction.OnReplaceCancelled) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.cancel))
            }
        },
    ) {
        Text(stringResource(R.string.transfer_confirm_replace_summary, overwrite, removal))
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.transfer_confirm_replace_irreversible),
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun ImportSuccessDialog(
    state: TravelTransferState.ImportSucceeded,
    onAction: (TravelTransferAction) -> Unit,
    modifier: Modifier,
) {
    TransferAlertDialog(
        title = stringResource(R.string.transfer_import_success_title),
        onDismissRequest = { onAction(TravelTransferAction.OnDismissOutcome) },
        modifier = modifier,
        confirmButton = {
            TextButton(
                onClick = { onAction(TravelTransferAction.OnDismissOutcome) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.ok))
            }
        },
    ) {
        Text(
            pluralStringResource(R.plurals.transfer_imported_added, state.added, state.added),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        Text(pluralStringResource(R.plurals.transfer_imported_overwritten, state.overwritten, state.overwritten))
        Text(pluralStringResource(R.plurals.transfer_imported_removed, state.removed, state.removed))
    }
}

@Composable
private fun FailureDialog(
    state: TravelTransferState.Failed,
    onAction: (TravelTransferAction) -> Unit,
    modifier: Modifier,
) {
    val restart = state.restart
    TransferAlertDialog(
        title = stringResource(R.string.transfer_failure_title),
        onDismissRequest = { onAction(TravelTransferAction.OnDismiss) },
        modifier = modifier,
        confirmButton = {
            if (restart != null) {
                TextButton(
                    onClick = { onAction(TravelTransferAction.OnStartAgain) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.transfer_start_again))
                }
            } else {
                // An uncertain apply may already have committed: reviewing the
                // current records is the only safe follow-up, never a replay.
                TextButton(
                    onClick = { onAction(TravelTransferAction.OnDismissOutcome) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.transfer_review_records))
                }
            }
        },
        dismissButton = if (restart != null) {
            {
                TextButton(
                    onClick = { onAction(TravelTransferAction.OnDismiss) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.error_dismiss))
                }
            }
        } else {
            null
        },
    ) {
        Text(
            text = state.failure.toUiText().resolve(),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (state.documentMayBeIncomplete) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = stringResource(R.string.transfer_export_incomplete_document))
        }
    }
}

@Composable
private fun OutcomeDialog(
    title: String,
    message: String,
    onAction: (TravelTransferAction) -> Unit,
    modifier: Modifier,
) {
    TransferAlertDialog(
        title = title,
        onDismissRequest = { onAction(TravelTransferAction.OnDismissOutcome) },
        modifier = modifier,
        confirmButton = {
            TextButton(
                onClick = { onAction(TravelTransferAction.OnDismissOutcome) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.ok))
            }
        },
    ) {
        Text(
            text = message,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@Composable
private fun ProgressDialog(label: String, modifier: Modifier, onCancel: (() -> Unit)? = null) {
    TransferAlertDialog(
        title = stringResource(R.string.transfer_progress_title),
        onDismissRequest = { onCancel?.invoke() },
        modifier = modifier,
        properties = DialogProperties(
            dismissOnBackPress = onCancel != null,
            dismissOnClickOutside = onCancel != null,
        ),
        confirmButton = {
            if (onCancel != null) {
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.testTag("transfer_progress"),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Text(text = label)
        }
    }
}

@Composable
private fun ModeRow(selected: Boolean, enabled: Boolean, label: String, description: String, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onSelect,
            )
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(text = label, fontWeight = FontWeight.SemiBold)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CountLine(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun WarningParagraph(resourceId: Int) {
    Text(
        text = stringResource(resourceId),
        style = MaterialTheme.typography.bodyMedium,
    )
    Spacer(modifier = Modifier.height(8.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TransferAlertDialog(
    title: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    properties: DialogProperties = DialogProperties(),
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = modifier.widthIn(max = 560.dp),
        title = {
            Text(
                text = title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                content = content,
            )
        },
        confirmButton = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                confirmButton()
            }
        },
        dismissButton = dismissButton,
        properties = properties,
    )
}
