package com.tecruz.countrytracker.features.countrylist.presentation

import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class CountryListLocalizationTest {

    private val english = Locale.ENGLISH
    private val portuguese = Locale.forLanguageTag("pt-PT")

    private val countries = listOf(
        CountryListItem("US", "United States", "North America", true, "\uD83C\uDDFA\uD83C\uDDF8"),
        CountryListItem("DE", "Germany", "Europe", false, "\uD83C\uDDE9\uD83C\uDDEA"),
        CountryListItem("JP", "Japan", "Asia", false, "\uD83C\uDDEF\uD83C\uDDF5"),
        CountryListItem("BR", "Brazil", "South America", true, "\uD83C\uDDE7\uD83C\uDDF7"),
        CountryListItem("AT", "Austria", "Europe", false, "\uD83C\uDDE6\uD83C\uDDF9"),
        CountryListItem("BE", "Belgium", "Europe", false, "\uD83C\uDDE7\uD83C\uDDEA"),
    )

    @Test
    fun `Japanese country is found from English, Portuguese, unaccented and ISO queries`() {
        val index = countrySearchIndex(countries, english)

        assertEquals(listOf("JP"), index.filter("Japan").map { it.code })
        assertEquals(listOf("JP"), index.filter("Japão").map { it.code })
        assertEquals(listOf("JP"), index.filter("Japao").map { it.code })
        assertEquals(listOf("JP"), index.filter("JP").map { it.code })
    }

    @Test
    fun `Portuguese names locate Germany and the United States`() {
        val index = countrySearchIndex(countries, english)

        assertEquals(listOf("DE"), index.filter("Alemanha").map { it.code })
        assertEquals(listOf("US"), index.filter("Estados Unidos").map { it.code })
    }

    @Test
    fun `Portuguese locale matches accented and unaccented queries`() {
        val index = countrySearchIndex(countries, portuguese)

        assertEquals(listOf("JP"), index.filter("Japão").map { it.code })
        assertEquals(listOf("JP"), index.filter("japao").map { it.code })
    }

    @Test
    fun `region and visited restrictions combine with the query`() {
        val index = countrySearchIndex(countries, english)

        assertEquals(
            listOf("AT", "BE", "DE"),
            index.filter(query = "", region = Region.EUROPE, visitedOnly = false).map { it.code },
        )
        assertEquals(
            listOf("BR", "US"),
            index.filter(query = "", region = Region.ALL, visitedOnly = true).map { it.code },
        )
        assertEquals(
            listOf("BR"),
            index.filter(query = "bra", region = Region.SOUTH_AMERICA, visitedOnly = true).map { it.code },
        )
    }

    @Test
    fun `results are sorted with the active locale`() {
        val index = countrySearchIndex(countries, portuguese)
        val european = index.filter(query = "", region = Region.EUROPE)

        // Collator ignores accents and orders localized names: Alemanha, Áustria, Bélgica.
        assertEquals(listOf("DE", "AT", "BE"), european.map { it.code })
    }

    @Test
    fun `saved query region and visited filters restore in both locales`() {
        listOf(english, portuguese).forEach { locale ->
            val index = countrySearchIndex(countries, locale)

            assertEquals(
                listOf("US"),
                index.filter(
                    query = "estados",
                    region = Region.NORTH_AMERICA,
                    visitedOnly = true,
                ).map { it.code },
            )
            assertEquals(
                listOf("US"),
                index.filter(
                    query = "Estados Unidos",
                    region = Region.NORTH_AMERICA,
                    visitedOnly = true,
                ).map { it.code },
            )
        }
    }

    @Test
    fun `unfiltered snapshot stays available for the map alternative`() {
        val index = countrySearchIndex(countries, english)
        val filtered = index.filter(query = "japan", region = Region.EUROPE, visitedOnly = true)

        assertTrue(filtered.isEmpty())
        assertEquals(6, index.countries.size)
    }
}
