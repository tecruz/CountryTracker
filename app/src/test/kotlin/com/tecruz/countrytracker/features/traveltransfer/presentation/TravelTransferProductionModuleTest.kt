package com.tecruz.countrytracker.features.traveltransfer.presentation

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.tecruz.countrytracker.core.di.coreDataModule
import com.tecruz.countrytracker.core.di.corePresentationModule
import com.tecruz.countrytracker.features.countrydetail.domain.di.countryDetailDomainModule
import com.tecruz.countrytracker.features.countrydetail.presentation.di.countryDetailPresentationModule
import com.tecruz.countrytracker.features.countrylist.domain.di.countryListDomainModule
import com.tecruz.countrytracker.features.countrylist.presentation.di.countryListPresentationModule
import com.tecruz.countrytracker.features.traveltransfer.presentation.di.travelTransferPresentationModule
import com.tecruz.countrytracker.test.KoinResetRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.androidx.compose.koinViewModel
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.logger.Level
import org.robolectric.RobolectricTestRunner

/**
 * Resolves the real production graph through a real SavedStateHandle creation
 * context, exactly like CountryListRoot does. This fails if the ViewModel
 * binding requests a constructor dependency that Koin cannot provide.
 */
@RunWith(RobolectricTestRunner::class)
class TravelTransferProductionModuleTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val koinResetRule = KoinResetRule()

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun `the production graph resolves the transfer view model with a saved state context`() {
        startKoin {
            androidLogger(Level.ERROR)
            androidContext(ApplicationProvider.getApplicationContext())
            modules(
                coreDataModule,
                corePresentationModule,
                countryListDomainModule,
                countryListPresentationModule,
                countryDetailDomainModule,
                countryDetailPresentationModule,
                travelTransferPresentationModule,
            )
        }

        var resolved: TravelTransferViewModel? = null
        composeRule.setContent {
            resolved = koinViewModel()
        }
        composeRule.waitForIdle()

        assertNotNull(resolved)
        assertEquals(TravelTransferState.Idle, resolved!!.state.value)
    }
}
