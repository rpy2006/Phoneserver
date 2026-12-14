package com.yadaventerprise.phoneserver.data.storage;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import com.yadaventerprise.phoneserver.model.ExternalEntry;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Thin SAF/DocumentsContract reader for removable storage trees.
 *
 * All browsing uses the URI permission already granted by the user; no raw
 * filesystem paths are inferred from a tree URI.
 */
public final class ExternalDocumentSource {

    private static final String[] PROJECTION = new String[]{
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
    };

    private ExternalDocumentSource() {
    }

    public static String rootDocumentId(String treeUri) {
        return DocumentsContract.getTreeDocumentId(Uri.parse(treeUri));
    }

    public static ExternalEntry rootEntry(String treeUri, String label) {
        String rootId = rootDocumentId(treeUri);
        String name = label == null || label.trim().isEmpty() ? "External storage" : label;
        return new ExternalEntry(rootId, name, true, -1, -1);
    }

    public static Uri documentUri(String treeUri, String documentId) {
        if (documentId == null) throw new IllegalArgumentException("missing document id");
        return DocumentsContract.buildDocumentUriUsingTree(Uri.parse(treeUri), documentId);
    }

    public static InputStream open(Context context, String treeUri, ExternalEntry entry) throws Exception {
        if (context == null || entry == null) throw new IllegalArgumentException("missing document");
        InputStream in = context.getContentResolver().openInputStream(documentUri(treeUri, entry.documentId));
        if (in == null) throw new IllegalStateException("Could not open the external file");
        return in;
    }

    /** Lists direct children, directories first, without following symlinks outside the tree. */
    public static List<ExternalEntry> list(Context context, String treeUri, String parentId) throws Exception {
        if (context == null || treeUri == null || parentId == null) {
            throw new IllegalArgumentException("Missing tree access");
        }
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(Uri.parse(treeUri), parentId);
        boolean showHidden = ContentStore.getShowHiddenFiles(context);
        List<ExternalEntry> out = new ArrayList<ExternalEntry>();
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(children, PROJECTION, null, null, null);
            if (cursor == null) throw new IllegalStateException("The external storage did not return a listing");
            while (cursor.moveToNext()) {
                String id = readString(cursor, DocumentsContract.Document.COLUMN_DOCUMENT_ID);
                String name = readString(cursor, DocumentsContract.Document.COLUMN_DISPLAY_NAME);
                if (id == null || id.isEmpty()) continue;
                if (name == null || name.isEmpty()) name = "item";
                if (!showHidden && name.startsWith(".")) continue;
                String mime = readString(cursor, DocumentsContract.Document.COLUMN_MIME_TYPE);
                boolean dir = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)
                        || (mime != null && mime.endsWith("/directory"));
                long size = readLong(cursor, DocumentsContract.Document.COLUMN_SIZE);
                long modified = readLong(cursor, DocumentsContract.Document.COLUMN_LAST_MODIFIED);
                out.add(new ExternalEntry(id, name, dir, size, modified));
            }
        } finally {
            if (cursor != null) cursor.close();
        }
        Collections.sort(out, new Comparator<ExternalEntry>() {
            @Override
            public int compare(ExternalEntry a, ExternalEntry b) {
                if (a.isDir != b.isDir) return a.isDir ? -1 : 1;
                String left = a.name == null ? "" : a.name;
                String right = b.name == null ? "" : b.name;
                return left.compareToIgnoreCase(right);
            }
        });
        return out;
    }

    private static String readString(Cursor cursor, String column) {
        int index = cursor.getColumnIndex(column);
        if (index < 0 || cursor.isNull(index)) return null;
        return cursor.getString(index);
    }

    private static long readLong(Cursor cursor, String column) {
        int index = cursor.getColumnIndex(column);
        if (index < 0 || cursor.isNull(index)) return -1;
        return cursor.getLong(index);
    }
}
