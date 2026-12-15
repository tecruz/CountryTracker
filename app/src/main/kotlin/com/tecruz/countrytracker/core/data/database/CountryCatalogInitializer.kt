package com.tecruz.countrytracker.core.data.database

import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase

/** What the country catalog can offer a reader right now. */
internal enum class CatalogAvailability {
    /** The asset catalog was applied successfully. */
    Ready,

    /** Synchronization failed, but usable persisted rows already exist. */
    ExistingData,

    /** No usable catalog rows are available. */
    Unavailable,
}

/**
 * Database-scoped owner of the initial catalog synchronization outcome.
 *
 * Room runs [onOpen] synchronously on its opening thread. [ensureAvailable] is called later
 * from an IO coroutine and can retry synchronization against the same open database without
 * closing or rebuilding it.
 */
internal class CountryCatalogInitializer(private val loadCountries: () -> List<CountryEntity>) {
    private val lock = Any()

    @Volatile
    private var availability: CatalogAvailability? = null

    fun onOpen(database: SupportSQLiteDatabase) {
        synchronized(lock) {
            if (availability == null) {
                availability = synchronize(database)
            }
        }
    }

    /**
     * Returns the recorded outcome on the first request. When [retry] is true and the catalog
     * is still unavailable, synchronization runs again against the same database.
     *
     * Availability is rechecked inside the lock so simultaneous retries do not repeat work
     * after one of them has recovered the catalog.
     */
    fun ensureAvailable(database: SupportSQLiteDatabase, retry: Boolean): CatalogAvailability = synchronized(lock) {
        val recorded = availability
        if (recorded != null && (!retry || recorded != CatalogAvailability.Unavailable)) {
            return recorded
        }
        synchronize(database).also { availability = it }
    }

    private fun synchronize(database: SupportSQLiteDatabase): CatalogAvailability {
        val countries = try {
            loadCountries()
        } catch (e: IllegalArgumentException) {
            // A malformed catalog source (for example invalid Unicode escapes) must
            // not abort database opening; existing rows stay available.
            Log.e(TAG, "Country catalog source returned malformed data", e)
            emptyList()
        }
        return when (CountryCatalogSynchronizer.synchronize(database, countries)) {
            CatalogSyncResult.Applied -> CatalogAvailability.Ready
            CatalogSyncResult.InvalidCatalog,
            CatalogSyncResult.DatabaseFailure,
            -> if (hasPersistedRows(database)) {
                CatalogAvailability.ExistingData
            } else {
                CatalogAvailability.Unavailable
            }
        }
    }

    /** Raw query on the open connection; never touches a DAO from inside [onOpen]. */
    private fun hasPersistedRows(database: SupportSQLiteDatabase): Boolean = try {
        database.query("SELECT EXISTS(SELECT 1 FROM countries LIMIT 1)").use { cursor ->
            cursor.moveToFirst() && cursor.getInt(0) == 1
        }
    } catch (e: SQLiteException) {
        Log.e(TAG, "Could not determine whether catalog rows exist", e)
        false
    }

    private companion object {
        const val TAG = "CountryCatalogInit"
    }
}
