package com.tecruz.countrytracker.core.domain

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Application-scoped coordination between country-detail write queues and import apply.
 *
 * A detail queue owns one editing lease from its first admitted write until it drains. Any
 * number of independent queues may hold a lease, but import access is granted only while none
 * is held. State transitions are short synchronized blocks; no lock is held over suspension,
 * I/O or a coroutine.
 */
class TravelWriteGate {

    private val lock = Any()
    private val editingLeases = mutableSetOf<EditingLease>()
    private var importLease: ImportLease? = null

    val hasActiveEditingQueues: Boolean
        get() = synchronized(lock) { editingLeases.isNotEmpty() }

    val isImportActive: Boolean
        get() = synchronized(lock) { importLease != null }

    /** Acquires one queue lease, or returns null while an import owns exclusive access. */
    fun tryAcquireEditing(): EditingLease? = synchronized(lock) {
        if (importLease != null) return null
        EditingLease(this).also { editingLeases += it }
    }

    /** Acquires exclusive import access, or returns null while an editing queue or import is active. */
    fun tryAcquireImport(): ImportLease? = synchronized(lock) {
        if (importLease != null || editingLeases.isNotEmpty()) return null
        ImportLease(this).also { importLease = it }
    }

    private fun releaseEditing(lease: EditingLease) {
        synchronized(lock) { editingLeases -= lease }
    }

    private fun releaseImport(lease: ImportLease) {
        synchronized(lock) {
            if (importLease === lease) importLease = null
        }
    }

    /** Idempotent ownership token of one active detail write queue. */
    class EditingLease internal constructor(private val gate: TravelWriteGate) {
        private val released = AtomicBoolean(false)

        /** Returns true only for the first effective release. */
        fun release(): Boolean {
            if (!released.compareAndSet(false, true)) return false
            gate.releaseEditing(this)
            return true
        }
    }

    /** Idempotent ownership token of one exclusive import. */
    class ImportLease internal constructor(private val gate: TravelWriteGate) {
        private val released = AtomicBoolean(false)

        /** Returns true only for the first effective release. */
        fun release(): Boolean {
            if (!released.compareAndSet(false, true)) return false
            gate.releaseImport(this)
            return true
        }
    }
}
