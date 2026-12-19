package com.tecruz.countrytracker.core.data.datasource

import android.content.ContentResolver
import android.net.Uri
import com.tecruz.countrytracker.test.KoinResetRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

@RunWith(RobolectricTestRunner::class)
class SafDocumentStoreTest {

    @get:Rule
    val koinResetRule = KoinResetRule()

    private val resolver = mockk<ContentResolver>()

    // Virtual-time tests disable the wall-clock bound; timeout behavior has dedicated tests.
    private val store = SafDocumentStore(resolver, timeoutMillis = 0)
    private val uri = Uri.parse("content://provider/document")
    private val location = uri.toString()

    private fun assertReadError(expected: Class<out DocumentAccessException>, block: suspend () -> Unit) = runTest {
        try {
            block()
            org.junit.Assert.fail("Expected document read failure")
        } catch (failure: DocumentAccessException) {
            assertEquals(expected, failure.javaClass)
        }
    }

    private suspend fun assertCancellation(block: suspend () -> Unit) {
        try {
            block()
            org.junit.Assert.fail("Expected cancellation to propagate")
        } catch (_: CancellationException) {
            // Expected: cancellation must never become a DocumentAccessException.
        }
    }

    @Test
    fun `read times out when the provider stops responding`() = runBlocking {
        every { resolver.openInputStream(uri) } returns object : InputStream() {
            override fun read(): Int {
                Thread.sleep(300)
                return -1
            }
        }
        val bounded = SafDocumentStore(resolver, Dispatchers.IO, timeoutMillis = 100)

        val started = System.nanoTime()
        try {
            bounded.read(location, 10)
            org.junit.Assert.fail("Expected timeout")
        } catch (failure: DocumentAccessException) {
            assertTrue(failure is DocumentAccessException.Timeout)
        }
        val elapsedMillis = (System.nanoTime() - started) / 1_000_000
        assertTrue("Timed out only after ${elapsedMillis}ms", elapsedMillis < 5_000)
    }

    @Test
    fun `write times out when the provider stops responding`() = runBlocking {
        every { resolver.openOutputStream(uri, "wt") } returns object : OutputStream() {
            override fun write(b: Int) {
                Thread.sleep(300)
            }
        }
        val bounded = SafDocumentStore(resolver, Dispatchers.IO, timeoutMillis = 100)

        val started = System.nanoTime()
        try {
            bounded.write(location, byteArrayOf(1))
            org.junit.Assert.fail("Expected timeout")
        } catch (failure: DocumentAccessException) {
            assertTrue(failure is DocumentAccessException.Timeout)
        }
        val elapsedMillis = (System.nanoTime() - started) / 1_000_000
        assertTrue("Timed out only after ${elapsedMillis}ms", elapsedMillis < 5_000)
    }

    @Test
    fun `a timed-out destination that ignores interruption receives no payload`() = runBlocking {
        val written = ByteArrayOutputStream()
        every { resolver.openOutputStream(uri, "wt") } answers {
            val deadline = System.nanoTime() + 300_000_000
            while (System.nanoTime() < deadline) {
                try {
                    Thread.sleep(20)
                } catch (_: InterruptedException) {
                    // A real provider may ignore the interrupt and return late.
                }
            }
            written
        }
        val bounded = SafDocumentStore(resolver, Dispatchers.IO, timeoutMillis = 100)

        try {
            bounded.write(location, byteArrayOf(1, 2, 3))
            org.junit.Assert.fail("Expected timeout")
        } catch (failure: DocumentAccessException) {
            assertTrue(failure is DocumentAccessException.Timeout)
        }
        assertEquals(0, written.size())
    }

    @Test
    fun `reads a bounded document`() = runTest {
        val payload = byteArrayOf(1, 2, 3, 4)
        every { resolver.openInputStream(uri) } returns ByteArrayInputStream(payload)
        assertArrayEquals(payload, store.read(location, 4))
    }

    @Test
    fun `oversized document is detected at max plus one`() = runTest {
        every { resolver.openInputStream(uri) } returns ByteArrayInputStream(ByteArray(6))
        try {
            store.read(location, 4)
            org.junit.Assert.fail("Expected too large")
        } catch (failure: DocumentAccessException) {
            assertTrue(failure is DocumentAccessException.TooLarge)
        }
    }

    @Test
    fun `oversized read with a failing close keeps only the category`() = runTest {
        val sensitive = "content://provider/document?token=secret-value"
        every { resolver.openInputStream(uri) } returns object : ByteArrayInputStream(ByteArray(6)) {
            override fun close(): Unit = throw IOException(sensitive)
        }

        try {
            store.read(location, 4)
            org.junit.Assert.fail("Expected too large")
        } catch (failure: DocumentAccessException) {
            assertTrue(failure is DocumentAccessException.TooLarge)
            assertNull(failure.cause)
            assertTrue(failure.suppressed.isEmpty())
            assertFalse(failure.selfAndRelated().any { it.message?.contains(sensitive) == true })
        }
    }

    private fun Throwable.selfAndRelated(): Sequence<Throwable> = sequence {
        yield(this@selfAndRelated)
        cause?.let { yieldAll(it.selfAndRelated()) }
        suppressed.forEach { yieldAll(it.selfAndRelated()) }
    }

    @Test
    fun `null stream is a read failure`() = assertReadError(DocumentAccessException.Read::class.java) {
        every { resolver.openInputStream(uri) } returns null
        store.read(location, 10)
    }

    @Test
    fun `provider exception is a read failure`() = assertReadError(DocumentAccessException.Read::class.java) {
        every { resolver.openInputStream(uri) } throws SecurityException("revoked")
        store.read(location, 10)
    }

    @Test
    fun `read exception is a read failure`() = assertReadError(DocumentAccessException.Read::class.java) {
        every { resolver.openInputStream(uri) } returns object : InputStream() {
            override fun read(): Int = throw IOException("broken")
        }
        store.read(location, 10)
    }

    @Test
    fun `close failure is a read failure`() = assertReadError(DocumentAccessException.Read::class.java) {
        every { resolver.openInputStream(uri) } returns object : ByteArrayInputStream(byteArrayOf(1)) {
            override fun close(): Unit = throw IOException("close")
        }
        store.read(location, 10)
    }

    @Test
    fun `cancellation while opening the source propagates`() = runTest {
        every { resolver.openInputStream(uri) } throws CancellationException("cancelled")
        assertCancellation { store.read(location, 10) }
    }

    @Test
    fun `cancellation from the stream during read propagates`() = runTest {
        every { resolver.openInputStream(uri) } returns object : InputStream() {
            override fun read(): Int = throw CancellationException("cancelled")
        }
        assertCancellation { store.read(location, 10) }
    }

    @Test
    fun `cancellation during the bounded read loop propagates`() = runTest {
        lateinit var job: Job
        every { resolver.openInputStream(uri) } returns object : InputStream() {
            override fun read(): Int = 0

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                job.cancel()
                return 0
            }
        }
        job = launch { store.read(location, 10) }
        job.join()
        assertTrue("The bounded loop must observe cancellation", job.isCancelled)
    }

    @Test
    fun `non-content location is rejected`() = assertReadError(DocumentAccessException.Read::class.java) {
        store.read("file:///tmp/records.json", 10)
    }

    @Test
    fun `write truncates and writes the complete payload`() = runTest {
        val output = ByteArrayOutputStream()
        every { resolver.openOutputStream(uri, "wt") } returns output
        val payload = byteArrayOf(1, 2, 3)
        store.write(location, payload)
        assertArrayEquals(payload, output.toByteArray())
        verify { resolver.openOutputStream(uri, "wt") }
    }

    @Test
    fun `null output stream is a write failure`() = runTest {
        every { resolver.openOutputStream(uri, "wt") } returns null
        try {
            store.write(location, byteArrayOf(1))
            org.junit.Assert.fail("Expected write failure")
        } catch (failure: DocumentAccessException) {
            assertTrue(failure is DocumentAccessException.Write)
        }
    }

    @Test
    fun `write exception is a write failure`() = runTest {
        every { resolver.openOutputStream(uri, "wt") } returns object : OutputStream() {
            override fun write(b: Int) = throw IOException("disk")
        }
        try {
            store.write(location, byteArrayOf(1))
            org.junit.Assert.fail("Expected write failure")
        } catch (failure: DocumentAccessException) {
            assertTrue(failure is DocumentAccessException.Write)
        }
    }

    @Test
    fun `close failure is a write failure`() = runTest {
        every { resolver.openOutputStream(uri, "wt") } returns object : ByteArrayOutputStream() {
            override fun close(): Unit = throw IOException("close")
        }
        try {
            store.write(location, byteArrayOf(1))
            org.junit.Assert.fail("Expected write failure")
        } catch (failure: DocumentAccessException) {
            assertTrue(failure is DocumentAccessException.Write)
        }
    }

    @Test
    fun `cancellation from the destination during write propagates`() = runTest {
        every { resolver.openOutputStream(uri, "wt") } returns object : OutputStream() {
            override fun write(b: Int) = throw CancellationException("cancelled")
        }
        assertCancellation { store.write(location, byteArrayOf(1)) }
    }

    @Test
    fun `cancellation while opening the destination propagates`() = runTest {
        every { resolver.openOutputStream(uri, "wt") } throws CancellationException("cancelled")
        assertCancellation { store.write(location, byteArrayOf(1)) }
    }

    @Test
    fun `cancellation while opening the destination prevents the write`() = runTest {
        lateinit var job: Job
        val output = ByteArrayOutputStream()
        every { resolver.openOutputStream(uri, "wt") } answers {
            // The provider returns only after the user cancelled the transfer.
            job.cancel()
            output
        }
        job = launch { store.write(location, byteArrayOf(1, 2, 3)) }
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(0, output.size())
    }

    @Test
    fun `non-content destination is rejected`() = runTest {
        try {
            store.write("file:///tmp/records.json", byteArrayOf(1))
            org.junit.Assert.fail("Expected write failure")
        } catch (failure: DocumentAccessException) {
            assertTrue(failure is DocumentAccessException.Write)
        }
    }
}
