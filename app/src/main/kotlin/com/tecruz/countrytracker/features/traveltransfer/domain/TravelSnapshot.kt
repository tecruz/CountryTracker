package com.tecruz.countrytracker.features.traveltransfer.domain

/**
 * One persisted country row with its personal values and no catalog-owned metadata.
 */
data class PersonalRecord(
    val code: String,
    val visited: Boolean,
    val visitedDate: Long?,
    val notes: String,
    val rating: Int,
)

/** A reason why a persisted row cannot be trusted as a transfer baseline. */
enum class SnapshotIssue {
    INVALID_CODE,
    INVALID_VISITED_DATE,
    INVALID_NOTES,
    INVALID_RATING,
    INCONSISTENT_UNVISITED_VALUES,
}

/**
 * Complete persisted personal-record snapshot, ordered by country code.
 *
 * Known country codes are exactly the rows in this snapshot; historical catalog rows are kept
 * and remain valid import targets.
 */
data class TravelSnapshot(val records: List<PersonalRecord>) {

    val codes: Set<String> get() = records.asSequence().map { it.code }.toSet()

    val visitedRecords: List<PersonalRecord> get() = records.filter { it.visited }

    fun recordFor(code: String): PersonalRecord? = records.firstOrNull { it.code == code }

    /** Returns the first invariant violation, or null when every row is consistent. */
    fun firstIssue(): SnapshotIssue? = records.firstNotNullOfOrNull { record ->
        when {
            !TravelRecord.isValidCode(record.code) -> SnapshotIssue.INVALID_CODE
            !TravelRecord.isValidNotes(record.notes) -> SnapshotIssue.INVALID_NOTES
            !TravelRecord.isValidRating(record.rating) -> SnapshotIssue.INVALID_RATING
            record.visited -> {
                val date = record.visitedDate
                if (date == null || !TravelRecord.isValidVisitedDate(date)) {
                    SnapshotIssue.INVALID_VISITED_DATE
                } else {
                    null
                }
            }
            record.visitedDate != null || record.notes.isNotEmpty() || record.rating != 0 ->
                SnapshotIssue.INCONSISTENT_UNVISITED_VALUES
            else -> null
        }
    }

    companion object {
        val EMPTY = TravelSnapshot(emptyList())
    }
}
