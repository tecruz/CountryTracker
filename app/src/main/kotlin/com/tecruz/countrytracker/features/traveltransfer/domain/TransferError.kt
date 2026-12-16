package com.tecruz.countrytracker.features.traveltransfer.domain

import com.tecruz.countrytracker.core.domain.Error

/**
 * Typed failures of travel-record export and import.
 *
 * The types never carry document contents, notes, URIs or parser messages, so they can be mapped
 * to localized presentation text without leaking personal data.
 */
sealed interface TransferError : Error {
    /** No system document picker could handle the request. */
    data object PickerUnavailable : TransferError

    /** The selected document could not be opened or read completely. */
    data object DocumentReadFailed : TransferError

    /** The destination document could not be opened, written, flushed or closed. */
    data object DocumentWriteFailed : TransferError

    /** The document, record count or structural complexity exceeds the v1 limits. */
    data object FileTooLarge : TransferError

    /** The document is not strict UTF-8. */
    data object InvalidEncoding : TransferError

    /** The document is not strict, complete JSON. */
    data object InvalidJson : TransferError

    /** The document does not identify itself as a Country Tracker travel-record exchange. */
    data object WrongFormat : TransferError

    /** The document is a well-formed exchange of an unsupported version. */
    data object UnsupportedVersion : TransferError

    /** A required field is missing, has the wrong type or is outside its allowed range. */
    data object InvalidRecord : TransferError

    /** Two imported records use the same country code. */
    data object DuplicateCode : TransferError

    /** Two JSON members of the same object resolve to the same name. */
    data object DuplicateMember : TransferError

    /** The persisted local records are internally inconsistent. */
    data object InvalidLocalRecords : TransferError

    /** The country catalog is unavailable or unexpectedly empty. */
    data object CatalogUnavailable : TransferError

    /** Reading or writing the local database failed. */
    data object DatabaseFailure : TransferError

    /** The local records changed after the import preview was confirmed. */
    data object DataChanged : TransferError

    /** A visit edit is still being persisted. */
    data object EditInProgress : TransferError

    /** An import currently owns exclusive access. */
    data object ImportInProgress : TransferError

    /** Replace is not allowed for this document (unknown code or empty file). */
    data object ReplaceNotAllowed : TransferError

    /** Completion could not be established; the user must review the current records. */
    data object UncertainCompletion : TransferError
}
