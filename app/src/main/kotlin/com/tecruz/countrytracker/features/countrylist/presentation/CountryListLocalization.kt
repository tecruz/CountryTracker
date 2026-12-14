package com.tecruz.countrytracker.features.countrylist.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import com.tecruz.countrytracker.core.domain.model.Region
import com.tecruz.countrytracker.core.presentation.CountryLocalization
import com.tecruz.countrytracker.core.presentation.currentLocale
import com.tecruz.countrytracker.core.presentation.rememberCountryNameOverrides
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import java.text.Collator
import java.util.Locale

/**
 * Immutable, locale-keyed display/search index over a canonical country
 * snapshot. Building it is cheap but not free, so instances are memoized by
 * country data and locale rather than rebuilt for every query keystroke.
 */
@Immutable
class CountrySearchIndex internal constructor(
    val countries: List<CountryListItem>,
    private val displayNames: Map<String, String>,
    private val aliases: Map<String, List<String>>,
    private val collator: Collator,
) {

    /**
     * Applies a normalized query, a stable [region] identifier, and the
     * visited-only restriction. Results are ordered by localized name.
     */
    fun filter(
        query: String,
        region: Region = Region.ALL,
        visitedOnly: Boolean = false,
        visitedCodes: Set<String> = emptySet(),
    ): List<CountryListItem> {
        val normalizedQuery = CountryLocalization.normalizeForSearch(query)
        return countries.asSequence()
            .filter { country -> matchesRegion(country, region) }
            .filter { country -> !visitedOnly || country.visited || country.code in visitedCodes }
            .filter { country ->
                normalizedQuery.isEmpty() ||
                    aliases[country.code].orEmpty().any { it.contains(normalizedQuery) }
            }
            .sortedWith { first, second ->
                collator.compare(displayNames[first.code], displayNames[second.code])
            }
            .toList()
    }

    private fun matchesRegion(country: CountryListItem, region: Region): Boolean =
        region == Region.ALL || Region.fromDatabaseValue(country.region) == region
}

/**
 * Builds (or reuses) an index for [countries] in [locale]. Overrides are
 * resource-backed names for codes platform data cannot resolve.
 */
fun countrySearchIndex(
    countries: List<CountryListItem>,
    locale: Locale,
    overrides: Map<String, String> = emptyMap(),
): CountrySearchIndex = CountrySearchIndexCache.get(countries, locale, overrides) {
    val displayNames = countries.associate { country ->
        country.code to CountryLocalization.displayName(country.code, country.name, locale, overrides)
    }
    val aliases = countries.associate { country ->
        country.code to CountryLocalization.searchAliases(country.code, country.name, locale, overrides)
            .map(CountryLocalization::normalizeForSearch)
    }
    CountrySearchIndex(
        countries = countries,
        displayNames = displayNames,
        aliases = aliases,
        collator = CountryLocalization.collator(locale),
    )
}

@Composable
fun rememberCountrySearchIndex(countries: List<CountryListItem>): CountrySearchIndex {
    val locale = currentLocale()
    val overrides = rememberCountryNameOverrides()
    return remember(countries, locale, overrides) { countrySearchIndex(countries, locale, overrides) }
}

/**
 * Facade for the locale-aware list pipeline: build an index once, then apply
 * the debounced query and stable filters without touching canonical data.
 */
object CountryListLocalization {
    fun index(
        countries: List<CountryListItem>,
        locale: Locale,
        overrides: Map<String, String> = emptyMap(),
    ): CountrySearchIndex = countrySearchIndex(countries, locale, overrides)

    fun filter(
        index: CountrySearchIndex,
        query: String,
        region: Region = Region.ALL,
        visitedOnly: Boolean = false,
        visitedCodes: Set<String> = emptySet(),
    ): List<CountryListItem> = index.filter(query, region, visitedOnly, visitedCodes)
}

/** Bounded, thread-safe memoization of the most recently used indices. */
private object CountrySearchIndexCache {
    private data class Key(
        val countries: List<CountryListItem>,
        val locale: Locale,
        val overrides: Map<String, String>,
    )

    private const val MAX_ENTRIES = 4
    private val entries = object : LinkedHashMap<Key, CountrySearchIndex>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, CountrySearchIndex>?): Boolean =
            size > MAX_ENTRIES
    }

    fun get(
        countries: List<CountryListItem>,
        locale: Locale,
        overrides: Map<String, String>,
        create: () -> CountrySearchIndex,
    ): CountrySearchIndex {
        val key = Key(countries, locale, overrides)
        synchronized(entries) {
            entries[key]?.let { return it }
            return create().also { entries[key] = it }
        }
    }
}
