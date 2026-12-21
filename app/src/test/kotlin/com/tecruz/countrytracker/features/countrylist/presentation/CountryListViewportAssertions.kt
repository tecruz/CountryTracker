package com.tecruz.countrytracker.features.countrylist.presentation

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** A country at the top edge of the results viewport and its lazy offset. */
internal data class VisibleAnchor(val code: String, val offset: Float)

/** Scrolls the results viewport by [pixels] without looking for a particular node. */
internal fun ComposeContentTestRule.scrollBy(tag: String, pixels: Float) {
    onNodeWithTag(tag)
        .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, pixels) }
    waitForIdle()
}

/**
 * The first country intersecting the viewport and its lazy offset: positive
 * when the row starts above the viewport, negative when a header occupies
 * the top. This distinguishes "the country is merely visible" from "the
 * country is the anchor at the expected position".
 */
internal fun ComposeContentTestRule.firstVisibleCountry(tag: String): VisibleAnchor? {
    val viewport = onNodeWithTag(tag).fetchSemanticsNode()
    val viewportCoordinates = viewport.layoutInfo.coordinates
    val width = viewport.size.width.toFloat()
    val height = viewport.size.height.toFloat()
    val nodes = onAllNodes(
        SemanticsMatcher("is a country row") { node ->
            runCatching { node.config[SemanticsProperties.TestTag] }.getOrNull()
                ?.startsWith("country_item_") == true
        },
        useUnmergedTree = true,
    ).fetchSemanticsNodes()
    val candidates = nodes.mapNotNull { node ->
        val code = runCatching { node.config[SemanticsProperties.TestTag] }.getOrNull()
            ?.removePrefix("country_item_") ?: return@mapNotNull null
        // Unclipped bounds relative to the list viewport: a partially
        // scrolled row keeps its real (negative) top instead of being
        // clamped to the viewport edge.
        val bounds = viewportCoordinates.localBoundingBoxOf(
            node.layoutInfo.coordinates,
            clipBounds = false,
        )
        // Prefetched rows outside the viewport are composed but not visible;
        // they must not be mistaken for the anchor.
        val intersects = bounds.bottom > 0f &&
            bounds.top < height &&
            bounds.right > 0f &&
            bounds.left < width
        if (!intersects) return@mapNotNull null
        Triple(code, bounds.top, bounds.left)
    }
    if (candidates.isEmpty()) return null
    val above = candidates.filter { it.second <= 0.5f }
    val chosen = if (above.isNotEmpty()) {
        val lowestLine = above.maxOf { it.second }
        above.filter { it.second == lowestLine }.minBy { it.third }
    } else {
        val firstLine = candidates.minOf { it.second }
        candidates.filter { it.second == firstLine }.minBy { it.third }
    }
    return VisibleAnchor(chosen.first, -chosen.second)
}

internal fun ComposeContentTestRule.assertAnchorRestored(tag: String, before: VisibleAnchor) {
    val after = firstVisibleCountry(tag)
    assertTrue("no visible country after restoration", after != null)
    assertEquals(before.code, after!!.code)
    // A country anchor is country-relative: switching layouts moves its
    // item index but must preserve the pixel offset within that row.
    assertEquals(before.offset, after.offset, 1f)
}
