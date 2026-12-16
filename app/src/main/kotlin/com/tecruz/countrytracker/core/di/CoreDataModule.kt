package com.tecruz.countrytracker.core.di

import com.tecruz.countrytracker.core.data.database.CountryDatabase
import com.tecruz.countrytracker.core.data.datasource.SafDocumentStore
import com.tecruz.countrytracker.core.data.datasource.TravelDocumentStore
import com.tecruz.countrytracker.core.data.repository.CatalogReadiness
import com.tecruz.countrytracker.core.data.repository.CountryCatalogReadiness
import com.tecruz.countrytracker.core.data.repository.CountryRepositoryImpl
import com.tecruz.countrytracker.core.data.repository.MapRepositoryImpl
import com.tecruz.countrytracker.core.data.repository.TravelRecordRepositoryImpl
import com.tecruz.countrytracker.core.domain.TravelWriteGate
import com.tecruz.countrytracker.core.domain.repository.CountryRepository
import com.tecruz.countrytracker.core.domain.repository.MapRepository
import com.tecruz.countrytracker.core.util.DispatcherProvider
import com.tecruz.countrytracker.features.traveltransfer.domain.TravelRecordRepository
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.bind
import org.koin.dsl.module

val coreDataModule = module {
    singleOf(::DispatcherProvider)
    singleOf(::TravelWriteGate)
    single { CountryDatabase.build(androidContext()) }
    single { get<CountryDatabase>().countryDao() }
    singleOf(::MapRepositoryImpl) bind MapRepository::class
    single<CatalogReadiness> { CountryCatalogReadiness(get(), get()) }
    single { CountryRepositoryImpl(get(), get()) } bind CountryRepository::class
    single<TravelDocumentStore> { SafDocumentStore(androidContext().contentResolver) }
    single<TravelRecordRepository> {
        TravelRecordRepositoryImpl(get(), get(), get(), get(), get(), get(), get())
    }
}
