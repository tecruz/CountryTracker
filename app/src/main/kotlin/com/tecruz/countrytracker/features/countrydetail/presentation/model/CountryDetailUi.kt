package com.tecruz.countrytracker.features.countrydetail.presentation.model

import com.tecruz.countrytracker.core.domain.model.Country

/**
 * Presentation model for country details.
 * Dates stay as raw timestamps and are formatted in composition with the
 * active locale.
 */
data class CountryDetailUi(
    val code: String,
    val name: String,
    val region: String,
    val visited: Boolean,
    val visitedDate: Long?,
    val notes: String,
    val rating: Int,
    val flagEmoji: String,
)

/**
 * Maps domain model to presentation model.
 */
fun Country.toUi(): CountryDetailUi = CountryDetailUi(
    code = code,
    name = name,
    region = region,
    visited = visited,
    visitedDate = visitedDate,
    notes = notes,
    rating = rating,
    flagEmoji = flagEmoji,
)
