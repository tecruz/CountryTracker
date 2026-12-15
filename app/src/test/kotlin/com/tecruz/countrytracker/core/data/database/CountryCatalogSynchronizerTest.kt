package com.tecruz.countrytracker.core.data.database

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.tecruz.countrytracker.test.KoinResetRule
import kotlinx.coroutines.flow.first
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
 * Exercises catalog synchronization against a real isolated Room database.
 */
@RunWith(RobolectricTestRunner::class)
class CountryCatalogSynchronizerTest {

    @get:Rule
    val koinResetRule = KoinResetRule()

    private lateinit var database: CountryDatabase
    private lateinit var dao: CountryDao
    private lateinit var sqlite: SupportSQLiteDatabase

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CountryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.countryDao()
        sqlite = database.openHelper.writableDatabase
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun emptyDatabaseIsPopulated() = runTest {
        val result = CountryCatalogSynchronizer.synchronize(
            sqlite,
            listOf(country("AA", "Alpha"), country("BB", "Beta")),
        )

        assertEquals(CatalogSyncResult.Applied, result)

        val rows = allRows()
        assertEquals(2, rows.size)
        assertTrue(rows.all { !it.visited && it.visitedDate == null && it.notes == "" && it.rating == 0 })
    }

    @Test
    fun newCatalogEntryIsInserted() = runTest {
        CountryCatalogSynchronizer.synchronize(sqlite, listOf(country("AA", "Alpha")))
        dao.markAsVisited("AA", 1234L, "kept", 3)

        CountryCatalogSynchronizer.synchronize(
            sqlite,
            listOf(country("AA", "Alpha"), country("BB", "Beta")),
        )

        assertEquals(2, allRows().size)
        val existing = dao.getCountryByCode("AA")!!
        assertTrue(existing.visited)
        assertEquals(1234L, existing.visitedDate)
        assertEquals("kept", existing.notes)
        assertEquals(3, existing.rating)
        val added = dao.getCountryByCode("BB")!!
        assertFalse(added.visited)
        assertNull(added.visitedDate)
        assertEquals("", added.notes)
        assertEquals(0, added.rating)
    }

    @Test
    fun metadataChangesPreservePersonalFields() = runTest {
        CountryCatalogSynchronizer.synchronize(sqlite, listOf(country("AA", "Old name", "Europe", "🏳️")))
        val visitDate = 1704067200123L
        val notes = "Café in São Paulo\nSecond visit — traveler's notes 🌎"
        dao.markAsVisited("AA", visitDate, notes, 5)

        CountryCatalogSynchronizer.synchronize(sqlite, listOf(country("AA", "New name", "Asia", "🇯🇵")))

        val updated = dao.getCountryByCode("AA")!!
        assertEquals("New name", updated.name)
        assertEquals("Asia", updated.region)
        assertEquals("🇯🇵", updated.flagEmoji)
        assertTrue(updated.visited)
        assertEquals(visitDate, updated.visitedDate)
        assertEquals(notes, updated.notes)
        assertEquals(5, updated.rating)
    }

    @Test
    fun reapplyingCatalogIsIdempotent() = runTest {
        val catalog = listOf(country("AA", "Alpha"), country("BB", "Beta", "Asia", "🇯🇵"))

        CountryCatalogSynchronizer.synchronize(sqlite, catalog)
        val first = allRows()
        CountryCatalogSynchronizer.synchronize(sqlite, catalog)
        val second = allRows()

        assertEquals(first, second)
        assertEquals(2, second.size)
    }

    @Test
    fun missingCatalogEntryIsRetained() = runTest {
        CountryCatalogSynchronizer.synchronize(sqlite, listOf(country("AA", "Alpha"), country("BB", "Beta")))
        dao.markAsVisited("BB", 99L, "keep me", 0)

        CountryCatalogSynchronizer.synchronize(sqlite, listOf(country("AA", "Alpha")))

        assertEquals(2, allRows().size)
        val retained = dao.getCountryByCode("BB")!!
        assertTrue(retained.visited)
        assertEquals(99L, retained.visitedDate)
        assertEquals("keep me", retained.notes)
    }

    @Test
    fun invalidCatalogDoesNotModifyExistingRows() = runTest {
        CountryCatalogSynchronizer.synchronize(sqlite, listOf(country("AA", "Alpha")))
        val before = allRows()

        assertEquals(CatalogSyncResult.InvalidCatalog, CountryCatalogSynchronizer.synchronize(sqlite, emptyList()))
        assertEquals(
            CatalogSyncResult.InvalidCatalog,
            CountryCatalogSynchronizer.synchronize(sqlite, listOf(country("AA", name = " "))),
        )
        assertEquals(
            CatalogSyncResult.InvalidCatalog,
            CountryCatalogSynchronizer.synchronize(
                sqlite,
                listOf(country("AA", "Alpha"), country("AA", "Duplicate")),
            ),
        )
        assertEquals(
            CatalogSyncResult.InvalidCatalog,
            CountryCatalogSynchronizer.synchronize(sqlite, listOf(country("aa", "Lowercase code"))),
        )

        assertEquals(before, allRows())
    }

    @Test
    fun failedSynchronizationRollsBackAllChanges() = runTest {
        CountryCatalogSynchronizer.synchronize(sqlite, listOf(country("AA", "Old name")))
        val before = allRows()
        sqlite.execSQL(
            """
            CREATE TRIGGER reject_zz_insert BEFORE INSERT ON countries
            WHEN NEW.code = 'ZZ'
            BEGIN
                SELECT RAISE(ABORT, 'rejected by test trigger');
            END
            """.trimIndent(),
        )

        val result = CountryCatalogSynchronizer.synchronize(
            sqlite,
            listOf(country("AA", "New name"), country("ZZ", "Zulu")),
        )

        assertEquals(CatalogSyncResult.DatabaseFailure, result)
        assertEquals(before, allRows())
        assertNull(dao.getCountryByCode("ZZ"))
        assertEquals("Old name", dao.getCountryByCode("AA")!!.name)
    }

    @Test
    fun catalogCannotInjectPersonalValues() = runTest {
        CountryCatalogSynchronizer.synchronize(
            sqlite,
            listOf(
                CountryEntity(
                    code = "AA",
                    name = "Alpha",
                    region = "Europe",
                    visited = true,
                    visitedDate = 123L,
                    notes = "injected",
                    rating = 5,
                    flagEmoji = "🏳️",
                ),
            ),
        )

        val inserted = dao.getCountryByCode("AA")!!
        assertFalse(inserted.visited)
        assertNull(inserted.visitedDate)
        assertEquals("", inserted.notes)
        assertEquals(0, inserted.rating)

        dao.markAsVisited("AA", 999L, "real", 4)
        CountryCatalogSynchronizer.synchronize(
            sqlite,
            listOf(
                CountryEntity(
                    code = "AA",
                    name = "Alpha",
                    region = "Europe",
                    visited = false,
                    visitedDate = null,
                    notes = "injected again",
                    rating = 0,
                    flagEmoji = "🏳️",
                ),
            ),
        )

        val preserved = dao.getCountryByCode("AA")!!
        assertTrue(preserved.visited)
        assertEquals(999L, preserved.visitedDate)
        assertEquals("real", preserved.notes)
        assertEquals(4, preserved.rating)
    }

    @Test
    fun emptyCatalogReturnsInvalidWithoutWrites() = runTest {
        val result = CountryCatalogSynchronizer.synchronize(sqlite, emptyList())

        assertEquals(CatalogSyncResult.InvalidCatalog, result)
        assertTrue(allRows().isEmpty())
    }

    @Test
    fun invalidCatalogPreservesAllPersonalFields() = runTest {
        CountryCatalogSynchronizer.synchronize(sqlite, listOf(country("AA", "Alpha")))
        dao.markAsVisited("AA", 1234L, "kept notes", 4)
        val before = dao.getCountryByCode("AA")!!

        CountryCatalogSynchronizer.synchronize(sqlite, listOf(country("AA", name = " ")))
        CountryCatalogSynchronizer.synchronize(
            sqlite,
            listOf(country("AA", "Alpha"), country("AA", "Duplicate")),
        )
        CountryCatalogSynchronizer.synchronize(sqlite, listOf(country("AA", "Alpha", region = "")))

        assertEquals(before, dao.getCountryByCode("AA"))
    }

    @Test
    fun transactionFailureReturnsFailureAndPreservesPersonalData() = runTest {
        CountryCatalogSynchronizer.synchronize(sqlite, listOf(country("AA", "Alpha")))
        dao.markAsVisited("AA", 1234L, "kept notes", 4)
        val before = dao.getCountryByCode("AA")!!
        sqlite.execSQL(
            """
            CREATE TRIGGER reject_zz_insert BEFORE INSERT ON countries
            WHEN NEW.code = 'ZZ'
            BEGIN
                SELECT RAISE(ABORT, 'rejected by test trigger');
            END
            """.trimIndent(),
        )

        val result = CountryCatalogSynchronizer.synchronize(
            sqlite,
            listOf(country("AA", "New name"), country("ZZ", "Zulu")),
        )

        assertEquals(CatalogSyncResult.DatabaseFailure, result)
        assertEquals(before, dao.getCountryByCode("AA"))
        assertNull(dao.getCountryByCode("ZZ"))
    }

    @Test
    fun successfulSynchronizationReturnsApplied() = runTest {
        val result = CountryCatalogSynchronizer.synchronize(sqlite, listOf(country("AA", "Alpha")))

        assertEquals(CatalogSyncResult.Applied, result)
        assertEquals(1, allRows().size)
    }

    private suspend fun allRows(): List<CountryEntity> = dao.getAllCountries().first()

    private fun country(
        code: String,
        name: String = "Name $code",
        region: String = "Europe",
        flag: String = "🏳️",
    ): CountryEntity = CountryEntity(
        code = code,
        name = name,
        region = region,
        flagEmoji = flag,
    )
}
