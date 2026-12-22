package io.github.granuch.tomesmith.data;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;

/**
 * Answers like FBReader 3.1.7, from another process and another app. In Java, because the test APK has
 * no Kotlin library of its own. The call "set" with lines like "sha1 read total time" fills it.
 */
public class FakeFbReaderProvider extends ContentProvider {
    private SharedPreferences store() {
        return getContext().getSharedPreferences("books", Context.MODE_PRIVATE);
    }

    private String[] line(int id) {
        return store().getString("lines", "").split("\n")[id].split(" ");
    }

    @Override public Bundle call(String method, String lines, Bundle extras) {
        store().edit().putString("lines", lines).commit();
        return null;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] arguments, String order) {
        MatrixCursor values = new MatrixCursor(new String[] {"value"});
        switch (uri.getLastPathSegment()) {
            case "list_books_recently_opened":
                String lines = store().getString("lines", "");
                for (int i = 0; i < lines.split("\n").length && !lines.isEmpty(); i++) {
                    values.addRow(new Object[] {"<?xml version='1.1' encoding='UTF-8'?><entry>\n<id state=\"0\">\n" + i + "</id>"
                        + "<progress numerator=\"" + line(i)[1] + "\" denominator=\"" + line(i)[2] + "\"/>\n</entry>"});
                }
                return values;
            case "list_hashes_for_book":
                values.addRow(new Object[] {line(Integer.parseInt(arguments[0].replaceAll("(?s).*<id state=\"0\">\\s*(\\d+).*", "$1")))[0]});
                return values;
            case "latest_open_timestamp":
                values.addRow(new Object[] {line(Integer.parseInt(arguments[0]))[3]});
                return values;
            default:
                MatrixCursor error = new MatrixCursor(new String[] {"error", "message"});
                error.addRow(new Object[] {"Exception", "Unsupported query URI: " + uri});
                return error;
        }
    }

    @Override public boolean onCreate() {
        return true;
    }

    @Override public String getType(Uri uri) {
        return null;
    }

    @Override public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Tomesmith must only read");
    }

    @Override public int delete(Uri uri, String selection, String[] arguments) {
        throw new UnsupportedOperationException("Tomesmith must only read");
    }

    @Override public int update(Uri uri, ContentValues values, String selection, String[] arguments) {
        throw new UnsupportedOperationException("Tomesmith must only read");
    }
}
