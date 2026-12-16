package com.tecruz.countrytracker.core.data.database

/**
 * Immutable projection of the personal columns of one country row.
 */
data class PersonalRecordRow(
    val code: String,
    val visited: Boolean,
    val visitedDate: Long?,
    val notes: String,
    val rating: Int,
)
