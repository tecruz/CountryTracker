package com.tecruz.countrytracker.features.countrylist.presentation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [CountryListState.initialReadsSettled], the signal that marks
 * time to full display for startup benchmarks.
 */
class CountryListInitialReadsTest {

    private val settled = CountryListState(
        catalogStatus = DataReadStatus.Ready,
        countriesStatus = DataReadStatus.Ready,
        statisticsStatus = DataReadStatus.Ready,
        visitedCodesStatus = DataReadStatus.Ready,
        regionsStatus = DataReadStatus.Ready,
    )

    @Test
    fun `default state is still loading`() {
        assertFalse(CountryListState().initialReadsSettled)
    }

    @Test
    fun `every read settled reports fully drawn`() {
        assertTrue(settled.initialReadsSettled)
    }

    @Test
    fun `failure states also count as settled`() {
        assertTrue(
            settled.copy(
                catalogStatus = DataReadStatus.Unavailable,
                countriesStatus = DataReadStatus.Unavailable,
            ).initialReadsSettled,
        )
    }

    @Test
    fun `each read keeps the screen from reporting fully drawn while loading`() {
        val states = listOf(
            settled.copy(catalogStatus = DataReadStatus.Loading),
            settled.copy(countriesStatus = DataReadStatus.Loading),
            settled.copy(statisticsStatus = DataReadStatus.Loading),
            settled.copy(visitedCodesStatus = DataReadStatus.Loading),
            settled.copy(regionsStatus = DataReadStatus.Loading),
        )

        states.forEach { assertFalse(it.initialReadsSettled) }
    }
}
