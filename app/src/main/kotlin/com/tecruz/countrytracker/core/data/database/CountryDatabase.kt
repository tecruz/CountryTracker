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

    companion object {
        const val DATABASE_NAME = "country_database"

        fun build(context: Context): CountryDatabase = build(context, DATABASE_NAME)

        /**
         * Builds the database with the production catalog callback.
         *
         * The name overload exists so tests can exercise the callback against an isolated
         * database instead of opening the real application database.
         */
        internal fun build(context: Context, databaseName: String): CountryDatabase =
            Room.databaseBuilder(context, CountryDatabase::class.java, databaseName)
                .addCallback(catalogCallback(context))
                .build()

        /**
         * Refreshes catalog-owned columns whenever the database is opened.
         *
         * Runs synchronously on Room's opening thread: no coroutine is launched and no DAO is
         * called, which avoids initialization races or a recursive database open.
         */
        internal fun catalogCallback(context: Context): RoomDatabase.Callback = object : RoomDatabase.Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                val countries = CountryDataLoader.loadCountriesFromAssets(context)
                CountryCatalogSynchronizer.synchronize(db, countries)
            }
        }
    }
}
