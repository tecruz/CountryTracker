package com.tecruz.countrytracker.core.data.transfer

import kotlinx.serialization.Serializable

/**
 * Version 1 exchange envelope.
 *
 * The format identifier and version are validated before record semantics. Additional members
 * are ignored only after strict structural validation.
 */
@Serializable
data class TravelExchangeV1(
    val format: String,
    val version: Int,
    val exportedAt: Long,
    val records: List<TravelExchangeRecord>,
)

/** Version 1 record. Imported records always describe a visit (`visited = true`). */
@Serializable
data class TravelExchangeRecord(
    val code: String,
    val visited: Boolean,
    val visitedDate: Long,
    val notes: String,
    val rating: Int,
)

/** Stable v1 interchange contract constants. */
object TravelExchangeContract {
    const val FORMAT_IDENTIFIER = "com.tecruz.countrytracker.travel-records"
    const val VERSION = 1
    const val MEDIA_TYPE = "application/json"
    const val FILE_EXTENSION = ".json"

    /** 3 MiB. */
    const val MAX_FILE_BYTES = 3_145_728
    const val MAX_RECORDS = 676
    const val MAX_NESTING = 16
    const val MAX_STRUCTURAL_TOKENS = 16_384
}

/** Stable failure categories of the exchange codec. */
enum class TravelExchangeError {
    TOO_LARGE,
    INVALID_ENCODING,
    INVALID_JSON,
    TOO_COMPLEX,
    WRONG_FORMAT,
    UNSUPPORTED_VERSION,
    INVALID_RECORD,
    DUPLICATE_CODE,
    DUPLICATE_MEMBER,
}

/**
 * Codec failure carrying only a category.
 *
 * Parser exceptions are deliberately not retained as a cause or message: they can contain
 * document excerpts. Diagnostics see [error] only.
 */
class TravelExchangeException(val error: TravelExchangeError) : Exception(error.name)
