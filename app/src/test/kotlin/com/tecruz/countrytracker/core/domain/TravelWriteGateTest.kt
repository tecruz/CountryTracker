package com.tecruz.countrytracker.core.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TravelWriteGateTest {

    private val gate = TravelWriteGate()

    @Test
    fun `editing lease blocks import until released`() {
        val lease = gate.tryAcquireEditing()
        assertNotNull(lease)
        assertTrue(gate.hasActiveEditingQueues)
        assertNull(gate.tryAcquireImport())

        lease!!.release()
        assertFalse(gate.hasActiveEditingQueues)
        val importLease = gate.tryAcquireImport()
        assertNotNull(importLease)
        assertTrue(gate.isImportActive)
        importLease!!.release()
        assertFalse(gate.isImportActive)
    }

    @Test
    fun `multiple editing queues all block import`() {
        val first = gate.tryAcquireEditing()
        val second = gate.tryAcquireEditing()
        assertNotNull(first)
        assertNotNull(second)
        assertNull(gate.tryAcquireImport())

        first!!.release()
        assertNull("Second queue still active", gate.tryAcquireImport())
        second!!.release()
        assertNotNull(gate.tryAcquireImport())
    }

    @Test
    fun `import blocks every editing queue`() {
        val importLease = gate.tryAcquireImport()
        assertNotNull(importLease)
        assertNull(gate.tryAcquireEditing())
        importLease!!.release()
        assertNotNull(gate.tryAcquireEditing())
    }

    @Test
    fun `only one import can own exclusive access`() {
        val first = gate.tryAcquireImport()
        assertNotNull(first)
        assertNull(gate.tryAcquireImport())
        first!!.release()
        assertNotNull(gate.tryAcquireImport())
    }

    @Test
    fun `release is idempotent`() {
        val editing = gate.tryAcquireEditing()!!
        assertTrue(editing.release())
        assertFalse(editing.release())
        assertFalse(editing.release())

        val import = gate.tryAcquireImport()!!
        assertTrue(import.release())
        assertFalse(import.release())
        assertFalse(gate.isImportActive)
    }

    @Test
    fun `stale editing release cannot release a newer queue`() {
        val old = gate.tryAcquireEditing()!!
        old.release()
        val current = gate.tryAcquireEditing()!!
        old.release()
        assertTrue(gate.hasActiveEditingQueues)
        current.release()
        assertFalse(gate.hasActiveEditingQueues)
    }
}
