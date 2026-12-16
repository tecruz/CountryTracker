package com.tecruz.countrytracker.features.traveltransfer.domain

/**
 * Builds import plans without touching persistence.
 *
 * Merge adds missing visits and keeps every existing local personal value. Replace makes local
 * visits match the recognized imported visits, including overwrites and removals. Unknown
 * codes are always reported and disable Replace; an empty file is a valid no-op.
 */
class ImportPlanner {

    fun plan(importedRecords: List<TravelRecord>, baseline: TravelSnapshot, mode: ImportMode): ImportPlan {
        val codes = baseline.codes
        val recognized = importedRecords.filter { it.code in codes }
        val unknownCodes = importedRecords.filterNot { it.code in codes }.map { it.code }.distinct()

        val additions = mutableListOf<TravelRecord>()
        val identical = mutableListOf<TravelRecord>()
        val conflicts = mutableListOf<ImportConflict>()

        for (imported in recognized) {
            val local = checkNotNull(baseline.recordFor(imported.code))
            if (!local.visited) {
                additions += imported
            } else if (
                local.visitedDate == imported.visitedDate &&
                local.notes == imported.notes &&
                local.rating == imported.rating
            ) {
                identical += imported
            } else {
                conflicts += ImportConflict(local = local, imported = imported)
            }
        }

        val replaceAllowed = unknownCodes.isEmpty() && importedRecords.isNotEmpty()
        val replacements = if (mode == ImportMode.REPLACE && replaceAllowed) {
            conflicts.map { it.imported }
        } else {
            emptyList()
        }
        val importedCodes = recognized.asSequence().map { it.code }.toSet()
        val removals = if (mode == ImportMode.REPLACE && replaceAllowed) {
            baseline.visitedRecords.filterNot { it.code in importedCodes }
        } else {
            emptyList()
        }

        return ImportPlan(
            mode = mode,
            importedRecords = importedRecords,
            baseline = baseline,
            recognized = recognized,
            unknownCodes = unknownCodes,
            additions = additions,
            identical = identical,
            conflicts = conflicts,
            replacements = replacements,
            removals = removals,
            replaceAllowed = replaceAllowed,
        )
    }
}
