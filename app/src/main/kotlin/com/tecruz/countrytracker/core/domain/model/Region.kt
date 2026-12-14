package com.tecruz.countrytracker.core.domain.model

/**
 * Stable region identifiers used by filters and saved state.
 *
 * [id] is persisted. [databaseValue] is the existing Room value in
 * `countries.region`; [ALL] has no database restriction. Display names are
 * resolved from resources so changing language never invalidates a filter.
 */
enum class Region(val id: String, val databaseValue: String?) {
    ALL("all", null),
    AFRICA("africa", "Africa"),
    ASIA("asia", "Asia"),
    EUROPE("europe", "Europe"),
    NORTH_AMERICA("north_america", "North America"),
    SOUTH_AMERICA("south_america", "South America"),
    OCEANIA("oceania", "Oceania"),
    ;

    companion object {
        /**
         * Restores a persisted selection. Accepts stable identifiers, legacy
         * English display values (including `"All"`), and returns [ALL] for
         * missing or invalid values.
         */
        fun fromSavedValue(value: String?): Region {
            if (value.isNullOrBlank()) return ALL
            val normalized = value.trim()
            if (normalized.equals("all", ignoreCase = true)) return ALL
            return entries.firstOrNull { region ->
                region != ALL &&
                    (
                        region.id.equals(normalized, ignoreCase = true) ||
                            region.databaseValue.equals(normalized, ignoreCase = true)
                        )
            } ?: ALL
        }

        /** Converts an existing metadata/Room region value, or null when unknown. */
        fun fromDatabaseValue(value: String?): Region? {
            if (value.isNullOrBlank()) return null
            val normalized = value.trim()
            return entries.firstOrNull { region ->
                region != ALL && region.databaseValue.equals(normalized, ignoreCase = true)
            }
        }
    }
}
