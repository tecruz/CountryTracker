package com.tecruz.countrytracker.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

// Light Theme Colors
val PrimaryGreen = Color(0xFF00845D)
val PrimaryLight = Color(0xFF6CDBAC)
val PrimaryContainer = Color(0xFF89F8C7)
val OnPrimary = Color(0xFFFFFFFF)
val OnPrimaryContainer = Color(0xFF002114)

val Secondary = Color(0xFF4D6357)
val SecondaryContainer = Color(0xFFCFE9D9)
val OnSecondary = Color(0xFFFFFFFF)
val OnSecondaryContainer = Color(0xFF0A1F16)

val Tertiary = Color(0xFF3D6373)
val TertiaryContainer = Color(0xFFC1E8FB)
val OnTertiary = Color(0xFFFFFFFF)
val OnTertiaryContainer = Color(0xFF001F29)

val Error = Color(0xFFBA1A1A)
val ErrorContainer = Color(0xFFFFDAD6)
val OnError = Color(0xFFFFFFFF)
val OnErrorContainer = Color(0xFF410002)

val Background = Color(0xFFF5F8F6)
val OnBackground = Color(0xFF191C1A)

val Surface = Color(0xFFFBFDF9)
val OnSurface = Color(0xFF191C1A)
val SurfaceVariant = Color(0xFFDBE5DD)
val OnSurfaceVariant = Color(0xFF404943)

val Outline = Color(0xFF707973)
val OutlineVariant = Color(0xFFBFC9C2)

val InverseOnSurface = Color(0xFFEFF1ED)
val InverseSurface = Color(0xFF2E312F)
val InversePrimary = Color(0xFF6CDBAC)

// Darkened from #FFB800 to reach 3:1 against white for meaningful star graphics.
val StarYellow = Color(0xFFA87300)

val VisitedGradientStart = Color(0xFFF0FFF8)
val VisitedGradientEnd = Color(0xFFE8FFF3)

// World Map Colors
val OceanGradientStart = Color(0xFFB8D4E8)
val OceanGradientMid = Color(0xFF9AC5E0)
val OceanGradientEnd = Color(0xFF7FB3D8)
val LandColor = Color(0xFFF8F9FA)
val LandShadow = Color(0xFFE9ECEF)
val MapVisitedLight = Color(0xFF66BB6A)
val MapVisitedDark = Color(0xFF43A047)
val MapBorder = Color(0xFFCED4DA)
val MapVisitedBorder = Color(0xFF2E7D32)
val CountryShadow = Color(0x33000000)

// Detail Screen Colors
val HeroCardGradientEnd = Color(0xFFB8D9C9)
val VisitStatusGradientEnd = Color(0xFF9FFFD4)

// List Screen Colors
val TopBarGradientStart = Color(0xFF2D8659)
val TopBarGradientEnd = Color(0xFF35A76F)
val StatsGradientStart = Color(0xFFD4F1E3)
val StatsGradientMid = Color(0xFFB8E6D5)
val StatsGradientEnd = Color(0xFFA0D9C7)
val StatsIconVisited = Color(0xFF2E7D32)
val StatsIconTotal = Color(0xFF1B5E20)
val StatsIconComplete = Color(0xFF388E3C)
val StatsValueColor = Color(0xFF1B5E20)
val StatsLabelColor = Color(0xFF1B5E20)
val CountryItemVisitedStart = Color(0xFFF0FFF8)
val CountryItemVisitedEnd = Color(0xFFE3F9EE)
val CountryItemNeutralEnd = Color(0xFFFBFCFC)

// Dark Theme Colors
val DarkPrimary = Color(0xFF6CDBAC)
val DarkOnPrimary = Color(0xFF003826)
val DarkPrimaryContainer = Color(0xFF005138)
val DarkOnPrimaryContainer = Color(0xFF89F8C7)

val DarkSecondary = Color(0xFFB3CCBE)
val DarkOnSecondary = Color(0xFF1F352A)
val DarkSecondaryContainer = Color(0xFF354B40)
val DarkOnSecondaryContainer = Color(0xFFCFE9D9)

val DarkTertiary = Color(0xFFA5CCDE)
val DarkOnTertiary = Color(0xFF073543)
val DarkTertiaryContainer = Color(0xFF244C5B)
val DarkOnTertiaryContainer = Color(0xFFC1E8FB)

val DarkError = Color(0xFFFFB4AB)
val DarkErrorContainer = Color(0xFF93000A)
val DarkOnError = Color(0xFF690005)
val DarkOnErrorContainer = Color(0xFFFFDAD6)

val DarkBackground = Color(0xFF191C1A)
val DarkOnBackground = Color(0xFFE1E3DF)

val DarkSurface = Color(0xFF191C1A)
val DarkOnSurface = Color(0xFFE1E3DF)
val DarkSurfaceVariant = Color(0xFF404943)
val DarkOnSurfaceVariant = Color(0xFFBFC9C2)

val DarkOutline = Color(0xFF89938C)
val DarkInverseOnSurface = Color(0xFF191C1A)
val DarkInverseSurface = Color(0xFFE1E3DF)
val DarkInversePrimary = Color(0xFF006C4C)

// Contrast-safe semantic foregrounds

/** WCAG AA minimum contrast for normal-size text. */
internal const val NORMAL_TEXT_CONTRAST = 4.5

/** WCAG AA minimum contrast for large text and meaningful graphics. */
internal const val GRAPHIC_CONTRAST = 3.0

private const val CONTRAST_OFFSET = 0.05

/**
 * WCAG contrast ratio between this colour and [background].
 */
internal fun Color.contrastRatio(background: Color): Double {
    val lighter = maxOf(luminance(), background.luminance())
    val darker = minOf(luminance(), background.luminance())
    return (lighter + CONTRAST_OFFSET) / (darker + CONTRAST_OFFSET)
}

/**
 * Returns the first of [candidates] that reaches [minimumContrast] against
 * [background], falling back to black or white when none does.
 *
 * Deliberately generic so future roles can resolve another foreground,
 * background and threshold without duplicating the fallback logic.
 */
internal fun resolveContrastingColor(background: Color, minimumContrast: Double, candidates: List<Color>): Color {
    candidates.firstOrNull { it.contrastRatio(background) >= minimumContrast }?.let { return it }
    return if (Color.White.contrastRatio(background) >= Color.Black.contrastRatio(background)) {
        Color.White
    } else {
        Color.Black
    }
}

/** Action foreground (focused border, cursor, enabled buttons) on [ColorScheme.surface]. */
internal val ColorScheme.actionOnSurface: Color
    get() = resolveContrastingColor(surface, NORMAL_TEXT_CONTRAST, listOf(primary, onSurface))

/** Error foreground (validation text, error border and cursor) on [ColorScheme.surface]. */
internal val ColorScheme.errorOnSurface: Color
    get() = resolveContrastingColor(surface, NORMAL_TEXT_CONTRAST, listOf(error, onSurface))

/** Outline foreground (unfocused border) on [ColorScheme.surface]. */
internal val ColorScheme.outlineOnSurface: Color
    get() = resolveContrastingColor(surface, GRAPHIC_CONTRAST, listOf(outline, onSurface))
