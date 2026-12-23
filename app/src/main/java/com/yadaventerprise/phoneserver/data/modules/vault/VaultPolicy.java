package com.yadaventerprise.phoneserver.data.modules.vault;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Input bounds and sanitization for vault entries. */
public final class VaultPolicy {

    public static final int MIN_PASSPHRASE_CHARS = 12;
    public static final int MAX_PASSPHRASE_CHARS = 256;
    public static final int TITLE_MAX = 120;
    public static final int USERNAME_MAX = 160;
    public static final int URL_MAX = 500;
    public static final int TAGS_MAX = 200;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Pattern URL = Pattern.compile("(?i)^https?://[^\\s<>\"']+$");

    private VaultPolicy() {
    }

    public static boolean validId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    public static String normalizePassphrase(String passphrase) {
        if (passphrase == null) return "";
        if (passphrase.length() < MIN_PASSPHRASE_CHARS || passphrase.length() > MAX_PASSPHRASE_CHARS) {
            return "";
        }
        return passphrase;
    }

    public static String normalizeTitle(String title) {
        String text = SystemLogSanitizer.sanitize(title == null ? "" : title)
                .replaceAll("<[^>]*>", "").trim();
        return text.length() > TITLE_MAX ? text.substring(0, TITLE_MAX) : text;
    }

    public static String normalizeUsername(String username) {
        String text = SystemLogSanitizer.sanitize(username == null ? "" : username)
                .replaceAll("<[^>]*>", "").trim();
        return text.length() > USERNAME_MAX ? text.substring(0, USERNAME_MAX) : text;
    }

    /** Only HTTP(S) URLs are accepted, blocking javascript:/data:/file: schemes. */
    public static String normalizeUrl(String url) {
        String text = url == null ? "" : url.trim();
        if (text.isEmpty() || text.length() > URL_MAX) return "";
        return URL.matcher(text).matches() ? text : "";
    }

    public static String normalizeTags(String tags) {
        if (tags == null || tags.trim().isEmpty()) return "";
        String cleaned = SystemLogSanitizer.sanitize(tags).replaceAll("<[^>]*>", "");
        Set<String> unique = new LinkedHashSet<>();
        for (String part : cleaned.split(",")) {
            String tag = part.trim().toLowerCase(Locale.US).replaceAll("[^a-z0-9 _-]", "").trim();
            if (tag.length() > 24) tag = tag.substring(0, 24);
            if (!tag.isEmpty()) unique.add(tag);
            if (unique.size() >= 8) break;
        }
        StringBuilder out = new StringBuilder();
        for (String tag : unique) {
            if (out.length() > 0) out.append(',');
            out.append(tag);
        }
        String result = out.toString();
        return result.length() > TAGS_MAX ? result.substring(0, TAGS_MAX) : result;
    }

    /** Preserves secret characters exactly while capping length. */
    public static String normalizeSecret(String secret, int maxChars) {
        if (secret == null) return "";
        int limit = Math.max(VaultConfig.MIN_SECRET_CHARS,
                Math.min(VaultConfig.MAX_SECRET_CHARS, maxChars));
        String bounded = secret.length() > limit ? secret.substring(0, limit) : secret;
        return bounded.replace("\r", "").replace("\0", "");
    }

    public static String normalizeNotes(String notes, int maxChars) {
        if (notes == null) return "";
        int limit = Math.max(VaultConfig.MIN_SECRET_CHARS,
                Math.min(VaultConfig.MAX_SECRET_CHARS, maxChars));
        StringBuilder out = new StringBuilder(Math.min(notes.length(), limit));
        for (int i = 0; i < notes.length() && out.length() < limit; i++) {
            char c = notes.charAt(i);
            if (c == '\n' || c == '\t' || c >= 0x20) out.append(c);
        }
        return out.toString();
    }

    public static List<String> tagList(String tags) {
        List<String> out = new ArrayList<>();
        if (tags == null || tags.isEmpty()) return out;
        for (String tag : tags.split(",")) if (!tag.isEmpty()) out.add(tag);
        return out;
    }
}
