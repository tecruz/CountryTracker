package com.tecruz.countrytracker.core.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tecruz.countrytracker.core.data.database.CountryDatabase
import com.tecruz.countrytracker.core.data.database.CountryEntity
import com.tecruz.countrytracker.core.data.datasource.TravelDocumentStore
import com.tecruz.countrytracker.core.data.transfer.TravelExchangeCodec
import com.tecruz.countrytracker.core.data.transfer.TravelExchangeRecord
import com.tecruz.countrytracker.core.domain.Result
import com.tecruz.countrytracker.core.domain.TravelWriteGate
import com.tecruz.countrytracker.core.domain.repository.CountryRepository
import com.tecruz.countrytracker.core.util.DispatcherProvider
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportMode
import com.tecruz.countrytracker.features.traveltransfer.domain.TransferError
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real-device transaction and round-trip coverage for travel-record transfer.
 */
@RunWith(AndroidJUnit4::class)
class TravelRecordRepositoryInstrumentedTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val codec = TravelExchangeCodec()
    private val document = TravelDocument("content://test/document")
    private lateinit var store: CapturingDocumentStore
    private var database: CountryDatabase? = null
    private lateinit var repository: TravelRecordRepositoryImpl

    @Before
    fun setUp() = runBlocking {
        openDatabase()
    }

    @After
    fun tearDown() {
        database?.close()
        database = null
        context.deleteDatabase(TEST_DATABASE)
    }

    /**
     * Opens the isolated database with a deterministic catalog, so a reopen synchronizes the
     * same catalog-owned values and a full [CountryEntity] comparison stays meaningful.
     */
    private fun openDatabase(wrapCountryRepository: (CountryRepositoryImpl) -> CountryRepository = { it }) {
        val opened = CountryDatabase.build(context, TEST_DATABASE) { CATALOG }
        database = opened
        store = CapturingDocumentStore()
        repository = TravelRecordRepositoryImpl(
            database = opened,
            countryDao = opened.countryDao(),
            countryRepository = wrapCountryRepository(
                CountryRepositoryImpl(opened.countryDao(), CatalogReadiness { true }),
            ),
            catalogReadiness = CatalogReadiness { true },
            documentStore = store,
            writeGate = TravelWriteGate(),
            dispatcherProvider = DispatcherProvider(),
            clock = { 1_797_465_600_000L },
        )
    }

    private fun reopenDatabase() {
        database!!.close()
        database = null
        openDatabase()
    }

    /** Complete row snapshots, including catalog-owned fields. */
    private fun snapshot(): List<CountryEntity> {
        val rows = mutableListOf<CountryEntity>()
        database!!.openHelper.readableDatabase.query(
            "SELECT code, name, region, visited, visitedDate, notes, rating, flagEmoji " +
                "FROM countries ORDER BY code",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows += CountryEntity(
                    code = cursor.getString(0),
                    name = cursor.getString(1),
                    region = cursor.getString(2),
                    visited = cursor.getInt(3) != 0,
                    visitedDate = if (cursor.isNull(4)) null else cursor.getLong(4),
                    notes = cursor.getString(5),
                    rating = cursor.getInt(6),
                    flagEmoji = cursor.getString(7),
                )
            }
        }
        return rows
    }

    private suspend fun previewOf(records: List<TravelExchangeRecord>) = run {
        store.payload = codec.encode(records, exportedAt = 1)
        (repository.preview(document) as Result.Success).data
    }

    @Test
    fun failingLaterWriteRollsBackDurably() = runBlocking {
        val dao = database!!.countryDao()
        dao.insertCountry(CountryEntity("JP", "Japan", "Asia", flagEmoji = "🇯🇵"))
        dao.insertCountry(
            CountryEntity(
                code = "US",
                name = "United States",
                region = "North America",
                flagEmoji = "🇺🇸",
                visited = true,
                visitedDate = 50L,
                notes = "keep",
                rating = 3,
            ),
        )
        val preview = previewOf(
            listOf(
                TravelExchangeRecord("JP", true, 100L, "japan", 1),
                TravelExchangeRecord("US", true, 200L, "changed", 4),
            ),
        )
        val before = snapshot()
        // Fail the last personal-field write of the later US operation. JP and the earlier
        // US fields have already been written when this aborts.
        database!!.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_us_rating BEFORE UPDATE ON countries " +
                "WHEN NEW.code = 'US' AND NEW.rating <> OLD.rating " +
                "BEGIN SELECT RAISE(ABORT, 'test failure'); END;",
        )

        val result = repository.apply(preview, ImportMode.REPLACE)

        assertEquals(TransferError.DatabaseFailure, (result as Result.Failure).error)
        assertEquals(before, snapshot())
        database!!.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_us_rating")
        reopenDatabase()
        assertEquals("Rollback must be durable after reopening", before, snapshot())
    }

    @Test
    fun zeroRowGuardedWriteRollsBackDurably() = runBlocking {
        val dao = database!!.countryDao()
        dao.insertCountry(CountryEntity("JP", "Japan", "Asia", flagEmoji = "🇯🇵"))
        dao.insertCountry(
            CountryEntity(
                code = "PT",
                name = "Portugal",
                region = "Europe",
                flagEmoji = "🇵🇹",
                visited = true,
                visitedDate = 10L,
                notes = "keep",
                rating = 2,
            ),
        )
        val preview = previewOf(
            listOf(
                TravelExchangeRecord("JP", true, 100L, "japan", 1),
                TravelExchangeRecord("PT", true, 10L, "keep", 5),
            ),
        )
        val before = snapshot()
        // Skip only the intended guarded rating update, so it affects zero rows.
        database!!.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER ignore_pt_rating BEFORE UPDATE ON countries " +
                "WHEN NEW.code = 'PT' AND NEW.rating <> OLD.rating " +
                "BEGIN SELECT RAISE(IGNORE); END;",
        )

        val result = repository.apply(preview, ImportMode.REPLACE)

        assertEquals(TransferError.DatabaseFailure, (result as Result.Failure).error)
        assertEquals(before, snapshot())
        database!!.openHelper.writableDatabase.execSQL("DROP TRIGGER ignore_pt_rating")
        reopenDatabase()
        assertEquals("Zero-row rollback must be durable after reopening", before, snapshot())
    }

    @Test
    fun cancelledApplyRollsBackDurably() = runBlocking {
        database!!.close()
        database = null
        openDatabase { delegate -> CancellingCountryRepository(delegate, cancelOnRatingFor = "US") }
        val dao = database!!.countryDao()
        dao.insertCountry(CountryEntity("JP", "Japan", "Asia", flagEmoji = "🇯🇵"))
        dao.insertCountry(
            CountryEntity(
                code = "US",
                name = "United States",
                region = "North America",
                flagEmoji = "🇺🇸",
                visited = true,
                visitedDate = 50L,
                notes = "keep",
                rating = 3,
            ),
        )
        val preview = previewOf(
            listOf(
                TravelExchangeRecord("JP", true, 100L, "japan", 1),
                TravelExchangeRecord("US", true, 200L, "changed", 4),
            ),
        )
        val before = snapshot()

        try {
            repository.apply(preview, ImportMode.REPLACE)
            fail("Expected cancellation")
        } catch (_: CancellationException) {
            // Expected: cancellation propagates instead of becoming a transfer failure.
        }

        assertEquals(before, snapshot())
        reopenDatabase()
        assertEquals("Cancellation rollback must be durable after reopening", before, snapshot())
    }

    @Test
    fun exportRemoveImportRoundTripPreservesExactValues() = runBlocking {
        val notes = "  Café 🌸\r\n京都\t\"quote\" \\\\ slash  "
        val dao = database!!.countryDao()
        dao.insertCountry(
            CountryEntity(
                code = "PT",
                name = "Portugal",
                region = "Europe",
                flagEmoji = "🇵🇹",
                visited = true,
                visitedDate = 123L,
                notes = notes,
                rating = 5,
            ),
        )
        dao.insertCountry(
            CountryEntity(
                code = "JP",
                name = "Japan",
                region = "Asia",
                flagEmoji = "🇯🇵",
                visited = true,
                visitedDate = 456L,
                notes = "",
                rating = 0,
            ),
        )
        dao.insertCountry(CountryEntity("US", "United States", "North America", flagEmoji = "🇺🇸"))

        val exportResult = repository.export(document)
        assertTrue(exportResult is Result.Success)
        assertEquals(2, (exportResult as Result.Success).data)
        val exported = store.written!!
        assertEquals(1, dao.markAsUnvisited("PT"))
        assertEquals(1, dao.markAsUnvisited("JP"))

        store.payload = exported
        val preview = (repository.preview(document) as Result.Success).data
        assertTrue(repository.apply(preview, ImportMode.MERGE) is Result.Success)

        val pt = dao.getCountryByCode("PT")!!
        assertTrue(pt.visited)
        assertEquals(123L, pt.visitedDate)
        assertEquals(notes, pt.notes)
        assertEquals(5, pt.rating)
        val jp = dao.getCountryByCode("JP")!!
        assertTrue(jp.visited)
        assertEquals(456L, jp.visitedDate)
        assertEquals("", jp.notes)
        assertEquals(0, jp.rating)
        assertFalse(dao.getCountryByCode("US")!!.visited)
    }

    /**
     * Delegates every repository operation, then cancels after the US rating write has
     * actually reached the database so the enclosing transaction must roll it back.
     */
    private class CancellingCountryRepository(
        private val delegate: CountryRepository,
        private val cancelOnRatingFor: String,
    ) : CountryRepository by delegate {
        override suspend fun updateRating(code: String, rating: Int) {
            delegate.updateRating(code, rating)
            if (code == cancelOnRatingFor) throw CancellationException("test cancellation")
        }
    }

    private class CapturingDocumentStore : TravelDocumentStore {
        var payload: ByteArray? = null
        var written: ByteArray? = null

        override suspend fun read(location: String, maxBytes: Int): ByteArray = payload ?: error("No payload")

        override suspend fun write(location: String, payload: ByteArray) {
            written = payload.copyOf()
            this.payload = payload.copyOf()
        }
    }

    private companion object {
        const val TEST_DATABASE = "travel-transfer-instrumented"

        val CATALOG = listOf(
            CountryEntity("JP", "Japan", "Asia", flagEmoji = "🇯🇵"),
            CountryEntity("PT", "Portugal", "Europe", flagEmoji = "🇵🇹"),
            CountryEntity("US", "United States", "North America", flagEmoji = "🇺🇸"),
        )
    }
}
