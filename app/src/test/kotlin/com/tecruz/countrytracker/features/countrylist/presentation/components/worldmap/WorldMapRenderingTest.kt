package com.tecruz.countrytracker.features.countrylist.presentation.components.worldmap

import android.content.Context
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.tecruz.countrytracker.core.data.datasource.WorldMapPathData
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.util.SvgPathParser
import com.tecruz.countrytracker.features.countrylist.presentation.components.worldmap.model.CountryPathData
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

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

    private fun pixels(): IntArray {
        composeTestRule.waitForIdle()
        val bitmap = composeTestRule.onNodeWithTag("world_map").captureToImage().asAndroidBitmap()
        return IntArray(bitmap.width * bitmap.height).also {
            bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }
    }

    @Test
    fun `production geometry renders mapped territories and keeps Lesotho visible`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorldMapPathData.loadCountryPaths(context)
        val paths = WorldMapPathData.countryPaths.map { (code, svg) ->
            val path = SvgPathParser.parse(svg)
            CountryPathData(code, path, path.getBounds())
        }
        composeTestRule.setContent {
            CountryTrackerTheme(dynamicColor = false) {
                WorldMapCanvas(
                    visitedCountryCodes = visited,
                    countryPaths = paths,
                    modifier = Modifier
                        .width(328.dp)
                        .aspectRatio(16f / 9f),
                )
            }
        }

        val empty = pixels()
        for (code in listOf("LS", "ZA", "MC", "MV", "VA")) {
            visited = setOf(code)
            assertFalse("$code did not change any rendered pixel", empty.contentEquals(pixels()))
        }

        // South Africa is painted after Lesotho; its interior ring must keep
        // the enclave visible even when both are visited.
        visited = setOf("ZA")
        val southAfricaOnly = pixels()
        visited = setOf("ZA", "LS")
        assertFalse("Lesotho is painted over by South Africa", southAfricaOnly.contentEquals(pixels()))
    }
}
