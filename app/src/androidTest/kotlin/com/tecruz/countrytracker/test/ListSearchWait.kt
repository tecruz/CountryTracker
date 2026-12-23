package com.tecruz.countrytracker.test

import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.printToString
import androidx.compose.ui.text.AnnotatedString
import com.tecruz.countrytracker.R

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
 * UTF-8 bytes per log entry. Android truncates log entries beyond
 * ~4 KiB, so the dump is split well below that limit.
 */
private const val LOG_CHUNK_BYTES = 3_000

/**
 * Types [query] into the list search field and waits for `country_item_<countryCode>`.
 *
 * If the field text or the expected row is missing after [RETRY_WAIT_MS], the
 * field is re-checked and the query is replaced once. The final wait keeps the
 * original 10 s acceptance timeout and fails (with a guarded semantics dump)
 * when the row still does not appear. Every step, including the initial input
 * and the retry, runs inside the guarded failure handler so a failure there
 * still produces the diagnostic dump and rethrows the original exception.
 */
fun ComposeTestRule.searchListAndAwaitCountryItem(query: String, countryCode: String) {
    val itemTag = "country_item_$countryCode"

    try {
        awaitSearchField(FINAL_WAIT_MS)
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
            // The field was just typed into, so the short triage wait is enough here.
            awaitSearchField(RETRY_WAIT_MS)
            // Replace (clear + insert as one SetText action) instead of clear-then-input,
            // so there is no window where clearance is assumed but not verified.
            onNode(hasSetTextAction()).performTextReplacement(query)
            waitForIdle()
        }

        waitUntil(FINAL_WAIT_MS) { searchFieldContains(query) }
        waitUntil(FINAL_WAIT_MS) { countryItemExists(itemTag) }
    } catch (failure: Throwable) {
        logSearchFailure(query, itemTag, failure)
        throw failure
    }
}

/**
 * Clears the search field and waits until the unfiltered list is actually
 * applied, not merely until the Clear button disappears.
 *
 * The query is debounced (300 ms), so the previous results stay visible for a
 * moment after the field is empty. [firstCountryCode] is the first alphabetical
 * row, which is composed only once the empty query has been applied (it cannot
 * appear while a query that does not match it is active).
 */
fun ComposeTestRule.clearSearchAndAwaitUnfilteredList(firstCountryCode: String = "AF") {
    val firstItemTag = "country_item_$firstCountryCode"
    try {
        onNodeWithContentDescription(TestText.str(R.string.content_desc_clear_search), useUnmergedTree = true)
            .performClick()
        waitUntil(FINAL_WAIT_MS) {
            searchFieldContains("") && countryItemExists(firstItemTag)
        }
    } catch (failure: Throwable) {
        logSearchFailure("", firstItemTag, failure)
        throw failure
    }
}

/** Waits until the editable search field is in the semantics tree. */
private fun ComposeTestRule.awaitSearchField(timeoutMs: Long) {
    waitUntil(timeoutMs) {
        onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()
    }
}

/**
 * Best-effort diagnostics for a failed search. Logging problems are contained
 * so they can never replace the original failure, which is always rethrown by
 * the caller.
 */
private fun ComposeTestRule.logSearchFailure(query: String, itemTag: String, failure: Throwable) {
    val dump = try {
        semanticsTreeDump()
    } catch (dumpFailure: Throwable) {
        "<unavailable: $dumpFailure>"
    }
    val report = buildString {
        appendLine("Search for '$query' never produced '$itemTag'.")
        appendLine("failure: ${failure::class.java.name}: ${failure.message}")
        append(dump)
    }
    logInChunks(report)
}

/** Logs [report] as several bounded entries instead of one oversized entry. */
private fun logInChunks(report: String) {
    val chunks = report.chunkByUtf8Bytes(LOG_CHUNK_BYTES)
    chunks.forEachIndexed { index, chunk ->
        Log.e(TAG, "[part ${index + 1}/${chunks.size}]\n$chunk")
    }
}

/**
 * Splits the receiver into chunks of at most [maxBytes] UTF-8 bytes. Chunk
 * boundaries never fall inside a surrogate pair, so each chunk is valid text.
 */
private fun String.chunkByUtf8Bytes(maxBytes: Int): List<String> {
    if (isEmpty()) return emptyList()
    val chunks = mutableListOf<String>()
    val chunk = StringBuilder()
    var chunkBytes = 0
    var index = 0
    while (index < length) {
        val end = if (index + 1 < length && Character.isSurrogatePair(this[index], this[index + 1])) {
            index + 2
        } else {
            index + 1
        }
        val codePoint = substring(index, end)
        val codePointBytes = codePoint.toByteArray(Charsets.UTF_8).size
        if (chunkBytes + codePointBytes > maxBytes && chunk.isNotEmpty()) {
            chunks += chunk.toString()
            chunk.setLength(0)
            chunkBytes = 0
        }
        chunk.append(codePoint)
        chunkBytes += codePointBytes
        index = end
    }
    if (chunk.isNotEmpty()) chunks += chunk.toString()
    return chunks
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
