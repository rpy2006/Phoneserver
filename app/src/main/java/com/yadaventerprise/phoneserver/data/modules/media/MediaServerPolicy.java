package com.yadaventerprise.phoneserver.data.modules.media;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.util.MimeTypes;
import org.json.JSONObject;

/** Validation for playable media, playlist names, ids and stream tickets. */
public final class MediaServerPolicy {

    public static final int MAX_PLAYLIST_NAME = 80;
    public static final int MAX_PLAYLIST_ITEMS = 200;

    private MediaServerPolicy() {
    }

    /** Only browser-safe, inline-renderable audio/video/image files are indexed. */
    public static boolean isPlayableMime(String mime) {
        if (mime == null || mime.isEmpty()) return false;
        String normalized = mime.toLowerCase(java.util.Locale.US).trim();
        String category = MimeTypes.category(normalized);
        if (!"audio".equals(category) && !"videos".equals(category) && !"images".equals(category)) {
            return false;
        }
        return MimeTypes.isInlineSafe(normalized);
    }

    public static String mimeFor(String name, String storedMime) {
        if (storedMime != null && !storedMime.trim().isEmpty() && isPlayableMime(storedMime)) {
            return storedMime.trim().toLowerCase(java.util.Locale.US);
        }
        String guessed = MimeTypes.guess(name);
        return isPlayableMime(guessed) ? guessed : "";
    }

    public static String categoryFor(String mime) {
        return MimeTypes.category(mime);
    }

    public static String sanitizeId(String id) {
        String value = SystemLogSanitizer.sanitize(id == null ? "" : id.trim());
        return value.matches("[A-Za-z0-9_-]{1,80}") ? value : "";
    }

    public static boolean isValidFileIdForPlaylist(String fileId) {
        return fileId != null && fileId.equals(sanitizeId(fileId));
    }

    public static String sanitizeSecret(String secret) {
        if (secret == null) return "";
        String trimmed = secret.trim();
        return trimmed.matches("[a-f0-9]{32,128}") ? trimmed : "";
    }

    public static String normalizePlaylistName(String name) {
        String text = SystemLogSanitizer.sanitize(name == null ? "" : name.trim());
        return text.length() > MAX_PLAYLIST_NAME ? text.substring(0, MAX_PLAYLIST_NAME) : text;
    }

    public static JSONObject streamUrl(String fileId, long expiresAt, String signature) {
        JSONObject json = new JSONObject();
        try {
            json.put("url", "/media/stream?file=" + encode(fileId)
                    + "&exp=" + expiresAt + "&sig=" + encode(signature));
            json.put("expiresAt", expiresAt);
        } catch (Exception ignored) {
        }
        return json;
    }

    private static String encode(String value) {
        try {
            return java.net.URLEncoder.encode(value == null ? "" : value, "UTF-8");
        } catch (Exception ignored) {
            return "";
        }
    }
}
