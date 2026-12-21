package com.tecruz.countrytracker.features.countrylist.presentation

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.computeWindowSizeClass
import com.tecruz.countrytracker.LocalWindowSizeClass
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.presentation.UiText
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferAction
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferEvent
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferState
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferViewModel
import com.tecruz.countrytracker.test.KoinResetRule
import com.tecruz.countrytracker.test.ProvideLocale
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class CountryListRootEventTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule
    val koinResetRule = KoinResetRule()

    private val state = MutableStateFlow(CountryListState(isLoading = false))
    private val mapState = MutableStateFlow(WorldMapState(status = DataReadStatus.Ready))
    private val events = MutableSharedFlow<CountryListEvent>(extraBufferCapacity = 4)
    private val fakeViewModel = mockk<CountryListViewModel>(relaxed = true)
    private val transferState = MutableStateFlow<TravelTransferState>(TravelTransferState.Idle)
    private val transferEvents = MutableSharedFlow<TravelTransferEvent>(extraBufferCapacity = 4)
    private val fakeTransferViewModel = mockk<TravelTransferViewModel>(relaxed = true)
    private val testModule = module {
        viewModel { fakeViewModel }
        viewModel { fakeTransferViewModel }
    }
    private val compactWindow = WindowSizeClass.BREAKPOINTS_V1.computeWindowSizeClass(
        widthDp = 375f,
        heightDp = 667f,
    )
    private val viewModelOwner = object : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }

    @Before
    fun setUp() {
        every { fakeViewModel.state } returns state
        every { fakeViewModel.mapState } returns mapState
        every { fakeViewModel.events } returns events
        every { fakeTransferViewModel.state } returns transferState
        every { fakeTransferViewModel.abandonedPickers } returns MutableStateFlow(emptyList())
        every { fakeTransferViewModel.events } returns transferEvents
        every { fakeTransferViewModel.onAction(any()) } returns Unit
        startKoin { modules(testModule) }
    }

    @After
    fun tearDown() {
        viewModelOwner.viewModelStore.clear()
        try {
            stopKoin()
        } catch (_: IllegalStateException) {
            // The application may not have started Koin in this test.
        }
    }

    @Test
    fun `a state error is resolved into the snackbar`() {
        state.value = CountryListState(
            isLoading = false,
            error = UiText.StringResource(R.string.notes_character_count, arrayOf(1, 4)),
        )

        showRoot()

        composeTestRule.onNodeWithText("1 / 4").assertExists()
    }

    @Test
    fun `catalog failure is announced once by the persistent notice`() {
        state.value = CountryListState(
            isLoading = false,
            catalogStatus = DataReadStatus.Unavailable,
            countriesStatus = DataReadStatus.Unavailable,
            statisticsStatus = DataReadStatus.Unavailable,
            visitedCodesStatus = DataReadStatus.Unavailable,
            regionsStatus = DataReadStatus.Unavailable,
            error = UiText.StringResource(R.string.error_load_catalog),
        )

        showRoot()

        composeTestRule.onAllNodesWithText("Could not load the country list. Please try again.")
            .assertCountEquals(1)
    }

    @Test
    fun `a map error is resolved into the snackbar`() {
        mapState.value = WorldMapState(
            status = DataReadStatus.Unavailable,
            error = UiText.DynamicString("map failed"),
        )

        showRoot()

        composeTestRule.onNodeWithText("map failed").assertExists()
    }

    @Test
    fun `snackbar events resolve text and ignore an empty message`() {
        showRoot()

        events.tryEmit(CountryListEvent.ShowSnackbar(UiText.DynamicString("")))
        composeTestRule.waitForIdle()
        events.tryEmit(CountryListEvent.ShowSnackbar(UiText.StringResource(R.string.error_load_map)))
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Could not load the world map").assertExists()
    }

    @Test
    fun `transfer menu is disabled when the catalog is unavailable`() {
        state.value = CountryListState(
            isLoading = false,
            catalogStatus = DataReadStatus.Unavailable,
            countriesStatus = DataReadStatus.Unavailable,
        )

        showRoot()

        composeTestRule.onNodeWithContentDescription("More options").performClick()
        composeTestRule.onNodeWithText("Export travel records").assertIsNotEnabled()
        composeTestRule.onNodeWithText("Import travel records").assertIsNotEnabled()
    }

    @Test
    fun `transfer menu is disabled while a transfer is active`() {
        transferState.value = TravelTransferState.ExportWarning

        showRoot()

        composeTestRule.onNodeWithContentDescription("More options").performClick()
        composeTestRule.onNodeWithText("Export travel records").assertIsNotEnabled()
    }

    @Test
    fun `canonical readiness changes are propagated to the transfer workflow`() {
        state.value = CountryListState(
            isLoading = false,
            catalogStatus = DataReadStatus.Ready,
            countriesStatus = DataReadStatus.Ready,
        )

        showRoot()
        verify(exactly = 1) {
            fakeTransferViewModel.onAction(TravelTransferAction.OnCanonicalReadinessChanged(true))
        }

        state.value = state.value.copy(catalogStatus = DataReadStatus.Unavailable)
        composeTestRule.waitForIdle()

        verify(exactly = 1) {
            fakeTransferViewModel.onAction(TravelTransferAction.OnCanonicalReadinessChanged(false))
        }
    }

    @Test
    fun `privacy policy launch failure is reported and the link can be copied`() {
        showRoot(noBrowser = true)

        composeTestRule.onNodeWithContentDescription("More options").performClick()
        composeTestRule.onNodeWithText("Privacy policy").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("No app can open the privacy policy").assertExists()
        seedClipboard()
        composeTestRule.onNodeWithText("Copy link").performClick()
        composeTestRule.waitForIdle()

        assertApprovedPrivacyPolicyClipboard()
    }

    @Test
    fun `security blocked privacy policy launch reports failure and copies approved link`() {
        showRoot(onLaunch = { throw SecurityException("blocked by policy") })

        composeTestRule.onNodeWithContentDescription("More options").performClick()
        composeTestRule.onNodeWithText("Privacy policy").performClick()
        composeTestRule.waitForIdle()

        // The exception is handled inside the composition: the snackbar appears
        // and the rest of the screen remains usable.
        composeTestRule.onNodeWithText("No app can open the privacy policy").assertExists()
        composeTestRule.onNodeWithContentDescription("More options").assertExists()
        seedClipboard()
        composeTestRule.onNodeWithText("Copy link").performClick()
        composeTestRule.waitForIdle()

        assertApprovedPrivacyPolicyClipboard()
    }

    @Test
    fun `privacy policy opens exactly the approved URL`() {
        var launched: Intent? = null
        showRoot(onLaunch = { launched = it })

        composeTestRule.onNodeWithContentDescription("More options").performClick()
        composeTestRule.onNodeWithText("Privacy policy").performClick()
        composeTestRule.waitForIdle()

        assertEquals(Intent.ACTION_VIEW, launched?.action)
        assertEquals(
            "https://tecruz.github.io/CountryTracker/privacy-policy.html",
            launched?.data.toString(),
        )
    }

    @Test
    @Config(qualifiers = "pt-rPT")
    fun `Portuguese privacy policy fallback copies the approved link`() {
        showRoot(noBrowser = true, locale = Locale.forLanguageTag("pt-PT"))

        composeTestRule.onNodeWithContentDescription("Mais opções").performClick()
        composeTestRule.onNodeWithText("Política de privacidade").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Nenhuma aplicação pode abrir a política de privacidade").assertExists()
        seedClipboard()
        composeTestRule.onNodeWithText("Copiar ligação").performClick()
        composeTestRule.waitForIdle()

        assertApprovedPrivacyPolicyClipboard()
    }

    private fun seedClipboard() {
        val clipboard = ApplicationProvider.getApplicationContext<Context>()
            .getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("seed", "stale clipboard value"))
    }

    private fun assertApprovedPrivacyPolicyClipboard() {
        val clipboard = ApplicationProvider.getApplicationContext<Context>()
            .getSystemService(ClipboardManager::class.java)
        assertEquals(
            "https://tecruz.github.io/CountryTracker/privacy-policy.html",
            clipboard?.primaryClip?.getItemAt(0)?.text?.toString(),
        )
    }

    private fun showRoot(noBrowser: Boolean = false, onLaunch: ((Intent) -> Unit)? = null, locale: Locale? = null) {
        composeTestRule.setContent {
            val content: @Composable () -> Unit = {
                val baseContext = LocalContext.current
                val context = remember(baseContext, noBrowser, onLaunch) {
                    when {
                        noBrowser -> object : ContextWrapper(baseContext) {
                            override fun startActivity(intent: Intent) {
                                if (intent.action == Intent.ACTION_VIEW) throw ActivityNotFoundException()
                                super.startActivity(intent)
                            }
                        }
                        onLaunch != null -> object : ContextWrapper(baseContext) {
                            override fun startActivity(intent: Intent) {
                                onLaunch(intent)
                            }
                        }
                        else -> baseContext
                    }
                }
                CountryTrackerTheme {
                    CompositionLocalProvider(
                        LocalContext provides context,
                        LocalWindowSizeClass provides compactWindow,
                        LocalViewModelStoreOwner provides viewModelOwner,
                    ) {
                        CountryListRoot(
                            onCountryClick = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            if (locale == null) content() else ProvideLocale(locale, content)
        }
        composeTestRule.waitForIdle()
    }
}
