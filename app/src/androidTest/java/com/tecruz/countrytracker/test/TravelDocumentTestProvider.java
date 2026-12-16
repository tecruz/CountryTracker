package com.tecruz.countrytracker.test;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Test-only document provider backed by the instrumentation cache directory.
 *
 * <p>It is declared only in {@code app/src/androidTest/AndroidManifest.xml}, so it can never
 * appear in a release artifact. Real {@code ContentResolver} streams and the production SAF
 * document store are exercised against it.
 *
 * <p>Android hosts the provider in the instrumentation package's own process, whose class path
 * contains only the test APK (the app APK and its Kotlin runtime are not visible there). It is
 * therefore written in plain Java and only touches framework classes: a Kotlin implementation
 * would fail at runtime with {@code NoClassDefFoundError: kotlin/jvm/internal/Intrinsics}.
 */
public final class TravelDocumentTestProvider extends ContentProvider {

    private static final String DIRECTORY = "travel-documents";
    private static final String AUTHORITY = "com.tecruz.countrytracker.test.traveldocuments";

    public static Uri uri(String name) {
        return Uri.parse("content://" + AUTHORITY + "/" + name);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Context context = getContext();
        File cacheDir = context == null ? null : context.getCacheDir();
        if (cacheDir == null) {
            throw new FileNotFoundException("No cache directory available for " + uri);
        }
        File directory = new File(cacheDir, DIRECTORY);
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new FileNotFoundException("Cannot create directory " + directory);
        }
        String name = uri.getLastPathSegment();
        File file = new File(directory, name == null ? "document.json" : name);
        int flags;
        if (mode != null && mode.contains("w")) {
            flags = ParcelFileDescriptor.MODE_WRITE_ONLY
                    | ParcelFileDescriptor.MODE_CREATE
                    | ParcelFileDescriptor.MODE_TRUNCATE;
        } else {
            flags = ParcelFileDescriptor.MODE_READ_ONLY;
        }
        return ParcelFileDescriptor.open(file, flags);
    }

    @Override
    public String getType(Uri uri) {
        return "application/json";
    }

    @Override
    public Cursor query(
            Uri uri,
            String[] projection,
            String selection,
            String[] selectionArgs,
            String sortOrder) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
