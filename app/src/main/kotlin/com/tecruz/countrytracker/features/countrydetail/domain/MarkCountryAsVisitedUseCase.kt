package com.tecruz.countrytracker.features.countrydetail.domain

import com.tecruz.countrytracker.core.domain.model.Country
import com.tecruz.countrytracker.core.domain.model.VisitDate
import com.tecruz.countrytracker.core.domain.repository.CountryRepository

/**
 * Use case for marking a country as visited.
 */
class MarkCountryAsVisitedUseCase(private val repository: CountryRepository) {

    suspend operator fun invoke(code: String, date: Long) {
        requirePositiveDate(date)
        repository.markAsVisited(code, date)
    }

    /**
     * Intentional initial visit with explicit personal values.
     * Never use this to edit an already visited country.
     */
    suspend operator fun invoke(code: String, date: Long, notes: String, rating: Int) {
        requirePositiveDate(date)
        require(notes.length <= Country.MAX_NOTES_LENGTH) {
            "Notes cannot exceed ${Country.MAX_NOTES_LENGTH} characters"
        }
        require(rating in Country.MIN_RATING..Country.MAX_RATING) {
            "Rating must be between ${Country.MIN_RATING} and ${Country.MAX_RATING}"
        }
        repository.markAsVisited(code, date, notes, rating)
    }

    suspend fun updateDate(code: String, date: Long) {
        requirePositiveDate(date)
        repository.updateVisitDate(code, date)
    }

    private fun requirePositiveDate(date: Long) {
        require(VisitDate.isSupported(date)) { "Visited date must be a positive epoch instant" }
    }
}
