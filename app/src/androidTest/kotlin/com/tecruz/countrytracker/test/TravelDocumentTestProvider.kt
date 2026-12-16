package com.tecruz.countrytracker.test

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Test-only document provider backed by the instrumentation cache directory.
 *
 * It is declared only in `app/src/androidTest/AndroidManifest.xml`, so it can
 * never appear in a release artifact. Real `ContentResolver` streams and the
 * production [com.tecruz.countrytracker.core.data.datasource.SafDocumentStore]
 * are exercised against it.
 */
class TravelDocumentTestProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val directory = File(requireNotNull(context).cacheDir, DIRECTORY).apply { mkdirs() }
        val file = File(directory, uri.lastPathSegment ?: "document.json")
        val flags = if (mode.contains('w')) {
            ParcelFileDescriptor.MODE_WRITE_ONLY or
                ParcelFileDescriptor.MODE_CREATE or
                ParcelFileDescriptor.MODE_TRUNCATE
        } else {
            ParcelFileDescriptor.MODE_READ_ONLY
        }
        return ParcelFileDescriptor.open(file, flags)
    }

    override fun getType(uri: Uri): String = "application/json"

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        0

    companion object {
        private const val DIRECTORY = "travel-documents"
        private const val AUTHORITY = "com.tecruz.countrytracker.test.traveldocuments"

        fun uri(name: String): Uri = Uri.parse("content://$AUTHORITY/$name")
    }
}
