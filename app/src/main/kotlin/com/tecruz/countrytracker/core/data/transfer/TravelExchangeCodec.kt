package com.tecruz.countrytracker.core.data.transfer

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * Strict v1 exchange codec.
 *
 * Import performs strict UTF-8 decoding, a bounded structural pre-scan, one non-lenient JSON
 * tree parse, recursive structural validation (including ignored members) and explicit
 * primitive/record validation. DTO decoding is never used to decide whether input is valid.
 */
@OptIn(ExperimentalSerializationApi::class)
class TravelExchangeCodec {

    private val strictJson = Json {
        isLenient = false
        allowComments = false
        allowTrailingComma = false
        allowSpecialFloatingPointValues = false
        coerceInputValues = false
        ignoreUnknownKeys = false
        explicitNulls = true
        maxNestingDepth = TravelExchangeContract.MAX_NESTING
    }

    private val encodeJson = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
        encodeDefaults = true
    }

    fun encode(records: List<TravelExchangeRecord>, exportedAt: Long): ByteArray {
        if (exportedAt <= 0) throw failure(TravelExchangeError.INVALID_RECORD)
        val sorted = records.sortedBy { it.code }
        var previousCode: String? = null
        for (record in sorted) {
            if (record.code == previousCode) throw failure(TravelExchangeError.DUPLICATE_CODE)
            previousCode = record.code
            if (!isValidRecord(record)) throw failure(TravelExchangeError.INVALID_RECORD)
        }
        val envelope = TravelExchangeV1(
            format = TravelExchangeContract.FORMAT_IDENTIFIER,
            version = TravelExchangeContract.VERSION,
            exportedAt = exportedAt,
            records = sorted,
        )
        val encoded = encodeJson.encodeToString(TravelExchangeV1.serializer(), envelope)
        val bytes = encoded.toByteArray(Charsets.UTF_8)
        if (bytes.size > TravelExchangeContract.MAX_FILE_BYTES) {
            throw failure(TravelExchangeError.TOO_LARGE)
        }
        return bytes
    }

    fun decode(bytes: ByteArray): TravelExchangeV1 {
        val text = decodeText(bytes)
        val colons = JsonStructuralCheck.scan(text)
        val root = parseTree(text)
        JsonStructuralCheck.validateDecodedTree(root, colons)
        if (root !is JsonObject) throw failure(TravelExchangeError.WRONG_FORMAT)
        return validateEnvelope(root)
    }

    private fun decodeText(bytes: ByteArray): String {
        if (bytes.size > TravelExchangeContract.MAX_FILE_BYTES) {
            throw failure(TravelExchangeError.TOO_LARGE)
        }
        val text = decodeUtf8(bytes)
        if (text.startsWith('\uFEFF')) throw failure(TravelExchangeError.INVALID_ENCODING)
        return text
    }

    @Suppress("TooGenericExceptionCaught") // Parser boundary: any parser failure is an invalid document.
    private fun parseTree(text: String) = try {
        strictJson.parseToJsonElement(text)
    } catch (failure: TravelExchangeException) {
        throw failure
    } catch (failure: Exception) {
        throw TravelExchangeException(TravelExchangeError.INVALID_JSON, failure)
    }

    private fun validateEnvelope(root: JsonObject): TravelExchangeV1 {
        validateFormat(root)
        validateVersion(root)
        val exportedAt = root.requirePositiveLong("exportedAt")
        val records = validateRecords(root)
        return TravelExchangeV1(
            format = TravelExchangeContract.FORMAT_IDENTIFIER,
            version = TravelExchangeContract.VERSION,
            exportedAt = exportedAt,
            records = records,
        )
    }

    private fun validateFormat(root: JsonObject) {
        val format = root["format"]
        if (format !is JsonPrimitive ||
            !format.isString ||
            format.content != TravelExchangeContract.FORMAT_IDENTIFIER
        ) {
            throw failure(TravelExchangeError.WRONG_FORMAT)
        }
    }

    private fun validateVersion(root: JsonObject) {
        val versionElement = root["version"]
        if (versionElement !is JsonPrimitive || versionElement.isString) {
            throw failure(TravelExchangeError.INVALID_RECORD)
        }
        val versionToken = versionElement.content
        val version = versionToken.toLongOrNull()
        if (version == null || !INTEGER_TOKEN.matches(versionToken)) {
            throw failure(TravelExchangeError.INVALID_RECORD)
        }
        if (version != TravelExchangeContract.VERSION.toLong()) {
            throw failure(TravelExchangeError.UNSUPPORTED_VERSION)
        }
    }

    private fun validateRecords(root: JsonObject): List<TravelExchangeRecord> {
        val recordsElement = root["records"] as? JsonArray
            ?: throw failure(TravelExchangeError.INVALID_RECORD)
        if (recordsElement.size > TravelExchangeContract.MAX_RECORDS) {
            throw failure(TravelExchangeError.TOO_LARGE)
        }
        val seenCodes = HashSet<String>()
        return recordsElement.map { validateRecordElement(it, seenCodes) }
    }

    private fun validateRecordElement(element: JsonElement, seenCodes: MutableSet<String>): TravelExchangeRecord {
        val recordObject = element as? JsonObject
            ?: throw failure(TravelExchangeError.INVALID_RECORD)
        val record = validateRecord(recordObject)
        if (!seenCodes.add(record.code)) throw failure(TravelExchangeError.DUPLICATE_CODE)
        return record
    }

    private fun validateRecord(record: JsonObject): TravelExchangeRecord {
        val code = record.requireString("code")
        if (!CODE_TOKEN.matches(code)) throw failure(TravelExchangeError.INVALID_RECORD)
        record.requireTrue("visited")
        val visitedDate = record.requirePositiveLong("visitedDate")
        val notes = record.requireString("notes")
        if (notes.length > MAX_NOTES_LENGTH) throw failure(TravelExchangeError.INVALID_RECORD)
        val rating = record.requireInteger("rating")
        if (rating !in MIN_RATING..MAX_RATING) throw failure(TravelExchangeError.INVALID_RECORD)
        return TravelExchangeRecord(
            code = code,
            visited = true,
            visitedDate = visitedDate,
            notes = notes,
            rating = rating.toInt(),
        )
    }

    private fun isValidRecord(record: TravelExchangeRecord): Boolean = CODE_TOKEN.matches(record.code) &&
        record.visited &&
        record.visitedDate > 0 &&
        record.notes.length <= MAX_NOTES_LENGTH &&
        record.notes.hasValidUnicode() &&
        record.rating in MIN_RATING..MAX_RATING

    private fun JsonObject.requireString(name: String): String {
        val primitive = this[name] as? JsonPrimitive
        if (primitive == null || !primitive.isString) {
            throw failure(TravelExchangeError.INVALID_RECORD)
        }
        return primitive.content
    }

    private fun JsonObject.requireTrue(name: String) {
        val primitive = this[name] as? JsonPrimitive
        if (primitive == null || primitive.isString || primitive.content != "true") {
            throw failure(TravelExchangeError.INVALID_RECORD)
        }
    }

    private fun JsonObject.requirePositiveLong(name: String): Long {
        val value = requireInteger(name)
        if (value <= 0) throw failure(TravelExchangeError.INVALID_RECORD)
        return value
    }

    /** Accepts only an unquoted, unsigned base-10 integer token without leading zeroes. */
    private fun JsonObject.requireInteger(name: String): Long {
        val primitive = this[name] as? JsonPrimitive
        if (primitive == null || primitive.isString) {
            throw failure(TravelExchangeError.INVALID_RECORD)
        }
        val token = primitive.content
        if (!INTEGER_TOKEN.matches(token)) throw failure(TravelExchangeError.INVALID_RECORD)
        return token.toLongOrNull() ?: throw failure(TravelExchangeError.INVALID_RECORD)
    }

    private fun decodeUtf8(bytes: ByteArray): String {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (failure: CharacterCodingException) {
            throw TravelExchangeException(TravelExchangeError.INVALID_ENCODING, failure)
        }
    }

    private fun String.hasValidUnicode(): Boolean {
        var index = 0
        while (index < length) {
            val character = this[index]
            when {
                character.isHighSurrogate() -> {
                    if (index + 1 >= length || !this[index + 1].isLowSurrogate()) return false
                    index += 2
                }
                character.isLowSurrogate() -> return false
                else -> index++
            }
        }
        return true
    }

    private fun failure(error: TravelExchangeError) = TravelExchangeException(error)

    private companion object {
        const val MAX_NOTES_LENGTH = 500
        const val MIN_RATING = 0
        const val MAX_RATING = 5
        val CODE_TOKEN = Regex("[A-Z]{2}")
        val INTEGER_TOKEN = Regex("(0|[1-9][0-9]*)")
    }
}
