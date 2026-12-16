package com.tecruz.countrytracker.features.traveltransfer.presentation.di

import com.tecruz.countrytracker.features.traveltransfer.presentation.TravelTransferViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val travelTransferPresentationModule = module {
    viewModelOf(::TravelTransferViewModel)
}
