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
import com.tecruz.countrytracker.core.util.DispatcherProvider
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportMode
import com.tecruz.countrytracker.features.traveltransfer.domain.TransferError
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelDocument
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    private fun openDatabase() {
        val opened = CountryDatabase.build(context, TEST_DATABASE)
        database = opened
        store = CapturingDocumentStore()
        repository = TravelRecordRepositoryImpl(
            database = opened,
            countryDao = opened.countryDao(),
            countryRepository = CountryRepositoryImpl(opened.countryDao(), CatalogReadiness { true }),
            catalogReadiness = CatalogReadiness { true },
            documentStore = store,
            writeGate = TravelWriteGate(),
            dispatcherProvider = DispatcherProvider(),
            clock = { 1_797_465_600_000L },
        )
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
        store.payload = codec.encode(
            listOf(
                TravelExchangeRecord("JP", true, 100L, "japan", 1),
                TravelExchangeRecord("US", true, 200L, "changed", 4),
            ),
            exportedAt = 1,
        )
        val preview = (repository.preview(document) as Result.Success).data
        database!!.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_us BEFORE UPDATE ON countries WHEN NEW.code = 'US' " +
                "BEGIN SELECT RAISE(ABORT, 'test failure'); END;",
        )

        val result = repository.apply(preview, ImportMode.REPLACE)

        assertEquals(TransferError.DatabaseFailure, (result as Result.Failure).error)
        val jp = dao.getCountryByCode("JP")!!
        assertFalse(jp.visited)
        assertEquals(null, jp.visitedDate)
        assertEquals("", jp.notes)
        val us = dao.getCountryByCode("US")!!
        assertTrue(us.visited)
        assertEquals(50L, us.visitedDate)
        assertEquals("keep", us.notes)
        assertEquals(3, us.rating)

        database!!.close()
        database = null
        openDatabase()
        val reopened = database!!.countryDao()
        assertFalse(reopened.getCountryByCode("JP")!!.visited)
        assertEquals(50L, reopened.getCountryByCode("US")!!.visitedDate)
        assertEquals("keep", reopened.getCountryByCode("US")!!.notes)
        assertEquals(3, reopened.getCountryByCode("US")!!.rating)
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

        assertTrue(repository.export(document) is Result.Success)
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
    }
}
