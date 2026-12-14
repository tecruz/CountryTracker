package com.tecruz.countrytracker.core.designsystem

import android.content.res.Configuration
import android.os.Build
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.core.view.WindowCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tecruz.countrytracker.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented coverage for [CountryTrackerTheme].
 *
 * Exercises the dynamic, dark and light colour-scheme branches.
 */
@RunWith(AndroidJUnit4::class)
class ThemeInstrumentedTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun lightStaticTheme_rendersContent() {
        composeTestRule.setContent {
            CountryTrackerTheme(darkTheme = false, dynamicColor = false) {
                Text("Light content")
            }
        }

        composeTestRule.onNodeWithText("Light content").assertIsDisplayed()
    }

    @Test
    fun darkStaticTheme_rendersContent() {
        composeTestRule.setContent {
            CountryTrackerTheme(darkTheme = true, dynamicColor = false) {
                Text("Dark content")
            }
        }

        composeTestRule.onNodeWithText("Dark content").assertIsDisplayed()
    }

    @Test
    fun dynamicTheme_rendersContent() {
        composeTestRule.setContent {
            CountryTrackerTheme(dynamicColor = true) {
                Text("Dynamic content")
            }
        }

        composeTestRule.onNodeWithText("Dynamic content").assertIsDisplayed()
    }

    /**
     * A color-scheme rendering test cannot establish system bar contrast, so this
     * hosts the real activity and checks the window's icon appearance instead.
     */
    @Test
    fun mainActivity_systemBarIconAppearanceMatchesTheme() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val isDarkTheme = (
                    activity.resources.configuration.uiMode and
                        Configuration.UI_MODE_NIGHT_MASK
                    ) == Configuration.UI_MODE_NIGHT_YES
                val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)

                assertEquals(!isDarkTheme, controller.isAppearanceLightStatusBars)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    assertEquals(!isDarkTheme, controller.isAppearanceLightNavigationBars)
                }
            }
        }
    }
}
