package com.tecruz.countrytracker.features.traveltransfer.presentation

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class ExportFileNameTest {

    private val utc = TimeZone.getTimeZone("UTC")

    @Test
    fun `uses the calendar date of the supplied instant`() {
        // 2024-01-01T00:00:00Z
        assertEquals(
            "country-tracker-2024-01-01.json",
            exportFileName(1_704_067_200_000L, utc),
        )
    }

    @Test
    fun `uses the local time zone date`() {
        val tokyo = TimeZone.getTimeZone("Asia/Tokyo")
        // 2024-01-01T20:00:00Z is already 2024-01-02 in Tokyo.
        assertEquals(
            "country-tracker-2024-01-02.json",
            exportFileName(1_704_139_200_000L, tokyo),
        )
    }

    @Test
    fun `digits stay ASCII when the default locale uses other digits`() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            assertEquals(
                "country-tracker-2024-01-01.json",
                exportFileName(1_704_067_200_000L, utc),
            )
        } finally {
            Locale.setDefault(original)
        }
    }
}
