package com.yadaventerprise.phoneserver.data.modules.qr;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import java.util.regex.Pattern;

/** Input validation and bounded defaults for QR catalog entries. */
public final class QrPolicy {

    public static final int NAME_MAX = 80;
    public static final int CONTENT_MAX = 2048;
    public static final int MIN_SIZE = 256;
    public static final int MAX_SIZE = 1024;
    public static final int DEFAULT_SIZE = 700;
    public static final int DEFAULT_MARGIN = 2;
    public static final int MAX_MARGIN = 8;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private QrPolicy() {
    }

    public static boolean validId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    public static String normalizeName(String name) {
        String text = SystemLogSanitizer.sanitize(name == null ? "" : name).replaceAll("<[^>]*>", "").trim();
        return text.length() > NAME_MAX ? text.substring(0, NAME_MAX) : text;
    }

    /** Preserves QR content but removes control chars and bounds size. */
    public static String normalizeContent(String content) {
        if (content == null) return "";
        StringBuilder out = new StringBuilder(Math.min(content.length(), CONTENT_MAX));
        for (int i = 0; i < content.length() && out.length() < CONTENT_MAX; i++) {
            char c = content.charAt(i);
            if (c == '\n' || c == '\t' || c >= 0x20) out.append(c);
        }
        return out.toString().trim();
    }

    public static int clampSize(int size) {
        if (size <= 0) return DEFAULT_SIZE;
        return Math.max(MIN_SIZE, Math.min(MAX_SIZE, size));
    }

    public static int clampMargin(int margin) {
        if (margin < 0) return DEFAULT_MARGIN;
        return Math.min(MAX_MARGIN, margin);
    }
}
