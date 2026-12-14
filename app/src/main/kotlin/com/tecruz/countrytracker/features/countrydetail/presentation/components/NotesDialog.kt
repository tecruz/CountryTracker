package com.tecruz.countrytracker.features.countrydetail.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.OnSurface
import com.tecruz.countrytracker.core.designsystem.OnSurfaceVariant
import com.tecruz.countrytracker.core.designsystem.PrimaryGreen
import com.tecruz.countrytracker.core.designsystem.Surface
import com.tecruz.countrytracker.core.domain.model.Country

@Composable
fun NotesDialog(currentNotes: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    // rememberSaveable keeps the draft through configuration changes.
    var tempNotes by rememberSaveable(currentNotes) { mutableStateOf(currentNotes) }
    val maxLength = Country.MAX_NOTES_LENGTH
    val isOverLimit = tempNotes.length > maxLength
    val countDescription = stringResource(
        R.string.notes_character_count_description,
        tempNotes.length,
        maxLength,
    )
    val isCompactHeight = LocalConfiguration.current.screenHeightDp < 480
    val minLines = if (isCompactHeight) 3 else 5
    val maxLines = if (isCompactHeight) 6 else 10

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding(),
        title = { Text(stringResource(R.string.edit_notes), color = OnSurface) },
        text = {
            // The text area scrolls so the title, counter and actions stay reachable
            // when the keyboard shrinks the dialog window.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = if (isCompactHeight) 220.dp else 400.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = tempNotes,
                    onValueChange = { newValue ->
                        tempNotes = newValue
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 150.dp),
                    label = { Text(stringResource(R.string.notes_field_label)) },
                    placeholder = { Text(stringResource(R.string.notes_placeholder)) },
                    minLines = minLines,
                    maxLines = maxLines,
                    shape = RoundedCornerShape(12.dp),
                    isError = isOverLimit,
                    supportingText = {
                        Text(
                            text = if (isOverLimit) {
                                stringResource(R.string.error_notes_too_long, maxLength)
                            } else {
                                stringResource(R.string.notes_character_count, tempNotes.length, maxLength)
                            },
                            color = if (isOverLimit) MaterialTheme.colorScheme.error else OnSurfaceVariant,
                            modifier = Modifier.semantics { contentDescription = countDescription },
                        )
                    },
                    // The dialog surface is light in both themes, so text and
                    // supporting colors are pinned rather than inherited.
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = if (isOverLimit) MaterialTheme.colorScheme.error else PrimaryGreen,
                        errorBorderColor = MaterialTheme.colorScheme.error,
                        focusedTextColor = OnSurface,
                        unfocusedTextColor = OnSurface,
                        cursorColor = PrimaryGreen,
                        focusedLabelColor = OnSurfaceVariant,
                        unfocusedLabelColor = OnSurfaceVariant,
                        focusedPlaceholderColor = OnSurfaceVariant,
                        unfocusedPlaceholderColor = OnSurfaceVariant,
                        focusedSupportingTextColor = OnSurfaceVariant,
                        unfocusedSupportingTextColor = OnSurfaceVariant,
                    ),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(tempNotes)
                    onDismiss()
                },
                enabled = !isOverLimit,
            ) {
                Text(
                    stringResource(R.string.save),
                    color = if (isOverLimit) OnSurfaceVariant else PrimaryGreen,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel), color = PrimaryGreen)
            }
        },
        containerColor = Surface,
    )
}
