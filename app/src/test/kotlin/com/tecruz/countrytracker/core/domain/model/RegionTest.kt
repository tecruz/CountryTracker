package com.tecruz.countrytracker.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RegionTest {

    @Test
    fun `stable ids round-trip for every region`() {
        Region.entries.forEach { region ->
            assertEquals(region, Region.fromSavedValue(region.id))
        }
    }

    @Test
    fun `all six continent regions map from existing database values`() {
        assertEquals(Region.AFRICA, Region.fromDatabaseValue("Africa"))
        assertEquals(Region.ASIA, Region.fromDatabaseValue("Asia"))
        assertEquals(Region.EUROPE, Region.fromDatabaseValue("Europe"))
        assertEquals(Region.NORTH_AMERICA, Region.fromDatabaseValue("North America"))
        assertEquals(Region.SOUTH_AMERICA, Region.fromDatabaseValue("South America"))
        assertEquals(Region.OCEANIA, Region.fromDatabaseValue("Oceania"))
        assertNull(Region.fromDatabaseValue("All"))
    }

    @Test
    fun `legacy English saved selections are restored`() {
        assertEquals(Region.ALL, Region.fromSavedValue("All"))
        assertEquals(Region.EUROPE, Region.fromSavedValue("Europe"))
        assertEquals(Region.NORTH_AMERICA, Region.fromSavedValue("North America"))
    }

    @Test
    fun `invalid and missing saved selections fall back to all`() {
        assertEquals(Region.ALL, Region.fromSavedValue(null))
        assertEquals(Region.ALL, Region.fromSavedValue(""))
        assertEquals(Region.ALL, Region.fromSavedValue("Atlantis"))
    }

    @Test
    fun `ids are explicit rather than ordinals or labels`() {
        assertEquals("all", Region.ALL.id)
        assertEquals("north_america", Region.NORTH_AMERICA.id)
        assertEquals("North America", Region.NORTH_AMERICA.databaseValue)
        assertNull(Region.ALL.databaseValue)
    }
}
