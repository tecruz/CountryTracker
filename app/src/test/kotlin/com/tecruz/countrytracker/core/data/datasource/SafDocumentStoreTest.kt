package com.tecruz.countrytracker.core.data.datasource

import android.content.ContentResolver
import android.net.Uri
import com.tecruz.countrytracker.test.KoinResetRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
    private val store = SafDocumentStore(resolver)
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
    fun `non-content destination is rejected`() = runTest {
        try {
            store.write("file:///tmp/records.json", byteArrayOf(1))
            org.junit.Assert.fail("Expected write failure")
        } catch (failure: DocumentAccessException) {
            assertTrue(failure is DocumentAccessException.Write)
        }
    }
}
