package com.tecruz.countrytracker

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.test.TestText
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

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
            composeTestRule.onAllNodesWithText(TestText.str(R.string.app_name), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Switch to Map tab (Countries is now the default tab)
        composeTestRule.onNodeWithText(TestText.str(R.string.tab_map)).performClick()

        // A real rotation only happens from portrait.
        assertPortraitConfiguration()

        // Verify the world map is displayed in portrait
        composeTestRule.waitUntil(timeoutMillis = 10000) {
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
            composeTestRule.onNodeWithContentDescription(
                TestText.completeWord(),
                substring = true,
            ).assertExists()
        }
    }

    @Test
    fun worldMap_whenCountryMarkedAsVisited_showsCountryCodeInSemantics() {
        // Wait for the app to load
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.app_name), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Countries tab is now the default tab, switch to Map tab to verify it exists
        composeTestRule.onNodeWithText(TestText.str(R.string.tab_map)).performClick()

        // Verify the world map is displayed on the Map tab
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithTag("world_map")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("world_map").assertIsDisplayed()

        // Mark Germany as visited (this will switch to Countries tab internally)
        markCountryAsVisited("Germany", "DE")

        // Switch to Map tab
        composeTestRule.onNodeWithText(TestText.str(R.string.tab_map)).performClick()

        // Wait for map to load
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithTag("world_map")
                .fetchSemanticsNodes().isNotEmpty()
        }

        // The map summary is localized and no longer dumps ISO codes.
        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionContains(
                TestText.pluralSuffix(R.plurals.map_description_visited),
                substring = true,
            )

        // The accessible alternative still exposes the tracked country and
        // its visit state.
        composeTestRule.onNodeWithText(TestText.str(R.string.map_show_country_list)).performScrollTo().performClick()
        composeTestRule.onNodeWithTag("map_country_list").performScrollToNode(hasTestTag("map_country_DE"))
        // The row merges its visible text; the visit state is announced as
        // text rather than a separate content description.
        composeTestRule.onNodeWithTag("map_country_DE")
            .assertTextContains(TestText.str(R.string.content_desc_visited), substring = true)
    }

    @Test
    fun worldMap_multipleCountriesVisited_showsAllCountryCodesInSemantics() {
        // Wait for the app to load
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.app_name), substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Mark France as visited
        markCountryAsVisited("France", "FR")

        // Mark Italy as visited
        markCountryAsVisited("Italy", "IT")

        // Switch to Map tab
        composeTestRule.onNodeWithText(TestText.str(R.string.tab_map)).performClick()

        // Wait for map to load
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithTag("world_map")
                .fetchSemanticsNodes().isNotEmpty()
        }

        // The map summary reflects the global visit set regardless of list filters.
        composeTestRule.onNodeWithTag("world_map")
            .assertContentDescriptionContains(
                TestText.pluralSuffix(R.plurals.map_description_visited),
                substring = true,
            )

        composeTestRule.onNodeWithText(TestText.str(R.string.map_show_country_list)).performScrollTo().performClick()
        listOf("FR", "IT").forEach { code ->
            composeTestRule.onNodeWithTag("map_country_list").performScrollToNode(hasTestTag("map_country_$code"))
            composeTestRule.onNodeWithTag("map_country_$code")
                .assertTextContains(TestText.str(R.string.content_desc_visited), substring = true)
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
     * A forward rotation always waits for a replacement activity: the requested
     * orientation is only a policy, not proof that the configuration changed.
     * The wait may be skipped only when restoring while the actual configuration
     * is already portrait.
     */
    private fun requestOrientationAndAwaitRecreation(requestedOrientation: Int, expectedOrientation: Int) {
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        val latch = CountDownLatch(1)
        val tracker = RotationTracker()
        val readyListener = OneShotViewReadyListener {
            tracker.onWindowReady()
            latch.countDown()
        }
        val lifecycleCallback = ActivityLifecycleCallback { activity, stage ->
            if (activity !is MainActivity) return@ActivityLifecycleCallback
            tracker.onLifecycle(activity, stage)
            if (stage == Stage.RESUMED &&
                activity !== tracker.originalActivity &&
                activity.resources.configuration.orientation == expectedOrientation
            ) {
                Log.i(
                    TAG,
                    "MainActivity resumed in " +
                        "${configurationOrientationName(expectedOrientation)} " +
                        "(${activityIdentity(activity)})",
                )
                tracker.onReplacementResumed(activity)
                readyListener.attachTo(activity.window.decorView)
            }
        }
        monitor.addLifecycleCallback(lifecycleCallback)
        try {
            composeTestRule.activityRule.scenario.onActivity { activity ->
                tracker.onOrientationRequested(activity, requestedOrientation, expectedOrientation)
                activity.requestedOrientation = requestedOrientation
                if (tracker.canSkipRecreation) {
                    latch.countDown()
                }
            }
            if (!latch.await(ROTATION_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                fail(
                    recreationTimeoutMessage(
                        requestedOrientation = requestedOrientation,
                        expectedOrientation = expectedOrientation,
                        diagnostics = tracker.snapshot(),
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
            postOnMainThread { readyListener.detach() }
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

    private fun postOnMainThread(block: () -> Unit) {
        Handler(Looper.getMainLooper()).post { block() }
    }

    private fun recreationTimeoutMessage(
        requestedOrientation: Int,
        expectedOrientation: Int,
        diagnostics: RecreationDiagnostics,
    ): String = "Timed out after ${ROTATION_TIMEOUT_SECONDS}s waiting for MainActivity to be " +
        "recreated in ${configurationOrientationName(expectedOrientation)} " +
        "(requested ${requestedOrientationName(requestedOrientation)}); " +
        "last lifecycle stage: ${diagnostics.lastStage?.name ?: "none"} on " +
        "${diagnostics.lastActivity}; " +
        "original activity: ${diagnostics.originalActivity}; " +
        "replacement activity: ${diagnostics.replacementActivity}; " +
        "configuration: ${diagnostics.configuration}; " +
        "decor attached=${diagnostics.decorAttached}, " +
        "laidOut=${diagnostics.decorLaidOut}, size=${diagnostics.decorSize}"

    /**
     * Immutable diagnostics captured on the main thread, safe to read after a
     * timeout from the instrumentation thread.
     */
    private data class RecreationDiagnostics(
        val lastStage: Stage? = null,
        val lastActivity: String = "none",
        val originalActivity: String = "none",
        val replacementActivity: String = "none",
        val configuration: String = "unavailable",
        val decorAttached: Boolean? = null,
        val decorLaidOut: Boolean? = null,
        val decorSize: String = "unavailable",
    )

    /**
     * Main-thread-confined state for one rotation barrier attempt. Every
     * mutation publishes an immutable [RecreationDiagnostics] snapshot through
     * an [AtomicReference], so timeout reporting never reads UI state from the
     * instrumentation thread.
     */
    private inner class RotationTracker {
        var originalActivity: MainActivity? = null
            private set
        var canSkipRecreation = false
            private set

        private var replacementActivity: MainActivity? = null
        private var lastStage: Stage? = null
        private var lastActivity: MainActivity? = null
        private var decorView: View? = null
        private val published = AtomicReference(RecreationDiagnostics())

        fun onLifecycle(activity: MainActivity, stage: Stage) {
            lastStage = stage
            lastActivity = activity
            if (activity !== originalActivity) {
                replacementActivity = activity
            }
            publish()
        }

        fun onReplacementResumed(activity: MainActivity) {
            decorView = activity.window.decorView
            publish()
        }

        fun onWindowReady() {
            publish()
        }

        fun onOrientationRequested(activity: MainActivity, requestedOrientation: Int, expectedOrientation: Int) {
            originalActivity = activity
            // getRequestedOrientation() is only the policy. A forward rotation
            // must observe the real configuration change, while restoring in
            // an already-portrait configuration needs no recreation.
            canSkipRecreation =
                expectedOrientation == Configuration.ORIENTATION_PORTRAIT &&
                activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
            Log.i(
                TAG,
                "Requesting ${requestedOrientationName(requestedOrientation)} orientation " +
                    "from ${activityIdentity(activity)}",
            )
            publish()
        }

        fun snapshot(): RecreationDiagnostics = published.get()

        private fun publish() {
            val replacement = replacementActivity
            val decor = decorView
            published.set(
                RecreationDiagnostics(
                    lastStage = lastStage,
                    lastActivity = activityIdentity(lastActivity),
                    originalActivity = activityIdentity(originalActivity),
                    replacementActivity = activityIdentity(replacement),
                    configuration = configurationDescription(replacement),
                    decorAttached = decor?.isAttachedToWindow,
                    decorLaidOut = decor?.isLaidOut,
                    decorSize = decor?.let { "${it.width}x${it.height}" } ?: "unavailable",
                ),
            )
        }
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
        composeTestRule.onNodeWithText(TestText.str(R.string.tab_countries)).performClick()

        // Wait for Countries tab to load
        composeTestRule.waitUntil(timeoutMillis = 10000) {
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
            composeTestRule.onAllNodesWithContentDescription(TestText.str(R.string.content_desc_back))
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Check if already visited
        val alreadyVisited = composeTestRule
            .onAllNodesWithText(TestText.str(R.string.mark_as_not_visited), substring = true)
            .fetchSemanticsNodes().isNotEmpty()

        if (!alreadyVisited) {
            // Mark as visited
            composeTestRule.onNodeWithText(TestText.str(R.string.mark_as_visited)).performClick()

            // Wait for date picker dialog and confirm
            composeTestRule.waitUntil(timeoutMillis = 10000) {
                composeTestRule.onAllNodesWithText(TestText.str(R.string.ok))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithText(TestText.str(R.string.ok)).performClick()

            // Wait for status to change
            composeTestRule.waitUntil(timeoutMillis = 10000) {
                composeTestRule.onAllNodesWithText(TestText.str(R.string.mark_as_not_visited), substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
        }

        // Navigate back to list
        composeTestRule.onNodeWithContentDescription(TestText.str(R.string.content_desc_back)).performClick()

        // Wait for list screen
        composeTestRule.waitUntil(timeoutMillis = 10000) {
            composeTestRule.onAllNodesWithText(TestText.str(R.string.app_name))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }
}
