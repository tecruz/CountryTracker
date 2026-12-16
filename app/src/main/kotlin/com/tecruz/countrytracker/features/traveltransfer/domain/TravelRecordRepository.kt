package com.tecruz.countrytracker.features.traveltransfer.domain

import com.tecruz.countrytracker.core.domain.EmptyResult

/**
 * An opaque document location. The SAF adapter owns the Android URI representation.
 */
@JvmInline
value class TravelDocument(val location: String)

/** Fully validated import input retained in memory until cancellation or apply. */
data class TravelImportPreview(val records: List<TravelRecord>, val baseline: TravelSnapshot)

/**
 * Export, preview and apply orchestration for personal travel records.
 *
 * Preview validates the document completely before reading the database snapshot. Apply
 * re-reads and compares the baseline inside one database transaction, so a stale confirmation
 * can never overwrite newer personal values.
 */
interface TravelRecordRepository {
    suspend fun export(document: TravelDocument): EmptyResult<TransferError>

    suspend fun preview(
        document: TravelDocument,
    ): com.tecruz.countrytracker.core.domain.Result<TravelImportPreview, TransferError>

    suspend fun apply(preview: TravelImportPreview, mode: ImportMode): EmptyResult<TransferError>
}
