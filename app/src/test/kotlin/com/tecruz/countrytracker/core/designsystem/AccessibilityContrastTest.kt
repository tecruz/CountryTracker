package com.tecruz.countrytracker.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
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
