package com.tecruz.countrytracker.test

import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.text.AnnotatedString

/**
 * Shared helpers for E2E tests that filter the country list through the real
 * search field in MainActivity.
 *
 * The search query is debounced (300 ms) by CountryListViewModel, so a row can
 * legitimately take a moment to appear. On API 37 the typed query has
 * occasionally not reached the search state at all, leaving the list
 * unfiltered. [searchListAndAwaitCountryItem] verifies that the field actually
 * holds the query, retries the input once when the expected row does not show
 * up, and still enforces the full acceptance timeout before failing with a
 * semantics-tree dump.
 */
private const val TAG = "ListSearchWait"

/**
 * Triage wait: comfortably covers the 300 ms debounce plus IME and
 * recomposition on a slow emulator, while staying short enough that a retry is
 * cheap. This is not the acceptance bound.
 */
private const val RETRY_WAIT_MS = 3_000L

/** Acceptance wait: the timeout the E2E tests used before the hardening. */
private const val FINAL_WAIT_MS = 10_000L

/**
 * Types [query] into the list search field and waits for `country_item_<countryCode>`.
 *
 * If the field text or the expected row is missing after [RETRY_WAIT_MS], the
 * query is cleared and entered once more. The final wait keeps the original
 * 10 s acceptance timeout and fails (with a guarded semantics dump) when the
 * row still does not appear.
 */
fun ComposeTestRule.searchListAndAwaitCountryItem(query: String, countryCode: String) {
    val itemTag = "country_item_$countryCode"

    onNode(hasSetTextAction()).performTextInput(query)
    waitForIdle()

    val appearedOnFirstAttempt = try {
        waitUntil(RETRY_WAIT_MS) {
            searchFieldContains(query) && countryItemExists(itemTag)
        }
        true
    } catch (_: ComposeTimeoutException) {
        false
    }

    if (!appearedOnFirstAttempt) {
        Log.w(TAG, "Search '$query' did not yield '$itemTag' within ${RETRY_WAIT_MS}ms; re-entering once")
        reenterSearchQuery(query)
    }

    try {
        waitUntil(FINAL_WAIT_MS) { searchFieldContains(query) }
        waitUntil(FINAL_WAIT_MS) { countryItemExists(itemTag) }
    } catch (failure: Throwable) {
        Log.e(TAG, "Search for '$query' never produced '$itemTag'.\n${semanticsTreeDump()}")
        throw failure
    }
}

private fun ComposeTestRule.reenterSearchQuery(query: String) {
    onNode(hasSetTextAction()).performTextClearance()
    waitForIdle()
    onNode(hasSetTextAction()).performTextInput(query)
    waitForIdle()
}

private fun ComposeTestRule.searchFieldContains(query: String): Boolean = onAllNodes(
    hasSetTextAction() and
        SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(query)),
).fetchSemanticsNodes().isNotEmpty()

private fun ComposeTestRule.countryItemExists(tag: String): Boolean =
    onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

/**
 * Best-effort semantics dump for CI failures. Every probe is guarded so a dump
 * problem can never replace the original timeout.
 */
private fun ComposeTestRule.semanticsTreeDump(): String = buildString {
    appendLine("search field text: ${safeSearchFieldText()}")
    appendLine("visible country rows: ${safeVisibleCountryRows()}")
    appendLine("merged tree:")
    appendLine(safeTreeDump(useUnmergedTree = false))
    appendLine("unmerged tree:")
    appendLine(safeTreeDump(useUnmergedTree = true))
}

private fun ComposeTestRule.safeSearchFieldText(): String = try {
    onAllNodes(hasSetTextAction()).fetchSemanticsNodes()
        .joinToString { it.config.getOrNull(SemanticsProperties.EditableText)?.text ?: "<empty>" }
        .ifEmpty { "<no search field>" }
} catch (error: Throwable) {
    "<unavailable: $error>"
}

private fun ComposeTestRule.safeVisibleCountryRows(): String = try {
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.TestTag))
        .fetchSemanticsNodes()
        .mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }
        .filter { it.startsWith("country_item_") }
        .distinct()
        .sorted()
        .joinToString()
        .ifEmpty { "<none>" }
} catch (error: Throwable) {
    "<unavailable: $error>"
}

private fun ComposeTestRule.safeTreeDump(useUnmergedTree: Boolean): String = try {
    onRoot(useUnmergedTree = useUnmergedTree).printToString()
} catch (error: Throwable) {
    "<unavailable: $error>"
}
