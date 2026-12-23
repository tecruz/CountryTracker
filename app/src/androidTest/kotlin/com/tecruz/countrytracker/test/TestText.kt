package com.tecruz.countrytracker.test

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.test.core.app.ApplicationProvider
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.core.presentation.CountryLocalization
import com.tecruz.countrytracker.core.presentation.labelRes
import java.util.Locale

/**
 * Resolves the text the application actually renders under the device's current
 * locale, so UI assertions do not assume English.
 *
 * The helpers mirror the production presentation code: string and plural
 * resources, [CountryLocalization] for country names and [Region.labelRes] for
 * region labels.
 */
object TestText {

    val context: Context = ApplicationProvider.getApplicationContext()

    val resources get() = context.resources

    val locale: Locale get() = resources.configuration.locales[0]

    fun str(@StringRes id: Int, vararg args: Any): String = resources.getString(id, *args)

    fun plural(@PluralsRes id: Int, quantity: Int, vararg args: Any): String =
        resources.getQuantityString(id, quantity, *args)

    /** Country display name exactly as the list and detail screens resolve it. */
    fun countryName(code: String, englishFallback: String): String = CountryLocalization.displayName(
        code = code,
        englishFallback = englishFallback,
        locale = locale,
        overrides = mapOf("XK" to str(R.string.country_name_xk)),
    )

    /** Region chip label for the active locale. */
    fun regionLabel(region: Region): String = str(region.labelRes)

    /** Region label for a database region value, mirroring the list item. */
    fun regionLabel(databaseValue: String): String =
        Region.fromDatabaseValue(databaseValue)?.let { regionLabel(it) } ?: databaseValue

    /** The "complete" word from the statistics sentence, independent of the percentage. */
    fun completeWord(): String = str(R.string.stats_complete_percentage, "").trim()

    /**
     * Plural text after the quantity ("visited countries"), for assertions that
     * must not depend on an exact count.
     */
    fun pluralSuffix(@PluralsRes id: Int): String = plural(id, 2, 2).substringAfter("2")

    /** Completion percentage exactly as the statistics card formats it. */
    fun percentage(value: Int): String = CountryLocalization.formatPercentage(value, locale)
}
