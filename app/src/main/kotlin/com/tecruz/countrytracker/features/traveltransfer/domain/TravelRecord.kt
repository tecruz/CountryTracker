package com.tecruz.countrytracker.features.traveltransfer.domain

import com.tecruz.countrytracker.core.domain.model.Country

/**
 * A validated imported visit. Imported records always describe a visit, so [visited] is not
 * stored separately.
 */
data class TravelRecord(val code: String, val visitedDate: Long, val notes: String, val rating: Int) {
    fun toPersonalRecord(): PersonalRecord = PersonalRecord(
        code = code,
        visited = true,
        visitedDate = visitedDate,
        notes = notes,
        rating = rating,
    )

    companion object {
        const val CODE_LENGTH = 2

        fun isValidCode(code: String): Boolean = code.length == CODE_LENGTH && code.all { it in 'A'..'Z' }

        fun isValidNotes(notes: String): Boolean = notes.length <= Country.MAX_NOTES_LENGTH && notes.hasValidUnicode()

        fun isValidRating(rating: Int): Boolean = rating in Country.MIN_RATING..Country.MAX_RATING

        fun isValidVisitedDate(date: Long): Boolean = date > 0
    }
}

/** True when every UTF-16 surrogate is part of a valid pair. */
fun String.hasValidUnicode(): Boolean {
    var index = 0
    while (index < length) {
        val character = this[index]
        when {
            character.isHighSurrogate() -> {
                if (index + 1 >= length || !this[index + 1].isLowSurrogate()) return false
                index += 2
            }
            character.isLowSurrogate() -> return false
            else -> index++
        }
    }
    return true
}
