package com.tecruz.countrytracker.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.test.junit4.createComposeRule
import com.tecruz.countrytracker.test.KoinResetRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.pow

/**
 * Resolves the production [CountryTrackerTheme] under each configuration and
 * checks the actual dialog foreground/background pairs.
 */
@RunWith(RobolectricTestRunner::class)
class ThemeContrastTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule
    val koinResetRule = KoinResetRule()

    @Test
    fun `static light theme keeps the production palette`() {
        val scheme = resolvedScheme(darkTheme = false, dynamicColor = false)

        assertEquals(LightColorScheme.surface, scheme.surface)
        assertEquals(LightColorScheme.primary, scheme.primary)
        assertEquals(LightColorScheme.error, scheme.error)
        assertDialogPairs(scheme)
        assertSurfacePairs(scheme)
    }

    @Test
    fun `static dark theme keeps the production palette`() {
        val scheme = resolvedScheme(darkTheme = true, dynamicColor = false)

        assertEquals(DarkColorScheme.surface, scheme.surface)
        assertEquals(DarkColorScheme.primary, scheme.primary)
        assertEquals(DarkColorScheme.error, scheme.error)
        assertDialogPairs(scheme)
        assertSurfacePairs(scheme)
    }

    @Test
    fun `dynamic light theme resolves contrast safe dialog pairs`() {
        val scheme = resolvedScheme(darkTheme = false, dynamicColor = true)
        assertDialogPairs(scheme)
        assertSurfacePairs(scheme)
    }

    @Test
    fun `dynamic dark theme resolves contrast safe dialog pairs`() {
        val scheme = resolvedScheme(darkTheme = true, dynamicColor = true)
        assertDialogPairs(scheme)
        assertSurfacePairs(scheme)
    }

    @Test
    fun `dynamic colour below api 31 falls back to the static schemes`() {
        var dynamicRequested = false
        val light = resolveColorScheme(
            darkTheme = false,
            dynamicColor = true,
            sdkInt = 30,
            dynamicLight = {
                dynamicRequested = true
                LightColorScheme
            },
            dynamicDark = {
                dynamicRequested = true
                DarkColorScheme
            },
        )
        val dark = resolveColorScheme(
            darkTheme = true,
            dynamicColor = true,
            sdkInt = 30,
            dynamicLight = {
                dynamicRequested = true
                LightColorScheme
            },
            dynamicDark = {
                dynamicRequested = true
                DarkColorScheme
            },
        )

        assertFalse(dynamicRequested)
        assertEquals(LightColorScheme.surface, light.surface)
        assertEquals(DarkColorScheme.surface, dark.surface)
        assertDialogPairs(light)
        assertSurfacePairs(light)
        assertDialogPairs(dark)
        assertSurfacePairs(dark)
    }

    private fun resolvedScheme(darkTheme: Boolean, dynamicColor: Boolean): ColorScheme {
        var scheme: ColorScheme? = null
        composeTestRule.setContent {
            CountryTrackerTheme(darkTheme = darkTheme, dynamicColor = dynamicColor) {
                scheme = MaterialTheme.colorScheme
            }
        }
        composeTestRule.waitForIdle()
        return requireNotNull(scheme)
    }

    private fun assertDialogPairs(scheme: ColorScheme) {
        val background = scheme.surface
        // Title and entered text.
        assertContrast(scheme.onSurface, background, minimum = 4.5)
        // Enabled actions, focused border and cursor.
        assertContrast(scheme.actionOnSurface, background, minimum = 4.5)
        // Label, placeholder, counter and disabled Save.
        assertContrast(scheme.onSurfaceVariant, background, minimum = 4.5)
        // Validation message, error label, error border and error cursor.
        assertContrast(scheme.errorOnSurface, background, minimum = 4.5)
        // Unfocused border.
        assertContrast(scheme.outlineOnSurface, background, minimum = 3.0)
    }

    private fun assertSurfacePairs(scheme: ColorScheme) {
        // Search, tabs and the date picker share the surface.
        assertContrast(scheme.onSurface, scheme.surface, minimum = 4.5)
        assertContrast(scheme.onSurfaceVariant, scheme.surface, minimum = 4.5)
        assertContrast(scheme.actionOnSurface, scheme.surface, minimum = 4.5)
        assertContrast(scheme.onPrimary, scheme.primary, minimum = 4.5)
        // Tab indicator uses the same graphic role production configures.
        assertContrast(scheme.graphicOnSurface, scheme.surface, minimum = 3.0)
        // Filter chips resolve their selected-region foreground through
        // actionOnPrimaryContainer, not onPrimaryContainer directly.
        assertContrast(scheme.actionOnPrimaryContainer, scheme.primaryContainer, minimum = 4.5)
        assertContrast(scheme.actionOnPrimaryContainer, scheme.primaryContainer, minimum = 3.0)
        // Saving indicator on the primary-container pill.
        assertContrast(scheme.onPrimaryContainer, scheme.primaryContainer, minimum = 3.0)

        // Screen-level content sits on the background.
        assertContrast(scheme.onBackground, scheme.background, minimum = 4.5)
        assertContrast(scheme.onSurfaceVariant, scheme.background, minimum = 4.5)
        assertContrast(scheme.actionOnBackground, scheme.background, minimum = 4.5)
        assertContrast(scheme.graphicOnBackground, scheme.background, minimum = 3.0)

        // Country cards.
        (scheme.countryItemNeutralStops + scheme.countryItemVisitedStops).forEach { stop ->
            assertContrast(scheme.onSurface, stop, minimum = 4.5)
            assertContrast(scheme.onSurfaceVariant, stop, minimum = 4.5)
        }
        scheme.countryItemVisitedStops.forEach { stop ->
            assertContrast(scheme.countryItemVisitedCheck, stop, minimum = 3.0)
        }

        // Statistics.
        scheme.statsGradientStops.forEach { stop ->
            assertContrast(scheme.statsTextOnGradient, stop, minimum = 4.5)
            assertContrast(scheme.statsIconOnGradient(StatsIconComplete), stop, minimum = 3.0)
            assertContrast(scheme.statsIconOnGradient(StatsIconVisited), stop, minimum = 3.0)
        }

        // Visit status.
        scheme.visitStatusGradientStops.forEach { stop ->
            assertContrast(scheme.visitStatusOnGradient, stop, minimum = 4.5)
            assertContrast(scheme.visitStatusIconOnGradient, stop, minimum = 3.0)
        }

        // Hero across the whole pulse range.
        scheme.heroGradientStops.forEach { stop ->
            listOf(0.2f, 0.3f).forEach { alpha ->
                val pulsed = scheme.heroPulse.copy(alpha = alpha).compositeOver(stop)
                assertContrast(scheme.heroHeadingOnGradient, pulsed, minimum = 4.5)
                assertContrast(scheme.heroSupportingOnGradient, pulsed, minimum = 4.5)
            }
        }

        // Rating, notes and the error snackbar.
        assertContrast(scheme.ratingOnSurface, scheme.surface, minimum = 3.0)
        assertContrast(scheme.ratingOutlineOnSurface, scheme.surface, minimum = 3.0)
        assertContrast(scheme.graphicOnSurface, scheme.surface, minimum = 3.0)
        assertContrast(scheme.errorOnErrorContainer, scheme.errorContainer, minimum = 4.5)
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
