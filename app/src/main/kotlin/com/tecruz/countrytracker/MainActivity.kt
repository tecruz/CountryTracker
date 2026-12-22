package com.tecruz.countrytracker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.window.core.layout.WindowSizeClass
import com.tecruz.countrytracker.core.designsystem.CountryTrackerTheme
import com.tecruz.countrytracker.core.navigation.CountryTrackerNavHost
import com.tecruz.countrytracker.core.presentation.MainViewModel
import org.koin.androidx.viewmodel.ext.android.viewModel

/**
 * CompositionLocal to provide WindowSizeClass throughout the app for adaptive layouts.
 */
val LocalWindowSizeClass = staticCompositionLocalOf<WindowSizeClass> {
    error("WindowSizeClass not provided")
}

/**
 * Main Activity with Koin dependency injection.
 * Entry point for the app.
 * Supports edge-to-edge display and adaptive layouts.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModel()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Install splash screen before super.onCreate() as required by the API.
        // The splash stays visible while map path data is loading in the MainViewModel.
        val splashScreen = installSplashScreen()

        // Edge-to-edge with automatic system bar styles: icon contrast follows the
        // system light/dark theme, and the themed root Surface backs the transparent bars.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Keep the splash screen visible until the app has finished initializing.
        splashScreen.setKeepOnScreenCondition { !viewModel.isInitialized.value }

        setContent {
            val windowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
            CountryTrackerTheme {
                CompositionLocalProvider(LocalWindowSizeClass provides windowSizeClass) {
                    Surface(
                        modifier = Modifier
                            .fillMaxSize()
                            // Exposes existing Compose test tags as resource IDs so
                            // UiAutomator-driven macrobenchmarks can wait for a
                            // deterministic screen state (see docs/performance.md).
                            .semantics { testTagsAsResourceId = true },
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        // Reserve the status bar area so the app bars sit below it while the
                        // Surface color provides the system bar backing surface.
                        CountryTrackerNavHost(
                            modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars),
                        )
                    }
                }
            }
        }
    }
}
