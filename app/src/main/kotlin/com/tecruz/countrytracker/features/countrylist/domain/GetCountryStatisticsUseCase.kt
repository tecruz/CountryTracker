package com.tecruz.countrytracker.features.countrylist.domain

import com.tecruz.countrytracker.core.domain.repository.CountryRepository
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryStatistics
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlin.math.roundToInt

/**
 * Use case for retrieving country statistics.
 * Combines visited count and total count to provide comprehensive stats.
 */
class GetCountryStatisticsUseCase(private val repository: CountryRepository) {
    operator fun invoke(): Flow<CountryStatistics> = combine(
        repository.getVisitedCount(),
        repository.getTotalCount(),
    ) { visited, total ->
        CountryStatistics(
            visitedCount = visited,
            totalCount = total,
            percentage = completionPercentage(visited, total),
        )
    }

    /**
     * Rounded completion percentage that reserves 0 and 100 for the actual
     * boundaries. Nearest-integer rounding alone reports 1 of 245 as 0% and
     * 244 of 245 as 100%.
     */
    private fun completionPercentage(visited: Int, total: Int): Int = when {
        total <= 0 || visited <= 0 -> PERCENT_NONE
        visited >= total -> PERCENT_ALL
        else -> ((visited * PERCENT_ALL) / total.toDouble()).roundToInt().coerceIn(
            PERCENT_PARTIAL_MIN,
            PERCENT_PARTIAL_MAX,
        )
    }

    private companion object {
        const val PERCENT_NONE = 0
        const val PERCENT_ALL = 100
        const val PERCENT_PARTIAL_MIN = 1
        const val PERCENT_PARTIAL_MAX = 99
    }
}
