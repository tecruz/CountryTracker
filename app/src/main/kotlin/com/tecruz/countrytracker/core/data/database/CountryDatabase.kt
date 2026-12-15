package com.tecruz.countrytracker.core.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.tecruz.countrytracker.core.data.datasource.CountryDataLoader

/**
 * Room database for the Country Tracker app.
 */
@Database(
    entities = [CountryEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class CountryDatabase : RoomDatabase() {
    abstract fun countryDao(): CountryDao

    @Volatile
    private var catalogInitializer: CountryCatalogInitializer? = null

    internal fun attachCatalogInitializer(initializer: CountryCatalogInitializer) {
        catalogInitializer = initializer
    }

    internal fun catalogInitializer(): CountryCatalogInitializer =
        checkNotNull(catalogInitializer) { "Catalog initializer is not attached" }

    companion object {
        const val DATABASE_NAME = "country_database"

        fun build(context: Context): CountryDatabase = build(context, DATABASE_NAME)

        /**
         * Builds the database with the production catalog callback.
         *
         * The name and loader overload exists so tests can exercise the callback against an
         * isolated database or an injected catalog instead of the real application data.
         */
        internal fun build(
            context: Context,
            databaseName: String,
            loadCountries: () -> List<CountryEntity> = {
                CountryDataLoader.loadCountriesFromAssets(context)
            },
        ): CountryDatabase {
            val initializer = CountryCatalogInitializer(loadCountries)
            return Room.databaseBuilder(context, CountryDatabase::class.java, databaseName)
                .addCallback(catalogCallback(initializer))
                .build()
                .also { it.attachCatalogInitializer(initializer) }
        }

        /**
         * Refreshes catalog-owned columns whenever the database is opened.
         *
         * Runs synchronously on Room's opening thread: no coroutine is launched and no DAO is
         * called, which avoids initialization races or a recursive database open.
         */
        internal fun catalogCallback(initializer: CountryCatalogInitializer): RoomDatabase.Callback =
            object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    super.onOpen(db)
                    initializer.onOpen(db)
                }
            }
    }
}
