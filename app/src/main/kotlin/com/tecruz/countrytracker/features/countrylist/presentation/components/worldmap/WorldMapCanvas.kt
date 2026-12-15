package com.tecruz.countrytracker.features.countrylist.presentation.components.worldmap

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.CountryShadow
import com.tecruz.countrytracker.core.designsystem.LandColor
import com.tecruz.countrytracker.core.designsystem.LandShadow
import com.tecruz.countrytracker.core.designsystem.MapBorder
import com.tecruz.countrytracker.core.designsystem.MapVisitedBorder
import com.tecruz.countrytracker.core.designsystem.MapVisitedDark
import com.tecruz.countrytracker.core.designsystem.MapVisitedLight
import com.tecruz.countrytracker.core.designsystem.OceanGradientEnd
import com.tecruz.countrytracker.core.designsystem.OceanGradientMid
import com.tecruz.countrytracker.core.designsystem.OceanGradientStart
import com.tecruz.countrytracker.core.designsystem.preview.DevicePreviews
import com.tecruz.countrytracker.core.designsystem.preview.PreviewWrapper
import com.tecruz.countrytracker.core.domain.model.WorldMapViewport
import com.tecruz.countrytracker.features.countrylist.presentation.components.worldmap.model.CountryPathData
import com.tecruz.countrytracker.features.countrylist.presentation.components.worldmap.model.TransformedCountry

// Shimmer highlight positioning constants
private const val HIGHLIGHT_CENTER_X_RATIO = 0.3f
private const val HIGHLIGHT_CENTER_Y_RATIO = 0.2f
private const val HIGHLIGHT_RADIUS_RATIO = 0.5f

/**
 * A static world map canvas that displays visited countries in color.
 *
 * Features:
 * - Static view (no zoom, pan, or interaction)
 * - Beautiful ocean gradient background
 * - Shadows and depth effects for countries
 * - Visited countries highlighted in green
 * - Purely visual display
 * - Draws paths that were already parsed outside composition
 * - Cached transformed paths via drawWithCache
 *
 * @param visitedCountryCodes Set of ISO country codes that have been visited
 * @param countryPaths Parsed outlines. Composition does not read assets or parse SVG.
 * @param modifier Modifier for the Canvas
 * @param unvisitedColor Color for unvisited countries
 * @param borderColor Color for country borders
 */
@Composable
fun WorldMapCanvas(
    visitedCountryCodes: Set<String>,
    countryPaths: List<CountryPathData>,
    modifier: Modifier = Modifier,
    unvisitedColor: Color = LandColor,
    borderColor: Color = MapBorder,
) {
    val outlineCodes = remember(countryPaths) {
        countryPaths.mapTo(mutableSetOf()) { it.code }
    }
    val visitedCount = visitedCountryCodes.size
    val highlightedCount = visitedCountryCodes.count { it in outlineCodes }
    // Localized summary; never dump ISO codes or rely on color alone. Tracked
    // visits without an outline are announced apart from visible highlights.
    val visitedDescription = when {
        visitedCount == 0 -> stringResource(R.string.map_description_empty)
        visitedCount == highlightedCount -> pluralStringResource(
            R.plurals.map_description_visited,
            visitedCount,
            visitedCount,
        )
        else -> {
            val visited = pluralStringResource(
                R.plurals.visited_country_count,
                visitedCount,
                visitedCount,
            )
            val highlighted = pluralStringResource(
                R.plurals.map_highlighted_country_count,
                highlightedCount,
                highlightedCount,
            )
            stringResource(R.string.map_description_partial, visited, highlighted)
        }
    }

    Box(
        modifier = modifier
            .testTag("world_map")
            .semantics {
                contentDescription = visitedDescription
                role = Role.Image
            }
            .drawWithCache {
                val canvasWidth = size.width
                val canvasHeight = size.height

                // Calculate scale to fit the map while maintaining aspect ratio
                val scaleX = canvasWidth / WorldMapViewport.WIDTH
                val scaleY = canvasHeight / WorldMapViewport.HEIGHT
                val scale = minOf(scaleX, scaleY)

                // Center the map
                val scaledWidth = WorldMapViewport.WIDTH * scale
                val scaledHeight = WorldMapViewport.HEIGHT * scale
                val offsetX = (canvasWidth - scaledWidth) / 2
                val offsetY = (canvasHeight - scaledHeight) / 2

                // Pre-compute transformed paths (runs only on size change)
                val transformedCountries = countryPaths.map { countryData ->
                    val fillPath = Path().apply {
                        addPath(countryData.path)
                        transform(
                            Matrix().apply {
                                translate(offsetX, offsetY)
                                scale(scale, scale)
                            },
                        )
                    }
                    val shadowPath = Path().apply {
                        addPath(countryData.path)
                        transform(
                            Matrix().apply {
                                translate(offsetX + 2f, offsetY + 2f)
                                scale(scale, scale)
                            },
                        )
                    }
                    TransformedCountry(countryData.code, fillPath, shadowPath)
                }

                // Pre-compute ocean background
                val oceanBrush = Brush.verticalGradient(
                    colors = listOf(OceanGradientStart, OceanGradientMid, OceanGradientEnd),
                    startY = 0f,
                    endY = canvasHeight,
                )
                val highlightBrush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.15f), Color.Transparent),
                    center = Offset(
                        canvasWidth * HIGHLIGHT_CENTER_X_RATIO,
                        canvasHeight * HIGHLIGHT_CENTER_Y_RATIO,
                    ),
                    radius = canvasWidth * HIGHLIGHT_RADIUS_RATIO,
                )

                onDrawBehind {
                    // Draw ocean background
                    drawRect(brush = oceanBrush, size = Size(canvasWidth, canvasHeight))
                    drawRect(brush = highlightBrush, size = Size(canvasWidth, canvasHeight))

                    // Draw all countries
                    transformedCountries.forEach { country ->
                        val isVisited = visitedCountryCodes.contains(country.code)
                        val fillBrush = if (isVisited) {
                            Brush.verticalGradient(
                                colors = listOf(MapVisitedLight, MapVisitedDark),
                            )
                        } else {
                            Brush.verticalGradient(
                                colors = listOf(unvisitedColor, LandShadow),
                            )
                        }
                        val strokeColor = if (isVisited) MapVisitedBorder else borderColor

                        // Draw shadow
                        drawPath(path = country.shadowPath, color = CountryShadow, style = Fill)

                        // Draw fill
                        drawPath(path = country.fillPath, brush = fillBrush, style = Fill)

                        // Draw border. Visited countries also get a thicker
                        // contrasting outline plus hatching so visits remain
                        // distinguishable without color.
                        drawPath(
                            path = country.fillPath,
                            color = strokeColor,
                            style = Stroke(width = if (isVisited) 1.8f else 0.8f),
                        )
                        if (isVisited) {
                            clipPath(country.fillPath) {
                                val spacing = 8f
                                var x = -size.height
                                while (x < size.width) {
                                    drawLine(
                                        // Opaque: the previous 45% alpha hatch
                                        // composited to less than 2:1 on the fill.
                                        color = MapVisitedBorder,
                                        start = Offset(x, 0f),
                                        end = Offset(x + size.height, size.height),
                                        strokeWidth = 1.2f,
                                    )
                                    x += spacing
                                }
                            }
                        }
                    }
                }
            },
    )
}

@DevicePreviews
@Composable
internal fun WorldMapCanvasPreview() {
    PreviewWrapper {
        val previewBounds = Rect(10f, 10f, 200f, 120f)
        val previewPath = Path().apply { addRect(previewBounds) }
        WorldMapCanvas(
            visitedCountryCodes = setOf("US"),
            countryPaths = listOf(CountryPathData("US", previewPath, previewBounds)),
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f)
                .padding(16.dp),
        )
    }
}
