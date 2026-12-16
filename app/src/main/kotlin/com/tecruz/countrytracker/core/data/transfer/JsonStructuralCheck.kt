package com.tecruz.countrytracker.core.data.transfer

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Bounded structural checking for the v1 exchange.
 *
 * [scan] is a linear pre-scan over decoded text. It counts structural punctuation outside
 * strings, tracks nesting and rejects raw control characters and invalid escapes before the
 * JSON tree is built.
 *
 * [validateDecodedTree] walks the bounded tree and compares the number of decoded object
 * members with the source's structural colon count. A duplicate member name - including an
 * escaped equivalent - collapses in the tree map, so the counts differ and the document is
 * rejected before any decoded value is trusted.
 */
object JsonStructuralCheck {

    private val NUMBER_TOKEN = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")

    private const val ESCAPE_PREFIX_LENGTH = 2
    private const val UNICODE_ESCAPE_LENGTH = 6
    private const val UNICODE_DIGIT_START = 2

    /** Returns the number of structural colons outside strings. */
    // A deliberately small linear scanner: one pass over characters with string/escape state.
    @Suppress("CyclomaticComplexMethod", "CognitiveComplexMethod", "NestedBlockDepth")
    fun scan(text: String): Int {
        var inString = false
        var depth = 0
        var maxDepth = 0
        var structuralTokens = 0
        var colons = 0
        var index = 0
        while (index < text.length) {
            val character = text[index]
            if (inString) {
                when {
                    character == '"' -> {
                        inString = false
                        index++
                    }
                    character == '\\' -> index = scanEscape(text, index)
                    character < ' ' -> invalidJson()
                    else -> index++
                }
            } else {
                when (character) {
                    '"' -> {
                        inString = true
                        index++
                    }
                    '{', '[' -> {
                        depth++
                        maxDepth = maxOf(maxDepth, depth)
                        structuralTokens++
                        index++
                    }
                    '}', ']' -> {
                        depth--
                        if (depth < 0) invalidJson()
                        structuralTokens++
                        index++
                    }
                    ',', ':' -> {
                        if (character == ':') colons++
                        structuralTokens++
                        index++
                    }
                    else -> index++
                }
            }
            if (maxDepth > TravelExchangeContract.MAX_NESTING) tooComplex()
            if (structuralTokens > TravelExchangeContract.MAX_STRUCTURAL_TOKENS) tooComplex()
        }
        if (inString || depth != 0) invalidJson()
        return colons
    }

    private fun scanEscape(text: String, index: Int): Int {
        if (index + 1 >= text.length) invalidJson()
        return when (text[index + 1]) {
            '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> index + ESCAPE_PREFIX_LENGTH
            'u' -> {
                if (index + UNICODE_ESCAPE_LENGTH - 1 >= text.length) invalidJson()
                for (offset in UNICODE_DIGIT_START until UNICODE_ESCAPE_LENGTH) {
                    if (!text[index + offset].isHexDigit()) invalidJson()
                }
                index + UNICODE_ESCAPE_LENGTH
            }
            else -> invalidJson()
        }
    }

    /** Validates every decoded node, including ignored members, against [sourceColons]. */
    fun validateDecodedTree(root: JsonElement, sourceColons: Int) {
        var decodedMembers = 0

        fun visit(element: JsonElement) {
            when (element) {
                is JsonObject -> {
                    decodedMembers += element.size
                    for ((key, value) in element) {
                        requireValidString(key)
                        visit(value)
                    }
                }
                is JsonArray -> element.forEach(::visit)
                is JsonPrimitive -> when {
                    element is JsonNull -> Unit
                    element.isString -> requireValidString(element.content)
                    else -> if (!isValidUnquotedPrimitive(element.content)) invalidJson()
                }
            }
        }

        visit(root)
        if (decodedMembers != sourceColons) throw TravelExchangeException(TravelExchangeError.DUPLICATE_MEMBER)
    }

    private fun isValidUnquotedPrimitive(token: String): Boolean =
        token == "true" || token == "false" || token == "null" || NUMBER_TOKEN.matches(token)

    private fun requireValidString(value: String) {
        var index = 0
        while (index < value.length) {
            val character = value[index]
            when {
                character.isHighSurrogate() -> {
                    if (index + 1 >= value.length || !value[index + 1].isLowSurrogate()) invalidEncoding()
                    index += 2
                }
                character.isLowSurrogate() -> invalidEncoding()
                else -> index++
            }
        }
    }

    private fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    private fun invalidJson(): Nothing = throw TravelExchangeException(TravelExchangeError.INVALID_JSON)

    private fun invalidEncoding(): Nothing = throw TravelExchangeException(TravelExchangeError.INVALID_ENCODING)

    private fun tooComplex(): Nothing = throw TravelExchangeException(TravelExchangeError.TOO_COMPLEX)
}
