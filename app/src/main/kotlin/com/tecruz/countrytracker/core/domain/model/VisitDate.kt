package com.tecruz.countrytracker.core.domain.model

import java.util.Calendar
import java.util.TimeZone

/**
 * The one calendar policy for visit dates.
 *
 * A visit date is any positive epoch instant, stored as UTC milliseconds. The
 * Material 3 picker can only represent 1970-01-01 through 2100-12-31 (UTC), so
 * it offers that window, while values outside it stay valid data: they can be
 * imported, exported and displayed, and are replaced only when the user
 * confirms a new date. A new visit defaults to the user's local calendar day
 * expressed as UTC midnight, so "today" never shifts with the time zone.
 */
object VisitDate {

    /** Earliest accepted instant; 0 (1970-01-01 UTC) is not a visit date. */
    const val MIN: Long = 1L

    const val PICKER_MIN_YEAR: Int = 1970
    const val PICKER_MAX_YEAR: Int = 2100

    /** Last day the picker can represent, at UTC midnight. */
    val PICKER_MAX: Long = utcMidnight(PICKER_MAX_YEAR, Calendar.DECEMBER, 31)

    /** The storage, domain and exchange invariant shared by every entry point. */
    fun isSupported(date: Long): Boolean = date >= MIN

    /** The picker can only offer dates it can also return. */
    fun isPickerSelectable(utcMillis: Long): Boolean = utcMillis in MIN..PICKER_MAX

    fun isOutsidePicker(date: Long): Boolean = !isPickerSelectable(date)

    /** Both instants fall on the same UTC calendar day, regardless of their time of day. */
    fun isSameUtcDay(first: Long, second: Long): Boolean = utcDayOf(first) == utcDayOf(second)

    private fun utcDayOf(instant: Long): Long {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = instant }
        return utcMidnight(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH))
    }

    /**
     * Picker seed: the stored date when the picker can represent it, the last
     * representable day when it is later, and the local calendar day otherwise.
     */
    fun pickerSeed(
        stored: Long?,
        now: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Long {
        if (stored == null) return localTodayAsUtcMidnight(now, timeZone)
        return when {
            stored > PICKER_MAX -> PICKER_MAX
            stored < MIN -> localTodayAsUtcMidnight(now, timeZone)
            else -> stored
        }
    }

    /** The user's calendar day, independent of the UTC day of the instant. */
    fun localTodayAsUtcMidnight(now: Long, timeZone: TimeZone = TimeZone.getDefault()): Long {
        val local = Calendar.getInstance(timeZone).apply { timeInMillis = now }
        return utcMidnight(
            local.get(Calendar.YEAR),
            local.get(Calendar.MONTH),
            local.get(Calendar.DAY_OF_MONTH),
        )
    }

    fun utcMidnight(year: Int, month: Int, day: Int): Long = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(year, month, day)
    }.timeInMillis
}
