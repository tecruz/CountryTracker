package com.tecruz.countrytracker.core.presentation

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class CountryLocalizationTest {

    private val english = Locale.ENGLISH
    private val portuguese = Locale.forLanguageTag("pt-PT")
    private val originalTimeZone = TimeZone.getDefault()

    @After
    fun tearDown() {
        TimeZone.setDefault(originalTimeZone)
    }

    @Test
    fun `resolves English and European Portuguese country names`() {
        assertEquals("Japan", CountryLocalization.displayName("JP", "Japan", english))
        assertEquals("Japão", CountryLocalization.displayName("JP", "Japan", portuguese))
        assertEquals("Germany", CountryLocalization.displayName("DE", "Germany", english))
        assertEquals("Alemanha", CountryLocalization.displayName("DE", "Germany", portuguese))
        assertEquals("United States", CountryLocalization.displayName("US", "United States", english))
        assertEquals("Estados Unidos", CountryLocalization.displayName("US", "United States", portuguese))
    }

    @Test
    fun `falls back to metadata for unsupported and nonstandard codes`() {
        assertEquals("Atlantis", CountryLocalization.displayName("ZZ", "Atlantis", english))
        assertEquals("Nowhere", CountryLocalization.displayName("", "Nowhere", english))
        assertEquals(
            "Kosovo",
            CountryLocalization.displayName("XK", "Kosovo", portuguese, mapOf("XK" to "Kosovo")),
        )
    }

    @Test
    fun `normalizes accents and case for search`() {
        assertEquals("japao", CountryLocalization.normalizeForSearch("Japão"))
        assertEquals("japao", CountryLocalization.normalizeForSearch("JAPAO"))
        assertEquals("estados unidos", CountryLocalization.normalizeForSearch("Estados Unidos"))
        assertEquals("sao tome", CountryLocalization.normalizeForSearch("São Tomé"))
    }

    @Test
    fun `search aliases include both supported languages and the code`() {
        val aliases = CountryLocalization.searchAliases("JP", "Japan", english)

        assertTrue(aliases.contains("Japan"))
        assertTrue(aliases.contains("Japão"))
        assertTrue(aliases.contains("JP"))
    }

    @Test
    fun `search aliases keep the metadata name when platform data differs`() {
        // The metadata calls CI "Ivory Coast" while CLDR resolves it as
        // "Côte d'Ivoire"; both must remain searchable.
        val aliases = CountryLocalization.searchAliases("CI", "Ivory Coast", english)

        assertTrue(aliases.contains("Ivory Coast"))
        assertTrue(aliases.any { it.startsWith("Côte d") })
        assertTrue(aliases.contains("CI"))
    }

    @Test
    fun `saved queries survive a locale switch in both directions`() {
        val englishAliases = CountryLocalization.searchAliases("JP", "Japan", english)
            .map(CountryLocalization::normalizeForSearch)
        val portugueseAliases = CountryLocalization.searchAliases("JP", "Japan", portuguese)
            .map(CountryLocalization::normalizeForSearch)

        assertTrue(englishAliases.any { it.contains(CountryLocalization.normalizeForSearch("Japão")) })
        assertTrue(portugueseAliases.any { it.contains(CountryLocalization.normalizeForSearch("Japan")) })
    }

    @Test
    fun `collator orders accented names by their base letters`() {
        val sorted = listOf("Bélgica", "Áustria", "Canadá")
            .sortedWith(CountryLocalization.collator(portuguese))

        assertEquals(listOf("Áustria", "Bélgica", "Canadá"), sorted)
    }

    @Test
    fun `date formatting keeps the UTC calendar day across time zones`() {
        // 2024-01-01T00:30:00Z is still 2023-12-31 in Los Angeles.
        val epochMillis = 1_704_069_000_000L

        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        val utc = CountryLocalization.formatDate(epochMillis, english)
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
        val losAngeles = CountryLocalization.formatDate(epochMillis, english)

        assertEquals(utc, losAngeles)
        assertTrue(utc.contains("2024"))
    }

    @Test
    fun `percentage formatting follows the locale`() {
        assertEquals("25%", CountryLocalization.formatPercentage(25, english))
        assertTrue(CountryLocalization.formatPercentage(25, portuguese).contains("25"))
        assertTrue(CountryLocalization.formatPercentage(100, portuguese).contains("100"))
    }
}
