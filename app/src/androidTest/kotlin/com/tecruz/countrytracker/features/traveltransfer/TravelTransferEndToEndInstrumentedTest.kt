package com.tecruz.countrytracker.features.traveltransfer

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tecruz.countrytracker.core.data.database.CountryDatabase
import com.tecruz.countrytracker.core.data.database.CountryEntity
import com.tecruz.countrytracker.core.data.datasource.SafDocumentStore
import com.tecruz.countrytracker.core.data.repository.CatalogReadiness
import com.tecruz.countrytracker.core.data.repository.CountryRepositoryImpl
import com.tecruz.countrytracker.core.data.repository.TravelRecordRepositoryImpl
import com.tecruz.countrytracker.core.data.transfer.TravelExchangeCodec
import com.tecruz.countrytracker.core.domain.TravelWriteGate
import com.tecruz.countrytracker.core.util.DispatcherProvider
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportMode
import com.tecruz.countrytracker.features.traveltransfer.presentation.PickerKind
import com.tecruz.countrytracker.features.traveltransfer.presentation.TransferOperation
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelFailure
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelPickerResult
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferAction
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferState
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferViewModel
import com.tecruz.countrytracker.test.TravelDocumentTestProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end transfer flow through the production repository, real SAF streams
 * against a test-only provider, and the real ViewModel state machine.
 */
@RunWith(AndroidJUnit4::class)
class TravelTransferEndToEndInstrumentedTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: CountryDatabase
    private lateinit var repository: TravelRecordRepositoryImpl
    private lateinit var countryRepository: CountryRepositoryImpl
    private lateinit var savedStateHandle: SavedStateHandle
    private var identity = 0

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, CountryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        countryRepository = CountryRepositoryImpl(
            database.countryDao(),
            CatalogReadiness { true },
        )
        repository = TravelRecordRepositoryImpl(
            database = database,
            countryDao = database.countryDao(),
            countryRepository = countryRepository,
            catalogReadiness = CatalogReadiness { true },
            documentStore = SafDocumentStore(context.contentResolver),
            writeGate = TravelWriteGate(),
            dispatcherProvider = DispatcherProvider(),
            clock = { 1_800_000_000_000L },
        )
        savedStateHandle = SavedStateHandle()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun newViewModel(): TravelTransferViewModel = TravelTransferViewModel(
        repository = repository,
        savedStateHandle = savedStateHandle,
        newIdentity = { "identity-${identity++}" },
    )

    /**
     * Delivers an action on the main thread, as the production UI does. The ViewModel publishes
     * a ready state before releasing its single-flight guard in `finally`; an action sent from
     * another thread can therefore be dropped between the two. Waiting stays off the main thread.
     */
    private fun TravelTransferViewModel.dispatch(action: TravelTransferAction) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { onAction(action) }
    }

    /**
     * Waits for [predicate] with a hard bound, then reports what was expected and what the
     * state machine actually reached, so a stalled document provider is distinguishable from
     * a wrong workflow outcome.
     */
    private suspend fun await(
        viewModel: TravelTransferViewModel,
        waitingFor: String,
        predicate: (TravelTransferState) -> Boolean,
    ): TravelTransferState {
        val matched = withTimeoutOrNull(AWAIT_TIMEOUT_MS) { viewModel.state.first(predicate) }
        return requireNotNull(matched) {
            "Timed out after $AWAIT_TIMEOUT_MS ms waiting for $waitingFor; " +
                "last state was ${viewModel.state.value}"
        }
    }

    @Test
    fun exportThenMergeImportRestoresTheRemovedVisit() = runBlocking {
        val dao = database.countryDao()
        dao.insertCountries(
            listOf(
                CountryEntity(code = "JP", name = "Japan", region = "Asia"),
                CountryEntity(
                    code = "PT",
                    name = "Portugal",
                    region = "Europe",
                    visited = true,
                    visitedDate = 1_000L,
                    notes = "Lisboa e São Miguel 🇵🇹",
                    rating = 5,
                ),
                CountryEntity(code = "US", name = "United States", region = "North America"),
            ),
        )

        val viewModel = newViewModel()
        viewModel.dispatch(TravelTransferAction.OnExportRequested)
        viewModel.dispatch(TravelTransferAction.OnExportConfirmed)
        val exportIdentity =
            (viewModel.state.value as TravelTransferState.AwaitingExportDocument).identity
        val document = TravelDocumentTestProvider.uri("round-trip.json")
        viewModel.dispatch(
            TravelTransferAction.OnPickerResult(
                PickerKind.EXPORT,
                exportIdentity,
                TravelPickerResult.Selected(document.toString()),
            ),
        )
        await(viewModel, "the export to succeed") { it is TravelTransferState.ExportSucceeded }

        val bytes = checkNotNull(context.contentResolver.openInputStream(document)).use { it.readBytes() }
        val exchange = TravelExchangeCodec().decode(bytes)
        assertEquals(listOf("PT"), exchange.records.map { it.code })
        assertEquals("Lisboa e São Miguel 🇵🇹", exchange.records.single().notes)
        assertEquals(5, exchange.records.single().rating)
        assertEquals(1_000L, exchange.records.single().visitedDate)

        // Locally remove the exported visit and add a visit absent from the file.
        countryRepository.markAsUnvisited("PT")
        countryRepository.markAsVisited("JP", 2_000L)

        viewModel.dispatch(TravelTransferAction.OnDismissOutcome)
        viewModel.dispatch(TravelTransferAction.OnImportRequested)
        val importIdentity =
            (viewModel.state.value as TravelTransferState.AwaitingImportDocument).identity
        viewModel.dispatch(
            TravelTransferAction.OnPickerResult(
                PickerKind.IMPORT,
                importIdentity,
                TravelPickerResult.Selected(document.toString()),
            ),
        )
        val preview =
            await(viewModel, "the import preview to be published") {
                it is TravelTransferState.Preview
            } as TravelTransferState.Preview
        assertEquals(ImportMode.MERGE, preview.mode)
        assertEquals(1, preview.plan.additions.size)
        assertEquals(setOf(TravelTransferViewModel.KEY_MARKER), savedStateHandle.keys())

        // Process death during preview loses the in-memory records and requires reselection.
        val recreated = TravelTransferViewModel(
            repository = repository,
            savedStateHandle = savedStateHandle,
            newIdentity = { "recreated" },
        )
        assertEquals(TravelTransferState.Idle, recreated.state.value)

        viewModel.dispatch(TravelTransferAction.OnApply)
        val success =
            await(viewModel, "the import to be applied") {
                it is TravelTransferState.ImportSucceeded
            } as TravelTransferState.ImportSucceeded
        assertEquals(1, success.added)
        assertEquals(0, success.overwritten)
        assertEquals(0, success.removed)

        val restored = checkNotNull(dao.getCountryByCode("PT"))
        assertTrue(restored.visited)
        assertEquals(1_000L, restored.visitedDate)
        assertEquals("Lisboa e São Miguel 🇵🇹", restored.notes)
        assertEquals(5, restored.rating)
        val japan = checkNotNull(dao.getCountryByCode("JP"))
        assertTrue(japan.visited)
        assertEquals(2_000L, japan.visitedDate)
    }

    private companion object {
        private const val AWAIT_TIMEOUT_MS = 10_000L
    }

    @Test
    fun restoredApplyingMarkerIsNeverReplayed() {
        val saved = SavedStateHandle(
            mapOf(TravelTransferViewModel.KEY_MARKER to TravelTransferViewModel.MARKER_APPLYING),
        )

        val viewModel = TravelTransferViewModel(
            repository = repository,
            savedStateHandle = saved,
            newIdentity = { "identity" },
        )

        val failed = viewModel.state.value as TravelTransferState.Failed
        assertEquals(TravelFailure.Interrupted(TransferOperation.IMPORT), failed.failure)
        assertEquals(TravelTransferViewModel.MARKER_IDLE, saved.get<String>(TravelTransferViewModel.KEY_MARKER))
    }
}
