package com.tecruz.countrytracker.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/**
 * Contrast checks for the foreground/background combinations corrected for
 * accessibility. Targets: 4.5:1 for normal text, 3:1 for large text and
 * meaningful graphics.
 */
class AccessibilityContrastTest {

    @Test
    fun `star rating graphics reach three to one against white`() {
        assertContrast(StarYellow, Color.White, minimum = 3.0)
    }

    @Test
    fun `white text on primary green reaches normal text contrast`() {
        assertContrast(Color.White, PrimaryGreen, minimum = 4.5)
    }

    @Test
    fun `selected chip foreground is readable on the light green background`() {
        assertContrast(OnPrimaryContainer, PrimaryLight, minimum = 4.5)
    }

    @Test
    fun `statistics labels reach normal text contrast on every gradient stop`() {
        listOf(StatsGradientStart, StatsGradientMid, StatsGradientEnd).forEach { background ->
            assertContrast(StatsLabelColor, background, minimum = 4.5)
        }
    }

    @Test
    fun `statistics values reach normal text contrast on every gradient stop`() {
        listOf(StatsGradientStart, StatsGradientMid, StatsGradientEnd).forEach { background ->
            assertContrast(StatsValueColor, background, minimum = 4.5)
        }
    }

    @Test
    fun `toolbar title reaches large text contrast at the lightest gradient stop`() {
        assertContrast(Color.White, TopBarGradientEnd, minimum = 3.0)
    }

    @Test
    fun `search field content stays readable on its light container`() {
        assertContrast(OnSurface, Color.White, minimum = 4.5)
        assertContrast(OnSurfaceVariant, Color.White, minimum = 4.5)
    }

    @Test
    fun `unselected chip content stays readable on its light container`() {
        assertContrast(OnSurface, Color.White, minimum = 4.5)
    }

    @Test
    fun `dialog content and actions stay readable on the light surface`() {
        assertContrast(OnSurface, Surface, minimum = 4.5)
        assertContrast(OnSurfaceVariant, Surface, minimum = 4.5)
        assertContrast(PrimaryGreen, Surface, minimum = 4.5)
    }

    @Test
    fun `map and retry actions stay readable on the app background`() {
        assertContrast(OnSurface, Background, minimum = 4.5)
        assertContrast(OnSurfaceVariant, Background, minimum = 4.5)
    }

    @Test
    fun `light scheme dialog roles reach their contrast targets`() {
        assertProductionDialogRoles(LightColorScheme)
    }

    @Test
    fun `dark scheme dialog roles reach their contrast targets`() {
        assertProductionDialogRoles(DarkColorScheme)
    }

    @Test
    fun `resolver preserves a passing preferred foreground`() {
        val preferred = Color(0xFF1B5E20)
        assertEquals(
            preferred,
            resolveContrastingColor(Color.White, NORMAL_TEXT_CONTRAST, listOf(preferred, Color(0xFF9E9E9E))),
        )
    }

    @Test
    fun `resolver substitutes an insufficient foreground`() {
        val fallback = Color(0xFF1B5E20)
        assertEquals(
            fallback,
            resolveContrastingColor(Color.White, NORMAL_TEXT_CONTRAST, listOf(Color(0xFFFFF176), fallback)),
        )
    }

    @Test
    fun `resolver falls back to black or white when every candidate fails`() {
        val background = Color(0xFF808080)
        val resolved = resolveContrastingColor(
            background,
            NORMAL_TEXT_CONTRAST,
            listOf(Color(0xFF999999), Color(0xFF777777)),
        )

        assertTrue(resolved == Color.Black || resolved == Color.White)
        assertContrast(resolved, background, minimum = NORMAL_TEXT_CONTRAST)
    }

    @Test
    fun `roles recover from a deliberately poor light scheme`() {
        assertDialogRoles(
            lightColorScheme(
                primary = Color(0xFFFFFDE7),
                onSurface = Color(0xFFEEEEEE),
                surface = Color.White,
                error = Color(0xFFFFEBEE),
                outline = Color(0xFFF5F5F5),
            ),
        )
    }

    @Test
    fun `roles recover from a deliberately poor dark scheme`() {
        assertDialogRoles(
            darkColorScheme(
                primary = Color(0xFF101010),
                onSurface = Color(0xFF202020),
                surface = Color(0xFF191919),
                error = Color(0xFF200000),
                outline = Color(0xFF252525),
            ),
        )
    }

    @Test
    fun `search content and effective focus border reach their targets`() {
        listOf(LightColorScheme, DarkColorScheme).forEach { scheme ->
            assertContrast(scheme.onSurface, scheme.surface, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.onSurfaceVariant, scheme.surface, minimum = NORMAL_TEXT_CONTRAST)
            // The focused border is opaque, not an alpha-reduced primary.
            assertContrast(scheme.actionOnSurface, scheme.surface, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.actionOnSurface, scheme.surface, minimum = GRAPHIC_CONTRAST)
        }
    }

    @Test
    fun `tab labels and indicators reach their targets`() {
        listOf(LightColorScheme, DarkColorScheme).forEach { scheme ->
            assertContrast(scheme.actionOnSurface, scheme.surface, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.onSurfaceVariant, scheme.surface, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.graphicOnSurface, scheme.surface, minimum = GRAPHIC_CONTRAST)
        }
    }

    @Test
    fun `every chip label and checkmark combination reaches its target`() {
        listOf(LightColorScheme, DarkColorScheme).forEach { scheme ->
            // Unselected.
            assertContrast(scheme.onSurface, scheme.surface, minimum = NORMAL_TEXT_CONTRAST)
            // Selected visited-only.
            assertContrast(scheme.onPrimary, scheme.primary, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.onPrimary, scheme.primary, minimum = GRAPHIC_CONTRAST)
            // Selected region.
            assertContrast(scheme.actionOnPrimaryContainer, scheme.primaryContainer, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.actionOnPrimaryContainer, scheme.primaryContainer, minimum = GRAPHIC_CONTRAST)
            // Unselected boundary.
            assertContrast(scheme.outline, scheme.surface, minimum = GRAPHIC_CONTRAST)
        }
    }

    @Test
    fun `country card text and visited checkmark reach their targets at every stop`() {
        listOf(LightColorScheme, DarkColorScheme).forEach { scheme ->
            val visitedStops = scheme.countryItemVisitedStops
            (scheme.countryItemNeutralStops + visitedStops).forEach { stop ->
                assertContrast(scheme.onSurface, stop, minimum = NORMAL_TEXT_CONTRAST)
                assertContrast(scheme.onSurfaceVariant, stop, minimum = NORMAL_TEXT_CONTRAST)
            }
            visitedStops.forEach { stop ->
                assertContrast(scheme.countryItemVisitedCheck, stop, minimum = GRAPHIC_CONTRAST)
            }
        }
    }

    @Test
    fun `map status text graphics and legend boundaries reach their targets`() {
        listOf(LightColorScheme, DarkColorScheme).forEach { scheme ->
            assertContrast(scheme.actionOnBackground, scheme.background, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.onSurfaceVariant, scheme.background, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.graphicOnBackground, scheme.background, minimum = GRAPHIC_CONTRAST)
            // Legend swatch boundary against the screen background.
            assertContrast(scheme.outline, scheme.background, minimum = GRAPHIC_CONTRAST)
        }
        listOf(MapVisitedLight, MapVisitedDark).forEach { fill ->
            assertContrast(MapVisitedBorder, fill, minimum = GRAPHIC_CONTRAST)
        }
        // The visible legend swatches and the visited stroke must also remain
        // distinguishable from adjacent land and ocean colours.
        listOf(LandColor, OceanGradientStart, OceanGradientEnd).forEach { adjacent ->
            assertContrast(MapVisitedBorder, adjacent, minimum = GRAPHIC_CONTRAST)
        }
        // The canvas draws a 20% country shadow behind each coastline, which
        // darkens the adjacent ocean, so the strokes must also clear that.
        listOf(OceanGradientStart, OceanGradientMid, OceanGradientEnd).forEach { oceanStop ->
            val shadowedOcean = CountryShadow.compositeOver(oceanStop)
            assertContrast(MapVisitedBorder, shadowedOcean, minimum = GRAPHIC_CONTRAST)
        }
        // Unvisited country outlines cross both the land gradient and the
        // ocean, so they must stay distinguishable on every stop.
        listOf(
            LandColor,
            LandShadow,
            OceanGradientStart,
            OceanGradientMid,
            OceanGradientEnd,
        ).forEach { adjacent ->
            assertContrast(MapBorder, adjacent, minimum = GRAPHIC_CONTRAST)
        }
        // Along shadowed coastlines the adjacent background is the ocean
        // darkened by CountryShadow, not the raw gradient stop.
        listOf(OceanGradientStart, OceanGradientMid, OceanGradientEnd).forEach { oceanStop ->
            assertContrast(MapBorder, CountryShadow.compositeOver(oceanStop), minimum = GRAPHIC_CONTRAST)
        }
    }

    @Test
    fun `saving indicator reaches graphic contrast on its container`() {
        listOf(LightColorScheme, DarkColorScheme).forEach { scheme ->
            assertContrast(scheme.onPrimaryContainer, scheme.primaryContainer, minimum = GRAPHIC_CONTRAST)
        }
    }

    @Test
    fun `statistics values labels and icons reach their targets at every stop`() {
        listOf(LightColorScheme, DarkColorScheme).forEach { scheme ->
            val stops = scheme.statsGradientStops
            val checkedStops = stops + interpolatedStops(stops)
            checkedStops.forEach { stop ->
                assertContrast(scheme.statsTextOnGradient, stop, minimum = NORMAL_TEXT_CONTRAST)
            }
            stops.forEach { stop ->
                listOf(StatsIconVisited, StatsIconTotal, StatsIconComplete).forEach { icon ->
                    assertContrast(scheme.statsIconOnGradient(icon), stop, minimum = GRAPHIC_CONTRAST)
                }
            }
        }
    }

    @Test
    fun `visit status content reaches its targets at every stop`() {
        listOf(LightColorScheme, DarkColorScheme).forEach { scheme ->
            val stops = scheme.visitStatusGradientStops
            (stops + interpolatedStops(stops)).forEach { stop ->
                assertContrast(scheme.visitStatusOnGradient, stop, minimum = NORMAL_TEXT_CONTRAST)
                assertContrast(scheme.visitStatusIconOnGradient, stop, minimum = GRAPHIC_CONTRAST)
            }
            assertContrast(scheme.actionOnPrimaryContainer, scheme.primaryContainer, minimum = NORMAL_TEXT_CONTRAST)
        }
    }

    @Test
    fun `hero content reaches its targets across pulse states`() {
        listOf(LightColorScheme, DarkColorScheme).forEach { scheme ->
            val stops = scheme.heroGradientStops + interpolatedStops(scheme.heroGradientStops)
            val pulseAlphas = listOf(0.2f, 0.3f)
            stops.forEach { stop ->
                pulseAlphas.forEach { alpha ->
                    val pulsed = scheme.heroPulse.copy(alpha = alpha).compositeOver(stop)
                    assertContrast(scheme.heroHeadingOnGradient, pulsed, minimum = NORMAL_TEXT_CONTRAST)
                    assertContrast(scheme.heroSupportingOnGradient, pulsed, minimum = NORMAL_TEXT_CONTRAST)
                }
            }
        }
    }

    @Test
    fun `rating and notes content reaches its targets on the surface`() {
        listOf(LightColorScheme, DarkColorScheme).forEach { scheme ->
            assertContrast(scheme.onSurface, scheme.surface, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.onSurfaceVariant, scheme.surface, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.ratingOnSurface, scheme.surface, minimum = GRAPHIC_CONTRAST)
            assertContrast(scheme.ratingOutlineOnSurface, scheme.surface, minimum = GRAPHIC_CONTRAST)
            // Edit and navigation icons.
            assertContrast(scheme.graphicOnSurface, scheme.surface, minimum = GRAPHIC_CONTRAST)
        }
    }

    @Test
    fun `date picker and confirmation actions reach their targets`() {
        listOf(LightColorScheme, DarkColorScheme).forEach { scheme ->
            assertContrast(scheme.actionOnSurface, scheme.surface, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.onSurface, scheme.surface, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.onSurfaceVariant, scheme.surface, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.onPrimary, scheme.primary, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.errorOnSurface, scheme.surface, minimum = NORMAL_TEXT_CONTRAST)
        }
    }

    @Test
    fun `error snackbar message and action reach their targets`() {
        listOf(LightColorScheme, DarkColorScheme).forEach { scheme ->
            assertContrast(scheme.onErrorContainer, scheme.errorContainer, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.errorOnErrorContainer, scheme.errorContainer, minimum = NORMAL_TEXT_CONTRAST)
        }
    }

    @Test
    fun `retained branded toolbar titles reach large text contrast`() {
        listOf(TopBarGradientStart, PrimaryGreen, TopBarGradientEnd).forEach { background ->
            assertContrast(Color.White, background, minimum = GRAPHIC_CONTRAST)
        }
    }

    @Test
    fun `semantic roles recover from deliberately poor schemes`() {
        listOf(
            lightColorScheme(
                primary = Color(0xFFFFFDE7),
                onSurface = Color(0xFFEEEEEE),
                surface = Color.White,
                background = Color.White,
                onBackground = Color(0xFFEEEEEE),
                error = Color(0xFFFFEBEE),
                errorContainer = Color(0xFFFFF5F5),
                onErrorContainer = Color(0xFFFFF0F0),
                outline = Color(0xFFF5F5F5),
            ),
            darkColorScheme(
                primary = Color(0xFF101010),
                onSurface = Color(0xFF202020),
                surface = Color(0xFF191919),
                background = Color(0xFF191919),
                onBackground = Color(0xFF202020),
                error = Color(0xFF200000),
                errorContainer = Color(0xFF201010),
                onErrorContainer = Color(0xFF301010),
                outline = Color(0xFF252525),
            ),
        ).forEach { scheme ->
            assertContrast(scheme.actionOnBackground, scheme.background, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.actionOnPrimaryContainer, scheme.primaryContainer, minimum = NORMAL_TEXT_CONTRAST)
            assertContrast(scheme.graphicOnSurface, scheme.surface, minimum = GRAPHIC_CONTRAST)
            assertContrast(scheme.graphicOnBackground, scheme.background, minimum = GRAPHIC_CONTRAST)
            assertContrast(scheme.ratingOnSurface, scheme.surface, minimum = GRAPHIC_CONTRAST)
            assertContrast(scheme.ratingOutlineOnSurface, scheme.surface, minimum = GRAPHIC_CONTRAST)
            assertContrast(scheme.errorOnErrorContainer, scheme.errorContainer, minimum = NORMAL_TEXT_CONTRAST)
        }
    }

    private fun interpolatedStops(stops: List<Color>): List<Color> = stops.zipWithNext { start, end ->
        lerp(start, end, 0.5f)
    }

    private fun assertProductionDialogRoles(scheme: ColorScheme) {
        val surface = scheme.surface
        // Title and entered text.
        assertContrast(scheme.onSurface, surface, minimum = NORMAL_TEXT_CONTRAST)
        // Label, placeholder, counter and disabled Save.
        assertContrast(scheme.onSurfaceVariant, surface, minimum = NORMAL_TEXT_CONTRAST)
        assertDialogRoles(scheme)
    }

    private fun assertDialogRoles(scheme: ColorScheme) {
        val surface = scheme.surface
        // Enabled actions, focused border and cursor.
        assertContrast(scheme.actionOnSurface, surface, minimum = NORMAL_TEXT_CONTRAST)
        // Validation message, error label, error border and error cursor.
        assertContrast(scheme.errorOnSurface, surface, minimum = NORMAL_TEXT_CONTRAST)
        // Unfocused border.
        assertContrast(scheme.outlineOnSurface, surface, minimum = GRAPHIC_CONTRAST)
    }

    private fun assertContrast(foreground: Color, background: Color, minimum: Double) {
        val ratio = contrastRatio(foreground, background)
        assertTrue(
            "Expected contrast >= $minimum but was $ratio for $foreground on $background",
            ratio >= minimum,
        )
    }

    private fun contrastRatio(first: Color, second: Color): Double {
        val lighter = maxOf(relativeLuminance(first), relativeLuminance(second))
        val darker = minOf(relativeLuminance(first), relativeLuminance(second))
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(color: Color): Double {
        fun channel(value: Float): Double {
            val c = value.toDouble()
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) +
            0.7152 * channel(color.green) +
            0.0722 * channel(color.blue)
    }
}
