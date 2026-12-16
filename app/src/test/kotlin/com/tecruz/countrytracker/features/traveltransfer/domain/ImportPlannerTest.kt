package com.tecruz.countrytracker.features.traveltransfer.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportPlannerTest {

    private val planner = ImportPlanner()

    private val localPt = PersonalRecord("PT", true, 100, "local", 5)
    private val localJp = PersonalRecord("JP", true, 200, "japan", 4)
    private val localUs = PersonalRecord("US", false, null, "", 0)
    private val baseline = TravelSnapshot(listOf(localJp, localPt, localUs))

    private fun imported(code: String = "PT", date: Long = 100, notes: String = "local", rating: Int = 5) =
        TravelRecord(code, date, notes, rating)

    @Test
    fun `merge adds missing visits and keeps existing personal values`() {
        val importedPt = imported(date = 999, notes = "file", rating = 1)
        val importedUs = imported(code = "US", date = 300, notes = "new", rating = 2)
        val plan = planner.plan(listOf(importedPt, importedUs), baseline, ImportMode.MERGE)

        assertEquals(listOf(importedUs), plan.additions)
        assertEquals(listOf(importedPt), plan.conflicts.map { it.imported })
        assertTrue(plan.identical.isEmpty())
        assertTrue(plan.replacements.isEmpty())
        assertTrue(plan.removals.isEmpty())
        assertTrue(plan.unknownCodes.isEmpty())
        assertTrue(plan.replaceAllowed)
        assertTrue(plan.canApply)
        assertEquals(listOf(ImportOperation.Add(importedUs)), plan.operations)
        assertEquals(localPt, plan.conflicts.single().local)
    }

    @Test
    fun `replace overwrites conflicts and removes local visits absent from the file`() {
        val importedPt = imported(date = 999, notes = "", rating = 0)
        val importedUs = imported(code = "US", date = 300, notes = "new", rating = 2)
        val plan = planner.plan(listOf(importedPt, importedUs), baseline, ImportMode.REPLACE)

        assertEquals(listOf(importedPt), plan.replacements)
        assertEquals(listOf(localJp), plan.removals)
        assertEquals(listOf(importedUs), plan.additions)
        assertTrue(plan.replaceAllowed)
        assertTrue(plan.canApply)
        assertEquals(
            listOf("JP", "PT", "US"),
            plan.operations.map { it.code },
        )
    }

    @Test
    fun `replace preserves intentional empty notes and zero rating`() {
        val importedPt = imported(date = 100, notes = "", rating = 0)
        val plan = planner.plan(listOf(importedPt), baseline, ImportMode.REPLACE)
        assertEquals(listOf(importedPt), plan.replacements)
        assertEquals("", plan.replacements.single().notes)
        assertEquals(0, plan.replacements.single().rating)
    }

    @Test
    fun `conflicts report each changed field independently`() {
        val dateOnly = planner.plan(listOf(imported(date = 101)), baseline, ImportMode.MERGE).conflicts.single()
        assertTrue(dateOnly.dateChanged)
        assertFalse(dateOnly.notesChanged)
        assertFalse(dateOnly.ratingChanged)

        val notesOnly = planner.plan(listOf(imported(notes = "other")), baseline, ImportMode.MERGE).conflicts.single()
        assertFalse(notesOnly.dateChanged)
        assertTrue(notesOnly.notesChanged)
        assertFalse(notesOnly.ratingChanged)

        val ratingOnly = planner.plan(listOf(imported(rating = 1)), baseline, ImportMode.MERGE).conflicts.single()
        assertFalse(ratingOnly.dateChanged)
        assertFalse(ratingOnly.notesChanged)
        assertTrue(ratingOnly.ratingChanged)
    }

    @Test
    fun `identical records produce no operations`() {
        val plan = planner.plan(listOf(imported()), baseline, ImportMode.MERGE)
        assertEquals(listOf(imported()), plan.identical)
        assertTrue(plan.conflicts.isEmpty())
        assertFalse(plan.canApply)
    }

    @Test
    fun `unknown codes are reported and disable replace`() {
        val plan = planner.plan(listOf(imported(code = "ZZ")), baseline, ImportMode.REPLACE)
        assertEquals(listOf("ZZ"), plan.unknownCodes)
        assertFalse(plan.replaceAllowed)
        assertFalse(plan.canApply)
        assertTrue(plan.removals.isEmpty())
        assertTrue(plan.replacements.isEmpty())
    }

    @Test
    fun `mixed unknown and known records keep merge actionable but replace disabled`() {
        val importedUs = imported(code = "US", date = 300, notes = "new", rating = 2)
        val records = listOf(importedUs, imported(code = "ZZ"))
        val merge = planner.plan(records, baseline, ImportMode.MERGE)
        val replace = planner.plan(records, baseline, ImportMode.REPLACE)
        assertEquals(listOf("ZZ"), merge.unknownCodes)
        assertEquals(listOf(importedUs), merge.additions)
        assertTrue(merge.canApply)
        assertFalse(replace.replaceAllowed)
        assertFalse(replace.canApply)
    }

    @Test
    fun `empty file is a valid no-op and disables replace`() {
        for (mode in ImportMode.entries) {
            val plan = planner.plan(emptyList(), baseline, mode)
            assertFalse(plan.replaceAllowed)
            assertFalse(plan.canApply)
            assertTrue(plan.operations.isEmpty())
            assertTrue(plan.unknownCodes.isEmpty())
        }
    }

    @Test
    fun `unknown-only file is not applicable`() {
        val plan = planner.plan(listOf(imported(code = "ZZ")), baseline, ImportMode.MERGE)
        assertTrue(plan.recognized.isEmpty())
        assertFalse(plan.canApply)
    }

    @Test
    fun `merge no-op can still have actionable replace`() {
        val records = listOf(imported(date = 101))
        val merge = planner.plan(records, baseline, ImportMode.MERGE)
        val replace = planner.plan(records, baseline, ImportMode.REPLACE)
        assertFalse(merge.canApply)
        assertTrue(replace.canApply)
        assertEquals(1, replace.operations.count { it is ImportOperation.Overwrite })
    }

    @Test
    fun `repeating an applied import is idempotent`() {
        val records = listOf(imported(date = 999, notes = "file", rating = 1))
        val replace = planner.plan(records, baseline, ImportMode.REPLACE)
        val afterReplace = TravelSnapshot(
            records.map { record ->
                replace.operations.fold(baseline) { snapshot, operation ->
                    applyOperation(snapshot, operation)
                }.recordFor(record.code)!!
            } + listOf(localUs),
        )
        val repeated = planner.plan(records, afterReplace, ImportMode.REPLACE)
        assertTrue(repeated.operations.isEmpty())
        assertFalse(repeated.canApply)
        assertEquals(listOf(records.single()), repeated.identical)
    }

    @Test
    fun `planning does not mutate the baseline`() {
        val before = baseline.records.toList()
        planner.plan(listOf(imported(date = 1)), baseline, ImportMode.REPLACE)
        assertEquals(before, baseline.records)
    }

    private fun applyOperation(snapshot: TravelSnapshot, operation: ImportOperation): TravelSnapshot {
        val rows = snapshot.records.toMutableList()
        when (operation) {
            is ImportOperation.Add -> rows += operation.record.toPersonalRecord()
            is ImportOperation.Overwrite -> {
                val index = rows.indexOfFirst { it.code == operation.code }
                rows[index] = operation.record.toPersonalRecord()
            }
            is ImportOperation.Remove -> rows.removeAll { it.code == operation.code }
        }
        return TravelSnapshot(rows.sortedBy { it.code })
    }
}
