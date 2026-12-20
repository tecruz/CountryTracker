package com.tecruz.countrytracker.core.data.datasource

import android.content.Context
import android.util.JsonReader
import androidx.test.core.app.ApplicationProvider
import com.tecruz.countrytracker.test.KoinResetRule
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.StringReader
import java.math.BigDecimal
import java.math.BigInteger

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
        val invalid = mutableListOf<String>()
        while (keys.hasNext()) {
            val code = keys.next()
            if (!ringsAreValid(mapPaths.getString(code))) invalid.add(code)
        }

        assertEquals(
            "Map entries with no ring or a collapsed ring: $invalid",
            emptyList<String>(),
            invalid,
        )
    }

    @Test
    fun degenerateMapPathsAreRejected() {
        // "Z" is nonblank but contains no ring at all; the two-point ring has no
        // interior. Exact integer-scaled arithmetic rejects both without relying
        // on floating-point equality.
        for (path in listOf(
            "Z",
            "M1.00,1.00Z",
            "M1.00,1.00L2.00,2.00Z",
            "M0.00,0.00L1.00,1.00L2.00,2.00Z",
            "M0.00,0.00L2.00,0.00L0.00,2.00Z M5.00,5.00L6.00,6.00L7.00,7.00Z",
        )) {
            assertFalse("expected '$path' to be rejected", ringsAreValid(path))
        }
        assertTrue(
            "a real triangle must stay valid",
            ringsAreValid("M0.00,0.00L2.00,0.50L0.25,2.00Z"),
        )
    }

    @Test
    fun southAfricaKeepsItsLesothoHole() {
        val areas = signedRingAreas(mapPaths.getString("ZA"))

        // An exterior has one winding and an enclave hole the opposite one, so
        // non-zero filling subtracts the hole instead of painting over Lesotho.
        assertTrue(
            "Expected an exterior and a hole, got $areas",
            areas.any { it.signum() > 0 } && areas.any { it.signum() < 0 },
        )
    }

    @Test
    fun southAfricaHoleMatchesLesothosOutline() {
        val lesotho = rings(mapPaths.getString("LS")).maxBy { signedRingArea(it).abs() }
        val holes = rings(mapPaths.getString("ZA")).filter { signedRingArea(it).signum() < 0 }

        // Edge order and winding matter: a hole with the same vertex set but a
        // different outline would leave part of Lesotho covered.
        assertTrue(
            "No South Africa hole matches Lesotho's outline in reverse cyclic order",
            holes.any { hole -> ringsMatchReversed(hole, lesotho) },
        )
    }

    @Test
    fun cyclicRingComparisonRejectsReorderedVertices() {
        val square = rings("M0.00,0.00L2.00,0.00L2.00,2.00L0.00,2.00Z").single()
        val reversed = rings("M0.00,0.00L0.00,2.00L2.00,2.00L2.00,0.00Z").single()
        val reordered = rings("M0.00,0.00L2.00,2.00L2.00,0.00L0.00,2.00Z").single()
        val explicitClosing =
            rings("M0.00,0.00L0.00,2.00L2.00,2.00L2.00,0.00L0.00,0.00Z").single()

        assertTrue("reversed winding must match", ringsMatchReversed(reversed, square))
        assertTrue(
            "an explicit closing vertex must not change the ring",
            ringsMatchReversed(explicitClosing, square),
        )
        assertFalse("reordered vertices must not match", ringsMatchReversed(reordered, square))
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

    /** True when the path has at least one ring and every ring has a nonzero exact area. */
    private fun ringsAreValid(path: String): Boolean {
        val parsed = rings(path)
        return parsed.isNotEmpty() &&
            parsed.all { ring ->
                ring.size >= 3 && signedRingArea(ring).signum() != 0
            }
    }

    /** Signed doubled shoelace area per ring, exact in integer-scaled coordinates. */
    private fun signedRingAreas(path: String): List<BigInteger> = rings(path).map(::signedRingArea)

    private fun rings(path: String): List<List<Pair<BigDecimal, BigDecimal>>> = path.split("Z")
        .filter { it.isNotBlank() }
        .map { ring ->
            POINT_PATTERN.findAll(ring).map { match ->
                val (x, y) = match.value.drop(1).split(",")
                x.toBigDecimal() to y.toBigDecimal()
            }.toList()
        }

    /**
     * Twice the signed shoelace area as an exact integer.
     *
     * Coordinates are decimal text with a variable number of fraction digits.
     * They are scaled to a common power of ten for the whole ring and converted
     * to [BigInteger], so cancellation can never make a real ring look empty (or
     * a degenerate one look nonempty) through floating-point rounding.
     */
    private fun signedRingArea(points: List<Pair<BigDecimal, BigDecimal>>): BigInteger {
        if (points.size < 3) return BigInteger.ZERO
        val scale = points.maxOf { (x, y) -> maxOf(x.scale(), y.scale()) }
        val scaled = points.map { (x, y) ->
            x.movePointRight(scale).toBigIntegerExact() to y.movePointRight(scale).toBigIntegerExact()
        }
        var twiceArea = BigInteger.ZERO
        for (index in scaled.indices) {
            val (ax, ay) = scaled[index]
            val (bx, by) = scaled[(index + 1) % scaled.size]
            twiceArea += ax * by - bx * ay
        }
        return twiceArea
    }

    /**
     * True when two rings describe the same cyclic outline with opposite
     * winding. The closing vertex is normalized away and each ring is rotated
     * to a stable start vertex before comparing the edge sequences.
     */
    private fun ringsMatchReversed(
        first: List<Pair<BigDecimal, BigDecimal>>,
        second: List<Pair<BigDecimal, BigDecimal>>,
    ): Boolean {
        // Normalize before comparing sizes: one ring may spell out its closing
        // vertex while the other closes implicitly with Z.
        val firstNormalized = normalizedRing(first)
        val secondNormalized = normalizedRing(second.reversed())
        if (firstNormalized.isEmpty() || firstNormalized.size != secondNormalized.size) return false
        return firstNormalized == secondNormalized
    }

    private fun normalizedRing(points: List<Pair<BigDecimal, BigDecimal>>): List<String> {
        val canonical = points.map { (x, y) ->
            "${x.stripTrailingZeros().toPlainString()},${y.stripTrailingZeros().toPlainString()}"
        }
        val open = if (canonical.size > 1 && canonical.first() == canonical.last()) {
            canonical.dropLast(1)
        } else {
            canonical
        }
        if (open.isEmpty()) return emptyList()
        val start = open.indices.minBy { open[it] }
        return open.drop(start) + open.take(start)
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
        val POINT_PATTERN = Regex("[ML]-?[0-9.]+,-?[0-9.]+")
    }
}
