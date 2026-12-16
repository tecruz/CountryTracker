package com.tecruz.countrytracker.features.traveltransfer.presentation

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.core.os.BundleCompat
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
    private val abandonedResults = mutableListOf<Pair<PickerKind, String>>()
    private val launchFailures = mutableListOf<Pair<PickerKind, String>>()
    private val posted = ArrayDeque<() -> Unit>()
    private lateinit var coordinator: TravelPickerCoordinator

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        coordinator = newCoordinator()
    }

    @After
    fun tearDown() {
        coordinator.unregisterAll()
        Dispatchers.resetMain()
    }

    private fun newCoordinator(
        targetRegistry: ActivityResultRegistry = registry,
        onResult: (PickerKind, String, TravelPickerResult) -> Unit = { kind, identity, result ->
            results += Triple(kind, identity, result)
        },
        onAbandoned: (PickerKind, String) -> Unit = { kind, identity ->
            abandonedResults += kind to identity
        },
    ): TravelPickerCoordinator = TravelPickerCoordinator(
        registry = targetRegistry,
        onResult = onResult,
        onLaunchFailure = { kind, identity -> launchFailures += kind to identity },
        onAbandoned = onAbandoned,
        post = { posted.addLast(it) },
    )

    /** Runs the retirement callbacks queued after AndroidX finished dispatching. */
    private fun runPosted() {
        while (posted.isNotEmpty()) posted.removeFirst()()
    }

    private fun newViewModel(
        repository: TravelRecordRepository,
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
        identity: () -> String,
    ): TravelTransferViewModel = TravelTransferViewModel(
        repository = repository,
        savedStateHandle = savedStateHandle,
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
        post = { posted.addLast(it) },
    )

    private fun Bundle.registeredKeys(): List<String> = getStringArrayList(KEY_REGISTERED_KEYS).orEmpty()

    private fun Bundle.launchedKeys(): List<String> = getStringArrayList(KEY_LAUNCHED_KEYS).orEmpty()

    private fun Bundle.pendingActivityResults(): List<ActivityResult> {
        val pending = getBundle(KEY_PENDING_RESULTS) ?: return emptyList()
        return pending.keySet().mapNotNull { key ->
            BundleCompat.getParcelable(pending, key, ActivityResult::class.java)
        }
    }

    private fun Bundle.pendingDocumentUris(): List<Uri> = pendingActivityResults().mapNotNull { it.data?.data }

    private fun savedState(target: ActivityResultRegistry = registry): Bundle =
        Bundle().also(target::onSaveInstanceState)

    private fun assertRetired(key: String, target: ActivityResultRegistry = registry) {
        val saved = savedState(target)
        assertFalse("registry key $key still registered", key in saved.registeredKeys())
        assertFalse("registry key $key still launched", key in saved.launchedKeys())
    }

    private fun assertNoPendingDocuments(target: ActivityResultRegistry = registry) {
        assertTrue(
            "pending document results retained: ${savedState(target).pendingDocumentUris()}",
            savedState(target).pendingDocumentUris().isEmpty(),
        )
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
    fun `a callback is delivered once and retirement drops later results`() {
        coordinator.launch(PickerKind.EXPORT, "a", "name.json")
        val requestCode = registry.lastRequestCode
        val uri = Uri.parse("content://provider/export.json")

        registry.deliver(requestCode, uri)
        runPosted()
        registry.deliver(requestCode, uri)

        assertEquals(
            listOf(Triple(PickerKind.EXPORT, "a", TravelPickerResult.Selected(uri.toString()))),
            results,
        )
        assertFalse(coordinator.isRegistered("a"))
        assertNoPendingDocuments()
    }

    @Test
    fun `cancellation is delivered without a location and retires the registration`() {
        coordinator.launch(PickerKind.IMPORT, "a", "")
        registry.deliver(registry.lastRequestCode, uri = null)
        runPosted()

        assertEquals(listOf(Triple(PickerKind.IMPORT, "a", TravelPickerResult.Cancelled)), results)
        assertFalse(coordinator.isRegistered("a"))
        assertRetired(TravelPickerCoordinator.registrationKey(PickerKind.IMPORT, "a"))
    }

    @Test
    fun `abandoning an in-flight request consumes its late result and retires it`() {
        coordinator.launch(PickerKind.EXPORT, "A", "name.json")
        val codeA = registry.lastRequestCode

        coordinator.abandon("A")
        // The callback stays registered in discard mode until the result arrives.
        assertTrue(coordinator.isRegistered("A"))
        registry.deliver(codeA, Uri.parse("content://provider/a.json"))
        runPosted()

        assertTrue(results.isEmpty())
        assertEquals(listOf(PickerKind.EXPORT to "A"), abandonedResults)
        assertFalse(coordinator.isRegistered("A"))
        assertRetired(TravelPickerCoordinator.registrationKey(PickerKind.EXPORT, "A"))
        assertNoPendingDocuments()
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
        runPosted()

        assertEquals(
            listOf(Triple(PickerKind.EXPORT, "B", TravelPickerResult.Selected("content://provider/b.json"))),
            results,
        )
        assertNoPendingDocuments()
    }

    @Test
    fun `abandon after retirement does not accumulate completed identities`() {
        repeat(3) { index ->
            val identity = "completed-$index"
            coordinator.launch(PickerKind.EXPORT, identity, "name.json")
            registry.deliver(registry.lastRequestCode, Uri.parse("content://provider/$identity.json"))
            // The posted retirement ran before the awaiting effect was disposed.
            runPosted()
            assertFalse(coordinator.isRegistered(identity))

            coordinator.abandon(identity)

            // A reused identity must deliver a fresh result instead of a stale discard.
            coordinator.launch(PickerKind.EXPORT, identity, "name.json")
            val reused = Uri.parse("content://provider/reused-$index.json")
            registry.deliver(registry.lastRequestCode, reused)
            assertEquals(
                Triple(PickerKind.EXPORT, identity, TravelPickerResult.Selected(reused.toString())),
                // Each iteration records the completed result followed by the reused one.
                results[index * 2 + 1],
            )
            runPosted()
        }

        assertEquals(6, results.size)
        assertTrue(abandonedResults.isEmpty())
        assertNoPendingDocuments()
    }

    @Test
    fun `a restored abandoned result is discarded during re-registration`() {
        coordinator.launch(PickerKind.IMPORT, "A", "")
        val codeA = registry.lastRequestCode
        coordinator.abandon("A")
        val saved = savedState()

        val restoredRegistry = FakeActivityResultRegistry()
        restoredRegistry.onRestoreInstanceState(saved)
        // The late result arrived before the recreated host registered the identity.
        restoredRegistry.deliver(codeA, Uri.parse("content://provider/private.json"))
        assertEquals(
            listOf(Uri.parse("content://provider/private.json")),
            savedState(restoredRegistry).pendingDocumentUris(),
        )

        val restoredAbandoned = mutableListOf<Pair<PickerKind, String>>()
        val restored = newCoordinator(
            targetRegistry = restoredRegistry,
            onAbandoned = { kind, identity -> restoredAbandoned += kind to identity },
        )
        restored.register(PickerKind.IMPORT, "A", discard = true)
        runPosted()

        assertEquals(listOf(PickerKind.IMPORT to "A"), restoredAbandoned)
        assertRetired(TravelPickerCoordinator.registrationKey(PickerKind.IMPORT, "A"), restoredRegistry)
        assertNoPendingDocuments(restoredRegistry)

        val laterResults = mutableListOf<Triple<PickerKind, String, TravelPickerResult>>()
        val later = newCoordinator(
            targetRegistry = restoredRegistry,
            onResult = { kind, identity, result -> laterResults += Triple(kind, identity, result) },
        )
        later.launch(PickerKind.IMPORT, "B", "")
        assertTrue(laterResults.isEmpty())
        later.unregisterAll()
    }

    @Test
    fun `a pending result survives registry recreation and is delivered exactly once`() {
        coordinator.launch(PickerKind.EXPORT, "A", "name.json")
        val codeA = registry.lastRequestCode
        val saved = savedState()

        // The recreated activity restores the registry before Compose registers A.
        val restoredRegistry = FakeActivityResultRegistry()
        restoredRegistry.onRestoreInstanceState(saved)
        restoredRegistry.deliver(codeA, Uri.parse("content://provider/a.json"))

        val restoredResults = mutableListOf<Triple<PickerKind, String, TravelPickerResult>>()
        val restoredCoordinator = TravelPickerCoordinator(
            registry = restoredRegistry,
            onResult = { kind, identity, result -> restoredResults += Triple(kind, identity, result) },
            onLaunchFailure = { _, _ -> },
            post = { posted.addLast(it) },
        )
        restoredCoordinator.register(PickerKind.EXPORT, "A")
        restoredCoordinator.register(PickerKind.EXPORT, "A")
        runPosted()

        assertEquals(
            listOf(Triple(PickerKind.EXPORT, "A", TravelPickerResult.Selected("content://provider/a.json"))),
            restoredResults,
        )
        assertNoPendingDocuments(restoredRegistry)
        restoredCoordinator.unregisterAll()
    }

    @Test
    fun `completed A then pending B leaves no duplicate A result or registration`() = runTest(testDispatcher) {
        val repository = mockk<TravelRecordRepository>()
        coEvery { repository.export(any()) } returns Result.Success(1)
        val identities = ArrayDeque(listOf("A", "B"))
        val vm = newViewModel(repository, identity = { identities.removeFirst() })
        val wiring = wiringFor(vm)

        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        wiring.launch(PickerKind.EXPORT, "A", "name.json")
        val codeA = registry.lastRequestCode
        registry.deliver(codeA, Uri.parse("content://provider/a.json"))
        advanceUntilIdle()
        assertTrue(vm.state.value is TravelTransferState.ExportSucceeded)

        vm.onAction(TravelTransferAction.OnDismissOutcome)
        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        wiring.launch(PickerKind.EXPORT, "B", "name.json")
        val codeB = registry.lastRequestCode

        // Positive control: the duplicate from completed A is really retained while
        // its retirement is queued, and the assertion below detects that document.
        registry.deliver(codeA, Uri.parse("content://provider/a.json"))
        assertEquals(
            listOf(Uri.parse("content://provider/a.json")),
            savedState().pendingDocumentUris(),
        )
        runPosted()

        assertEquals(TravelTransferState.AwaitingExportDocument("B"), vm.state.value)
        coVerify(exactly = 1) { repository.export(any()) }
        assertRetired(TravelPickerCoordinator.registrationKey(PickerKind.EXPORT, "A"))
        assertNoPendingDocuments()

        registry.deliver(codeB, Uri.parse("content://provider/b.json"))
        advanceUntilIdle()
        runPosted()
        assertTrue(vm.state.value is TravelTransferState.ExportSucceeded)
        coVerify(exactly = 2) { repository.export(any()) }
        assertRetired(TravelPickerCoordinator.registrationKey(PickerKind.EXPORT, "B"))
        assertNoPendingDocuments()
        wiring.unregisterAll()
    }

    @Test
    fun `abandoned A then pending B of the same kind performs exactly one operation`() = runTest(testDispatcher) {
        val repository = mockk<TravelRecordRepository>()
        coEvery { repository.export(any()) } returns Result.Success(1)
        val identities = ArrayDeque(listOf("A", "B"))
        val vm = newViewModel(repository, identity = { identities.removeFirst() })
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
        runPosted()
        assertNoPendingDocuments()
        wiring.unregisterAll()
    }

    @Test
    fun `a duplicate callback cannot advance the same request twice`() = runTest(testDispatcher) {
        val repository = mockk<TravelRecordRepository>()
        coEvery { repository.export(any()) } returns Result.Success(1)
        val identities = ArrayDeque(listOf("A"))
        val vm = newViewModel(repository, identity = { identities.removeFirst() })
        val wiring = wiringFor(vm)

        vm.onAction(TravelTransferAction.OnExportRequested)
        vm.onAction(TravelTransferAction.OnExportConfirmed)
        wiring.launch(PickerKind.EXPORT, "A", "name.json")
        val code = registry.lastRequestCode

        registry.deliver(code, Uri.parse("content://provider/a.json"))
        // Immediate duplicate before the posted retirement: never advances again.
        registry.deliver(code, Uri.parse("content://provider/a.json"))
        advanceUntilIdle()
        runPosted()

        coVerify(exactly = 1) { repository.export(any()) }
        assertTrue(vm.state.value is TravelTransferState.ExportSucceeded)
        assertNoPendingDocuments()
        wiring.unregisterAll()
    }

    @Test
    fun `repeated lost results keep saved state and registrations bounded`() = runTest(testDispatcher) {
        val repository = mockk<TravelRecordRepository>()
        coEvery { repository.export(any()) } returns Result.Success(1)
        val saved = SavedStateHandle()
        val identities = ArrayDeque((1..9).map { "id-$it" })
        var vm = newViewModel(repository, saved) { identities.removeFirst() }
        val wiring = wiringFor(vm)
        val launched = mutableListOf<String>()

        repeat(8) {
            vm.onAction(TravelTransferAction.OnExportRequested)
            vm.onAction(TravelTransferAction.OnExportConfirmed)
            val awaiting = (vm.state.value as TravelTransferState.AwaitingExportDocument).identity
            launched += awaiting
            wiring.launch(PickerKind.EXPORT, awaiting, "name.json")

            // Restart abandons the outstanding picker and begins another one.
            vm.onAction(TravelTransferAction.OnStartAgain)
            val next = checkNotNull(vm.state.value.awaitingPicker)
            val keep = vm.abandonedPickers.value.mapTo(mutableSetOf()) { it.identity }
            keep += next.identity
            wiring.retainOnly(keep)
            vm.abandonedPickers.value.forEach { wiring.register(it.kind, it.identity, discard = true) }
            wiring.register(next.kind, next.identity)
            runPosted()

            // Process death/recreation restores only the bounded set.
            vm = newViewModel(repository, saved) { identities.removeFirst() }
        }

        val max = TravelTransferViewModel.MAX_RETAINED_ABANDONED
        assertEquals(max, vm.abandonedPickers.value.size)
        assertEquals(max, saved.get<ArrayList<String>>(TravelTransferViewModel.KEY_ABANDONED).orEmpty().size)
        val retained = vm.abandonedPickers.value.map { it.identity } +
            listOfNotNull(vm.state.value.awaitingPicker?.identity)
        launched.dropLast(max).forEach { evicted ->
            assertFalse("$evicted still registered", wiring.isRegistered(evicted))
            assertRetired(TravelPickerCoordinator.registrationKey(PickerKind.EXPORT, evicted))
        }
        retained.forEach {
            assertTrue("$it should stay registered", wiring.isRegistered(it))
        }
        assertTrue(savedState().registeredKeys().size <= max + 1)
        assertNoPendingDocuments()
        wiring.unregisterAll()
    }

    @Test
    fun `missing picker activity reports launch failure and retires the identity`() {
        registry.failLaunch = true

        assertFalse(coordinator.launch(PickerKind.EXPORT, "a", "name.json"))

        assertEquals(listOf(PickerKind.EXPORT to "a"), launchFailures)
        assertFalse(coordinator.isRegistered("a"))
        assertRetired(TravelPickerCoordinator.registrationKey(PickerKind.EXPORT, "a"))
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
            if (failLaunch) throw ActivityNotFoundException()
            lastRequestCode = requestCode
            lastInput = input
        }

        fun deliver(requestCode: Int, uri: Uri?) {
            val resultCode = if (uri == null) Activity.RESULT_CANCELED else Activity.RESULT_OK
            val intent = Intent().apply { if (uri != null) data = uri }
            dispatchResult(requestCode, resultCode, intent)
        }
    }

    private companion object {
        // Activity 1.13.0 ActivityResultRegistry saved-state keys.
        const val KEY_REGISTERED_KEYS = "KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS"
        const val KEY_LAUNCHED_KEYS = "KEY_COMPONENT_ACTIVITY_LAUNCHED_KEYS"
        const val KEY_PENDING_RESULTS = "KEY_COMPONENT_ACTIVITY_PENDING_RESULT"
    }
}
