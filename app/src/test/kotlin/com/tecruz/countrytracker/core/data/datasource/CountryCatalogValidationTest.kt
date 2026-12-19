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
    fun noticeShipsTheUnicodePermissionNotice() {
        val notice = readAsset("NOTICE")

        assertTrue(notice.contains("Copyright © 1991-2026 Unicode, Inc."))
        assertTrue(notice.contains("COPYRIGHT AND PERMISSION NOTICE"))
        assertTrue(notice.contains("Permission is hereby granted"))
        assertTrue(notice.contains("Except as contained in this notice"))
    }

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
    fun mapContainsExactly243ValidPaths() {
        assertEquals(243, mapPaths.length())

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

        // Known reviewed exceptions: two tiny territories have no Natural Earth
        // geometry at this scale, and no map code lacks a catalog entry.
        assertEquals(
            "Unexpected metadata-only codes: ${metadataCodes - mapCodes}",
            setOf("GI", "UM"),
            metadataCodes - mapCodes,
        )
        assertEquals(
            "Unexpected map-only codes: ${mapCodes - metadataCodes}",
            emptySet<String>(),
            mapCodes - metadataCodes,
        )
        assertEquals(243, metadataCodes.intersect(mapCodes).size)
    }

    @Test
    fun mapRingsAllHaveArea() {
        val keys = mapPaths.keys()
        val collapsed = mutableListOf<String>()
        while (keys.hasNext()) {
            val code = keys.next()
            if (signedRingAreas(mapPaths.getString(code)).any { it == ZERO }) collapsed.add(code)
        }

        assertEquals("Map entries with a collapsed ring: $collapsed", emptyList<String>(), collapsed)
    }

    @Test
    fun southAfricaKeepsItsLesothoHole() {
        val areas = signedRingAreas(mapPaths.getString("ZA"))

        // An exterior has one winding and an enclave hole the opposite one, so
        // non-zero filling subtracts the hole instead of painting over Lesotho.
        assertTrue("Expected an exterior and a hole, got $areas", areas.any { it > ZERO } && areas.any { it < ZERO })
    }

    @Test
    fun southAfricaHoleMatchesLesothosOutline() {
        val lesotho = rings(mapPaths.getString("LS")).maxBy { Math.abs(signedRingArea(it)) }
        val holes = rings(mapPaths.getString("ZA")).filter { signedRingArea(it) < ZERO }

        // A hole with different vertices would leave part of Lesotho covered.
        assertTrue(
            "No South Africa hole matches Lesotho's outline",
            holes.any { hole -> hole.toSet() == lesotho.toSet() },
        )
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

    /** Signed shoelace area per ring; opposite signs mean a hole in non-zero filling. */
    private fun signedRingAreas(path: String): List<Double> = rings(path).map(::signedRingArea)

    private fun rings(path: String): List<List<Pair<Double, Double>>> = path.split("Z")
        .filter { it.isNotBlank() }
        .map { ring ->
            POINT_PATTERN.findAll(ring).map { match ->
                val (x, y) = match.value.drop(1).split(",")
                x.toDouble() to y.toDouble()
            }.toList()
        }

    private fun signedRingArea(points: List<Pair<Double, Double>>): Double = points.indices.sumOf { index ->
        val (ax, ay) = points[index]
        val (bx, by) = points[(index + 1) % points.size]
        ax * by - bx * ay
    } / TWICE_AREA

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
        val POINT_PATTERN = Regex("[ML][0-9.]+,[0-9.]+")
        const val ZERO = 0.0
        const val TWICE_AREA = 2.0
    }
}
