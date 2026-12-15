package com.tecruz.countrytracker.core.data.database

import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteStatement

/**
 * Synchronizes catalog-owned country columns without touching personal visit data.
 *
 * Catalog columns are [CountryEntity.code], [CountryEntity.name], [CountryEntity.region] and
 * [CountryEntity.flagEmoji]. Personal columns are [CountryEntity.visited],
 * [CountryEntity.visitedDate], [CountryEntity.notes] and [CountryEntity.rating].
 */
internal object CountryCatalogSynchronizer {

    private const val TAG = "CountryCatalogSync"
    private val CODE_PATTERN = Regex("[A-Z]{2}")

    private const val INSERT_COUNTRY =
        """
        INSERT OR IGNORE INTO countries (
            code, name, region, flagEmoji,
            visited, visitedDate, notes, rating
        ) VALUES (?, ?, ?, ?, 0, NULL, '', 0)
        """

    private const val UPDATE_CATALOG_COLUMNS =
        """
        UPDATE countries
        SET name = ?, region = ?, flagEmoji = ?
        WHERE code = ?
          AND (name != ? OR region != ? OR flagEmoji != ?)
        """

    /**
     * Applies [countries] to [database] in a single transaction.
     *
     * An empty or invalid catalog is a no-op so existing rows and personal data survive a
     * failed asset load.
     */
    fun synchronize(database: SupportSQLiteDatabase, countries: List<CountryEntity>): CatalogSyncResult {
        if (!isValidCatalog(countries)) {
            Log.w(TAG, "Skipping catalog synchronization: empty or invalid catalog")
            return CatalogSyncResult.InvalidCatalog
        }

        return try {
            database.beginTransaction()
            try {
                applyCatalog(database, countries)
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
            CatalogSyncResult.Applied
        } catch (e: SQLiteException) {
            Log.e(TAG, "Catalog synchronization failed; rolling back", e)
            CatalogSyncResult.DatabaseFailure
        }
    }

    private fun applyCatalog(database: SupportSQLiteDatabase, countries: List<CountryEntity>) {
        database.compileStatement(INSERT_COUNTRY).use { insert ->
            database.compileStatement(UPDATE_CATALOG_COLUMNS).use { update ->
                countries.forEach { country ->
                    insert.clearBindings()
                    insert.bind(country.code, country.name, country.region, country.flagEmoji)
                    insert.executeInsert()

                    update.clearBindings()
                    update.bind(
                        country.name,
                        country.region,
                        country.flagEmoji,
                        country.code,
                        country.name,
                        country.region,
                        country.flagEmoji,
                    )
                    update.executeUpdateDelete()
                }
            }
        }
    }

    private fun isValidCatalog(countries: List<CountryEntity>): Boolean {
        if (countries.isEmpty()) return false

        val seenCodes = HashSet<String>(countries.size)
        return countries.all { country ->
            CODE_PATTERN.matches(country.code) &&
                hasRequiredMetadata(country) &&
                seenCodes.add(country.code)
        }
    }

    private fun hasRequiredMetadata(country: CountryEntity): Boolean =
        listOf(country.name, country.region, country.flagEmoji).all { it.isNotBlank() }

    private fun SupportSQLiteStatement.bind(vararg values: String) {
        values.forEachIndexed { index, value -> bindString(index + 1, value) }
    }
}

/** Outcome of one catalog synchronization attempt. */
internal enum class CatalogSyncResult {
    Applied,
    InvalidCatalog,
    DatabaseFailure,
}
