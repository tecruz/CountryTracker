package com.tecruz.countrytracker

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Test for verifying that countries are correctly colored on the world map
 * when marked as visited.
 *
 * The WorldMapCanvas uses semantic contentDescription to expose which countries
 * are currently marked as visited, enabling verification of map coloring state.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class WorldMapColoringTest {

    @get:Rule(order = 1)
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    private companion object {
        const val TAG = "WorldMapColoringTest"
        const val ROTATION_TIMEOUT_SECONDS = 15L
    }

    fun setup() {
    }

    @Test
    fun worldMap_inLandscapeOrientation_isDisplayed() {
        // Wait for the app to load
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText("Country Tracker", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Switch to Map tab (Countries is now the default tab)
        composeTestRule.onNodeWithText("Map").performClick()

        // A real rotation only happens from portrait.
        assertPortraitConfiguration()

        // Verify the world map is displayed in portrait
        composeTestRule.waitUntil(timeoutMillis = 3000) {
            composeTestRule.onAllNodesWithTag("world_map")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("world_map").assertIsDisplayed()

        // Rotate for real. Compose is only queried again once the replacement
        // landscape activity is resumed and its window has been laid out.
        rotateToLandscapeAndRun {
            // Wait for the map to be restored automatically; the Map tab is not
            // clicked again after rotation.
            composeTestRule.waitUntil(timeoutMillis = 5000) {
                composeTestRule.onAllNodesWithTag("world_map")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithTag("world_map").assertIsDisplayed()

            // Verify statistics are also accessible (may need to scroll)
            composeTestRule.onNodeWithContentDescription("complete", substring = true).assertExists()
        }
    }

    @Test
    fun worldMap_whenCountryMarkedAsVisited_showsCountryCodeInSemantics() {
        // Wait for the app to load
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText("Country Tracker", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Countries tab is now the default tab, switch to Map tab to verify it exists
        composeTestRule.onNodeWithText("Map").performClick()

        // Verify the world map is displayed on the Map tab
        composeTestRule.waitUntil(timeoutMillis = 3000) {
            composeTestRule.onAllNodesWithTag("world_map")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("world_map").assertIsDisplayed()

        // Mark Germany as visited (this will switch to Countries tab internally)
        markCountryAsVisited("Germany", "DE")

        // Switch to Map tab
        composeTestRule.onNodeWithText("Map").performClick()

        // Wait for map to load
        composeTestRule.waitUntil(timeoutMillis = 3000) {
            composeTestRule.onAllNodesWithTag("world_map")
                .fetchSemanticsNodes().isNotEmpty()
        }

        // The map summary is localized and no longer dumps ISO codes.
        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionContains("visited countr", substring = true)

        // The accessible alternative still exposes the tracked country and
        // its visit state.
        composeTestRule.onNodeWithText("Show country list").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("map_country_list").performScrollToNode(hasTestTag("map_country_DE"))
        // The row merges its visible text; the visit state is announced as
        // text rather than a separate content description.
        composeTestRule.onNodeWithTag("map_country_DE")
            .assertTextContains("Visited", substring = true)
    }

    @Test
    fun worldMap_multipleCountriesVisited_showsAllCountryCodesInSemantics() {
        // Wait for the app to load
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText("Country Tracker", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Mark France as visited
        markCountryAsVisited("France", "FR")

        // Mark Italy as visited
        markCountryAsVisited("Italy", "IT")

        // Switch to Map tab
        composeTestRule.onNodeWithText("Map").performClick()

        // Wait for map to load
        composeTestRule.waitUntil(timeoutMillis = 3000) {
            composeTestRule.onAllNodesWithTag("world_map")
                .fetchSemanticsNodes().isNotEmpty()
        }

        // The map summary reflects the global visit set regardless of list filters.
        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionContains("visited countr", substring = true)

        composeTestRule.onNodeWithText("Show country list").performScrollTo().performClick()
        listOf("FR", "IT").forEach { code ->
            composeTestRule.onNodeWithTag("map_country_list").performScrollToNode(hasTestTag("map_country_$code"))
            composeTestRule.onNodeWithTag("map_country_$code")
                .assertTextContains("Visited", substring = true)
        }
    }

    /**
     * Runs [block] against a real landscape recreation of [MainActivity].
     *
     * The original requested orientation is restored afterwards through the
     * same lifecycle-aware barrier. A restoration failure is suppressed when
     * [block] already failed so that it cannot hide the primary test failure.
     */
    private fun rotateToLandscapeAndRun(block: () -> Unit) {
        var originalRequestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        composeTestRule.activityRule.scenario.onActivity { activity ->
            originalRequestedOrientation = activity.requestedOrientation
        }

        var primaryFailure: Throwable? = null
        try {
            requestOrientationAndAwaitRecreation(
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
                expectedOrientation = Configuration.ORIENTATION_LANDSCAPE,
            )
            block()
        } catch (failure: Throwable) {
            primaryFailure = failure
        } finally {
            try {
                requestOrientationAndAwaitRecreation(
                    requestedOrientation = originalRequestedOrientation,
                    expectedOrientation = Configuration.ORIENTATION_PORTRAIT,
                )
            } catch (restoreFailure: Throwable) {
                val primary = primaryFailure
                if (primary == null) {
                    primaryFailure = restoreFailure
                } else {
                    primary.addSuppressed(restoreFailure)
                }
            }
        }
        primaryFailure?.let { throw it }
    }

    /**
     * Requests [requestedOrientation] on the current [MainActivity] and blocks
     * until a replacement instance is RESUMED in [expectedOrientation] with its
     * decor view laid out.
     *
     * No Compose API may be called between requesting the orientation and this
     * method returning. Compose UI Test 1.13.0 synchronizes frames through a
     * captured root view; when rotation recreates the activity in between, the
     * callback can be stranded on the detached view and wait forever (issue
     * #176). Android lifecycle and view callbacks avoid that synchronization
     * entirely.
     *
     * When the activity is already in [expectedOrientation] the request is
     * still applied, but no recreation is awaited.
     */
    private fun requestOrientationAndAwaitRecreation(requestedOrientation: Int, expectedOrientation: Int) {
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        val latch = CountDownLatch(1)
        var originalActivity: MainActivity? = null
        var replacementActivity: MainActivity? = null
        var lastStage: Stage? = null
        var lastActivity: MainActivity? = null
        val readyListener = OneShotViewReadyListener { latch.countDown() }
        val lifecycleCallback = ActivityLifecycleCallback { activity, stage ->
            if (activity !is MainActivity) return@ActivityLifecycleCallback
            lastStage = stage
            lastActivity = activity
            if (activity !== originalActivity) {
                replacementActivity = activity
                if (stage == Stage.RESUMED &&
                    activity.resources.configuration.orientation == expectedOrientation
                ) {
                    Log.i(
                        TAG,
                        "MainActivity resumed in " +
                            "${configurationOrientationName(expectedOrientation)} " +
                            "(${activityIdentity(activity)})",
                    )
                    readyListener.attachTo(activity.window.decorView)
                }
            }
        }
        monitor.addLifecycleCallback(lifecycleCallback)
        try {
            composeTestRule.activityRule.scenario.onActivity { activity ->
                originalActivity = activity
                val needsRecreation =
                    activity.resources.configuration.orientation != expectedOrientation &&
                        activity.requestedOrientation != requestedOrientation
                Log.i(
                    TAG,
                    "Requesting ${requestedOrientationName(requestedOrientation)} orientation " +
                        "from ${activityIdentity(activity)}",
                )
                activity.requestedOrientation = requestedOrientation
                if (!needsRecreation) {
                    latch.countDown()
                }
            }
            if (!latch.await(ROTATION_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                fail(
                    recreationTimeoutMessage(
                        requestedOrientation = requestedOrientation,
                        expectedOrientation = expectedOrientation,
                        lastStage = lastStage,
                        lastActivity = lastActivity,
                        originalActivity = originalActivity,
                        replacementActivity = replacementActivity,
                    ),
                )
            }
            Log.i(
                TAG,
                "MainActivity window ready in " +
                    configurationOrientationName(expectedOrientation),
            )
        } finally {
            monitor.removeLifecycleCallback(lifecycleCallback)
            runOnMainThread { readyListener.detach() }
        }
    }

    private fun assertPortraitConfiguration() {
        val orientation = composeTestRule.activity.resources.configuration.orientation
        assertEquals(
            "The rotation test must start in portrait so that landscape is a real configuration change",
            Configuration.ORIENTATION_PORTRAIT,
            orientation,
        )
    }

    private fun runOnMainThread(block: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { block() }
    }

    private fun recreationTimeoutMessage(
        requestedOrientation: Int,
        expectedOrientation: Int,
        lastStage: Stage?,
        lastActivity: MainActivity?,
        originalActivity: MainActivity?,
        replacementActivity: MainActivity?,
    ): String {
        val decorView = replacementActivity?.window?.decorView
        return "Timed out after ${ROTATION_TIMEOUT_SECONDS}s waiting for MainActivity to be " +
            "recreated in ${configurationOrientationName(expectedOrientation)} " +
            "(requested ${requestedOrientationName(requestedOrientation)}); " +
            "last lifecycle stage: ${lastStage?.name ?: "none"} on " +
            "${activityIdentity(lastActivity)}; " +
            "original activity: ${activityIdentity(originalActivity)}; " +
            "replacement activity: ${activityIdentity(replacementActivity)}; " +
            "configuration: ${configurationDescription(replacementActivity)}; " +
            "decor attached=${decorView?.isAttachedToWindow}, " +
            "laidOut=${decorView?.isLaidOut}, size=${decorView?.width}x${decorView?.height}"
    }

    private fun activityIdentity(activity: MainActivity?): String = activity?.let {
        "${it.javaClass.simpleName}@${Integer.toHexString(System.identityHashCode(it))}"
    } ?: "none"

    private fun configurationDescription(activity: MainActivity?): String {
        val configuration = activity?.resources?.configuration ?: return "unavailable"
        return "orientation=${configurationOrientationName(configuration.orientation)}, " +
            "screen=${configuration.screenWidthDp}x${configuration.screenHeightDp}dp"
    }

    private fun configurationOrientationName(orientation: Int): String = when (orientation) {
        Configuration.ORIENTATION_PORTRAIT -> "portrait"
        Configuration.ORIENTATION_LANDSCAPE -> "landscape"
        else -> "undefined"
    }

    private fun requestedOrientationName(requestedOrientation: Int): String = when (requestedOrientation) {
        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED -> "unspecified"
        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT -> "portrait"
        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE -> "landscape"
        ActivityInfo.SCREEN_ORIENTATION_SENSOR -> "sensor"
        else -> "requested($requestedOrientation)"
    }

    /**
     * One-shot first layout/pre-draw signal for a replacement activity's decor
     * view. All methods must be called on the main thread.
     */
    private class OneShotViewReadyListener(private val onReady: () -> Unit) {
        private var view: View? = null
        private var completed = false

        private val preDrawListener = ViewTreeObserver.OnPreDrawListener {
            signalReady()
            true
        }

        private val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            signalReady()
        }

        fun attachTo(target: View) {
            if (completed || view != null) return
            view = target
            target.viewTreeObserver.addOnPreDrawListener(preDrawListener)
            target.addOnLayoutChangeListener(layoutListener)
            // A RESUMED callback can arrive after the first traversal; accept an
            // already completed layout instead of waiting for another frame.
            target.post {
                if (view === target && target.isLaidOut) signalReady()
            }
        }

        fun detach() {
            val target = view ?: return
            target.viewTreeObserver.removeOnPreDrawListener(preDrawListener)
            target.removeOnLayoutChangeListener(layoutListener)
            view = null
        }

        private fun signalReady() {
            val target = view ?: return
            completed = true
            target.viewTreeObserver.removeOnPreDrawListener(preDrawListener)
            target.removeOnLayoutChangeListener(layoutListener)
            view = null
            onReady()
        }
    }

    /**
     * Helper function to mark a country as visited.
     */
    private fun markCountryAsVisited(countryName: String, countryCode: String) {
        // Switch to Countries tab
        composeTestRule.onNodeWithText("Countries").performClick()

        // Wait for Countries tab to load
        composeTestRule.waitUntil(timeoutMillis = 3000) {
            composeTestRule.onAllNodes(hasSetTextAction())
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Clear existing search text and enter new search
        composeTestRule.onNode(hasSetTextAction())
            .performTextReplacement(countryName)

        composeTestRule.waitForIdle()

        // Wait for search results
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithTag("country_item_$countryCode")
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Click on the country
        composeTestRule.onNodeWithTag("country_item_$countryCode").performClick()

        // Wait for detail screen
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithContentDescription("Navigate back")
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Check if already visited
        val alreadyVisited = composeTestRule
            .onAllNodesWithText("Mark as not visited", substring = true)
            .fetchSemanticsNodes().isNotEmpty()

        if (!alreadyVisited) {
            // Mark as visited
            composeTestRule.onNodeWithText("Mark as Visited").performClick()

            // Wait for date picker dialog and confirm
            composeTestRule.waitUntil(timeoutMillis = 3000) {
                composeTestRule.onAllNodesWithText("OK")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithText("OK").performClick()

            // Wait for status to change
            composeTestRule.waitUntil(timeoutMillis = 3000) {
                composeTestRule.onAllNodesWithText("Mark as not visited", substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
        }

        // Navigate back to list
        composeTestRule.onNodeWithContentDescription("Navigate back").performClick()

        // Wait for list screen
        composeTestRule.waitUntil(timeoutMillis = 3000) {
            composeTestRule.onAllNodesWithText("Country Tracker")
                .fetchSemanticsNodes().isNotEmpty()
        }
    }
}
