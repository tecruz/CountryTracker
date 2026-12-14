package com.tecruz.countrytracker.core.designsystem

import androidx.compose.ui.graphics.Color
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
