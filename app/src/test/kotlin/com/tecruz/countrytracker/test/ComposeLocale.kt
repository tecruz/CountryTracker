package com.tecruz.countrytracker.test

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import org.robolectric.RuntimeEnvironment
import java.util.Locale

/**
 * Runs [content] with resources resolved in [locale], independent of the
 * Robolectric default locale.
 */
@Composable
fun ProvideLocale(locale: Locale, content: @Composable () -> Unit) {
    val application = RuntimeEnvironment.getApplication()
    val configuration = Configuration(application.resources.configuration).apply {
        setLocale(locale)
    }
    val localizedContext = application.createConfigurationContext(configuration)
    CompositionLocalProvider(
        LocalConfiguration provides configuration,
        LocalContext provides localizedContext,
        content = content,
    )
}
