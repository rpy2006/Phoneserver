package com.yadaventerprise.phoneserver.data.storage;

import com.yadaventerprise.phoneserver.security.PathGuard;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

/** Pure helpers for external-storage paths and URL encoding. */
public final class ExternalStoragePaths {

    private ExternalStoragePaths() {
    }

    /** Joins a safe relative folder and a display name, returning null when unsafe. */
    public static String join(String folder, String displayName) {
        if (displayName == null || displayName.trim().isEmpty()) return null;
        String safeFolder = PathGuard.normalizeRelative(folder);
        if (safeFolder == null) return null;
        String safeName = PathGuard.sanitizeFileName(displayName);
        if (!PathGuard.isValidSegment(safeName)) return null;
        return safeFolder.isEmpty() ? safeName : safeFolder + "/" + safeName;
    }

    /** Percent-encodes a relative /files path one segment at a time (spaces become %20). */
    public static String encodeRelativePath(String relativePath) {
        String safe = PathGuard.normalizeRelative(relativePath);
        if (safe == null || safe.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        String[] parts = safe.split("/");
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) out.append('/');
            out.append(encodeSegment(parts[i]));
        }
        return out.toString();
    }

    private static String encodeSegment(String segment) {
        try {
            return URLEncoder.encode(segment, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }
}
