package com.tecruz.countrytracker.core.data.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.tecruz.countrytracker.test.KoinResetRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Regression coverage for field-level personal updates against a real Room database.
 *
 * Each SQL statement only touches its own column, so a stale snapshot can never
 * overwrite a newer value written by another operation.
 */
@RunWith(RobolectricTestRunner::class)
class CountryFieldUpdatesTest {

    @get:Rule
    val koinResetRule = KoinResetRule()

    private lateinit var database: CountryDatabase
    private lateinit var dao: CountryDao

    private val visitDate = 1704067200000L

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CountryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.countryDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun insertVisited(
        code: String = "US",
        name: String = "United States",
        region: String = "North America",
        flag: String = "🇺🇸",
        date: Long = visitDate,
        notes: String = "initial notes",
        rating: Int = 2,
    ) {
        dao.insertCountry(
            CountryEntity(
                code = code,
                name = name,
                region = region,
                flagEmoji = flag,
            ),
        )
        assertEquals(1, dao.markAsVisited(code, date, notes, rating))
    }

    @Test
    fun notesUpdatePreservesNewerRatingAndDate() = runTest {
        insertVisited()
        val newerDate = visitDate + 5_000L
        dao.updateRating("US", 5)
        dao.updateVisitDate("US", newerDate)

        assertEquals(1, dao.updateNotes("US", "newer notes"))

        val row = dao.getCountryByCode("US")!!
        assertEquals("newer notes", row.notes)
        assertEquals(5, row.rating)
        assertEquals(newerDate, row.visitedDate)
        assertTrue(row.visited)
    }

    @Test
    fun ratingUpdatePreservesNewerNotesAndDate() = runTest {
        insertVisited()
        val newerDate = visitDate + 5_000L
        dao.updateNotes("US", "newer notes")
        dao.updateVisitDate("US", newerDate)

        assertEquals(1, dao.updateRating("US", 5))

        val row = dao.getCountryByCode("US")!!
        assertEquals("newer notes", row.notes)
        assertEquals(5, row.rating)
        assertEquals(newerDate, row.visitedDate)
    }

    @Test
    fun dateUpdatePreservesNewerNotesAndRating() = runTest {
        insertVisited()
        dao.updateNotes("US", "newer notes")
        dao.updateRating("US", 5)
        val newerDate = visitDate + 5_000L

        assertEquals(1, dao.updateVisitDate("US", newerDate))

        val row = dao.getCountryByCode("US")!!
        assertEquals("newer notes", row.notes)
        assertEquals(5, row.rating)
        assertEquals(newerDate, row.visitedDate)
    }

    @Test
    fun overlappingFieldUpdatesPreserveAllCommittedValues() = runTest {
        insertVisited()
        val notesGate = CompletableDeferred<Unit>()
        val ratingGate = CompletableDeferred<Unit>()

        val notesJob = launch {
            notesGate.await()
            dao.updateNotes("US", "concurrent notes")
        }
        val ratingJob = launch {
            ratingGate.await()
            dao.updateRating("US", 5)
        }
        notesGate.complete(Unit)
        ratingGate.complete(Unit)
        notesJob.join()
        ratingJob.join()

        val row = dao.getCountryByCode("US")!!
        assertEquals("concurrent notes", row.notes)
        assertEquals(5, row.rating)
        assertEquals(visitDate, row.visitedDate)
    }

    @Test
    fun personalEditsPreserveRefreshedCatalogMetadata() = runTest {
        insertVisited(name = "Old name", region = "Old region", flag = "🏳️")
        dao.insertCountry(
            dao.getCountryByCode("US")!!.copy(
                name = "New name",
                region = "New region",
                flagEmoji = "🇺🇸",
            ),
        )

        dao.updateNotes("US", "edited")
        dao.updateRating("US", 4)
        dao.updateVisitDate("US", visitDate + 1)

        val row = dao.getCountryByCode("US")!!
        assertEquals("New name", row.name)
        assertEquals("New region", row.region)
        assertEquals("🇺🇸", row.flagEmoji)
        assertEquals("edited", row.notes)
        assertEquals(4, row.rating)
        assertEquals(visitDate + 1, row.visitedDate)
    }

    @Test
    fun removalClearsAllPersonalFieldsAtomically() = runTest {
        insertVisited()

        assertEquals(1, dao.markAsUnvisited("US"))

        val row = dao.getCountryByCode("US")!!
        assertFalse(row.visited)
        assertNull(row.visitedDate)
        assertEquals("", row.notes)
        assertEquals(0, row.rating)
        // Catalog metadata is untouched by removal.
        assertEquals("United States", row.name)
        assertEquals("North America", row.region)
    }

    @Test
    fun lateEditsCannotRestoreRemovedVisit() = runTest {
        insertVisited()
        dao.markAsUnvisited("US")

        assertEquals(0, dao.updateNotes("US", "late notes"))
        assertEquals(0, dao.updateRating("US", 5))
        assertEquals(0, dao.updateVisitDate("US", visitDate + 9))

        val row = dao.getCountryByCode("US")!!
        assertFalse(row.visited)
        assertNull(row.visitedDate)
        assertEquals("", row.notes)
        assertEquals(0, row.rating)
    }

    @Test
    fun initialVisitCannotReplaceAnExistingVisit() = runTest {
        insertVisited()
        val existing = dao.getCountryByCode("US")!!

        assertEquals(0, dao.markAsVisited("US", existing.visitedDate!! + 1))
        assertEquals(0, dao.markAsVisited("US", existing.visitedDate!! + 1, "other", 1))

        val row = dao.getCountryByCode("US")!!
        assertEquals(existing.visitedDate, row.visitedDate)
        assertEquals(existing.notes, row.notes)
        assertEquals(existing.rating, row.rating)
    }

    @Test
    fun missingCodeReturnsZeroAffectedRows() = runTest {
        assertEquals(0, dao.updateNotes("XX", "notes"))
        assertEquals(0, dao.updateRating("XX", 3))
        assertEquals(0, dao.updateVisitDate("XX", visitDate))
        assertEquals(0, dao.markAsUnvisited("XX"))
        assertEquals(0, dao.markAsVisited("XX", visitDate))
        assertEquals(0, dao.markAsVisited("XX", visitDate, "notes", 3))
        assertNull(dao.getCountryByCode("XX"))
    }

    @Test
    fun updatesDoNotModifyAnotherCountry() = runTest {
        insertVisited(code = "US")
        insertVisited(
            code = "FR",
            name = "France",
            region = "Europe",
            flag = "🇫🇷",
            date = visitDate - 1,
            notes = "French notes",
            rating = 4,
        )
        val before = dao.getCountryByCode("FR")!!

        dao.updateNotes("US", "US notes")
        dao.updateRating("US", 5)
        dao.updateVisitDate("US", visitDate + 1)

        assertEquals(before, dao.getCountryByCode("FR"))
    }

    @Test
    fun fieldUpdateReemitsObservedCountry() = runTest {
        insertVisited()

        dao.getCountryByCodeFlow("US").test {
            assertEquals("initial notes", awaitItem()?.notes)

            dao.updateNotes("US", "observed notes")

            assertEquals("observed notes", awaitItem()?.notes)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
