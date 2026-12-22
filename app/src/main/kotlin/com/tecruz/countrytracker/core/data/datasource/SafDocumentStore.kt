package com.tecruz.countrytracker.core.data.datasource

import android.content.ContentResolver
import android.net.Uri
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.coroutines.CoroutineContext

/** Opaque document access used by travel-record transfer. */
interface TravelDocumentStore {
    /** Reads at most [maxBytes] and fails when the document is larger. */
    suspend fun read(location: String, maxBytes: Int): ByteArray

    /** Opens the destination for truncating write, writes the complete payload, flushes and closes. */
    suspend fun write(location: String, payload: ByteArray)
}

/**
 * Provider failures carrying only a category.
 *
 * Underlying provider exceptions are deliberately dropped: they can contain document URIs or
 * provider messages, while this type is what reaches diagnostics and presentation.
 */
sealed class DocumentAccessException(message: String) : Exception(message) {
    class TooLarge : DocumentAccessException("Document too large")

    class Read : DocumentAccessException("Document read failed")

    class Write : DocumentAccessException("Document write failed")

    /** The provider did not finish within the bounded document timeout. */
    class Timeout : DocumentAccessException("Document operation timed out")
}

/**
 * Storage Access Framework adapter over a [ContentResolver].
 *
 * Reads are bounded to the requested maximum plus one byte so an oversized document is detected
 * without loading it. Writes always request truncation (`"wt"`); callers serialize the complete
 * payload before this adapter opens the destination stream. Coroutine cancellation always
 * propagates and is never translated into an ordinary document failure.
 *
 * Both operations run under a bounded timeout on an interruptible dispatcher, so cancelling
 * (or timing out) a stalled provider interrupts its worker thread instead of retaining it. A
 * provider that ignores interruption can still outlive the bound; the timeout is then reported
 * once the call returns, and the transfer UI can already abandon the workflow.
 */
class SafDocumentStore(
    private val resolver: ContentResolver,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Bounded wall-clock timeout per operation; zero disables the bound (tests). */
    private val timeoutMillis: Long = DOCUMENT_TIMEOUT_MS,
) : TravelDocumentStore {

    @Suppress("TooGenericExceptionCaught") // Provider boundary: resolver and stream failures map to a typed error.
    override suspend fun read(location: String, maxBytes: Int): ByteArray {
        val uri = contentUri(location) ?: throw DocumentAccessException.Read()
        try {
            return bounded {
                // Captured inside the timeout: once it fires, ensureActive must see the
                // cancelled timeout job, not the still-active parent.
                val context = currentCoroutineContext()
                // Interrupts the blocking provider call when this coroutine is cancelled.
                runInterruptible(ioDispatcher) {
                    val stream = resolver.openInputStream(uri) ?: throw DocumentAccessException.Read()
                    stream.use { readBounded(it, maxBytes, context) }
                }
            }
        } catch (_: DocumentAccessException.TooLarge) {
            // use{} may attach a provider close exception as suppressed to the original
            // TooLarge; expose only the category and drop every provider detail.
            throw DocumentAccessException.TooLarge()
        } catch (failure: DocumentAccessException) {
            throw failure
        } catch (_: TimeoutCancellationException) {
            throw DocumentAccessException.Timeout()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            throw DocumentAccessException.Read()
        }
    }

    /** Reads at most [maxBytes] plus one byte, so an oversized document is never loaded. */
    private fun readBounded(input: InputStream, maxBytes: Int, context: CoroutineContext): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            // A stream may cancel this coroutine from inside read(); stop before looping again.
            context.ensureActive()
            val remaining = maxBytes + 1 - total
            if (remaining <= 0) throw DocumentAccessException.TooLarge()
            val read = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (read < 0) return output.toByteArray()
            if (read == 0) continue
            total += read
            if (total > maxBytes) throw DocumentAccessException.TooLarge()
            output.write(buffer, 0, read)
        }
    }

    @Suppress("TooGenericExceptionCaught") // Provider boundary: resolver and stream failures map to a typed error.
    override suspend fun write(location: String, payload: ByteArray) {
        val uri = contentUri(location) ?: throw DocumentAccessException.Write()
        try {
            bounded {
                // Captured inside the timeout: once it fires, ensureActive must see the
                // cancelled timeout job, not the still-active parent.
                val context = currentCoroutineContext()
                // Interrupts the blocking provider call when this coroutine is cancelled.
                runInterruptible(ioDispatcher) {
                    val stream = resolver.openOutputStream(uri, "wt") ?: throw DocumentAccessException.Write()
                    stream.use { output ->
                        // Opening may have blocked past a cancellation; never write then.
                        context.ensureActive()
                        output.write(payload)
                        output.flush()
                    }
                }
            }
        } catch (failure: DocumentAccessException) {
            throw failure
        } catch (_: TimeoutCancellationException) {
            throw DocumentAccessException.Timeout()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            throw DocumentAccessException.Write()
        }
    }

    private suspend fun <T> bounded(block: suspend () -> T): T =
        if (timeoutMillis <= 0) block() else withTimeout(timeoutMillis) { block() }

    private fun contentUri(location: String): Uri? {
        val uri = location.toUri()
        return uri.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
    }

    private companion object {
        /** One minute is generous for a local document yet bounds a stalled provider. */
        const val DOCUMENT_TIMEOUT_MS = 60_000L
    }
}
