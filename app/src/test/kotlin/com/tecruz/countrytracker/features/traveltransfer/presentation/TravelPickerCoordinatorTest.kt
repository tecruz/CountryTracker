package com.tecruz.countrytracker.features.traveltransfer.presentation

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.SavedStateHandle
import com.tecruz.countrytracker.core.domain.Result
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelRecordRepository
import com.tecruz.countrytracker.test.KoinResetRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TravelPickerCoordinatorTest {

    @get:Rule
    val koinResetRule = KoinResetRule()

    private val testDispatcher = StandardTestDispatcher()
    private val registry = FakeActivityResultRegistry()
    private val results = mutableListOf<Triple<PickerKind, String, TravelPickerResult>>()
    private val launchFailures = mutableListOf<Pair<PickerKind, String>>()
    private lateinit var coordinator: TravelPickerCoordinator

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        coordinator = TravelPickerCoordinator(
            registry = registry,
            onResult = { kind, identity, result -> results += Triple(kind, identity, result) },
            onLaunchFailure = { kind, identity -> launchFailures += kind to identity },
        )
    }

    @After
    fun tearDown() {
        coordinator.unregisterAll()
        Dispatchers.resetMain()
    }

    @Test
    fun `registration keys are unique per kind and invocation identity`() {
        val exportKey = TravelPickerCoordinator.registrationKey(PickerKind.EXPORT, "a")
        val importKey = TravelPickerCoordinator.registrationKey(PickerKind.IMPORT, "a")
        assertNotEquals(exportKey, importKey)
        assertNotEquals(exportKey, TravelPickerCoordinator.registrationKey(PickerKind.EXPORT, "b"))
    }

    @Test
    fun `export uses the JSON create contract with a suggested name`() {
        coordinator.launch(PickerKind.EXPORT, "a", "country-tracker-2026-12-16.json")

        assertEquals("country-tracker-2026-12-16.json", registry.lastInput)
        assertTrue(coordinator.isRegistered("a"))
    }

    @Test
    fun `import accepts all supported MIME types`() {
        coordinator.launch(PickerKind.IMPORT, "a", suggestedName = "")

        assertArrayEquals(
            arrayOf("application/json", "text/json", "text/plain", "application/octet-stream"),
            registry.lastInput as Array<String>,
        )
        assertArrayEquals(
            arrayOf("application/json", "text/json", "text/plain", "application/octet-stream"),
            TravelPickerCoordinator.IMPORT_MIME_TYPES,
        )
    }

    @Test
    fun `a callback is delivered once and unregistration retires it`() {
        coordinator.launch(PickerKind.EXPORT, "a", "name.json")
        val requestCode = registry.lastRequestCode
        val uri = Uri.parse("content://provider/export.json")

        registry.deliver(requestCode, uri)
        coordinator.unregister("a")
        registry.deliver(requestCode, uri)

        assertEquals(
            listOf(Triple(PickerKind.EXPORT, "a", TravelPickerResult.Selected(uri.toString()))),
            results,
        )
        assertFalse(coordinator.isRegistered("a"))
    }

    @Test
    fun `cancellation is delivered without a location`() {
        coordinator.launch(PickerKind.IMPORT, "a", "")
        registry.deliver(registry.lastRequestCode, uri = null)

        assertEquals(listOf(Triple(PickerKind.IMPORT, "a", TravelPickerResult.Cancelled)), results)
    }

    @Test
    fun `completed A then pending B ignores a stale A callback`() = runTest(testDispatcher) {
        val repository = mockk<TravelRecordRepository>()
        coEvery { repository.export(any()) } returns Result.Success(Unit)
        val vm = TravelTransferViewModel(repository, SavedStateHandle(), newIdentity = { "A" })
        val wiring = TravelPickerCoordinator(
            registry = registry,
            onResult = { kind, identity, result ->
                vm.onAction(TravelTransferAction.OnPickerResult(kind, identity, result))
            },
            onLaunchFailure = { _, _ -> },
        )

        wiring.launch(PickerKind.EXPORT, "A", "name.json")
        val codeA = registry.lastRequestCode
        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        // The ViewModel's identity is A; deliver its result.
        registry.deliver(codeA, Uri.parse("content://provider/a.json"))
        advanceUntilIdle()
        assertTrue(vm.state.value is TravelTransferState.ExportSucceeded)

        vm.onAction(TravelTransferAction.OnDismissOutcome)
        vm.onAction(TravelTransferAction.OnImportRequested)
        assertTrue(vm.state.value is TravelTransferState.AwaitingImportDocument)

        // A duplicate callback from the completed export arrives while import B is pending.
        registry.deliver(codeA, Uri.parse("content://provider/a.json"))
        advanceUntilIdle()

        assertTrue(vm.state.value is TravelTransferState.AwaitingImportDocument)
        coVerify(exactly = 1) { repository.export(any()) }
        coVerify(exactly = 0) { repository.preview(any()) }
        wiring.unregisterAll()
    }

    @Test
    fun `abandoned A then pending B ignores a stale A callback`() = runTest(testDispatcher) {
        val repository = mockk<TravelRecordRepository>()
        val vm = TravelTransferViewModel(repository, SavedStateHandle(), newIdentity = { "A" })
        val wiring = TravelPickerCoordinator(
            registry = registry,
            onResult = { kind, identity, result ->
                vm.onAction(TravelTransferAction.OnPickerResult(kind, identity, result))
            },
            onLaunchFailure = { _, _ -> },
        )

        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        wiring.launch(PickerKind.EXPORT, "A", "name.json")
        val codeA = registry.lastRequestCode
        vm.onAction(TravelTransferAction.OnDismiss)

        vm.onAction(TravelTransferAction.OnImportRequested)
        assertTrue(vm.state.value is TravelTransferState.AwaitingImportDocument)

        registry.deliver(codeA, Uri.parse("content://provider/a.json"))
        advanceUntilIdle()

        assertTrue(vm.state.value is TravelTransferState.AwaitingImportDocument)
        coVerify(exactly = 0) { repository.export(any()) }
        wiring.unregisterAll()
    }

    @Test
    fun `a duplicate callback cannot advance the same request twice`() = runTest(testDispatcher) {
        val repository = mockk<TravelRecordRepository>()
        coEvery { repository.export(any()) } returns Result.Success(Unit)
        val vm = TravelTransferViewModel(repository, SavedStateHandle(), newIdentity = { "A" })
        val wiring = TravelPickerCoordinator(
            registry = registry,
            onResult = { kind, identity, result ->
                vm.onAction(TravelTransferAction.OnPickerResult(kind, identity, result))
            },
            onLaunchFailure = { _, _ -> },
        )
        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        wiring.launch(PickerKind.EXPORT, "A", "name.json")
        val code = registry.lastRequestCode

        registry.deliver(code, Uri.parse("content://provider/a.json"))
        registry.deliver(code, Uri.parse("content://provider/a.json"))
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.export(any()) }
        wiring.unregisterAll()
    }

    @Test
    fun `missing picker activity reports launch failure and retires the identity`() {
        registry.failLaunch = true

        assertFalse(coordinator.launch(PickerKind.EXPORT, "a", "name.json"))

        assertEquals(listOf(PickerKind.EXPORT to "a"), launchFailures)
        assertFalse(coordinator.isRegistered("a"))
    }

    private class FakeActivityResultRegistry : ActivityResultRegistry() {
        var lastRequestCode: Int = -1
            private set
        var lastInput: Any? = null
            private set
        var failLaunch: Boolean = false

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            if (failLaunch) throw android.content.ActivityNotFoundException()
            lastRequestCode = requestCode
            lastInput = input
        }

        fun deliver(requestCode: Int, uri: Uri?) {
            val resultCode = if (uri == null) Activity.RESULT_CANCELED else Activity.RESULT_OK
            val intent = Intent().apply { if (uri != null) data = uri }
            dispatchResult(requestCode, resultCode, intent)
        }
    }
}
