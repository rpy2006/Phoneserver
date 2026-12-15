package com.yadaventerprise.phoneserver.data.sync;

import com.yadaventerprise.phoneserver.data.sync.WebDavSyncClient.RemoteEntry;
import java.io.File;
import java.net.URI;

/** Pure-JVM helpers shared by the sync engine and its tests. */
public final class SyncSupport {

    public static final int MAX_FILES_PER_RUN = 5000;
    public static final long MAX_FILE_BYTES = 512L * 1024 * 1024;
    public static final int MAX_DEPTH = 16;

    private SyncSupport() {
    }

    /** Coarse local change signature: size plus last-modified time. */
    public static String localSignature(File file) {
        if (file == null || !file.exists() || !file.isFile()) return "";
        return "size:" + file.length() + ":mod:" + file.lastModified();
    }

    /** ETag when the server supplies one, otherwise size plus server modification time. */
    public static String remoteSignature(RemoteEntry entry) {
        if (entry == null) return "";
        if (entry.etag != null && !entry.etag.trim().isEmpty()) return entry.etag.trim();
        String modified = entry.modified == null ? "" : entry.modified.trim();
        return "size:" + Math.max(0L, entry.size) + ":mod:" + modified;
    }

    public static boolean same(String a, String b) {
        if (a == null) a = "";
        if (b == null) b = "";
        return a.equals(b);
    }

    /**
     * A local-only file is uploaded unless the config is download-only, or an
     * unchanged baseline proves the remote copy was deleted intentionally.
     */
    public static boolean uploadsLocalOnlyFile(String mode, boolean hasUnchangedBaseline) {
        return !hasUnchangedBaseline && !SyncConfig.MODE_DOWNLOAD.equals(mode);
    }

    /** Validates a configured WebDAV collection URL. Credentials must not be embedded in it. */
    public static String validateWebDavUrl(String raw) {
        if (raw == null) throw new IllegalArgumentException("WebDAV URL is required");
        String value = raw.trim();
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        URI uri;
        try {
            uri = new URI(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid WebDAV URL");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.US);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new IllegalArgumentException("WebDAV URL must use http:// or https://");
        }
        if (uri.getHost() == null || uri.getHost().trim().isEmpty()) {
            throw new IllegalArgumentException("WebDAV URL must include a host");
        }
        if (uri.getUserInfo() != null) {
            throw new IllegalArgumentException("Do not embed credentials in the WebDAV URL");
        }
        if (uri.getFragment() != null) {
            throw new IllegalArgumentException("WebDAV URL must not contain a fragment");
        }
        return value;
    }

    public static String joinRelative(String parent, String child) {
        String p = parent == null ? "" : WebDavSyncClient.normalize(parent);
        String c = child == null ? "" : WebDavSyncClient.normalize(child);
        if (c.isEmpty()) return p;
        return p.isEmpty() ? c : p + "/" + c;
    }

    public static String parentRelative(String relative) {
        if (relative == null) return "";
        int slash = relative.lastIndexOf('/');
        return slash < 0 ? "" : relative.substring(0, slash);
    }

    public static String conflictName(String name) {
        if (name == null || name.trim().isEmpty()) return "conflict-" + System.currentTimeMillis();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        return base + " (conflict-" + System.currentTimeMillis() + ")" + ext;
    }

    public static boolean isTooDeep(String relative) {
        String value = relative == null ? "" : WebDavSyncClient.normalize(relative);
        if (value.isEmpty()) return false;
        return WebDavSyncClient.normalize(value).split("/").length > MAX_DEPTH;
    }

    public static String safeMessage(String message) {
        if (message == null || message.trim().isEmpty()) return "Sync failed";
        String value = message.trim();
        return value.length() > 300 ? value.substring(0, 300) + "..." : value;
    }
}
