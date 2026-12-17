package com.tecruz.countrytracker.features.countrydetail.presentation

import com.tecruz.countrytracker.core.domain.model.VisitDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

/** Branch coverage for the date-picker confirmation policy. */
class VisitDateSelectionTest {

    private val pickerMax = VisitDate.PICKER_MAX
    private val outOfWindow = VisitDate.utcMidnight(2101, Calendar.JANUARY, 1)
    private val nonMidnight = VisitDate.utcMidnight(2024, Calendar.JANUARY, 1) + 3_600_000L

    @Test
    fun `no selection resolves to no date`() {
        assertNull(resolvePickedVisitDate(selected = null, stored = outOfWindow, selectionChanged = false))
    }

    @Test
    fun `a new visit uses the seeded day`() {
        assertEquals(pickerMax, resolvePickedVisitDate(selected = pickerMax, stored = null, selectionChanged = false))
    }

    @Test
    fun `confirming the seed keeps an out-of-window stored date`() {
        assertEquals(
            outOfWindow,
            resolvePickedVisitDate(selected = pickerMax, stored = outOfWindow, selectionChanged = false),
        )
    }

    @Test
    fun `an explicit selection replaces the stored date`() {
        val chosen = VisitDate.utcMidnight(2025, Calendar.MAY, 4)
        assertEquals(
            chosen,
            resolvePickedVisitDate(selected = chosen, stored = outOfWindow, selectionChanged = true),
        )
    }

    @Test
    fun `a different day replaces the stored date`() {
        val chosen = VisitDate.utcMidnight(2025, Calendar.MAY, 4)
        assertEquals(
            chosen,
            resolvePickedVisitDate(selected = chosen, stored = nonMidnight, selectionChanged = false),
        )
    }

    @Test
    fun `selecting the same day keeps the exact stored instant`() {
        val utcMidnight = VisitDate.utcMidnight(2024, Calendar.JANUARY, 1)
        assertEquals(
            nonMidnight,
            resolvePickedVisitDate(selected = utcMidnight, stored = nonMidnight, selectionChanged = true),
        )
    }

    @Test
    fun `returning to the seed after another selection still replaces`() {
        assertEquals(
            pickerMax,
            resolvePickedVisitDate(selected = pickerMax, stored = outOfWindow, selectionChanged = true),
        )
    }
}
