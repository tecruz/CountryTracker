package com.tecruz.countrytracker.core.data.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for country operations.
 */
@Dao
@Suppress("TooManyFunctions")
interface CountryDao {

    @Query("SELECT * FROM countries ORDER BY name ASC")
    fun getAllCountries(): Flow<List<CountryEntity>>

    @Query("SELECT * FROM countries WHERE visited = 1 ORDER BY visitedDate DESC")
    fun getVisitedCountries(): Flow<List<CountryEntity>>

    @Query("SELECT * FROM countries WHERE visited = 0 ORDER BY name ASC")
    fun getUnvisitedCountries(): Flow<List<CountryEntity>>

    @Query("SELECT * FROM countries WHERE region = :region ORDER BY name ASC")
    fun getCountriesByRegion(region: String): Flow<List<CountryEntity>>

    @Query("SELECT * FROM countries WHERE code = :code")
    suspend fun getCountryByCode(code: String): CountryEntity?

    @Query("SELECT * FROM countries WHERE code = :code")
    fun getCountryByCodeFlow(code: String): Flow<CountryEntity?>

    @Query("SELECT COUNT(*) FROM countries WHERE visited = 1")
    fun getVisitedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM countries")
    fun getTotalCount(): Flow<Int>

    @Query("SELECT code FROM countries WHERE visited = 1")
    fun getVisitedCountryCodes(): Flow<List<String>>

    /**
     * Complete personal-record projection used by travel-record transfer.
     * Catalog-owned columns are deliberately excluded.
     */
    @Query(
        """
        SELECT code, visited, visitedDate, notes, rating
        FROM countries
        ORDER BY code ASC
        """,
    )
    suspend fun getPersonalRecords(): List<PersonalRecordRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCountry(country: CountryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCountries(countries: List<CountryEntity>)

    @Query(
        """
        UPDATE countries
        SET notes = :notes
        WHERE code = :code AND visited = 1
        """,
    )
    suspend fun updateNotes(code: String, notes: String): Int

    @Query(
        """
        UPDATE countries
        SET rating = :rating
        WHERE code = :code AND visited = 1
        """,
    )
    suspend fun updateRating(code: String, rating: Int): Int

    /**
     * Creates a visit only when the country is not already visited.
     * A stale creation request can never overwrite an existing visit.
     */
    @Query(
        """
        UPDATE countries
        SET visited = 1, visitedDate = :date
        WHERE code = :code AND visited = 0
        """,
    )
    suspend fun markAsVisited(code: String, date: Long): Int

    /**
     * Creates a visit with explicit personal values only when the country is not
     * already visited. Intended for an intentional initial visit, never for edits.
     */
    @Query(
        """
        UPDATE countries
        SET visited = 1, visitedDate = :date, notes = :notes, rating = :rating
        WHERE code = :code AND visited = 0
        """,
    )
    suspend fun markAsVisited(code: String, date: Long, notes: String, rating: Int): Int

    @Query(
        """
        UPDATE countries
        SET visitedDate = :date
        WHERE code = :code AND visited = 1
        """,
    )
    suspend fun updateVisitDate(code: String, date: Long): Int

    /**
     * Removes a visit and clears every personal field atomically.
     * A delayed edit afterwards affects zero rows and cannot restore the visit.
     */
    @Query(
        """
        UPDATE countries
        SET visited = 0, visitedDate = NULL, notes = '', rating = 0
        WHERE code = :code AND visited = 1
        """,
    )
    suspend fun markAsUnvisited(code: String): Int

    @Delete
    suspend fun deleteCountry(country: CountryEntity)

    @Query("DELETE FROM countries")
    suspend fun deleteAllCountries()

    @Query("SELECT DISTINCT region FROM countries ORDER BY region ASC")
    fun getAllRegions(): Flow<List<String>>

    /**
     * Returns a filtered list of countries based on search query, region, and visited status.
     * Uses SQLite's LIKE operator for search and simple equality for region/visited.
     */
    @Query(
        """
        SELECT * FROM countries
        WHERE (name LIKE '%' || :query || '%' OR code LIKE '%' || :query || '%')
        AND (:region = 'All' OR region = :region)
        AND (:showOnlyVisited = 0 OR visited = 1)
        ORDER BY name ASC
    """,
    )
    fun getFilteredCountries(query: String, region: String, showOnlyVisited: Boolean): Flow<List<CountryEntity>>
}
