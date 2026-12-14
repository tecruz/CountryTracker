package com.tecruz.countrytracker.core.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import com.tecruz.countrytracker.R
import java.text.Collator
import java.text.DateFormat
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.regex.Pattern

/**
 * Locale-aware presentation helpers for country names, search and values.
 *
 * The application locale is always passed explicitly. Nothing here caches by
 * country code alone or falls back to [Locale.getDefault] for the active
 * language.
 */
object CountryLocalization {

    const val PORTUGUESE_LANGUAGE = "pt"

    private val COMBINING_MARKS: Pattern = Pattern.compile("\\p{Mn}+")
    private val UTC: TimeZone = TimeZone.getTimeZone("UTC")
    private const val PERCENT_FRACTION_DIGITS = 0
    private const val PERCENT_SCALE = 100.0

    private val supportedAliasLocales: List<Locale> = listOf(
        Locale.ENGLISH,
        Locale.forLanguageTag("pt-PT"),
    )

    private val knownIsoCountries: Set<String> = Locale.getISOCountries().toSet()

    /**
     * Resolves a display name from an ISO code in [locale].
     *
     * Platform data can return the code itself, an empty value, or a generic
     * "unknown region" for nonstandard codes such as `XK`; in those cases
     * [englishFallback] is used. [overrides] (keyed by upper-case code) take
     * precedence.
     */
    fun displayName(
        code: String,
        englishFallback: String,
        locale: Locale,
        overrides: Map<String, String> = emptyMap(),
    ): String {
        val normalizedCode = code.trim().uppercase(Locale.ROOT)
        overrides[normalizedCode]?.takeIf { it.isNotBlank() }?.let { return it }
        if (normalizedCode.length != 2 ||
            !normalizedCode.all { it in 'A'..'Z' } ||
            normalizedCode !in knownIsoCountries
        ) {
            return englishFallback
        }
        val countryLocale = Locale.Builder().setRegion(normalizedCode).build()
        val localized = countryLocale.getDisplayCountry(locale)
        return if (localized.isBlank() ||
            localized.equals(normalizedCode, ignoreCase = true) ||
            localized.equals(countryLocale.country, ignoreCase = true)
        ) {
            englishFallback
        } else {
            localized
        }
    }

    /**
     * Names a country can be found by: active locale, every supported
     * language, and the ISO code. Keeping both supported languages means a
     * saved Portuguese query still matches after switching to English.
     */
    fun searchAliases(
        code: String,
        englishFallback: String,
        locale: Locale,
        overrides: Map<String, String> = emptyMap(),
    ): List<String> {
        val locales = (listOf(locale) + supportedAliasLocales).distinctBy { it.toLanguageTag() }
        val localizedNames = locales.map { displayName(code, englishFallback, it, overrides) }
        // The canonical metadata name can differ from every platform name
        // (for example "Ivory Coast" versus "Côte d'Ivoire"), so it is always
        // an alias in addition to the localized names and the ISO code.
        return (localizedNames + englishFallback + code)
            .filter { it.isNotBlank() }
            .distinctBy { normalizeForSearch(it) }
    }

    /** Unicode-normalized, accent-insensitive, case-folded search text. */
    fun normalizeForSearch(value: String): String = COMBINING_MARKS
        .matcher(java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD))
        .replaceAll("")
        .lowercase(Locale.ROOT)
        .trim()

    /** Locale-aware display-name ordering. */
    fun collator(locale: Locale): Collator = Collator.getInstance(locale).apply {
        strength = Collator.PRIMARY
    }

    /**
     * Formats a visit timestamp as a locale-specific date in UTC.
     *
     * Material date pickers expose UTC calendar dates, so formatting in UTC
     * keeps the selected day stable across time zones.
     */
    fun formatDate(epochMillis: Long, locale: Locale): String {
        val format = DateFormat.getDateInstance(DateFormat.LONG, locale) as SimpleDateFormat
        format.timeZone = UTC
        return format.format(Date(epochMillis))
    }

    /** Formats a 0..100 completion value with the locale's percent rules. */
    fun formatPercentage(percentage: Int, locale: Locale): String = NumberFormat
        .getPercentInstance(locale)
        .apply { maximumFractionDigits = PERCENT_FRACTION_DIGITS }
        .format(percentage / PERCENT_SCALE)
}

/** Overrides for codes platform locale data does not name reliably. */
@Composable
fun rememberCountryNameOverrides(): Map<String, String> {
    val xk = androidx.compose.ui.res.stringResource(R.string.country_name_xk)
    return remember(xk) { mapOf("XK" to xk) }
}

/** Active application locale from the current Compose configuration. */
@Composable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]

/** Resolves a country's display name in the active composition locale. */
@Composable
fun localizedCountryName(code: String, englishFallback: String): String {
    val locale = currentLocale()
    val overrides = rememberCountryNameOverrides()
    return remember(code, englishFallback, locale, overrides) {
        CountryLocalization.displayName(code, englishFallback, locale, overrides)
    }
}
