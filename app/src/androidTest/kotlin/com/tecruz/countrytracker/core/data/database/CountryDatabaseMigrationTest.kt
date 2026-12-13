package com.tecruz.countrytracker.core.data.database

import android.content.Context
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Establishes Room migration readiness for the committed v1 schema.
 *
 * No v2 schema exists yet, so this fixture only proves that the current Room configuration
 * accepts a real v1 database and that the catalog callback preserves personal fields. When the
 * first real schema change lands, add a v1-to-v2 test using
 * [MigrationTestHelper.runMigrationsAndValidate] and assert personal data independently of
 * Room's schema validation.
 */
@RunWith(AndroidJUnit4::class)
class CountryDatabaseMigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var helper: MigrationTestHelper

    @Before
    fun setUp() {
        helper = MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(),
            CountryDatabase::class.java,
        )
    }

    @After
    fun tearDown() {
        context.deleteDatabase(TEST_DATABASE)
    }

    @Test
    fun currentRoomConfigurationAcceptsV1AndPreservesPersonalData() = runBlocking {
        helper.createDatabase(TEST_DATABASE, 1).apply {
            execSQL(
                """
                INSERT INTO countries (code, name, region, visited, visitedDate, notes, rating, flagEmoji)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                arrayOf<Any?>("US", "United States", "North America", 1, VISIT_DATE, NOTES, 5, "🇺🇸"),
            )
            execSQL(
                """
                INSERT INTO countries (code, name, region, visited, visitedDate, notes, rating, flagEmoji)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                arrayOf<Any?>("FR", "France", "Europe", 0, null, "", 0, "🇫🇷"),
            )
            close()
        }

        val database = CountryDatabase.build(context, TEST_DATABASE)
        try {
            val dao = database.countryDao()

            val visited = dao.getCountryByCode("US")!!
            assertTrue(visited.visited)
            assertEquals(VISIT_DATE, visited.visitedDate)
            assertEquals(NOTES, visited.notes)
            assertEquals(5, visited.rating)

            val control = dao.getCountryByCode("FR")!!
            assertFalse(control.visited)
            assertNull(control.visitedDate)
            assertEquals("", control.notes)
            assertEquals(0, control.rating)
        } finally {
            database.close()
        }
    }

    private companion object {
        const val TEST_DATABASE = "country-database-migration-test"
        const val VISIT_DATE = 1704067200000L
        const val NOTES = "Café in São Paulo\nSecond visit — traveler's notes 🌎"
    }
}
