package com.tecruz.countrytracker.features.traveltransfer.domain

enum class ImportMode {
    MERGE,
    REPLACE,
}

/** A country visited both locally and in the imported file with different personal values. */
data class ImportConflict(val local: PersonalRecord, val imported: TravelRecord) {
    val dateChanged: Boolean get() = local.visitedDate != imported.visitedDate
    val notesChanged: Boolean get() = local.notes != imported.notes
    val ratingChanged: Boolean get() = local.rating != imported.rating
}

/** One deterministic database mutation of an import plan. */
sealed interface ImportOperation {
    val code: String

    data class Add(val record: TravelRecord) : ImportOperation {
        override val code: String get() = record.code
    }

    data class Overwrite(val local: PersonalRecord, val record: TravelRecord) : ImportOperation {
        override val code: String get() = record.code
    }

    data class Remove(val local: PersonalRecord) : ImportOperation {
        override val code: String get() = local.code
    }
}

/**
 * Pure, immutable preview of one import mode against one complete local baseline.
 */
data class ImportPlan(
    val mode: ImportMode,
    val importedRecords: List<TravelRecord>,
    val baseline: TravelSnapshot,
    val recognized: List<TravelRecord>,
    val unknownCodes: List<String>,
    val additions: List<TravelRecord>,
    val identical: List<TravelRecord>,
    val conflicts: List<ImportConflict>,
    val replacements: List<TravelRecord>,
    val removals: List<PersonalRecord>,
    val replaceAllowed: Boolean,
) {

    val operations: List<ImportOperation>
        get() = when (mode) {
            ImportMode.MERGE -> additions.map { ImportOperation.Add(it) }
            ImportMode.REPLACE ->
                (
                    additions.map { ImportOperation.Add(it) } +
                        replacements.map { replacement ->
                            ImportOperation.Overwrite(
                                local = checkNotNull(baseline.recordFor(replacement.code)),
                                record = replacement,
                            )
                        } +
                        removals.map { ImportOperation.Remove(it) }
                    )
        }.sortedBy { it.code }

    val canApply: Boolean
        get() = when (mode) {
            ImportMode.MERGE -> recognized.isNotEmpty() && operations.isNotEmpty()
            ImportMode.REPLACE -> replaceAllowed && recognized.isNotEmpty() && operations.isNotEmpty()
        }
}
