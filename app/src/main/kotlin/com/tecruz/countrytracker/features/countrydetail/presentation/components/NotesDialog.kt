package com.tecruz.countrytracker.features.countrydetail.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.actionOnSurface
import com.tecruz.countrytracker.core.designsystem.errorOnSurface
import com.tecruz.countrytracker.core.designsystem.outlineOnSurface
import com.tecruz.countrytracker.core.domain.model.Country
import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.core.presentation.resolve

@Composable
fun NotesDialog(
    currentNotes: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    isSaving: Boolean = false,
    saveError: UiText? = null,
    draft: String? = null,
    onDraftChange: ((String) -> Unit)? = null,
) {
    // Uncontrolled by default: initialize once per editing session so Room emissions
    // of the persisted notes cannot replace an open draft. A caller that hoists the
    // draft (to keep it across a temporary read failure) passes both [draft] and
    // [onDraftChange] and owns the state instead.
    //
    // Kept outside the dialog window so the draft survives configuration changes.
    var internalDraft by rememberSaveable { mutableStateOf(currentNotes) }
    val controlledDraft = draft?.takeIf { onDraftChange != null }
    val effectiveDraft = controlledDraft ?: internalDraft
    val updateDraft: (String) -> Unit = { newValue ->
        if (controlledDraft != null) {
            onDraftChange?.invoke(newValue)
        } else {
            internalDraft = newValue
        }
    }

    BasicAlertDialog(onDismissRequest = { if (!isSaving) onDismiss() }) {
        NotesDialogContent(
            notes = effectiveDraft,
            onNotesChange = updateDraft,
            onDismiss = onDismiss,
            onSave = { onSave(effectiveDraft) },
            isSaving = isSaving,
            saveError = saveError,
        )
    }
}

/**
 * Dialog body extracted so JVM tests can constrain its available size directly
 * instead of relying on a separate dialog window.
 */
@Composable
internal fun NotesDialogContent(
    notes: String,
    onNotesChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    isSaving: Boolean = false,
    saveError: UiText? = null,
) {
    val maxLength = Country.MAX_NOTES_LENGTH
    val isOverLimit = notes.length > maxLength
    val countDescription = stringResource(
        R.string.notes_character_count_description,
        notes.length,
        maxLength,
    )
    val colorScheme = MaterialTheme.colorScheme

    Surface(
        modifier = modifier
            .fillMaxWidth()
            // safeDrawing already includes the IME, so insets are applied once.
            .windowInsetsPadding(WindowInsets.safeDrawing),
        shape = RoundedCornerShape(28.dp),
        color = colorScheme.surface,
        tonalElevation = 0.dp,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            NotesDialogLayout(
                notes = notes,
                onNotesChange = onNotesChange,
                validation = NotesValidation(
                    maxLength = maxLength,
                    isOverLimit = isOverLimit,
                    countDescription = countDescription,
                ),
                onDismiss = onDismiss,
                onSave = onSave,
                availableHeight = maxHeight,
                saveStatus = NotesSaveStatus(isSaving = isSaving, saveError = saveError),
            )
        }
    }
}

private data class NotesValidation(val maxLength: Int, val isOverLimit: Boolean, val countDescription: String)

private data class NotesSaveStatus(val isSaving: Boolean, val saveError: UiText?)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotesDialogLayout(
    notes: String,
    onNotesChange: (String) -> Unit,
    validation: NotesValidation,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    availableHeight: Dp,
    saveStatus: NotesSaveStatus,
) {
    val isSaving = saveStatus.isSaving
    val saveError = saveStatus.saveError
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val density = LocalDensity.current
    val savingLabel = stringResource(R.string.content_desc_saving)

    val horizontalPadding = 24.dp
    val verticalPadding = 24.dp
    val spacing = 8.dp
    val fieldChrome = 32.dp
    val titleHeight = with(density) { typography.headlineSmall.lineHeight.toDp() }
    val supportingHeight = with(density) { typography.bodySmall.lineHeight.toDp() }
    val actionHeight = maxOf(48.dp, with(density) { typography.labelLarge.lineHeight.toDp() } + 16.dp)
    val lineHeight = with(density) { typography.bodyLarge.lineHeight.toDp() }

    val reservedHeight = verticalPadding * 2 + titleHeight + supportingHeight + actionHeight + spacing * 4
    val editorSpace = (availableHeight - reservedHeight).coerceAtLeast(0.dp)
    val lineCount = ((editorSpace - fieldChrome) / lineHeight).toInt().coerceIn(1, 10)

    val actionColor = colorScheme.actionOnSurface
    val errorColor = colorScheme.errorOnSurface
    val outlineColor = colorScheme.outlineOnSurface

    Column(
        modifier = Modifier
            .fillMaxWidth()
            // Always scrollable: the one-line estimate below can be exceeded by
            // wrapped titles, validation messages, save errors and stacked
            // actions, so only the actual measured overflow should decide what
            // is reachable.
            // The editor keeps its own bounded scroll because maxLines caps it.
            .verticalScroll(rememberScrollState())
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
        Text(
            text = stringResource(R.string.edit_notes),
            style = typography.headlineSmall,
            color = colorScheme.onSurface,
        )
        OutlinedTextField(
            value = notes,
            onValueChange = onNotesChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = !isSaving,
            label = { Text(stringResource(R.string.notes_field_label)) },
            placeholder = { Text(stringResource(R.string.notes_placeholder)) },
            minLines = 1,
            maxLines = lineCount,
            shape = RoundedCornerShape(12.dp),
            isError = validation.isOverLimit,
            supportingText = {
                Text(
                    text = if (validation.isOverLimit) {
                        stringResource(R.string.error_notes_too_long, validation.maxLength)
                    } else {
                        stringResource(R.string.notes_character_count, notes.length, validation.maxLength)
                    },
                    color = if (validation.isOverLimit) errorColor else colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { contentDescription = validation.countDescription },
                )
            },
            // Every Material state is pinned explicitly: leaving one to the
            // defaults could reintroduce a low-contrast combination.
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = colorScheme.onSurface,
                unfocusedTextColor = colorScheme.onSurface,
                disabledTextColor = colorScheme.onSurface,
                errorTextColor = colorScheme.onSurface,
                cursorColor = actionColor,
                errorCursorColor = errorColor,
                focusedBorderColor = actionColor,
                unfocusedBorderColor = outlineColor,
                disabledBorderColor = outlineColor,
                errorBorderColor = errorColor,
                focusedLabelColor = colorScheme.onSurfaceVariant,
                unfocusedLabelColor = colorScheme.onSurfaceVariant,
                disabledLabelColor = colorScheme.onSurfaceVariant,
                errorLabelColor = errorColor,
                focusedPlaceholderColor = colorScheme.onSurfaceVariant,
                unfocusedPlaceholderColor = colorScheme.onSurfaceVariant,
                disabledPlaceholderColor = colorScheme.onSurfaceVariant,
                errorPlaceholderColor = colorScheme.onSurfaceVariant,
                focusedSupportingTextColor = colorScheme.onSurfaceVariant,
                unfocusedSupportingTextColor = colorScheme.onSurfaceVariant,
                disabledSupportingTextColor = colorScheme.onSurfaceVariant,
                errorSupportingTextColor = errorColor,
            ),
        )
        if (saveError != null) {
            Text(
                text = saveError.resolve(),
                color = errorColor,
                style = typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            TextButton(
                onClick = onDismiss,
                enabled = !isSaving,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.cancel), color = actionColor)
            }
            TextButton(
                onClick = onSave,
                enabled = !validation.isOverLimit && !isSaving,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .size(20.dp)
                            .semantics { contentDescription = savingLabel },
                        strokeWidth = 2.dp,
                        // actionOnSurface is resolved against the dialog surface,
                        // so the indicator keeps at least 3:1 there.
                        color = actionColor,
                    )
                } else {
                    Text(
                        stringResource(R.string.save),
                        color = if (validation.isOverLimit) colorScheme.onSurfaceVariant else actionColor,
                    )
                }
            }
        }
    }
}
