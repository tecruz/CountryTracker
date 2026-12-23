package com.tecruz.countrytracker.features.traveltransfer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tecruz.countrytracker.R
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
import com.tecruz.countrytracker.features.traveltransfer.domain.ImportMode
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferAction
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferState
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferViewModel
import com.tecruz.countrytracker.test.TestText
import com.tecruz.countrytracker.test.TransferHostTestActivity
import com.tecruz.countrytracker.test.TransferHostTestDependencies
import com.tecruz.countrytracker.test.TravelDocumentTestProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * Real activity recreation while a validated preview is showing.
 *
 * The debug-only host activity is declared by the target application (not the
 * instrumentation APK) and rebuilds its composition in onCreate. A fake
 * ActivityResultRegistryOwner is installed through the composition local, so
 * the selected document is delivered through the same registered launcher the
 * production host uses and no system picker is launched. The destination-scoped
 * ViewModel is retained by the activity's ViewModelStore, so the preview and
 * the selected mode survive recreation without touching saved state or the file.
 */
@RunWith(AndroidJUnit4::class)
class TravelTransferHostRecreationInstrumentedTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: CountryDatabase
    private lateinit var repository: TravelRecordRepositoryImpl
    private lateinit var documentUri: String
    private var identity = 0
    private val registry = RecordingActivityResultRegistry()

    private val composeRule = createAndroidComposeRule<TransferHostTestActivity>()

    private val backingServices = object : ExternalResource() {
        override fun before() {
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
            runBlocking {
                database.countryDao().insertCountries(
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

            TransferHostTestDependencies.repository = repository
            TransferHostTestDependencies.countries = listOf(
                CountryListItem("PT", "Portugal", "Europe", true, "\uD83C\uDDF5\uD83C\uDDF9"),
                CountryListItem("JP", "Japan", "Asia", true, "\uD83C\uDDEF\uD83C\uDDF5"),
            )
            TransferHostTestDependencies.newIdentity = { "identity-${identity++}" }
            TransferHostTestDependencies.activityResultRegistryOwner = RecordingRegistryOwner(registry)
        }

        override fun after() {
            TransferHostTestDependencies.reset()
            database.close()
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(backingServices).around(composeRule)

    private fun transferViewModel(): TravelTransferViewModel =
        ViewModelProvider(composeRule.activity)[TravelTransferViewModel::class.java]

    @Test
    fun previewAndSelectedModeSurviveActivityRecreation() {
        val viewModel = composeRule.runOnUiThread { transferViewModel() }
        composeRule.runOnUiThread { viewModel.onAction(TravelTransferAction.OnImportRequested) }
        composeRule.waitUntil(10_000) { registry.lastRequestCode != -1 }
        composeRule.runOnUiThread { registry.deliver(Uri.parse(documentUri)) }
        composeRule.waitUntil(10_000) { viewModel.state.value is TravelTransferState.Preview }
        composeRule.runOnUiThread {
            viewModel.onAction(TravelTransferAction.OnModeSelected(ImportMode.REPLACE))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(TestText.str(R.string.transfer_preview_title)).assertExists()
        composeRule.onNodeWithText(TestText.str(R.string.transfer_mode_replace)).assertIsSelected()

        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        val recreated = composeRule.runOnUiThread { transferViewModel() }
        assertSame(viewModel, recreated)
        val state = recreated.state.value as TravelTransferState.Preview
        assertEquals(ImportMode.REPLACE, state.mode)
        composeRule.onNodeWithText(TestText.str(R.string.transfer_preview_title)).assertExists()
        composeRule.onNodeWithText(TestText.str(R.string.transfer_mode_replace)).assertIsSelected()
    }

    /** Deterministic registry: launch is recorded locally instead of starting a picker. */
    private class RecordingActivityResultRegistry : ActivityResultRegistry() {
        @Volatile
        var lastRequestCode: Int = -1
            private set

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            lastRequestCode = requestCode
        }

        fun deliver(uri: Uri) {
            dispatchResult(lastRequestCode, Activity.RESULT_OK, Intent().setData(uri))
        }
    }

    private class RecordingRegistryOwner(override val activityResultRegistry: RecordingActivityResultRegistry) :
        ActivityResultRegistryOwner
}
