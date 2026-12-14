package com.tecruz.countrytracker.core.data.datasource

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.io.InputStream

/**
 * Instrumented coverage for [CountryDataLoader].
 *
 * Covers the successful asset parse, partial-catalog rejection, and the unreadable-asset and
 * malformed-JSON fallbacks.
 */
@RunWith(AndroidJUnit4::class)
class CountryDataLoaderInstrumentedTest {

    @Test
    fun loadsCountriesFromAssets() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val countries = CountryDataLoader.loadCountriesFromAssets(context)

        assertTrue("Expected countries to be loaded from assets", countries.isNotEmpty())
        assertTrue("Expected the United States to be present", countries.any { it.code == "US" })
        assertEquals("Countries should be sorted by name", countries.sortedBy { it.name }, countries)
    }

    @Test
    fun unreadableAssetReturnsEmptyList() {
        // AssetManager is final, so it cannot be mocked on API < 28. A small
        // ContextWrapper fake that fails while opening assets exercises the
        // same IOException fallback without mocking a final class.
        val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun getAssets(): AssetManager = throw IOException("missing asset")
        }

        assertTrue(CountryDataLoader.loadCountriesFromAssets(context).isEmpty())
    }

    @Test
    fun malformedJsonReturnsEmptyList() {
        // The test APK ships a malformed countries_metadata.json in its assets.
        val context = InstrumentationRegistry.getInstrumentation().context

        assertTrue(CountryDataLoader.loadCountriesFromAssets(context).isEmpty())
    }

    // MockK can only mock the final AssetManager on API 28+. The same cases also run on the JVM in
    // CountryDataLoaderTest, so API 24 is covered there.
    @SdkSuppress(minSdkVersion = 28)
    @Test
    fun catalogWithValidAndMalformedEntriesReturnsNoPartialResult() {
        val context = contextWithAsset(
            """
            {
              "US": {"name": "United States", "continent": "North America", "flag": "🇺🇸"},
              "FR": {"name": "France"}
            }
            """.trimIndent(),
        )

        assertTrue(CountryDataLoader.loadCountriesFromAssets(context).isEmpty())
    }

    // MockK can only mock the final AssetManager on API 28+. The same cases also run on the JVM in
    // CountryDataLoaderTest, so API 24 is covered there.
    @SdkSuppress(minSdkVersion = 28)
    @Test
    fun blankRequiredMetadataIsRejected() {
        val context = contextWithAsset(
            """{"US": {"name": " ", "continent": "North America", "flag": "🇺🇸"}}""",
        )

        assertTrue(CountryDataLoader.loadCountriesFromAssets(context).isEmpty())
    }

    // MockK can only mock the final AssetManager on API 28+. The same cases also run on the JVM in
    // CountryDataLoaderTest, so API 24 is covered there.
    @SdkSuppress(minSdkVersion = 28)
    @Test
    fun validMetadataKeepsSortedOrderAndEntityDefaults() {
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
        assertEquals("France", countries[0].name)
        assertEquals("Europe", countries[0].region)
        assertEquals("🇫🇷", countries[0].flagEmoji)
        assertFalse(countries[0].visited)
        assertNull(countries[0].visitedDate)
        assertEquals("", countries[0].notes)
        assertEquals(0, countries[0].rating)
    }

    private fun contextWithAsset(content: String): Context {
        val stream: InputStream = content.byteInputStream()
        return mockk<Context>(relaxed = true) {
            every { assets } returns mockk(relaxed = true) {
                every { open(any<String>()) } returns stream
            }
        }
    }
}
