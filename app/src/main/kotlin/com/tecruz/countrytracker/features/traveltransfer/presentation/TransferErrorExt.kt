package com.tecruz.countrytracker.features.traveltransfer.presentation

import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.features.traveltransfer.domain.TransferError

/**
 * Maps a typed transfer failure to localized presentation text.
 *
 * Every branch is explicit so a new domain error cannot silently fall back to
 * a generic message. The mapping never carries document contents or provider
 * messages.
 */
// One branch per sealed error is the exhaustive, reviewable mapping; splitting it would hide
// which error uses which message.
@Suppress("CyclomaticComplexMethod")
fun TransferError.toUiText(): UiText = when (this) {
    TransferError.PickerUnavailable -> UiText.StringResource(R.string.transfer_error_picker_unavailable)
    TransferError.DocumentReadFailed -> UiText.StringResource(R.string.transfer_error_read)
    TransferError.DocumentWriteFailed -> UiText.StringResource(R.string.transfer_error_write)
    TransferError.FileTooLarge -> UiText.StringResource(R.string.transfer_error_too_large)
    TransferError.InvalidEncoding -> UiText.StringResource(R.string.transfer_error_encoding)
    TransferError.InvalidJson -> UiText.StringResource(R.string.transfer_error_json)
    TransferError.WrongFormat -> UiText.StringResource(R.string.transfer_error_format)
    TransferError.UnsupportedVersion -> UiText.StringResource(R.string.transfer_error_version)
    TransferError.InvalidRecord -> UiText.StringResource(R.string.transfer_error_record)
    TransferError.DuplicateCode -> UiText.StringResource(R.string.transfer_error_duplicate_code)
    TransferError.DuplicateMember -> UiText.StringResource(R.string.transfer_error_duplicate_member)
    TransferError.InvalidLocalRecords -> UiText.StringResource(R.string.transfer_error_local_records)
    TransferError.CatalogUnavailable -> UiText.StringResource(R.string.transfer_error_catalog)
    TransferError.DatabaseFailure -> UiText.StringResource(R.string.transfer_error_database)
    TransferError.DataChanged -> UiText.StringResource(R.string.transfer_error_changed)
    TransferError.EditInProgress -> UiText.StringResource(R.string.transfer_error_edit_in_progress)
    TransferError.ImportInProgress -> UiText.StringResource(R.string.transfer_error_import_in_progress)
    TransferError.ReplaceNotAllowed -> UiText.StringResource(R.string.transfer_error_replace_not_allowed)
    TransferError.UncertainCompletion -> UiText.StringResource(R.string.transfer_error_uncertain)
}

/** Localized text for a terminal failure, including interrupted operations. */
fun TravelFailure.toUiText(): UiText = when (this) {
    is TravelFailure.Error -> error.toUiText()
    is TravelFailure.Interrupted -> when (operation) {
        TransferOperation.EXPORT -> UiText.StringResource(R.string.transfer_interrupted_export)
        TransferOperation.IMPORT -> UiText.StringResource(R.string.transfer_interrupted_import)
    }
}
