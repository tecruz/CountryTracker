package com.tecruz.countrytracker.core.data.database

import android.content.Context
import androidx.annotation.XmlRes
import androidx.test.core.app.ApplicationProvider
import com.tecruz.countrytracker.R
import com.tecruz.countrytracker.test.KoinResetRule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.xmlpull.v1.XmlPullParser

/**
 * Regression tests for the packaged Android backup rules.
 *
 * These assertions prove the XML configuration is internally consistent. They cannot prove
 * that a particular backup transport honours the exclusions.
 */
@RunWith(RobolectricTestRunner::class)
class BackupRulesTest {

    @get:Rule
    val koinResetRule = KoinResetRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private data class BackupRule(val section: String?, val domain: String?, val path: String?)

    @Test
    fun legacyRulesExcludeActualRoomDatabase() {
        assertTrue(
            "Legacy backup rules must exclude ${CountryDatabase.DATABASE_NAME}",
            legacyRules().any { it.domain == "database" && it.path == CountryDatabase.DATABASE_NAME },
        )
    }

    @Test
    fun legacyRulesExcludeSqliteSidecars() {
        val paths = legacyRules().filter { it.domain == "database" }.mapNotNull { it.path }.toSet()

        listOf("-wal", "-shm", "-journal").forEach { suffix ->
            assertTrue(
                "Legacy backup rules must exclude ${CountryDatabase.DATABASE_NAME}$suffix",
                paths.contains(CountryDatabase.DATABASE_NAME + suffix),
            )
        }
    }

    @Test
    fun legacyRulesDoNotReferenceObsoleteFilename() {
        assertFalse(
            "Legacy backup rules still reference the obsolete country-tracker.db filename",
            legacyRules().any { it.path == "country-tracker.db" },
        )
    }

    @Test
    fun cloudBackupExcludesDatabaseDomain() {
        assertTrue(
            "Cloud backup must exclude the whole database domain",
            modernRules().any { it.section == "cloud-backup" && it.domain == "database" && it.path == "." },
        )
    }

    @Test
    fun deviceTransferExcludesDatabaseDomain() {
        assertTrue(
            "Device transfer must exclude the whole database domain",
            modernRules().any { it.section == "device-transfer" && it.domain == "database" && it.path == "." },
        )
    }

    @Test
    fun backupRulesExcludePreferencesAndFiles() {
        val legacy = legacyRules()
        assertTrue(
            "Legacy rules must exclude all shared preferences",
            legacy.any { it.domain == "sharedpref" && it.path == "." },
        )
        assertTrue(
            "Legacy rules must exclude all files",
            legacy.any { it.domain == "file" && it.path == "." },
        )

        val modern = modernRules()
        listOf("cloud-backup", "device-transfer").forEach { section ->
            listOf("sharedpref", "file").forEach { domain ->
                assertTrue(
                    "$section must exclude the whole $domain domain",
                    modern.any { it.section == section && it.domain == domain && it.path == "." },
                )
            }
        }
    }

    private fun legacyRules(): List<BackupRule> = parseRules(R.xml.backup_rules)

    private fun modernRules(): List<BackupRule> = parseRules(R.xml.data_extraction_rules)

    private fun parseRules(@XmlRes resourceId: Int): List<BackupRule> {
        val parser = context.resources.getXml(resourceId)
        val sections = ArrayDeque<String>()
        val rules = mutableListOf<BackupRule>()
        try {
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                handleEvent(parser, event, sections, rules)
                event = parser.next()
            }
        } finally {
            parser.close()
        }
        return rules
    }

    private fun handleEvent(
        parser: XmlPullParser,
        event: Int,
        sections: ArrayDeque<String>,
        rules: MutableList<BackupRule>,
    ) {
        when (event) {
            XmlPullParser.START_TAG -> {
                sections.addLast(parser.name)
                if (parser.name == "exclude") {
                    rules.add(
                        BackupRule(
                            section = sections.elementAtOrNull(sections.size - 2),
                            domain = parser.getAttributeValue(null, "domain"),
                            path = parser.getAttributeValue(null, "path"),
                        ),
                    )
                }
            }

            XmlPullParser.END_TAG -> sections.removeLast()
        }
    }
}
