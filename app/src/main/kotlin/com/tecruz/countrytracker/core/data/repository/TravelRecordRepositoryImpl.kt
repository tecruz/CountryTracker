package com.tecruz.countrytracker.core.data.repository

import androidx.room.withTransaction
import com.tecruz.countrytracker.core.data.database.CountryDao
import com.tecruz.countrytracker.core.data.database.CountryDatabase
import com.tecruz.countrytracker.core.data.database.PersonalRecordRow
import com.tecruz.countrytracker.core.data.datasource.DocumentAccessException
import com.tecruz.countrytracker.core.data.datasource.TravelDocumentStore
import com.tecruz.countrytracker.core.data.transfer.TravelExchangeCodec
import com.tecruz.countrytracker.core.data.transfer.TravelExchangeContract
import com.tecruz.countrytracker.core.data.transfer.TravelExchangeError
import com.tecruz.countrytracker.core.data.transfer.TravelExchangeException
import com.tecruz.countrytracker.core.data.transfer.TravelExchangeRecord
import com.tecruz.countrytracker.core.data.transfer.TravelExchangeV1
import com.tecruz.countrytracker.core.domain.EmptyResult
import com.tecruz.countrytracker.core.domain.Result
import com.tecruz.countrytracker.core.domain.TravelWriteGate
import com.tecruz.countrytracker.core.domain.repository.CountryRepository
import com.tecruz.countrytracker.core.util.DispatcherProvider
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportMode
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportOperation
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportPlanner
import com.tecruz.countrytracker.features.traveltransfer.domain.PersonalRecord
import com.tecruz.countrytracker.features.traveltransfer.domain.TransferError
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelDocument
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelImportPreview
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelRecord
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelRecordRepository
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/**
 * Transfer orchestration over the singleton database, catalog readiness, guarded country writes
 * and the shared write gate.
 *
 * Every database failure inside apply escapes [CountryDatabase.withTransaction]; translation to
 * a domain failure happens only after the transaction has rolled back.
 */
class TravelRecordRepositoryImpl(
    private val database: CountryDatabase,
    private val countryDao: CountryDao,
    private val countryRepository: CountryRepository,
    private val catalogReadiness: CatalogReadiness,
    private val documentStore: TravelDocumentStore,
    private val writeGate: TravelWriteGate,
    private val dispatcherProvider: DispatcherProvider,
    private val planner: ImportPlanner = ImportPlanner(),
    private val codec: TravelExchangeCodec = TravelExchangeCodec(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) : TravelRecordRepository {

    override suspend fun export(document: TravelDocument): Result<Int, TransferError> {
        if (writeGate.hasActiveEditingQueues) return Result.Failure(TransferError.EditInProgress)
        val snapshot = when (val loaded = loadSnapshot()) {
            is Result.Failure -> return Result.Failure(loaded.error)
            is Result.Success -> loaded.data
        }
        val records = snapshot.visitedRecords.map {
            TravelExchangeRecord(
                code = it.code,
                visited = true,
                visitedDate = checkNotNull(it.visitedDate),
                notes = it.notes,
                rating = it.rating,
            )
        }
        val payload = try {
            withContext(dispatcherProvider.default) {
                codec.encode(records = records, exportedAt = clock())
            }
        } catch (failure: TravelExchangeException) {
            return Result.Failure(failure.error.toTransferError())
        }
        return try {
            withContext(dispatcherProvider.io) { documentStore.write(document.location, payload) }
            Result.Success(records.size)
        } catch (failure: DocumentAccessException) {
            Result.Failure(failure.toTransferError(forWrite = true))
        }
    }

    override suspend fun preview(document: TravelDocument): Result<TravelImportPreview, TransferError> {
        val exchange = when (val read = readExchange(document)) {
            is Result.Failure -> return read
            is Result.Success -> read.data
        }
        val snapshot = when (val loaded = loadSnapshot()) {
            is Result.Failure -> return loaded
            is Result.Success -> loaded.data
        }
        val records = exchange.records.map {
            TravelRecord(
                code = it.code,
                visitedDate = it.visitedDate,
                notes = it.notes,
                rating = it.rating,
            )
        }
        val preview = TravelImportPreview(records = records, baseline = snapshot)
        return when (val issue = preview.firstIssue()) {
            null -> Result.Success(preview)
            else -> Result.Failure(issue)
        }
    }

    private suspend fun readExchange(document: TravelDocument): Result<TravelExchangeV1, TransferError> {
        val bytes = try {
            withContext(dispatcherProvider.io) {
                documentStore.read(document.location, TravelExchangeContract.MAX_FILE_BYTES)
            }
        } catch (failure: DocumentAccessException) {
            return Result.Failure(failure.toTransferError(forWrite = false))
        }
        return try {
            Result.Success(withContext(dispatcherProvider.default) { codec.decode(bytes) })
        } catch (failure: TravelExchangeException) {
            Result.Failure(failure.error.toTransferError())
        }
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    // Transaction boundary: any database failure rolls back and becomes a typed failure.
    override suspend fun apply(preview: TravelImportPreview, mode: ImportMode): EmptyResult<TransferError> {
        val lease = writeGate.tryAcquireImport()
            ?: return Result.Failure(
                if (writeGate.isImportActive) TransferError.ImportInProgress else TransferError.EditInProgress,
            )
        try {
            if (!ensureCatalogAvailable()) return Result.Failure(TransferError.CatalogUnavailable)
            return try {
                database.withTransaction { applyInTransaction(preview, mode) }
                Result.Success(Unit)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (abort: TransferAbort) {
                Result.Failure(abort.error)
            } catch (failure: Exception) {
                Result.Failure(TransferError.DatabaseFailure)
            }
        } finally {
            lease.release()
        }
    }

    private suspend fun applyInTransaction(preview: TravelImportPreview, mode: ImportMode) {
        // Revalidate a defensive snapshot instead of trusting a preview that may have been
        // forged or outlived its creator; nothing is written before this succeeds.
        val records = preview.records.toList()
        val baseline = TravelSnapshot(preview.baseline.records.toList())
        TravelImportPreview(records, baseline).firstIssue()?.let { throw TransferAbort(it) }
        val snapshot = readValidSnapshotInTransaction()
        if (snapshot != baseline) throw TransferAbort(TransferError.DataChanged)
        val plan = planner.plan(records, snapshot, mode)
        if (mode == ImportMode.REPLACE && !plan.replaceAllowed) {
            throw TransferAbort(TransferError.ReplaceNotAllowed)
        }
        for (operation in plan.operations) {
            when (operation) {
                is ImportOperation.Add -> countryRepository.markAsVisited(
                    operation.code,
                    operation.record.visitedDate,
                    operation.record.notes,
                    operation.record.rating,
                )
                is ImportOperation.Overwrite -> overwrite(operation)
                is ImportOperation.Remove -> countryRepository.markAsUnvisited(operation.code)
            }
        }
    }

    private suspend fun readValidSnapshotInTransaction(): TravelSnapshot {
        val rows = countryDao.getPersonalRecords()
        if (rows.isEmpty()) throw TransferAbort(TransferError.CatalogUnavailable)
        val snapshot = rows.toSnapshot()
        if (snapshot.firstIssue() != null) throw TransferAbort(TransferError.InvalidLocalRecords)
        return snapshot
    }

    /** Updates only fields whose personal value differs, in a stable order. */
    private suspend fun overwrite(operation: ImportOperation.Overwrite) {
        val local = operation.local
        val imported = operation.record
        if (local.visitedDate != imported.visitedDate) {
            countryRepository.updateVisitDate(imported.code, imported.visitedDate)
        }
        if (local.notes != imported.notes) {
            countryRepository.updateNotes(imported.code, imported.notes)
        }
        if (local.rating != imported.rating) {
            countryRepository.updateRating(imported.code, imported.rating)
        }
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    // Database reads at the repository boundary become a typed failure; nothing is logged.
    private suspend fun loadSnapshot(): Result<TravelSnapshot, TransferError> {
        if (!ensureCatalogAvailable()) return Result.Failure(TransferError.CatalogUnavailable)
        val rows = try {
            countryDao.getPersonalRecords()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            return Result.Failure(TransferError.DatabaseFailure)
        }
        if (rows.isEmpty()) return Result.Failure(TransferError.CatalogUnavailable)
        val snapshot = rows.toSnapshot()
        return if (snapshot.firstIssue() == null) {
            Result.Success(snapshot)
        } else {
            Result.Failure(TransferError.InvalidLocalRecords)
        }
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    // Readiness failure is reported as an unavailable catalog; nothing is logged.
    private suspend fun ensureCatalogAvailable(): Boolean = try {
        catalogReadiness.ensureAvailable(retry = false)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        false
    }

    private fun List<PersonalRecordRow>.toSnapshot(): TravelSnapshot = TravelSnapshot(
        map { row ->
            PersonalRecord(
                code = row.code,
                visited = row.visited,
                visitedDate = row.visitedDate,
                notes = row.notes,
                rating = row.rating,
            )
        },
    )

    private fun TravelExchangeError.toTransferError(): TransferError = when (this) {
        TravelExchangeError.TOO_LARGE,
        TravelExchangeError.TOO_COMPLEX,
        -> TransferError.FileTooLarge
        TravelExchangeError.INVALID_ENCODING -> TransferError.InvalidEncoding
        TravelExchangeError.INVALID_JSON -> TransferError.InvalidJson
        TravelExchangeError.WRONG_FORMAT -> TransferError.WrongFormat
        TravelExchangeError.UNSUPPORTED_VERSION -> TransferError.UnsupportedVersion
        TravelExchangeError.INVALID_RECORD -> TransferError.InvalidRecord
        TravelExchangeError.DUPLICATE_CODE -> TransferError.DuplicateCode
        TravelExchangeError.DUPLICATE_MEMBER -> TransferError.DuplicateMember
    }

    private fun DocumentAccessException.toTransferError(forWrite: Boolean): TransferError = when (this) {
        is DocumentAccessException.TooLarge -> TransferError.FileTooLarge
        is DocumentAccessException.Read -> TransferError.DocumentReadFailed
        is DocumentAccessException.Write -> TransferError.DocumentWriteFailed
        is DocumentAccessException.Timeout -> if (forWrite) {
            TransferError.DocumentWriteFailed
        } else {
            TransferError.DocumentReadFailed
        }
    }

    private class TransferAbort(val error: TransferError) : Exception()
}
