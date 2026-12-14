package com.yadaventerprise.phoneserver.data.storage;

import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.net.Uri;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.security.PathGuard;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * App-private JSON store for SAF tree grants on removable storage volumes.
 *
 * The tree URI itself is not a secret, but it does carry access rights, so the
 * metadata file lives in the app-private file-management directory and the
 * persisted URI permission is checked again every time it is used. Revoked or
 * stale grants are never treated as valid.
 */
public final class ExternalStorageGrantStore {

    private final File metaFile;
    private final Object lock = new Object();

    public ExternalStorageGrantStore(File metaFile) {
        if (metaFile == null) throw new IllegalArgumentException("null grant file");
        this.metaFile = metaFile;
    }

    public static ExternalStorageGrantStore forContext(Context context) {
        return new ExternalStorageGrantStore(
                new File(SecurityPaths.fileManagementDir(context), "external-storage-grants.json"));
    }

    public List<ExternalStorageGrant> all() {
        synchronized (lock) {
            List<ExternalStorageGrant> out = readAll();
            Collections.sort(out, new Comparator<ExternalStorageGrant>() {
                @Override
                public int compare(ExternalStorageGrant a, ExternalStorageGrant b) {
                    String left = a == null ? "" : a.label;
                    String right = b == null ? "" : b.label;
                    return left.compareToIgnoreCase(right);
                }
            });
            return out;
        }
    }

    public ExternalStorageGrant get(String key) {
        if (key == null) return null;
        synchronized (lock) {
            for (ExternalStorageGrant grant : readAll()) {
                if (grant != null && key.equals(grant.key)) return grant;
            }
        }
        return null;
    }

    /** Saves or replaces the grant for a volume. Returns false for malformed input. */
    public boolean put(String key, String label, String treeUri) {
        if (!PathGuard.isValidSegment(key)) return false;
        if (treeUri == null || !treeUri.trim().startsWith("content://")) return false;
        synchronized (lock) {
            List<ExternalStorageGrant> grants = readAll();
            String safeLabel = label == null || label.trim().isEmpty() ? key : label.trim();
            ExternalStorageGrant replacement = new ExternalStorageGrant(key, safeLabel, treeUri.trim());
            boolean found = false;
            for (int i = 0; i < grants.size(); i++) {
                ExternalStorageGrant current = grants.get(i);
                if (current != null && key.equals(current.key)) {
                    grants.set(i, replacement);
                    found = true;
                    break;
                }
            }
            if (!found) grants.add(replacement);
            writeAll(grants);
            return true;
        }
    }

    public void remove(String key) {
        if (key == null) return;
        synchronized (lock) {
            List<ExternalStorageGrant> grants = readAll();
            for (int i = grants.size() - 1; i >= 0; i--) {
                ExternalStorageGrant current = grants.get(i);
                if (current != null && key.equals(current.key)) grants.remove(i);
            }
            writeAll(grants);
        }
    }

    /** True only while Android still gives this app a persisted read permission for the tree. */
    public boolean hasPermission(Context context, ExternalStorageGrant grant) {
        if (context == null || grant == null || grant.treeUri == null) return false;
        try {
            Uri target = Uri.parse(grant.treeUri);
            for (UriPermission permission : context.getContentResolver().getPersistedUriPermissions()) {
                if (permission != null && permission.isReadPermission()
                        && target.equals(permission.getUri())) {
                    return true;
                }
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /** Releases the persisted permission and forgets the saved grant. */
    public void forget(Context context, String key) {
        ExternalStorageGrant grant = get(key);
        if (grant != null && context != null && grant.treeUri != null) {
            try {
                Uri uri = Uri.parse(grant.treeUri);
                int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
                context.getContentResolver().releasePersistableUriPermission(uri, flags);
            } catch (SecurityException ignored) {
                // The permission may already have been revoked by Android.
            } catch (Exception ignored) {
            }
        }
        remove(key);
    }

    private List<ExternalStorageGrant> readAll() {
        List<ExternalStorageGrant> out = new ArrayList<ExternalStorageGrant>();
        try {
            JSONArray array = JsonStorage.readJsonArray(metaFile);
            for (int i = 0; i < array.length(); i++) {
                ExternalStorageGrant grant = ExternalStorageGrant.fromJson(array.optJSONObject(i));
                if (grant != null) out.add(grant);
            }
        } catch (Exception e) {
            // A corrupt metadata file is treated as no grants; the next save
            // replaces it atomically rather than propagating broken state.
        }
        return out;
    }

    private void writeAll(List<ExternalStorageGrant> grants) {
        try {
            JSONArray array = new JSONArray();
            for (ExternalStorageGrant grant : grants) {
                if (grant != null) array.put(grant.toJson());
            }
            JsonStorage.writeJsonArrayAtomic(metaFile, array, false);
            SecurityPaths.restrict(metaFile);
        } catch (Exception e) {
            throw new RuntimeException("could not save external storage grants", e);
        }
    }
}
