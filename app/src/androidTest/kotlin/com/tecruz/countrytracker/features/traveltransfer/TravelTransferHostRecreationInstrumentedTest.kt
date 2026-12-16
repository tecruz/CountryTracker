package com.tecruz.countrytracker.features.traveltransfer

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tecruz.countrytracker.core.data.database.CountryDatabase
import com.tecruz.countrytracker.core.data.database.CountryEntity
import com.tecruz.countrytracker.core.data.datasource.SafDocumentStore
import com.tecruz.countrytracker.core.data.repository.CatalogReadiness
import com.tecruz.countrytracker.core.data.repository.CountryRepositoryImpl
import com.tecruz.countrytracker.core.data.repository.TravelRecordRepositoryImpl
import com.tecruz.countrytracker.core.data.transfer.TravelExchangeCodec
import com.tecruz.countrytracker.core.data.transfer.TravelExchangeRecord
import com.tecruz.countrytracker.core.domain.TravelWriteGate
import com.tecruz.countrytracker.core.util.DispatcherProvider
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import com.tecruz.countrytracker.features.traveltransfer.presentation.PickerKind
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelPickerResult
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferAction
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferDialogs
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferState
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferViewModel
import com.tecruz.countrytracker.test.TransferHostTestActivity
import com.tecruz.countrytracker.test.TravelDocumentTestProvider
import org.junit.After
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real activity recreation while a validated preview is showing. The
 * destination-scoped ViewModel is retained by the activity's ViewModelStore,
 * so the preview survives rotation without touching saved state or the file.
 */
@RunWith(AndroidJUnit4::class)
class TravelTransferHostRecreationInstrumentedTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<TransferHostTestActivity>()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: CountryDatabase
    private lateinit var repository: TravelRecordRepositoryImpl
    private lateinit var documentUri: String
    private val factory = viewModelFactory {
        initializer {
            TravelTransferViewModel(
                repository = repository,
                savedStateHandle = SavedStateHandle(),
                newIdentity = { "preview-identity" },
            )
        }
    }
    private val countries = listOf(
        CountryListItem("PT", "Portugal", "Europe", true, "\uD83C\uDDF5\uD83C\uDDF9"),
        CountryListItem("JP", "Japan", "Asia", true, "\uD83C\uDDEF\uD83C\uDDF5"),
    )

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, CountryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val countryRepository = CountryRepositoryImpl(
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
        database.countryDao().let { dao ->
            kotlinx.coroutines.runBlocking {
                dao.insertCountries(
                    listOf(
                        CountryEntity(code = "JP", name = "Japan", region = "Asia"),
                        CountryEntity(
                            code = "PT",
                            name = "Portugal",
                            region = "Europe",
                            visited = true,
                            visitedDate = 1_000L,
                            notes = "Lisboa",
                            rating = 5,
                        ),
                    ),
                )
            }
        }
        val document = TravelDocumentTestProvider.uri("recreation.json")
        val payload = TravelExchangeCodec().encode(
            records = listOf(
                TravelExchangeRecord(
                    code = "PT",
                    visited = true,
                    visitedDate = 1_000L,
                    notes = "Lisboa",
                    rating = 5,
                ),
            ),
            exportedAt = 1_800_000_000_000L,
        )
        checkNotNull(context.contentResolver.openOutputStream(document, "wt")).use { it.write(payload) }
        documentUri = document.toString()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun transferViewModel(): TravelTransferViewModel =
        ViewModelProvider(composeRule.activity, factory)[TravelTransferViewModel::class.java]

    @Test
    fun previewSurvivesActivityRecreation() {
        composeRule.setContent {
            val viewModel: TravelTransferViewModel = viewModel(factory = factory)
            val state by viewModel.state.collectAsStateWithLifecycle()
            TravelTransferDialogs(
                state = state,
                onAction = viewModel::onAction,
                allCountries = countries,
            )
        }
        val viewModel = composeRule.runOnUiThread { transferViewModel() }
        composeRule.runOnUiThread {
            viewModel.onAction(TravelTransferAction.OnImportRequested)
            val identity =
                (viewModel.state.value as TravelTransferState.AwaitingImportDocument).identity
            viewModel.onAction(
                TravelTransferAction.OnPickerResult(
                    PickerKind.IMPORT,
                    identity,
                    TravelPickerResult.Selected(documentUri),
                ),
            )
        }
        composeRule.waitUntil(10_000) { viewModel.state.value is TravelTransferState.Preview }
        composeRule.onNodeWithText("Review import").assertExists()

        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Review import").assertExists()
        assertSame(viewModel, composeRule.runOnUiThread { transferViewModel() })
    }
}
