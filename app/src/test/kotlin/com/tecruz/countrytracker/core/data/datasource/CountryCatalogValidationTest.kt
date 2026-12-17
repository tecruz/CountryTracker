package com.tecruz.countrytracker.core.data.datasource

import android.content.Context
import android.util.JsonReader
import androidx.test.core.app.ApplicationProvider
import com.tecruz.countrytracker.test.KoinResetRule
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.StringReader

/**
 * Validates the bundled country catalog and map assets.
 *
 * The catalog is an application-specific list of countries and territories, not a verified
 * list of every sovereign state. The known catalog/map discrepancies are asserted explicitly
 * so future asset changes must deliberately update the reviewed baseline.
 */
@RunWith(RobolectricTestRunner::class)
class CountryCatalogValidationTest {

    @get:Rule
    val koinResetRule = KoinResetRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val metadata: JSONObject by lazy { JSONObject(readAsset("countries_metadata.json")) }
    private val mapPaths: JSONObject by lazy { JSONObject(readAsset("world_map_paths.json")) }

    @Test
    fun catalogContainsExactly245ValidEntries() {
        assertEquals(245, metadata.length())

        val rawKeys = readTopLevelKeys(readAsset("countries_metadata.json"))
        assertEquals("Raw JSON contains duplicate country keys", rawKeys.size, rawKeys.toSet().size)
        assertEquals(245, rawKeys.size)

        val loaderResult = CountryDataLoader.loadCountriesFromAssets(context)
        assertEquals(245, loaderResult.size)

        val keys = metadata.keys()
        while (keys.hasNext()) {
            val code = keys.next()
            val entry = metadata.getJSONObject(code)
            assertTrue("Invalid country code: $code", CODE_PATTERN.matches(code))
            assertTrue("Blank name for $code", entry.getString("name").isNotBlank())
            assertTrue("Blank region for $code", entry.getString("continent").isNotBlank())
            assertTrue("Blank flag for $code", entry.getString("flag").isNotBlank())
        }
    }

    @Test
    fun mapContainsExactly241ValidPaths() {
        assertEquals(241, mapPaths.length())

        val keys = mapPaths.keys()
        while (keys.hasNext()) {
            val code = keys.next()
            assertTrue("Invalid map country code: $code", CODE_PATTERN.matches(code))
            assertTrue("Blank map path for $code", mapPaths.getString(code).isNotBlank())
        }
    }

    @Test
    fun catalogAndMapReconcileWithKnownExceptions() {
        val metadataCodes = metadata.keys().asSequence().toSet()
        val mapCodes = mapPaths.keys().asSequence().toSet()

        // Known reviewed exceptions: four tiny territories have no Natural Earth
        // geometry at this scale, and no map code lacks a catalog entry.
        assertEquals(
            "Unexpected metadata-only codes: ${metadataCodes - mapCodes}",
            setOf("GI", "TK", "UM", "VA"),
            metadataCodes - mapCodes,
        )
        assertEquals(
            "Unexpected map-only codes: ${mapCodes - metadataCodes}",
            emptySet<String>(),
            mapCodes - metadataCodes,
        )
        assertEquals(241, metadataCodes.intersect(mapCodes).size)
    }

    @Test
    fun geographicDistributionMatchesVerifiedBaseline() {
        val expectedCounts = mapOf(
            "Africa" to 58,
            "Asia" to 54,
            "Europe" to 52,
            "North America" to 41,
            "Oceania" to 26,
            "South America" to 14,
        )
        val actualCounts = mutableMapOf<String, Int>()
        val keys = metadata.keys()
        while (keys.hasNext()) {
            val region = metadata.getJSONObject(keys.next()).getString("continent")
            actualCounts[region] = (actualCounts[region] ?: 0) + 1
        }

        assertEquals(expectedCounts, actualCounts)
        assertEquals(metadata.length(), actualCounts.values.sum())

        assertRegion("NG", "Africa")
        assertRegion("JP", "Asia")
        assertRegion("FR", "Europe")
        assertRegion("US", "North America")
        assertRegion("AU", "Oceania")
        assertRegion("BR", "South America")
    }

    private fun assertRegion(code: String, region: String) {
        assertEquals("Unexpected region for $code", region, metadata.getJSONObject(code).getString("continent"))
    }

    private fun readAsset(name: String): String = context.assets.open(name).bufferedReader().use { it.readText() }

    /**
     * [JSONObject] silently keeps only the last value for a duplicate key, so the raw stream is
     * read to detect duplicates before the catalog is decoded.
     */
    private fun readTopLevelKeys(json: String): List<String> {
        val reader = JsonReader(StringReader(json))
        val keys = mutableListOf<String>()
        reader.beginObject()
        while (reader.hasNext()) {
            keys.add(reader.nextName())
            reader.skipValue()
        }
        reader.endObject()
        reader.close()
        return keys
    }

    private companion object {
        val CODE_PATTERN = Regex("[A-Z]{2}")
    }
}
