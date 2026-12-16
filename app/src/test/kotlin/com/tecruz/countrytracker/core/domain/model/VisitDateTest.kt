package com.tecruz.countrytracker.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class VisitDateTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")
    private val hour = 60 * 60 * 1000L

    @Test
    fun `epoch zero is not a visit date`() {
        assertFalse(VisitDate.isSupported(0))
        assertTrue(VisitDate.isSupported(VisitDate.MIN))
    }

    @Test
    fun `picker cannot return a date it cannot represent`() {
        assertFalse("1970-01-01 is the epoch and is not a supported visit", VisitDate.isPickerSelectable(0))
        assertTrue(VisitDate.isPickerSelectable(VisitDate.MIN))
        assertTrue(VisitDate.isPickerSelectable(VisitDate.PICKER_MAX))
        assertFalse(VisitDate.isPickerSelectable(VisitDate.PICKER_MAX + 1))
    }

    @Test
    fun `picker max is the last day of 2100`() {
        assertEquals(VisitDate.utcMidnight(2100, Calendar.DECEMBER, 31), VisitDate.PICKER_MAX)
        assertTrue(VisitDate.isOutsidePicker(VisitDate.utcMidnight(2101, Calendar.JANUARY, 1)))
    }

    @Test
    fun `picker seed preserves representable non-midnight dates`() {
        val nonMidnight = VisitDate.utcMidnight(2026, Calendar.MARCH, 2) + 13 * hour
        assertEquals(nonMidnight, VisitDate.pickerSeed(nonMidnight, timeZone = utc))
    }

    @Test
    fun `picker seed clamps dates after the supported window`() {
        val afterWindow = VisitDate.utcMidnight(2101, Calendar.JANUARY, 1)

        assertEquals(VisitDate.PICKER_MAX, VisitDate.pickerSeed(afterWindow, timeZone = utc))
    }

    @Test
    fun `same UTC day ignores the time of day but not the date`() {
        val midnight = VisitDate.utcMidnight(2026, Calendar.MARCH, 2)

        assertTrue(VisitDate.isSameUtcDay(midnight, midnight + 13 * hour))
        assertFalse(VisitDate.isSameUtcDay(midnight, midnight + 24 * hour))
    }

    @Test
    fun `today follows the local calendar on both sides of UTC`() {
        val lateUtc = VisitDate.utcMidnight(2026, Calendar.JANUARY, 1) + 23 * hour + 30 * 60 * 1000

        assertEquals(
            "UTC+2 is already on the next local day",
            VisitDate.utcMidnight(2026, Calendar.JANUARY, 2),
            VisitDate.localTodayAsUtcMidnight(lateUtc, TimeZone.getTimeZone("GMT+02:00")),
        )
        assertEquals(
            VisitDate.utcMidnight(2026, Calendar.JANUARY, 1),
            VisitDate.localTodayAsUtcMidnight(lateUtc, utc),
        )
        assertEquals(
            VisitDate.utcMidnight(2026, Calendar.JANUARY, 1),
            VisitDate.localTodayAsUtcMidnight(lateUtc, TimeZone.getTimeZone("GMT-05:00")),
        )

        val earlyUtc = VisitDate.utcMidnight(2026, Calendar.JANUARY, 1) + 3 * hour + 30 * 60 * 1000
        assertEquals(
            "UTC-5 is still on the previous local day shortly after UTC midnight",
            VisitDate.utcMidnight(2025, Calendar.DECEMBER, 31),
            VisitDate.localTodayAsUtcMidnight(earlyUtc, TimeZone.getTimeZone("GMT-05:00")),
        )
    }

    @Test
    fun `a new visit seeds the local day rather than the UTC day`() {
        val instant = VisitDate.utcMidnight(2026, Calendar.JANUARY, 1) + 23 * hour + 30 * 60 * 1000

        assertEquals(
            VisitDate.utcMidnight(2026, Calendar.JANUARY, 2),
            VisitDate.pickerSeed(null, instant, TimeZone.getTimeZone("GMT+02:00")),
        )
    }
}
