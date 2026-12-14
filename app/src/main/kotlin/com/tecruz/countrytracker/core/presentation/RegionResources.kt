package com.tecruz.countrytracker.core.presentation

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.core.domain.model.Region

/** Resource for a region's localized display label. */
@get:StringRes
val Region.labelRes: Int
    get() = when (this) {
        Region.ALL -> R.string.region_all
        Region.AFRICA -> R.string.region_africa
        Region.ASIA -> R.string.region_asia
        Region.EUROPE -> R.string.region_europe
        Region.NORTH_AMERICA -> R.string.region_north_america
        Region.SOUTH_AMERICA -> R.string.region_south_america
        Region.OCEANIA -> R.string.region_oceania
    }

/** Resolves a region label in the active composition locale. */
@Composable
fun Region.label(): String = stringResource(labelRes)
