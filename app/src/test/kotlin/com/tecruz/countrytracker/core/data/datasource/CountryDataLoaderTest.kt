package com.tecruz.countrytracker.core.data.datasource

import android.content.Context
import com.tecruz.countrytracker.test.KoinResetRule
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.InputStream

/**
 * Regression tests for strict catalog decoding in [CountryDataLoader].
 *
 * Duplicate codes and non-string metadata must reject the whole catalog instead of silently
 * overwriting or coercing values.
 */
@RunWith(RobolectricTestRunner::class)
class CountryDataLoaderTest {

    @get:Rule
    val koinResetRule = KoinResetRule()

    @Test
    fun duplicateCountryCodeRejectsWholeCatalog() {
        val context = contextWithAsset(
            """
            {
              "US": {"name": "United States", "continent": "North America", "flag": "🇺🇸"},
              "US": {"name": "Duplicate", "continent": "Europe", "flag": "🇪🇺"}
            }
            """.trimIndent(),
        )

        assertTrue(CountryDataLoader.loadCountriesFromAssets(context).isEmpty())
    }

    @Test
    fun nullMetadataValueRejectsWholeCatalog() {
        val context = contextWithAsset(
            """{"US": {"name": null, "continent": "North America", "flag": "🇺🇸"}}""",
        )

        assertTrue(CountryDataLoader.loadCountriesFromAssets(context).isEmpty())
    }

    @Test
    fun nonStringMetadataValuesRejectWholeCatalog() {
        listOf("42", "true", "[\"United States\"]", """{"value":"United States"}""").forEach { value ->
            val context = contextWithAsset(
                """{"US": {"name": $value, "continent": "North America", "flag": "🇺🇸"}}""",
            )

            assertTrue(
                "Expected non-string name $value to reject the catalog",
                CountryDataLoader.loadCountriesFromAssets(context).isEmpty(),
            )
        }
    }

    @Test
    fun malformedUnicodeEscapeRejectsWholeCatalog() {
        // Raw string: the invalid \u sequence must reach the JSON parser unchanged.
        val context = contextWithAsset(
            """{"US": {"name": "United \uZZZZ", "continent": "North America", "flag": "🇺🇸"}}""",
        )

        assertTrue(CountryDataLoader.loadCountriesFromAssets(context).isEmpty())
    }

    @Test
    fun validCatalogIsDecodedAndSorted() {
        val context = contextWithAsset(
            """
            {
              "US": {"name": "United States", "continent": "North America", "flag": "🇺🇸"},
              "FR": {"name": "France", "continent": "Europe", "flag": "🇫🇷"}
            }
            """.trimIndent(),
        )

        val countries = CountryDataLoader.loadCountriesFromAssets(context)

        assertEquals(listOf("FR", "US"), countries.map { it.code })
        assertEquals("Europe", countries[0].region)
        assertEquals("🇫🇷", countries[0].flagEmoji)
    }

    @Test
    fun unreadableAssetReturnsNoPartialCatalog() {
        val context = mockk<Context>(relaxed = true) {
            every { assets } returns mockk(relaxed = true) {
                every { open(any<String>()) } throws java.io.IOException("missing asset")
            }
        }

        assertTrue(CountryDataLoader.loadCountriesFromAssets(context).isEmpty())
    }

    @Test
    fun emptyJsonObjectProducesInvalidCatalogInput() {
        val context = contextWithAsset("{}")

        assertTrue(CountryDataLoader.loadCountriesFromAssets(context).isEmpty())
    }

    @Test
    fun malformedCatalogDoesNotReturnValidPrefix() {
        val context = contextWithAsset(
            """
            {
              "US": {"name": "United States", "continent": "North America", "flag": "🇺🇸"},
              "FR": {"name": "France", "continent": "Europe"
            """.trimIndent(),
        )

        assertTrue(CountryDataLoader.loadCountriesFromAssets(context).isEmpty())
    }

    @Test
    fun malformedCatalogSuffixRejectsWholeCatalog() {
        val context = contextWithAsset(
            """
            {"US": {"name": "United States", "continent": "North America", "flag": "🇺🇸"}}
            not-json
            """.trimIndent(),
        )

        assertTrue(CountryDataLoader.loadCountriesFromAssets(context).isEmpty())
    }

    @Test
    fun secondRootObjectRejectsWholeCatalog() {
        val context = contextWithAsset(
            """
            {"US": {"name": "United States", "continent": "North America", "flag": "🇺🇸"}}
            {"FR": {"name": "France", "continent": "Europe", "flag": "🇫🇷"}}
            """.trimIndent(),
        )

        assertTrue(CountryDataLoader.loadCountriesFromAssets(context).isEmpty())
    }

    private fun contextWithAsset(content: String): Context {
        val stream: InputStream = content.byteInputStream()
        return mockk(relaxed = true) {
            every { assets } returns mockk(relaxed = true) {
                every { open(any<String>()) } returns stream
            }
        }
    }
}
