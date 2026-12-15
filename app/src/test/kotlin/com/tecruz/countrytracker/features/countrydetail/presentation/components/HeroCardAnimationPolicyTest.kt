package com.tecruz.countrytracker.features.countrydetail.presentation.components

import android.content.ContentResolver
import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner

/**
 * JVM coverage for the deterministic HeroCard animation policy and the
 * production pulse-alpha composable, driven by the Compose test clock.
 */
@RunWith(RobolectricTestRunner::class)
class HeroCardAnimationPolicyTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val contentResolver: ContentResolver
        get() = ApplicationProvider.getApplicationContext<Context>().contentResolver

    @After
    fun tearDown() {
        Settings.Global.putString(
            contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            null,
        )
        try {
            stopKoin()
        } catch (_: IllegalStateException) {
            // Robolectric may have started Koin from the application.
        }
    }

    @Test
    fun zeroScaleDisablesAnimation() {
        Settings.Global.putFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)

        assertTrue(!heroCardAnimationsEnabled(contentResolver))
    }

    @Test
    fun fullScaleEnablesAnimation() {
        Settings.Global.putFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

        assertTrue(heroCardAnimationsEnabled(contentResolver))
    }

    @Test
    fun fractionalScaleEnablesAnimation() {
        Settings.Global.putFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0.5f)

        assertTrue(heroCardAnimationsEnabled(contentResolver))
    }

    @Test
    fun missingSettingFallsBackToEnabled() {
        Settings.Global.putString(
            contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            null,
        )

        // Prove the resolver really takes the SettingNotFoundException path.
        assertThrows(Settings.SettingNotFoundException::class.java) {
            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE)
        }

        assertTrue(heroCardAnimationsEnabled(contentResolver))
    }

    @Test
    fun disabledPulseAlphaRemainsStatic() {
        composeTestRule.mainClock.autoAdvance = false
        val samples = mutableListOf<Float>()
        composeTestRule.setContent {
            val alpha = rememberHeroCardPulseAlpha(animationsEnabled = false)
            SideEffect { samples += alpha }
        }

        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(500)
        composeTestRule.mainClock.advanceTimeBy(1_500)
        composeTestRule.mainClock.advanceTimeBy(2_000)

        assertTrue("expected at least one sample", samples.isNotEmpty())
        assertTrue("disabled alpha must stay 0.25: $samples", samples.all { it == 0.25f })
    }

    @Test
    fun enabledPulseAlphaAnimatesWithinBounds() {
        composeTestRule.mainClock.autoAdvance = false
        val samples = mutableListOf<Float>()
        composeTestRule.setContent {
            val alpha = rememberHeroCardPulseAlpha(animationsEnabled = true)
            SideEffect { samples += alpha }
        }

        composeTestRule.mainClock.advanceTimeByFrame()
        repeat(10) { composeTestRule.mainClock.advanceTimeByFrame() }
        composeTestRule.mainClock.advanceTimeBy(500)
        composeTestRule.mainClock.advanceTimeBy(1_000)
        composeTestRule.mainClock.advanceTimeBy(2_000)

        assertTrue("enabled alpha should change between samples: $samples", samples.distinct().size > 1)
        assertTrue(
            "enabled alpha must stay within 0.2..0.3: $samples",
            samples.all { it >= 0.2f - TOLERANCE && it <= 0.3f + TOLERANCE },
        )
    }

    @Test
    fun pulseAlphaAnimatesEvenWhenSystemAnimatorScaleIsZero() {
        Settings.Global.putFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        composeTestRule.mainClock.autoAdvance = false
        val samples = mutableListOf<Float>()
        composeTestRule.setContent {
            val alpha = rememberHeroCardPulseAlpha(animationsEnabled = true)
            SideEffect { samples += alpha }
        }

        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(1_000)

        assertTrue("JVM animation must not depend on the device setting: $samples", samples.distinct().size > 1)
    }

    private companion object {
        const val TOLERANCE = 1e-4f
    }
}
