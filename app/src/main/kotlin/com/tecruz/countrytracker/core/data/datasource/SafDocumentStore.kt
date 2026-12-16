package com.tecruz.countrytracker.core.data.datasource

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.InputStream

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
}

/**
 * Storage Access Framework adapter over a [ContentResolver].
 *
 * Reads are bounded to the requested maximum plus one byte so an oversized document is detected
 * without loading it. Writes always request truncation (`"wt"`); callers serialize the complete
 * payload before this adapter opens the destination stream. Coroutine cancellation always
 * propagates and is never translated into an ordinary document failure.
 */
class SafDocumentStore(private val resolver: ContentResolver) : TravelDocumentStore {

    @Suppress("TooGenericExceptionCaught") // Provider boundary: resolver and stream failures map to a typed error.
    override suspend fun read(location: String, maxBytes: Int): ByteArray {
        val uri = contentUri(location) ?: throw DocumentAccessException.Read()
        try {
            val stream = resolver.openInputStream(uri) ?: throw DocumentAccessException.Read()
            return stream.use { readBounded(it, maxBytes) }
        } catch (_: DocumentAccessException.TooLarge) {
            // use{} may attach a provider close exception as suppressed to the original
            // TooLarge; expose only the category and drop every provider detail.
            throw DocumentAccessException.TooLarge()
        } catch (failure: DocumentAccessException) {
            throw failure
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            throw DocumentAccessException.Read()
        }
    }

    /** Reads at most [maxBytes] plus one byte, so an oversized document is never loaded. */
    private suspend fun readBounded(input: InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            currentCoroutineContext().ensureActive()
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
            val stream = resolver.openOutputStream(uri, "wt") ?: throw DocumentAccessException.Write()
            stream.use { output ->
                output.write(payload)
                output.flush()
            }
        } catch (failure: DocumentAccessException) {
            throw failure
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            throw DocumentAccessException.Write()
        }
    }

    private fun contentUri(location: String): Uri? {
        val uri = Uri.parse(location)
        return uri.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
    }
}
