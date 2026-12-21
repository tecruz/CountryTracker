package com.tecruz.countrytracker.core.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.tecruz.countrytracker.core.data.database.CountryDatabase
import com.tecruz.countrytracker.core.data.database.CountryEntity
import com.tecruz.countrytracker.core.data.datasource.DocumentAccessException
import com.tecruz.countrytracker.core.data.datasource.TravelDocumentStore
import com.tecruz.countrytracker.core.data.transfer.TravelExchangeCodec
import com.tecruz.countrytracker.core.data.transfer.TravelExchangeContract
import com.tecruz.countrytracker.core.data.transfer.TravelExchangeRecord
import com.tecruz.countrytracker.core.domain.Result
import com.tecruz.countrytracker.core.domain.TravelWriteGate
import com.tecruz.countrytracker.core.util.DispatcherProvider
import com.tecruz.countrytracker.features.countrydetail.domain.UpdateCountryRatingUseCase
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportMode
import com.tecruz.countrytracker.features.traveltransfer.domain.PersonalRecord
import com.tecruz.countrytracker.features.traveltransfer.domain.TransferError
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelDocument
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelImportPreview
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelRecord
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelSnapshot
import com.tecruz.countrytracker.test.KoinResetRule
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Orchestration against a real in-memory Room database.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TravelRecordRepositoryImplTest {

    @get:Rule
    val koinResetRule = KoinResetRule()

    private lateinit var database: CountryDatabase
    private lateinit var repository: TravelRecordRepositoryImpl
    private lateinit var documentStore: FakeDocumentStore
    private lateinit var gate: TravelWriteGate
    private var catalogAvailable = true

    private val codec = TravelExchangeCodec()
    private val document = TravelDocument("content://test/document")
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, CountryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        documentStore = FakeDocumentStore()
        gate = TravelWriteGate()
        repository = createRepository(database)
    }

    private fun createRepository(database: CountryDatabase): TravelRecordRepositoryImpl {
        val dispatchers = mockk<DispatcherProvider> {
            every { io } returns dispatcher
            every { default } returns dispatcher
        }
        return TravelRecordRepositoryImpl(
            database = database,
            countryDao = database.countryDao(),
            countryRepository = CountryRepositoryImpl(database.countryDao(), CatalogReadiness { catalogAvailable }),
            catalogReadiness = CatalogReadiness { catalogAvailable },
            documentStore = documentStore,
            writeGate = gate,
            dispatcherProvider = dispatchers,
            clock = { 1_797_465_600_000L },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun seed(
        code: String,
        visited: Boolean = false,
        date: Long? = null,
        notes: String = "",
        rating: Int = 0,
        name: String = "Country $code",
        region: String = "Region",
        flag: String = "🏳",
    ) {
        database.countryDao().insertCountry(
            CountryEntity(
                code = code,
                name = name,
                region = region,
                flagEmoji = flag,
                visited = visited,
                visitedDate = date,
                notes = notes,
                rating = rating,
            ),
        )
    }

    private fun exchange(records: List<TravelExchangeRecord>): ByteArray = codec.encode(records, 1)

    private suspend fun preview(records: List<TravelExchangeRecord>): TravelImportPreview {
        documentStore.payload = exchange(records)
        return (repository.preview(document) as Result.Success).data
    }

    @Test
    fun `export writes only persisted visits with exact personal values`() = runTest {
        seed("US", name = "United States")
        seed("PT", visited = true, date = 100, notes = "Lisboa 🌸\nlinha", rating = 5)
        seed("JP", visited = true, date = 200, notes = "", rating = 0)

        val result = repository.export(document)

        assertTrue(result is Result.Success)
        assertEquals(2, (result as Result.Success).data)
        val decoded = codec.decode(documentStore.written!!)
        assertEquals(listOf("JP", "PT"), decoded.records.map { it.code })
        assertEquals(1_797_465_600_000L, decoded.exportedAt)
        assertEquals("Lisboa 🌸\nlinha", decoded.records.single { it.code == "PT" }.notes)
        assertEquals(0, decoded.records.single { it.code == "JP" }.rating)
    }

    @Test
    fun `export reports a pending edit without touching the document`() = runTest {
        seed("PT", visited = true, date = 1)
        val lease = gate.tryAcquireEditing()!!
        try {
            val result = repository.export(document)
            assertEquals(TransferError.EditInProgress, (result as Result.Failure).error)
            assertEquals(null, documentStore.written)
        } finally {
            lease.release()
        }
    }

    @Test
    fun `preview validates the document before reading the snapshot`() = runTest {
        catalogAvailable = false
        documentStore.payload = "not json".toByteArray()
        val result = repository.preview(document)
        assertEquals(TransferError.InvalidJson, (result as Result.Failure).error)
    }

    @Test
    fun `preview maps oversized and unreadable documents`() = runTest {
        documentStore.readFailure = DocumentAccessException.TooLarge()
        assertEquals(TransferError.FileTooLarge, (repository.preview(document) as Result.Failure).error)
        documentStore.readFailure = DocumentAccessException.Read()
        assertEquals(TransferError.DocumentReadFailed, (repository.preview(document) as Result.Failure).error)
        documentStore.readFailure = DocumentAccessException.Timeout()
        assertEquals(TransferError.DocumentReadFailed, (repository.preview(document) as Result.Failure).error)
    }

    @Test
    fun `merge adds visits and preserves local values`() = runTest {
        seed("PT", visited = true, date = 100, notes = "local", rating = 5)
        seed("US")
        val preview = preview(
            listOf(
                TravelExchangeRecord("PT", true, 999, "file", 1),
                TravelExchangeRecord("US", true, 300, "new", 2),
            ),
        )

        val result = repository.apply(preview, ImportMode.MERGE)

        assertTrue(result is Result.Success)
        val pt = database.countryDao().getCountryByCode("PT")!!
        assertEquals(100L, pt.visitedDate)
        assertEquals("local", pt.notes)
        assertEquals(5, pt.rating)
        val us = database.countryDao().getCountryByCode("US")!!
        assertTrue(us.visited)
        assertEquals(300L, us.visitedDate)
        assertEquals("new", us.notes)
        assertEquals(2, us.rating)
    }

    @Test
    fun `replace overwrites and removes while preserving catalog metadata`() = runTest {
        seed(
            "PT",
            visited = true,
            date = 100,
            notes = "local",
            rating = 5,
            name = "Portugal",
            region = "Europe",
            flag = "🇵🇹",
        )
        seed("US", visited = true, date = 200, notes = "keep?", rating = 3)
        seed("JP")
        val preview = preview(
            listOf(
                TravelExchangeRecord("PT", true, 999, "", 0),
                TravelExchangeRecord("JP", true, 300, "japan", 4),
            ),
        )

        val result = repository.apply(preview, ImportMode.REPLACE)

        assertTrue(result is Result.Success)
        val dao = database.countryDao()
        val pt = dao.getCountryByCode("PT")!!
        assertEquals(999L, pt.visitedDate)
        assertEquals("", pt.notes)
        assertEquals(0, pt.rating)
        assertEquals("Portugal", pt.name)
        assertEquals("Europe", pt.region)
        assertEquals("🇵🇹", pt.flagEmoji)
        val us = dao.getCountryByCode("US")!!
        assertFalse(us.visited)
        assertEquals(null, us.visitedDate)
        assertEquals("", us.notes)
        assertEquals(0, us.rating)
        assertTrue(dao.getCountryByCode("JP")!!.visited)
    }

    @Test
    fun `stale preview is rejected without changing records`() = runTest {
        seed("PT", visited = true, date = 100, notes = "local", rating = 5)
        val preview = preview(listOf(TravelExchangeRecord("PT", true, 999, "file", 1)))

        assertEquals(1, database.countryDao().updateNotes("PT", "changed while previewing"))

        val result = repository.apply(preview, ImportMode.REPLACE)

        assertEquals(TransferError.DataChanged, (result as Result.Failure).error)
        val pt = database.countryDao().getCountryByCode("PT")!!
        assertEquals("changed while previewing", pt.notes)
        assertEquals(100L, pt.visitedDate)
        assertEquals(5, pt.rating)
    }

    @Test
    fun `forged preview with an invalid record cannot modify the database`() = runTest {
        seed("PT", visited = true, date = 100, notes = "local", rating = 5)
        val valid = preview(listOf(TravelExchangeRecord("PT", true, 999, "file", 1)))
        val forged = TravelImportPreview(
            records = listOf(TravelRecord("PT", -1, "", 99)),
            baseline = valid.baseline,
        )

        val result = repository.apply(forged, ImportMode.REPLACE)

        assertEquals(TransferError.InvalidRecord, (result as Result.Failure).error)
        val pt = database.countryDao().getCountryByCode("PT")!!
        assertEquals(100L, pt.visitedDate)
        assertEquals("local", pt.notes)
        assertEquals(5, pt.rating)
    }

    @Test
    fun `forged preview with duplicate records cannot modify the database`() = runTest {
        seed("PT", visited = true, date = 100, notes = "local", rating = 5)
        val valid = preview(listOf(TravelExchangeRecord("PT", true, 999, "file", 1)))
        val forged = TravelImportPreview(
            records = listOf(TravelRecord("PT", 1, "", 0), TravelRecord("PT", 2, "", 0)),
            baseline = valid.baseline,
        )

        val result = repository.apply(forged, ImportMode.MERGE)

        assertEquals(TransferError.DuplicateCode, (result as Result.Failure).error)
        val pt = database.countryDao().getCountryByCode("PT")!!
        assertEquals(100L, pt.visitedDate)
        assertEquals("local", pt.notes)
        assertEquals(5, pt.rating)
    }

    @Test
    fun `mutating the source records after construction cannot change an applied preview`() = runTest {
        seed("PT")
        val baseline = preview(listOf(TravelExchangeRecord("PT", true, 1, "", 0))).baseline
        val source = mutableListOf(TravelRecord("PT", 100, "safe", 1))
        val held = TravelImportPreview(records = source, baseline = baseline)

        source[0] = TravelRecord("PT", -1, "", 99)

        assertTrue(repository.apply(held, ImportMode.MERGE) is Result.Success)
        val pt = database.countryDao().getCountryByCode("PT")!!
        assertEquals(100L, pt.visitedDate)
        assertEquals("safe", pt.notes)
        assertEquals(1, pt.rating)
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `exposed preview collections reject mutation on a multi-record preview`() = runTest {
        seed("PT")
        seed("JP")
        val preview = preview(
            listOf(
                TravelExchangeRecord("PT", true, 100, "portugal", 1),
                TravelExchangeRecord("JP", true, 200, "japan", 2),
            ),
        )
        assertEquals(2, preview.records.size)
        assertEquals(2, preview.baseline.records.size)

        assertThrows(UnsupportedOperationException::class.java) {
            (preview.records as MutableList<TravelRecord>).removeAt(1)
        }
        assertThrows(UnsupportedOperationException::class.java) {
            (preview.baseline.records as MutableList<PersonalRecord>).removeAt(0)
        }
        assertEquals(2, preview.records.size)
        assertEquals(2, preview.baseline.records.size)

        assertTrue(repository.apply(preview, ImportMode.MERGE) is Result.Success)
        val dao = database.countryDao()
        assertEquals(100L, dao.getCountryByCode("PT")!!.visitedDate)
        assertEquals(200L, dao.getCountryByCode("JP")!!.visitedDate)
    }

    @Test
    fun `duplicate member and duplicate code stay distinct at the repository boundary`() = runTest {
        seed("PT")
        val duplicateMember = "{\"format\":\"${TravelExchangeContract.FORMAT_IDENTIFIER}\"," +
            "\"version\":1,\"exportedAt\":1,\"records\":[],\"records\":[]}"
        documentStore.payload = duplicateMember.toByteArray()
        assertEquals(TransferError.DuplicateMember, (repository.preview(document) as Result.Failure).error)

        val duplicateCode = "{\"format\":\"${TravelExchangeContract.FORMAT_IDENTIFIER}\"," +
            "\"version\":1,\"exportedAt\":1,\"records\":[" +
            "{\"code\":\"PT\",\"visited\":true,\"visitedDate\":1,\"notes\":\"\",\"rating\":0}," +
            "{\"code\":\"PT\",\"visited\":true,\"visitedDate\":2,\"notes\":\"\",\"rating\":0}]}"
        documentStore.payload = duplicateCode.toByteArray()
        assertEquals(TransferError.DuplicateCode, (repository.preview(document) as Result.Failure).error)
    }

    @Test
    fun `a failing later write rolls the whole transaction back`() = runTest {
        seed("JP")
        seed("US")
        val preview = preview(
            listOf(
                TravelExchangeRecord("JP", true, 100, "japan", 1),
                TravelExchangeRecord("US", true, 200, "usa", 2),
            ),
        )
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_us BEFORE UPDATE ON countries WHEN NEW.code = 'US' " +
                "BEGIN SELECT RAISE(ABORT, 'test failure'); END;",
        )

        val result = repository.apply(preview, ImportMode.MERGE)

        assertEquals(TransferError.DatabaseFailure, (result as Result.Failure).error)
        val dao = database.countryDao()
        assertFalse(dao.getCountryByCode("JP")!!.visited)
        assertFalse(dao.getCountryByCode("US")!!.visited)
        assertEquals(null, dao.getCountryByCode("JP")!!.visitedDate)
        assertEquals("", dao.getCountryByCode("JP")!!.notes)
    }

    @Test
    fun `catalog unavailability blocks export preview and apply`() = runTest {
        seed("PT", visited = true, date = 1)
        val preview = preview(listOf(TravelExchangeRecord("US", true, 1, "", 0)))
        catalogAvailable = false

        assertEquals(TransferError.CatalogUnavailable, (repository.export(document) as Result.Failure).error)
        assertEquals(TransferError.CatalogUnavailable, (repository.preview(document) as Result.Failure).error)
        assertEquals(
            TransferError.CatalogUnavailable,
            (repository.apply(preview, ImportMode.MERGE) as Result.Failure).error,
        )
    }

    @Test
    fun `inconsistent local records block export and apply`() = runTest {
        seed("PT", visited = true, date = 1)
        val preview = preview(listOf(TravelExchangeRecord("US", true, 1, "", 0)))
        seed("US", visited = false, date = 123, notes = "leftover", rating = 2)

        assertEquals(TransferError.InvalidLocalRecords, (repository.export(document) as Result.Failure).error)
        assertEquals(
            TransferError.InvalidLocalRecords,
            (repository.apply(preview, ImportMode.MERGE) as Result.Failure).error,
        )
        assertFalse(database.countryDao().getCountryByCode("US")!!.visited)
    }

    @Test
    fun `unknown code disables replace apply`() = runTest {
        seed("PT", visited = true, date = 1)
        val preview = preview(listOf(TravelExchangeRecord("ZZ", true, 1, "", 0)))

        val result = repository.apply(preview, ImportMode.REPLACE)

        assertEquals(TransferError.ReplaceNotAllowed, (result as Result.Failure).error)
        assertEquals(1L, database.countryDao().getCountryByCode("PT")!!.visitedDate)
    }

    @Test
    fun `editing and competing imports block exclusive apply`() = runTest {
        seed("PT")
        val preview = preview(listOf(TravelExchangeRecord("PT", true, 1, "", 0)))
        val editing = gate.tryAcquireEditing()!!
        assertEquals(
            TransferError.EditInProgress,
            (repository.apply(preview, ImportMode.MERGE) as Result.Failure).error,
        )
        editing.release()

        val importLease = gate.tryAcquireImport()!!
        assertEquals(
            TransferError.ImportInProgress,
            (repository.apply(preview, ImportMode.MERGE) as Result.Failure).error,
        )
        importLease.release()
    }

    @Test
    fun `repeating the same import is idempotent`() = runTest {
        seed("PT")
        val records = listOf(TravelExchangeRecord("PT", true, 1, "note", 2))
        val first = preview(records)
        assertTrue(repository.apply(first, ImportMode.MERGE) is Result.Success)
        val second = preview(records)
        assertTrue(repository.apply(second, ImportMode.MERGE) is Result.Success)
        val pt = database.countryDao().getCountryByCode("PT")!!
        assertEquals(1L, pt.visitedDate)
        assertEquals("note", pt.notes)
        assertEquals(2, pt.rating)
    }

    @Test
    fun `empty catalog is distinguished from an empty visit list`() = runTest {
        val result = repository.export(document)
        assertEquals(TransferError.CatalogUnavailable, (result as Result.Failure).error)

        seed("PT")
        documentStore.written = null
        val success = repository.export(document)
        assertTrue(success is Result.Success)
        assertEquals(0, (success as Result.Success).data)
        assertTrue(codec.decode(documentStore.written!!).records.isEmpty())
    }

    @Test
    fun `snapshot projection contains only personal columns`() = runTest {
        seed("PT", visited = true, date = 10, notes = "n", rating = 4, name = "Portugal")
        val rows = database.countryDao().getPersonalRecords()
        assertEquals(1, rows.size)
        assertEquals("PT", rows.single().code)
        assertEquals(10L, rows.single().visitedDate)
        assertEquals("n", rows.single().notes)
        assertEquals(4, rows.single().rating)
        assertEquals(
            TravelSnapshot(
                listOf(PersonalRecord("PT", true, 10, "n", 4)),
            ),
            TravelSnapshot(rows.map { PersonalRecord(it.code, it.visited, it.visitedDate, it.notes, it.rating) }),
        )
    }

    @Test
    fun `write failure is mapped without leaving partial values`() = runTest {
        seed("PT", visited = true, date = 1, notes = "a", rating = 1)
        val preview = preview(listOf(TravelExchangeRecord("PT", true, 2, "b", 2)))
        documentStore.writeFailure = DocumentAccessException.Write()

        assertEquals(TransferError.DocumentWriteFailed, (repository.export(document) as Result.Failure).error)
        documentStore.writeFailure = DocumentAccessException.Timeout()
        assertEquals(TransferError.DocumentWriteFailed, (repository.export(document) as Result.Failure).error)
        assertTrue(repository.apply(preview, ImportMode.REPLACE) is Result.Success)
        val pt = database.countryDao().getCountryByCode("PT")!!
        assertEquals(2L, pt.visitedDate)
        assertEquals("b", pt.notes)
        assertEquals(2, pt.rating)
    }

    @Test
    fun `cleared rating survives database reopen and export import with visit details intact`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val databaseName = "travel-record-round-trip-test"
        context.deleteDatabase(databaseName)
        val date = 1_734_567_890_123L
        val notes = "Lisboa e São Miguel 🇵🇹\nSegunda visita"
        var fileDatabase = openFileDatabase(context, databaseName)
        try {
            val firstDao = fileDatabase.countryDao()
            firstDao.insertCountry(
                CountryEntity(
                    code = "PT",
                    name = "Portugal",
                    region = "Europe",
                    flagEmoji = "🇵🇹",
                    visited = true,
                    visitedDate = date,
                    notes = notes,
                    rating = 5,
                ),
            )
            assertPersonalRow(requireNotNull(firstDao.getCountryByCode("PT")), date, notes, 5)

            // Clear through the production write path, not the DAO directly.
            UpdateCountryRatingUseCase(CountryRepositoryImpl(firstDao))("PT", 0)

            // A fresh connection must read the persisted visit, not a cached row.
            fileDatabase.close()
            fileDatabase = openFileDatabase(context, databaseName)
            var dao = fileDatabase.countryDao()
            assertPersonalRow(requireNotNull(dao.getCountryByCode("PT")), date, notes, 0)

            val activeRepository = createRepository(fileDatabase)
            val export = activeRepository.export(document)
            assertTrue(export is Result.Success)
            assertEquals(1, (export as Result.Success).data)
            val exportedBytes = requireNotNull(documentStore.written)
            val exported = codec.decode(exportedBytes).records.single()
            assertEquals("PT", exported.code)
            assertEquals(date, exported.visitedDate)
            assertEquals(notes, exported.notes)
            assertEquals(0, exported.rating)

            // Remove the local visit: a no-op import cannot pass by finding it unchanged.
            dao.markAsUnvisited("PT")
            val removed = requireNotNull(dao.getCountryByCode("PT"))
            assertFalse(removed.visited)
            assertEquals(null, removed.visitedDate)
            assertEquals("", removed.notes)

            // Use the actual exported bytes, never the fixture encoder.
            documentStore.payload = exportedBytes
            val preview = (activeRepository.preview(document) as Result.Success).data
            assertTrue(activeRepository.apply(preview, ImportMode.MERGE) is Result.Success)

            // Reopen again so the imported values must be durable as well.
            fileDatabase.close()
            fileDatabase = openFileDatabase(context, databaseName)
            assertPersonalRow(requireNotNull(fileDatabase.countryDao().getCountryByCode("PT")), date, notes, 0)
        } finally {
            fileDatabase.close()
            context.deleteDatabase(databaseName)
        }
    }

    private fun openFileDatabase(context: Context, name: String): CountryDatabase =
        Room.databaseBuilder(context, CountryDatabase::class.java, name)
            .allowMainThreadQueries()
            .build()

    private fun assertPersonalRow(country: CountryEntity, date: Long, notes: String, rating: Int) {
        assertTrue(country.visited)
        assertEquals(date, country.visitedDate)
        assertEquals(notes, country.notes)
        assertEquals(rating, country.rating)
    }

    private class FakeDocumentStore : TravelDocumentStore {
        var payload: ByteArray? = null
        var written: ByteArray? = null
        var readFailure: DocumentAccessException? = null
        var writeFailure: DocumentAccessException? = null

        override suspend fun read(location: String, maxBytes: Int): ByteArray {
            readFailure?.let { throw it }
            val bytes = payload ?: throw DocumentAccessException.Read()
            if (bytes.size > maxBytes) throw DocumentAccessException.TooLarge()
            return bytes
        }

        override suspend fun write(location: String, payload: ByteArray) {
            writeFailure?.let { throw it }
            written = payload.copyOf()
        }
    }
}
