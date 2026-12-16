package com.tecruz.countrytracker.test

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.features.countrylist.domain.model.CountryListItem
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelRecordRepository
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferHost
import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferViewModel

/**
 * Debug-only host used by instrumented transfer tests.
 *
 * It is declared in the target debug manifest (not the instrumentation APK), and
 * it installs the composition from [onCreate], so an activity recreation really
 * rebuilds the screen around the retained ViewModel.
 */
class TransferHostTestActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dependencies = TransferHostTestDependencies
        val repository = checkNotNull(dependencies.repository) {
            "TransferHostTestDependencies must be configured before launch"
        }
        val factory = viewModelFactory {
            initializer {
                TravelTransferViewModel(
                    repository = repository,
                    savedStateHandle = createSavedStateHandle(),
                    newIdentity = dependencies.newIdentity,
                )
            }
        }
        setContent {
            CountryTrackerTheme {
                val viewModel: TravelTransferViewModel = viewModel(factory = factory)
                val state by viewModel.state.collectAsStateWithLifecycle()
                val abandonedPickers by viewModel.abandonedPickers.collectAsStateWithLifecycle()
                TravelTransferHost(
                    state = state,
                    events = viewModel.events,
                    onAction = viewModel::onAction,
                    allCountries = dependencies.countries,
                    abandonedPickers = abandonedPickers,
                )
            }
        }
    }
}

/** Configured by the instrumentation process before the host activity is launched. */
object TransferHostTestDependencies {
    var repository: TravelRecordRepository? = null
    var countries: List<CountryListItem> = emptyList()
    var newIdentity: () -> String = { "test-identity" }

    fun reset() {
        repository = null
        countries = emptyList()
        newIdentity = { "test-identity" }
    }
}
