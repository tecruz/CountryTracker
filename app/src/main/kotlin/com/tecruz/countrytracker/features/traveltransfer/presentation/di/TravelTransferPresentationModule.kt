package com.tecruz.countrytracker.features.traveltransfer.presentation.di

import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val travelTransferPresentationModule = module {
    // Explicit factory: constructor defaults for the planner and identity
    // generator are resolved by the Kotlin compiler, not requested from Koin.
    viewModel {
        TravelTransferViewModel(
            repository = get(),
            savedStateHandle = get(),
            dispatcherProvider = get(),
        )
    }
}
