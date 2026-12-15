package com.tecruz.countrytracker.core.data.datasource

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import android.util.Log
import com.tecruz.countrytracker.core.data.database.CountryEntity
import java.io.IOException
import java.io.StringReader

/**
 * Utility class for loading country data from assets.
 */
object CountryDataLoader {

    private const val TAG = "CountryDataLoader"
    private const val ASSET_NAME = "countries_metadata.json"

    private const val FIELD_NAME = "name"
    private const val FIELD_REGION = "continent"
    private const val FIELD_FLAG = "flag"
    private val REQUIRED_FIELDS = setOf(FIELD_NAME, FIELD_REGION, FIELD_FLAG)

    /**
     * Load all country metadata from assets.
     *
     * Returns an empty list when the asset is unreadable, the JSON is malformed, or any entry is
     * missing required metadata, contains a non-string value, or repeats a country code. A
     * partial catalog is never returned.
     */
    fun loadCountriesFromAssets(context: Context): List<CountryEntity> {
        val jsonString = readAsset(context) ?: return emptyList()
        return decodeCountries(jsonString)?.sortedBy { it.name } ?: emptyList()
    }

    private fun readAsset(context: Context): String? = try {
        context.assets
            .open(ASSET_NAME)
            .bufferedReader()
            .use { it.readText() }
    } catch (e: IOException) {
        Log.e(TAG, "Failed to read $ASSET_NAME from assets", e)
        null
    }

    /**
     * Decodes the catalog with a streaming parser because [org.json.JSONObject] silently keeps
     * only the last value for a duplicate country code.
     */
    private fun decodeCountries(json: String): List<CountryEntity>? = try {
        JsonReader(StringReader(json)).use { reader ->
            readCatalog(reader)
        }
    } catch (e: IOException) {
        Log.e(TAG, "Failed to parse countries JSON", e)
        null
    } catch (e: IllegalStateException) {
        Log.e(TAG, "Unexpected countries JSON structure", e)
        null
    } catch (e: IllegalArgumentException) {
        // Malformed escapes (for example an invalid \u sequence) surface as
        // NumberFormatException, an IllegalArgumentException.
        Log.e(TAG, "Malformed countries JSON value", e)
        null
    }

    private fun readCatalog(reader: JsonReader): List<CountryEntity>? {
        val countries = mutableListOf<CountryEntity>()
        val seenCodes = HashSet<String>()
        reader.beginObject()
        while (reader.hasNext()) {
            val code = reader.nextName()
            val country = if (code.isBlank() || !seenCodes.add(code)) {
                Log.e(TAG, "Blank or duplicate country code in catalog: $code")
                null
            } else {
                decodeCountry(reader, code)
            }
            if (country == null) return null
            countries.add(country)
        }
        reader.endObject()
        if (reader.peek() != JsonToken.END_DOCUMENT) {
            Log.e(TAG, "Unexpected content after the country catalog")
            return null
        }
        return countries
    }

    private fun decodeCountry(reader: JsonReader, code: String): CountryEntity? {
        val metadata = mutableMapOf<String, String>()
        reader.beginObject()
        while (reader.hasNext()) {
            val field = reader.nextName()
            if (field in REQUIRED_FIELDS) {
                metadata[field] = readMetadataString(reader, code, field) ?: return null
            } else {
                reader.skipValue()
            }
        }
        reader.endObject()

        val name = metadata[FIELD_NAME]
        val region = metadata[FIELD_REGION]
        val flagEmoji = metadata[FIELD_FLAG]
        if (name.isNullOrBlank() || region.isNullOrBlank() || flagEmoji.isNullOrBlank()) {
            Log.e(TAG, "Missing required metadata for country code: $code")
            return null
        }
        return CountryEntity(code = code, name = name, region = region, flagEmoji = flagEmoji)
    }

    /**
     * `JSONObject.getString` coerces non-string values, so the token type is checked explicitly
     * to reject JSON nulls, numbers, booleans and containers.
     */
    private fun readMetadataString(reader: JsonReader, code: String, field: String): String? {
        if (reader.peek() != JsonToken.STRING) {
            Log.e(TAG, "Non-string $field for country code: $code")
            return null
        }
        return reader.nextString()
    }
}
