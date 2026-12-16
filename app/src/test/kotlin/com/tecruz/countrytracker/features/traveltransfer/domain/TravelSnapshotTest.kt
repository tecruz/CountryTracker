package com.tecruz.countrytracker.features.traveltransfer.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TravelSnapshotTest {

    private fun record(
        code: String = "PT",
        visited: Boolean = true,
        date: Long? = 1_700_000_000_000L,
        notes: String = "notes",
        rating: Int = 3,
    ) = PersonalRecord(code, visited, date, notes, rating)

    @Test
    fun `catalog with zero visited countries is valid`() {
        val snapshot = TravelSnapshot(listOf(record(visited = false, date = null, notes = "", rating = 0)))
        assertNull(snapshot.firstIssue())
        assertTrue(snapshot.visitedRecords.isEmpty())
    }

    @Test
    fun `valid visited and unvisited rows are accepted`() {
        val snapshot = TravelSnapshot(
            listOf(
                record(code = "PT"),
                record(code = "US", visited = false, date = null, notes = "", rating = 0),
            ),
        )
        assertNull(snapshot.firstIssue())
        assertEquals(setOf("PT", "US"), snapshot.codes)
    }

    @Test
    fun `invalid code is rejected`() {
        assertEquals(SnapshotIssue.INVALID_CODE, TravelSnapshot(listOf(record(code = "pt"))).firstIssue())
        assertEquals(SnapshotIssue.INVALID_CODE, TravelSnapshot(listOf(record(code = "PRT"))).firstIssue())
    }

    @Test
    fun `visited row requires a positive date`() {
        assertEquals(SnapshotIssue.INVALID_VISITED_DATE, TravelSnapshot(listOf(record(date = null))).firstIssue())
        assertEquals(SnapshotIssue.INVALID_VISITED_DATE, TravelSnapshot(listOf(record(date = 0))).firstIssue())
        assertEquals(SnapshotIssue.INVALID_VISITED_DATE, TravelSnapshot(listOf(record(date = -1))).firstIssue())
    }

    @Test
    fun `notes and rating invariants are enforced`() {
        assertEquals(SnapshotIssue.INVALID_NOTES, TravelSnapshot(listOf(record(notes = "a".repeat(501)))).firstIssue())
        assertEquals(SnapshotIssue.INVALID_NOTES, TravelSnapshot(listOf(record(notes = "\uD83D"))).firstIssue())
        assertEquals(SnapshotIssue.INVALID_RATING, TravelSnapshot(listOf(record(rating = 6))).firstIssue())
        assertEquals(SnapshotIssue.INVALID_RATING, TravelSnapshot(listOf(record(rating = -1))).firstIssue())
    }

    @Test
    fun `unvisited row must not retain personal values`() {
        fun unvisited(date: Long? = null, notes: String = "", rating: Int = 0) =
            TravelSnapshot(listOf(record(visited = false, date = date, notes = notes, rating = rating))).firstIssue()

        assertEquals(SnapshotIssue.INCONSISTENT_UNVISITED_VALUES, unvisited(date = 1))
        assertEquals(SnapshotIssue.INCONSISTENT_UNVISITED_VALUES, unvisited(notes = "leftover"))
        assertEquals(SnapshotIssue.INCONSISTENT_UNVISITED_VALUES, unvisited(rating = 2))
        assertNull(unvisited())
    }
}
