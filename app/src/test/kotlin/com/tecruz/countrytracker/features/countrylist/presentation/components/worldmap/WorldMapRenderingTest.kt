package com.tecruz.countrytracker.features.countrylist.presentation.components.worldmap

import android.content.Context
import android.graphics.Region
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.tecruz.countrytracker.core.data.datasource.WorldMapPathData
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.domain.model.WorldMapViewport
import com.tecruz.countrytracker.core.util.SvgPathParser
import com.tecruz.countrytracker.features.countrylist.presentation.components.worldmap.model.CountryPathData
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Renders the production map asset and checks the pixels, not only the SVG text.
 *
 * A parsed ring can still be invisible: a two-vertex ring has no interior, and a
 * country painted later can cover an enclave. These cases keep the smallest
 * territories and the Lesotho hole from silently regressing in the committed
 * asset or the draw order.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class WorldMapRenderingTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var visited by mutableStateOf(emptySet<String>())

    @After
    fun tearDown() {
        WorldMapPathData.reset()
        try {
            stopKoin()
        } catch (_: IllegalStateException) {
            // The Robolectric application may not have started Koin.
        }
    }

    private data class Shot(val pixels: IntArray, val width: Int, val height: Int) {
        fun pixel(x: Int, y: Int): Int = pixels[y * width + x]
    }

    private fun shot(): Shot {
        composeTestRule.waitForIdle()
        val bitmap = composeTestRule.onNodeWithTag("world_map").captureToImage().asAndroidBitmap()
        return Shot(
            IntArray(bitmap.width * bitmap.height).also {
                bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            },
            bitmap.width,
            bitmap.height,
        )
    }

    private fun pixels(): IntArray = shot().pixels

    private fun productionPaths(): List<CountryPathData> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorldMapPathData.loadCountryPaths(context)
        return WorldMapPathData.countryPaths.map { (code, svg) ->
            val path = SvgPathParser.parse(svg)
            CountryPathData(code, path, path.getBounds())
        }
    }

    private fun setMapContent(paths: List<CountryPathData>, width: Int) {
        composeTestRule.setContent {
            CountryTrackerTheme(dynamicColor = false) {
                WorldMapCanvas(
                    visitedCountryCodes = visited,
                    countryPaths = paths,
                    modifier = Modifier
                        .width(width.dp)
                        .aspectRatio(16f / 9f),
                )
            }
        }
    }

    /** The same fit-and-centre transform the canvas applies before drawing. */
    private fun transform(path: Path, width: Int, height: Int): Path {
        val scale = min(width / WorldMapViewport.WIDTH, height / WorldMapViewport.HEIGHT)
        val offsetX = (width - WorldMapViewport.WIDTH * scale) / 2
        val offsetY = (height - WorldMapViewport.HEIGHT * scale) / 2
        return Path().apply {
            addPath(path)
            transform(
                Matrix().apply {
                    translate(offsetX, offsetY)
                    scale(scale, scale)
                },
            )
        }
    }

    private fun transformedBounds(path: Path, width: Int, height: Int): Rect {
        val bounds = transform(path, width, height).getBounds()
        // Leave room for the border stroke and the offset shadow.
        val margin = 6f
        return Rect(
            bounds.left - margin,
            bounds.top - margin,
            bounds.right + margin,
            bounds.bottom + margin,
        )
    }

    private fun changedInside(before: Shot, after: Shot, bounds: Rect): Boolean {
        val left = max(0, bounds.left.toInt())
        val top = max(0, bounds.top.toInt())
        val right = min(after.width - 1, bounds.right.toInt())
        val bottom = min(after.height - 1, bounds.bottom.toInt())
        for (y in top..bottom) {
            for (x in left..right) {
                if (before.pixel(x, y) != after.pixel(x, y)) return true
            }
        }
        return false
    }

    private fun assertSamePixels(expected: Shot, actual: Shot, message: String) {
        assertEquals("$message: width", expected.width, actual.width)
        assertEquals("$message: height", expected.height, actual.height)
        assertTrue(message, expected.pixels.contentEquals(actual.pixels))
    }

    /** Diamond-ring clearance from the region boundary, capped for small shapes. */
    private fun clearance(region: Region, x: Int, y: Int, limit: Int = 10): Int {
        var radius = 0
        while (radius < limit) {
            val next = radius + 1
            var inside = true
            for (dy in -next..next) {
                val dxRange = next - abs(dy)
                if (!region.contains(x - dxRange, y + dy) || !region.contains(x + dxRange, y + dy)) {
                    inside = false
                    break
                }
            }
            if (!inside) break
            radius = next
        }
        return radius
    }

    /**
     * A fill-interior point with the largest clearance from the shape boundary,
     * so border strokes and the offset shadow cannot decide the assertion.
     */
    private fun interiorPoint(path: Path, excluded: Path? = null): Pair<Int, Int> {
        val bounds = path.getBounds()
        val clip = Region(
            0,
            0,
            max(1, bounds.right.toInt() + 12),
            max(1, bounds.bottom.toInt() + 12),
        )
        val android = Region().apply { setPath(path.asAndroidPath(), clip) }
        val excludedAndroid = excluded?.let { excludedPath ->
            Region().apply { setPath(excludedPath.asAndroidPath(), clip) }
        }
        var best: Pair<Int, Int>? = null
        var bestClearance = -1
        val left = bounds.left.toInt()
        val right = bounds.right.toInt()
        val top = bounds.top.toInt()
        val bottom = bounds.bottom.toInt()
        for (y in top..bottom) {
            for (x in left..right) {
                if (!android.contains(x, y)) continue
                if (excludedAndroid?.contains(x, y) == true) continue
                val candidateClearance = clearance(android, x, y)
                if (candidateClearance > bestClearance) {
                    bestClearance = candidateClearance
                    best = x to y
                }
            }
        }
        return requireNotNull(best) { "no interior pixel found in $bounds" }
    }

    @Test
    fun `tracked only territories do not change production map pixels`() {
        val paths = productionPaths()
        setMapContent(paths, width = 328)

        val empty = shot()

        // Positive control: a mapped country must visibly change the canvas.
        visited = setOf("PT")
        val portugal = shot()
        assertFalse(
            "PT did not change any rendered pixel",
            empty.pixels.contentEquals(portugal.pixels),
        )

        for (territory in listOf("GI", "UM")) {
            visited = setOf(territory)
            assertSamePixels(empty, shot(), "$territory has no production outline but changed pixels")
        }

        visited = setOf("GI", "UM")
        assertSamePixels(empty, shot(), "GI + UM have no production outline but changed pixels")

        visited = setOf("PT", "GI", "UM")
        assertSamePixels(portugal, shot(), "GI + UM changed pixels beyond PT alone")
    }

    @Test
    fun `production geometry renders mapped territories and keeps Lesotho visible`() {
        val paths = productionPaths()
        setMapContent(paths, width = 328)

        val empty = shot()
        for (code in listOf("LS", "ZA", "MC", "MV", "VA")) {
            visited = setOf(code)
            val highlighted = shot()
            assertFalse("$code did not change any rendered pixel", empty.pixels.contentEquals(highlighted.pixels))
            val bounds = transformedBounds(
                paths.first { it.code == code }.path,
                highlighted.width,
                highlighted.height,
            )
            assertTrue(
                "$code changed no pixel inside its expected bounds $bounds",
                changedInside(empty, highlighted, bounds),
            )
        }

        // South Africa is painted after Lesotho; its interior ring must keep
        // the enclave visible even when both are visited.
        visited = setOf("ZA")
        val southAfricaOnly = shot()
        visited = setOf("ZA", "LS")
        assertFalse("Lesotho is painted over by South Africa", southAfricaOnly.pixels.contentEquals(pixels()))
    }

    @Test
    @Config(qualifiers = "w1600dp-h1000dp-xhdpi")
    fun `Lesotho enclave interior is not painted over by South Africa`() {
        val paths = productionPaths()
        setMapContent(paths, width = 1500)

        val empty = shot()
        val width = empty.width
        val height = empty.height
        val lesotho = transform(paths.first { it.code == "LS" }.path, width, height)
        val southAfrica = transform(paths.first { it.code == "ZA" }.path, width, height)
        val lesothoInterior = interiorPoint(lesotho)
        val southAfricaInterior = interiorPoint(southAfrica, excluded = lesotho)

        visited = setOf("ZA")
        val southAfricaOnly = shot()
        // South Africa's hole must leave Lesotho's interior untouched.
        assertEquals(
            "South Africa painted over Lesotho at $lesothoInterior",
            empty.pixel(lesothoInterior.first, lesothoInterior.second),
            southAfricaOnly.pixel(lesothoInterior.first, lesothoInterior.second),
        )
        assertNotEquals(
            "South Africa's interior did not change when visited",
            empty.pixel(southAfricaInterior.first, southAfricaInterior.second),
            southAfricaOnly.pixel(southAfricaInterior.first, southAfricaInterior.second),
        )

        visited = setOf("ZA", "LS")
        val both = shot()
        assertNotEquals(
            "Lesotho stayed invisible when it was visited",
            southAfricaOnly.pixel(lesothoInterior.first, lesothoInterior.second),
            both.pixel(lesothoInterior.first, lesothoInterior.second),
        )
    }
}
