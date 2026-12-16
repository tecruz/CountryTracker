package com.tecruz.countrytracker.features.traveltransfer.domain

import com.tecruz.countrytracker.core.domain.EmptyResult
import java.util.Collections

/**
 * An opaque document location. The SAF adapter owns the Android URI representation.
 */
@JvmInline
value class TravelDocument(val location: String)

/**
 * Fully validated import input retained in memory until cancellation or apply.
 *
 * The collections are defensive snapshots: mutating a list after construction cannot change
 * this preview. There is no generated `copy`, and [TravelRecordRepository.apply] validates the
 * snapshot again before planning any write, so an invalid or forged preview cannot persist
 * records or a baseline it was not created with.
 */
class TravelImportPreview internal constructor(records: List<TravelRecord>, baseline: TravelSnapshot) {
    val records: List<TravelRecord> = Collections.unmodifiableList(records.toList())
    val baseline: TravelSnapshot = TravelSnapshot(Collections.unmodifiableList(baseline.records.toList()))

    /** Returns the first reason this preview cannot be applied, or null when it is safe. */
    internal fun firstIssue(): TransferError? {
        val codes = HashSet<String>(records.size)
        for (record in records) {
            if (!record.isValid()) return TransferError.InvalidRecord
            if (!codes.add(record.code)) return TransferError.DuplicateCode
        }
        return if (baseline.firstIssue() == null) null else TransferError.DataChanged
    }
}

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
