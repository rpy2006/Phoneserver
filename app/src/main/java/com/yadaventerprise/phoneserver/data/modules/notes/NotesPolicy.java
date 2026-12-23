package com.yadaventerprise.phoneserver.data.modules.notes;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Input normalization and bounds for notes. */
public final class NotesPolicy {

    public static final int TITLE_MAX = 140;
    public static final int TAGS_MAX = 300;
    public static final int TAG_COUNT_MAX = 8;
    public static final int TAG_LENGTH_MAX = 28;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private NotesPolicy() {
    }

    public static boolean validId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    public static String normalizeTitle(String title) {
        String text = SystemLogSanitizer.sanitize(title == null ? "" : title)
                .replaceAll("<[^>]*>", "").trim();
        return text.length() > TITLE_MAX ? text.substring(0, TITLE_MAX) : text;
    }

    public static String normalizeTags(String tags) {
        if (tags == null || tags.trim().isEmpty()) return "";
        String cleaned = SystemLogSanitizer.sanitize(tags).replaceAll("<[^>]*>", "");
        Set<String> unique = new LinkedHashSet<>();
        for (String part : cleaned.split(",")) {
            String tag = part.trim().toLowerCase(Locale.US);
            if (tag.isEmpty()) continue;
            tag = tag.replaceAll("[^a-z0-9 _-]", "").trim();
            if (tag.length() > TAG_LENGTH_MAX) tag = tag.substring(0, TAG_LENGTH_MAX);
            if (!tag.isEmpty()) unique.add(tag);
            if (unique.size() >= TAG_COUNT_MAX) break;
        }
        StringBuilder out = new StringBuilder();
        for (String tag : unique) {
            if (out.length() > 0) out.append(',');
            out.append(tag);
            if (out.length() > TAGS_MAX) break;
        }
        String result = out.toString();
        return result.length() > TAGS_MAX ? result.substring(0, TAGS_MAX) : result;
    }

    /** Preserves user text exactly (including password-like words) while bounding size. */
    public static String normalizeBody(String body, int maxChars) {
        if (body == null) return "";
        int limit = Math.max(NotesConfig.MIN_BODY_CHARS, Math.min(NotesConfig.MAX_BODY_CHARS, maxChars));
        StringBuilder out = new StringBuilder(Math.min(body.length(), limit));
        for (int i = 0; i < body.length() && out.length() < limit; i++) {
            char c = body.charAt(i);
            if (c == '\n' || c == '\t' || c >= 0x20) out.append(c);
        }
        return out.toString();
    }

    public static List<String> tagList(String tags) {
        List<String> out = new ArrayList<>();
        if (tags == null || tags.isEmpty()) return out;
        for (String tag : tags.split(",")) {
            if (!tag.isEmpty()) out.add(tag);
        }
        return out;
    }

    public static String sanitizeQuery(String query) {
        String cleaned = SystemLogSanitizer.sanitize(query == null ? "" : query).trim();
        return cleaned.length() > 100 ? cleaned.substring(0, 100) : cleaned;
    }
}
