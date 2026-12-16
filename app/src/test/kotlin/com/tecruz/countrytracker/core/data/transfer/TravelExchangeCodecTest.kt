package com.tecruz.countrytracker.core.data.transfer

import com.tecruz.countrytracker.core.domain.model.VisitDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Locale

/**
 * Strict v1 codec contract: exact round trips and the complete adversarial rejection matrix.
 */
class TravelExchangeCodecTest {

    private val codec = TravelExchangeCodec()

    private fun journal(
        records: String = "",
        exportedAt: String = "1700000000000",
        version: String = "1",
        format: String = "\"${TravelExchangeContract.FORMAT_IDENTIFIER}\"",
        extra: String = "",
    ): String = buildString {
        append("{\"format\":").append(format)
        append(",\"version\":").append(version)
        append(",\"exportedAt\":").append(exportedAt)
        if (extra.isNotEmpty()) append(",\"extra\":").append(extra)
        append(",\"records\":[").append(records).append("]}")
    }

    private fun record(
        code: String = "PT",
        visited: String = "true",
        date: String = "1704067200000",
        notes: String = "\"Lisboa\"",
        rating: String = "5",
        extra: String = "",
    ): String = buildString {
        append("{\"code\":\"").append(code).append('"')
        append(",\"visited\":").append(visited)
        append(",\"visitedDate\":").append(date)
        append(",\"notes\":").append(notes)
        append(",\"rating\":").append(rating)
        if (extra.isNotEmpty()) append(",\"extra\":").append(extra)
        append('}')
    }

    private fun decodeError(json: String): TravelExchangeError = decodeError(json.toByteArray(Charsets.UTF_8))

    private fun decodeError(bytes: ByteArray): TravelExchangeError {
        try {
            codec.decode(bytes)
            fail("Expected rejection")
            error("unreachable")
        } catch (failure: TravelExchangeException) {
            return failure.error
        }
    }

    private fun assertError(expected: TravelExchangeError, json: String) {
        assertEquals(expected, decodeError(json))
    }

    private fun assertError(expected: TravelExchangeError, bytes: ByteArray) {
        assertEquals(expected, decodeError(bytes))
    }

    @Test
    fun `empty journal is valid`() {
        val decoded = codec.decode(journal().toByteArray(Charsets.UTF_8))
        assertTrue(decoded.records.isEmpty())
        assertEquals(1_700_000_000_000L, decoded.exportedAt)
    }

    @Test
    fun `encode is deterministic and orders records by code`() {
        val records = listOf(
            TravelExchangeRecord("PT", true, 1_735_689_600_000L, "Lisboa", 0),
            TravelExchangeRecord("JP", true, 1_704_067_200_000L, "Tokyo 🌸\n京都", 5),
        )
        val first = codec.encode(records, 1_797_465_600_000L)
        val second = codec.encode(records.reversed(), 1_797_465_600_000L)
        assertTrue(first.contentEquals(second))
        assertEquals(listOf("JP", "PT"), codec.decode(first).records.map { it.code })
    }

    @Test
    fun `unicode multiline notes round trip exactly`() {
        val notes = "  Tokyo 🌸\r\n京都\tcombin\u0069ng e\u0301 \"quote\" \\\\ backslash  "
        val encoded = codec.encode(
            listOf(TravelExchangeRecord("JP", true, 1_704_067_200_000L, notes, 4)),
            1_797_465_600_000L,
        )
        val decoded = codec.decode(encoded)
        assertEquals(notes, decoded.records.single().notes)
    }

    @Test
    fun `notes at 499 500 and 501 UTF-16 code units`() {
        assertEquals(
            499,
            codec.decode(journal(record(notes = "\"${"a".repeat(499)}\"")).toByteArray()).records.single().notes.length,
        )
        assertEquals(
            500,
            codec.decode(journal(record(notes = "\"${"a".repeat(500)}\"")).toByteArray()).records.single().notes.length,
        )
        assertError(TravelExchangeError.INVALID_RECORD, journal(record(notes = "\"${"a".repeat(501)}\"")))
    }

    @Test
    fun `surrogate pair counts as two code units`() {
        val pair = "🌸"
        assertEquals(2, pair.length)
        val exact = "a".repeat(498) + pair
        assertEquals(500, exact.length)
        assertEquals(
            500,
            codec.decode(journal(record(notes = "\"$exact\"")).toByteArray()).records.single().notes.length,
        )
        assertError(TravelExchangeError.INVALID_RECORD, journal(record(notes = "\"$exact" + "a\"")))
    }

    @Test
    fun `malformed UTF-8 is rejected`() {
        val bytes = byteArrayOf(0x7B, 0xC3.toByte(), 0x28, 0x7D)
        try {
            codec.decode(bytes)
            fail("Expected invalid encoding")
        } catch (failure: TravelExchangeException) {
            assertEquals(TravelExchangeError.INVALID_ENCODING, failure.error)
        }
    }

    @Test
    fun `UTF-8 BOM is rejected`() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + journal().toByteArray()
        try {
            codec.decode(bytes)
            fail("Expected BOM rejection")
        } catch (failure: TravelExchangeException) {
            assertEquals(TravelExchangeError.INVALID_ENCODING, failure.error)
        }
    }

    @Test
    fun `duplicate root member is rejected`() {
        val json = "{\"format\":\"${TravelExchangeContract.FORMAT_IDENTIFIER}\"," +
            "\"version\":1,\"exportedAt\":1,\"records\":[],\"format\":\"${TravelExchangeContract.FORMAT_IDENTIFIER}\"}"
        assertError(TravelExchangeError.DUPLICATE_MEMBER, json)
    }

    @Test
    fun `duplicate record member is rejected`() {
        assertError(
            TravelExchangeError.DUPLICATE_MEMBER,
            journal(record(extra = "").dropLast(1) + ",\"rating\":5}"),
        )
    }

    @Test
    fun `escaped equivalent member names are duplicates`() {
        val json = "{\"format\":\"${TravelExchangeContract.FORMAT_IDENTIFIER}\"," +
            "\"\\u0076ersion\":1,\"version\":1,\"exportedAt\":1,\"records\":[]}"
        assertError(TravelExchangeError.DUPLICATE_MEMBER, json)
    }

    @Test
    fun `duplicate member with discarded nested object is rejected`() {
        val json = "{\"format\":\"${TravelExchangeContract.FORMAT_IDENTIFIER}\"," +
            "\"version\":1,\"exportedAt\":1,\"records\":[]," +
            "\"version\":{\"nested\":{\"deeper\":[1,2,3]}}}"
        assertError(TravelExchangeError.DUPLICATE_MEMBER, json)
    }

    @Test
    fun `quoted numbers and booleans are rejected`() {
        assertError(TravelExchangeError.INVALID_RECORD, journal(exportedAt = "\"1700000000000\""))
        assertError(TravelExchangeError.INVALID_RECORD, journal(record(date = "\"1704067200000\"")))
        assertError(TravelExchangeError.INVALID_RECORD, journal(record(rating = "\"5\"")))
        assertError(TravelExchangeError.INVALID_RECORD, journal(record(visited = "\"true\"")))
    }

    @Test
    fun `fractional exponent leading-zero and overflowing integers are rejected`() {
        for (token in listOf("1.5", "1e3", "1E+3", "-1", "9223372036854775808")) {
            assertError(TravelExchangeError.INVALID_RECORD, journal(record(date = token)))
        }
        for (token in listOf("01", "00")) {
            assertError(TravelExchangeError.INVALID_JSON, journal(record(date = token)))
        }
        for (token in listOf("1.0", "1e1", "999999999999999999999")) {
            assertError(TravelExchangeError.INVALID_RECORD, journal(record(rating = token)))
        }
        assertError(TravelExchangeError.INVALID_JSON, journal(record(rating = "06")))
        assertError(TravelExchangeError.INVALID_RECORD, journal(exportedAt = "1.0"))
        assertError(TravelExchangeError.INVALID_RECORD, journal(exportedAt = "1e3"))
        assertError(TravelExchangeError.INVALID_JSON, journal(exportedAt = "01"))
    }

    @Test
    fun `zero and negative dates are rejected`() {
        assertError(TravelExchangeError.INVALID_RECORD, journal(record(date = "0")))
        assertError(TravelExchangeError.INVALID_RECORD, journal(record(date = "-1")))
        assertError(TravelExchangeError.INVALID_RECORD, journal(exportedAt = "0"))
        assertError(TravelExchangeError.INVALID_RECORD, journal(exportedAt = "-1"))
    }

    @Test
    fun `positive dates are preserved exactly across the picker window`() {
        // v1 compatibility: the codec accepts any positive instant, including
        // non-midnight times and dates after the picker's 2100 window.
        val dates = listOf(
            1L,
            1_704_067_200_123L,
            VisitDate.PICKER_MAX,
            VisitDate.PICKER_MAX + 1,
        )
        for (date in dates) {
            val decoded = codec.decode(journal(record(date = date.toString())).toByteArray())
            assertEquals(date, decoded.records.single().visitedDate)
        }
    }

    @Test
    fun `rating boundaries and invalid ratings`() {
        assertEquals(0, codec.decode(journal(record(rating = "0")).toByteArray()).records.single().rating)
        assertEquals(5, codec.decode(journal(record(rating = "5")).toByteArray()).records.single().rating)
        for (token in listOf("-1", "6", "100", "2147483648")) {
            assertError(TravelExchangeError.INVALID_RECORD, journal(record(rating = token)))
        }
    }

    @Test
    fun `missing and null required values are rejected`() {
        assertError(
            TravelExchangeError.INVALID_RECORD,
            "{\"format\":\"${TravelExchangeContract.FORMAT_IDENTIFIER}\",\"version\":1,\"exportedAt\":1}",
        )
        assertError(
            TravelExchangeError.INVALID_RECORD,
            journal(record(notes = "null")),
        )
        assertError(
            TravelExchangeError.INVALID_RECORD,
            journal(record(visited = "null")),
        )
        assertError(
            TravelExchangeError.INVALID_RECORD,
            "{\"format\":\"${TravelExchangeContract.FORMAT_IDENTIFIER}\"," +
                "\"version\":null,\"exportedAt\":1,\"records\":[]}",
        )
    }

    @Test
    fun `visited false is rejected`() {
        assertError(TravelExchangeError.INVALID_RECORD, journal(record(visited = "false")))
    }

    @Test
    fun `malformed country codes are rejected`() {
        for (code in listOf("pt", "P", "PRT", "P1", "🇵🇹", "")) {
            assertError(TravelExchangeError.INVALID_RECORD, journal(record(code = code)))
        }
    }

    @Test
    fun `duplicate known and unknown codes are rejected`() {
        assertError(
            TravelExchangeError.DUPLICATE_CODE,
            journal(record(code = "PT") + "," + record(code = "PT")),
        )
        assertError(
            TravelExchangeError.DUPLICATE_CODE,
            journal(record(code = "ZZ") + "," + record(code = "ZZ")),
        )
    }

    @Test
    fun `unknown well-formed code is accepted by the codec`() {
        val decoded = codec.decode(journal(record(code = "ZZ")).toByteArray())
        assertEquals("ZZ", decoded.records.single().code)
    }

    @Test
    fun `additional fields and catalog injection are ignored`() {
        val json = journal(
            records = record(
                extra = "{\"name\":\"Injected\",\"region\":\"Nowhere\",\"flagEmoji\":\"X\",\"visited\":false}",
            ),
            extra = "{\"catalog\":{\"name\":\"Injected\"}}",
        )
        val decoded = codec.decode(json.toByteArray())
        assertEquals("PT", decoded.records.single().code)
        assertEquals(5, decoded.records.single().rating)
    }

    @Test
    fun `wrong format is rejected`() {
        assertError(TravelExchangeError.WRONG_FORMAT, journal(format = "\"other\""))
        assertError(
            TravelExchangeError.WRONG_FORMAT,
            "{\"version\":1,\"exportedAt\":1,\"records\":[]}",
        )
        assertError(
            TravelExchangeError.WRONG_FORMAT,
            journal(format = "1"),
        )
    }

    @Test
    fun `unsupported version is rejected regardless of member order`() {
        assertError(TravelExchangeError.UNSUPPORTED_VERSION, journal(version = "2"))
        assertError(
            TravelExchangeError.UNSUPPORTED_VERSION,
            "{\"records\":[${record()}],\"exportedAt\":1,\"version\":99," +
                "\"format\":\"${TravelExchangeContract.FORMAT_IDENTIFIER}\"}",
        )
        assertError(TravelExchangeError.UNSUPPORTED_VERSION, journal(version = "0"))
    }

    @Test
    fun `invalid version representation is rejected`() {
        assertError(TravelExchangeError.INVALID_RECORD, journal(version = "\"1\""))
        assertError(TravelExchangeError.INVALID_RECORD, journal(version = "1.0"))
        assertError(TravelExchangeError.INVALID_RECORD, journal(version = "true"))
        assertError(TravelExchangeError.INVALID_RECORD, journal(version = "9223372036854775808"))
    }

    @Test
    fun `root must be an object`() {
        assertError(TravelExchangeError.WRONG_FORMAT, "[]")
        assertError(TravelExchangeError.WRONG_FORMAT, "\"text\"")
    }

    @Test
    fun `comments trailing commas and trailing content are rejected`() {
        assertError(TravelExchangeError.INVALID_JSON, "// comment\n" + journal())
        assertError(TravelExchangeError.INVALID_JSON, journal().replace("]", ",]", ignoreCase = false))
        assertError(TravelExchangeError.INVALID_JSON, journal() + "{}")
        assertError(TravelExchangeError.INVALID_JSON, journal() + " \n x")
    }

    @Test
    fun `raw control characters and invalid escapes are rejected`() {
        assertError(TravelExchangeError.INVALID_JSON, journal(record(notes = "\"line\nbreak\"")))
        assertError(TravelExchangeError.INVALID_JSON, journal(record(notes = "\"tab\there\"")))
        assertError(TravelExchangeError.INVALID_JSON, journal(record(notes = "\"bad\\xescape\"")))
        assertError(TravelExchangeError.INVALID_JSON, journal(record(notes = "\"bad\\u12G4\"")))
        assertError(TravelExchangeError.INVALID_JSON, journal(record(notes = "\"dangling\\\"")))
    }

    @Test
    fun `unpaired escaped surrogates are rejected in values and keys`() {
        assertError(TravelExchangeError.INVALID_ENCODING, journal(record(notes = "\"\\uD83D\"")))
        assertError(TravelExchangeError.INVALID_ENCODING, journal(record(notes = "\"\\uDE00\"")))
        assertError(
            TravelExchangeError.INVALID_ENCODING,
            journal(extra = "{\"\\uD83D\":1}"),
        )
        val validPair = codec.decode(journal(record(notes = "\"\\uD83D\\uDE00\"")).toByteArray())
        assertEquals("\uD83D\uDE00", validPair.records.single().notes)
    }

    @Test
    fun `invalid unquoted literals are rejected including ignored properties`() {
        assertError(TravelExchangeError.INVALID_JSON, journal(record(visited = "tru")))
        assertError(TravelExchangeError.INVALID_JSON, journal(extra = "NaN"))
        assertError(TravelExchangeError.INVALID_JSON, journal(extra = "+1"))
        assertError(TravelExchangeError.INVALID_JSON, journal(extra = "01"))
        assertError(TravelExchangeError.INVALID_JSON, journal(extra = "Infinity"))
        assertError(TravelExchangeError.INVALID_JSON, journal(record(extra = "{\"x\":tru}")))
    }

    @Test
    fun `colons braces commas and escaped quotes inside notes do not affect structure`() {
        val notes = "a:b,{c}[d]\"e\\f\\\\g"
        val encoded = codec.encode(
            listOf(TravelExchangeRecord("PT", true, 1, notes, 0)),
            1,
        )
        val decoded = codec.decode(encoded)
        assertEquals(notes, decoded.records.single().notes)
    }

    @Test
    fun `record limit accepts 676 and rejects 677`() {
        val codes = (0 until 676).map { index ->
            String.format(Locale.ROOT, "%c%c", 'A' + index / 26, 'A' + index % 26)
        }
        val valid = journal(codes.joinToString(",") { record(code = it) })
        assertEquals(676, codec.decode(valid.toByteArray()).records.size)
        val tooMany = journal((codes + "ZZ").joinToString(",") { record(code = it) })
        assertError(TravelExchangeError.TOO_LARGE, tooMany)
    }

    @Test
    fun `nesting limit accepts 16 levels and rejects 17`() {
        val atLimit = (1..15).joinToString("") { "[" } + "0" + (1..15).joinToString("") { "]" }
        codec.decode(journal(extra = atLimit).toByteArray())
        val tooDeep = (1..16).joinToString("") { "[" } + "0" + (1..16).joinToString("") { "]" }
        assertError(TravelExchangeError.TOO_COMPLEX, journal(extra = tooDeep))
    }

    @Test
    fun `structural token budget rejects excessive complexity`() {
        val excessive = "[" + (1..17_000).joinToString(",") { "0" } + "]"
        assertError(TravelExchangeError.TOO_COMPLEX, journal(extra = excessive))
    }

    @Test
    fun `document size accepts the exact maximum and rejects one byte more`() {
        val base = journal().toByteArray()
        val padding = TravelExchangeContract.MAX_FILE_BYTES - base.size - ",\"pad\":\"\"".length
        val exact = journal().replace(
            "\"records\":[]",
            "\"pad\":\"${"a".repeat(padding)}\",\"records\":[]",
        ).toByteArray()
        assertEquals(TravelExchangeContract.MAX_FILE_BYTES, exact.size)
        codec.decode(exact)
        assertError(TravelExchangeError.TOO_LARGE, exact + byteArrayOf(' '.code.toByte()))
    }

    @Test
    fun `invalid final record invalidates the entire file`() {
        val validRecords = (1..50).joinToString(",") {
            record(code = String.format(Locale.ROOT, "%c%c", 'A' + it / 26, 'A' + it % 26))
        }
        assertError(
            TravelExchangeError.INVALID_RECORD,
            journal(validRecords + "," + record(code = "ZZ", rating = "9")),
        )
    }

    @Test
    fun `encode rejects invalid or duplicate records`() {
        try {
            codec.encode(
                listOf(TravelExchangeRecord("PT", true, 1, "ok", 5), TravelExchangeRecord("PT", true, 2, "ok", 5)),
                1,
            )
            fail("Expected duplicate code")
        } catch (failure: TravelExchangeException) {
            assertEquals(TravelExchangeError.DUPLICATE_CODE, failure.error)
        }
        try {
            codec.encode(listOf(TravelExchangeRecord("PT", true, 1, "ok", 6)), 1)
            fail("Expected invalid rating")
        } catch (failure: TravelExchangeException) {
            assertEquals(TravelExchangeError.INVALID_RECORD, failure.error)
        }
        try {
            codec.encode(listOf(TravelExchangeRecord("PT", true, 1, "\uD83D", 5)), 1)
            fail("Expected invalid unicode")
        } catch (failure: TravelExchangeException) {
            assertEquals(TravelExchangeError.INVALID_RECORD, failure.error)
        }
    }
}
