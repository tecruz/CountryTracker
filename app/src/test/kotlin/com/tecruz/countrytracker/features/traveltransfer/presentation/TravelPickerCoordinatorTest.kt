package com.tecruz.countrytracker.features.traveltransfer.presentation

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.SavedStateHandle
import com.tecruz.countrytracker.core.domain.Result
import com.tecruz.countrytracker.core.util.DispatcherProvider
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelRecordRepository
import com.tecruz.countrytracker.test.KoinResetRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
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
    private val dispatchers = mockk<DispatcherProvider> {
        every { default } returns testDispatcher
        every { io } returns testDispatcher
        every { main } returns testDispatcher
    }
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

    private fun newViewModel(repository: TravelRecordRepository, identity: () -> String): TravelTransferViewModel =
        TravelTransferViewModel(
            repository = repository,
            savedStateHandle = SavedStateHandle(),
            newIdentity = identity,
            dispatcherProvider = dispatchers,
        )

    private fun wiringFor(
        viewModel: TravelTransferViewModel,
        targetRegistry: ActivityResultRegistry = registry,
    ): TravelPickerCoordinator = TravelPickerCoordinator(
        registry = targetRegistry,
        onResult = { kind, identity, result ->
            viewModel.onAction(TravelTransferAction.OnPickerResult(kind, identity, result))
        },
        onLaunchFailure = { _, _ -> },
    )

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
    fun `abandoning an in-flight request consumes its late result and retires it`() {
        coordinator.launch(PickerKind.EXPORT, "A", "name.json")
        val codeA = registry.lastRequestCode

        coordinator.abandon("A")
        // The callback stays registered in discard mode until the result arrives.
        assertTrue(coordinator.isRegistered("A"))
        registry.deliver(codeA, Uri.parse("content://provider/a.json"))

        assertTrue(results.isEmpty())
        assertFalse(coordinator.isRegistered("A"))
        val saved = Bundle().also { registry.onSaveInstanceState(it) }
        assertFalse(saved.containsText("content://provider/a.json"))
    }

    @Test
    fun `abandoning A does not consume the pending result of B`() {
        coordinator.launch(PickerKind.EXPORT, "A", "name.json")
        val codeA = registry.lastRequestCode
        coordinator.abandon("A")
        coordinator.launch(PickerKind.EXPORT, "B", "name.json")
        val codeB = registry.lastRequestCode

        registry.deliver(codeA, Uri.parse("content://provider/a.json"))
        registry.deliver(codeB, Uri.parse("content://provider/b.json"))

        assertEquals(
            listOf(Triple(PickerKind.EXPORT, "B", TravelPickerResult.Selected("content://provider/b.json"))),
            results,
        )
    }

    @Test
    fun `abandoned document results are not retained across registry recreation`() {
        coordinator.launch(PickerKind.IMPORT, "A", "")
        val codeA = registry.lastRequestCode
        coordinator.abandon("A")
        registry.deliver(codeA, Uri.parse("content://provider/private.json"))

        val saved = Bundle().also { registry.onSaveInstanceState(it) }
        assertFalse(saved.containsText("content://provider/private.json"))

        val restoredRegistry = FakeActivityResultRegistry()
        restoredRegistry.onRestoreInstanceState(saved)
        val restoredResults = mutableListOf<Triple<PickerKind, String, TravelPickerResult>>()
        val restoredCoordinator = TravelPickerCoordinator(
            registry = restoredRegistry,
            onResult = { kind, identity, result -> restoredResults += Triple(kind, identity, result) },
            onLaunchFailure = { _, _ -> },
        )
        // The host re-registers the persisted abandoned identity in discard mode.
        restoredCoordinator.register(PickerKind.IMPORT, "A")
        restoredCoordinator.abandon("A")
        restoredRegistry.deliver(codeA, Uri.parse("content://provider/private.json"))

        assertTrue(restoredResults.isEmpty())
        val resaved = Bundle().also { restoredRegistry.onSaveInstanceState(it) }
        assertFalse(resaved.containsText("content://provider/private.json"))

        restoredCoordinator.launch(PickerKind.IMPORT, "B", "")
        assertTrue(restoredResults.isEmpty())
        restoredCoordinator.unregisterAll()
    }

    @Test
    fun `a pending result survives registry recreation and is delivered exactly once`() {
        coordinator.launch(PickerKind.EXPORT, "A", "name.json")
        val codeA = registry.lastRequestCode
        val saved = Bundle().also { registry.onSaveInstanceState(it) }

        // The recreated activity restores the registry before Compose registers A.
        val restoredRegistry = FakeActivityResultRegistry()
        restoredRegistry.onRestoreInstanceState(saved)
        restoredRegistry.deliver(codeA, Uri.parse("content://provider/a.json"))

        val restoredResults = mutableListOf<Triple<PickerKind, String, TravelPickerResult>>()
        val restoredCoordinator = TravelPickerCoordinator(
            registry = restoredRegistry,
            onResult = { kind, identity, result -> restoredResults += Triple(kind, identity, result) },
            onLaunchFailure = { _, _ -> },
        )
        restoredCoordinator.register(PickerKind.EXPORT, "A")
        restoredCoordinator.register(PickerKind.EXPORT, "A")

        assertEquals(
            listOf(Triple(PickerKind.EXPORT, "A", TravelPickerResult.Selected("content://provider/a.json"))),
            restoredResults,
        )
        restoredCoordinator.unregisterAll()
    }

    @Test
    fun `completed A then pending B of the same kind ignores a stale A callback`() = runTest(testDispatcher) {
        val repository = mockk<TravelRecordRepository>()
        coEvery { repository.export(any()) } returns Result.Success(1)
        val identities = ArrayDeque(listOf("A", "B"))
        val vm = newViewModel(repository) { identities.removeFirst() }
        val wiring = wiringFor(vm)

        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        wiring.launch(PickerKind.EXPORT, "A", "name.json")
        val codeA = registry.lastRequestCode
        registry.deliver(codeA, Uri.parse("content://provider/a.json"))
        advanceUntilIdle()
        assertTrue(vm.state.value is TravelTransferState.ExportSucceeded)
        // Retire A through the same path the host uses on disposal.
        wiring.abandon("A")
        vm.onAction(TravelTransferAction.OnDismissOutcome)

        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        wiring.launch(PickerKind.EXPORT, "B", "name.json")
        val codeB = registry.lastRequestCode

        // A duplicate callback from the completed export arrives while B is pending.
        registry.deliver(codeA, Uri.parse("content://provider/a.json"))
        advanceUntilIdle()
        assertEquals(TravelTransferState.AwaitingExportDocument("B"), vm.state.value)
        coVerify(exactly = 1) { repository.export(any()) }

        registry.deliver(codeB, Uri.parse("content://provider/b.json"))
        advanceUntilIdle()
        assertTrue(vm.state.value is TravelTransferState.ExportSucceeded)
        coVerify(exactly = 2) { repository.export(any()) }
        wiring.unregisterAll()
    }

    @Test
    fun `abandoned A then pending B of the same kind performs exactly one operation`() = runTest(testDispatcher) {
        val repository = mockk<TravelRecordRepository>()
        coEvery { repository.export(any()) } returns Result.Success(1)
        val identities = ArrayDeque(listOf("A", "B"))
        val vm = newViewModel(repository) { identities.removeFirst() }
        val wiring = wiringFor(vm)

        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        wiring.launch(PickerKind.EXPORT, "A", "name.json")
        val codeA = registry.lastRequestCode
        vm.onAction(TravelTransferAction.OnDismiss)
        wiring.abandon("A")

        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        wiring.launch(PickerKind.EXPORT, "B", "name.json")
        val codeB = registry.lastRequestCode

        registry.deliver(codeA, Uri.parse("content://provider/a.json"))
        advanceUntilIdle()
        assertEquals(TravelTransferState.AwaitingExportDocument("B"), vm.state.value)
        coVerify(exactly = 0) { repository.export(any()) }

        registry.deliver(codeB, Uri.parse("content://provider/b.json"))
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

    private fun Bundle.containsText(text: String): Boolean = keySet().any { key ->
        when (val value = get(key)) {
            is String -> text in value
            is Intent -> text in value.toString()
            is Bundle -> value.containsText(text)
            else -> value?.toString()?.contains(text) == true
        }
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
