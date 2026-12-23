package com.yadaventerprise.phoneserver.data.modules.clipboard;

import java.util.regex.Pattern;

/** Input bounds for clipboard text. */
public final class ClipboardPolicy {

    public static final String SOURCE_DEVICE = "device";
    public static final String SOURCE_API = "api";
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private ClipboardPolicy() {
    }

    public static boolean validId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    public static String normalizeText(String text, int maxChars) {
        if (text == null) return "";
        int limit = Math.max(ClipboardConfig.MIN_CHARS,
                Math.min(ClipboardConfig.MAX_CHARS, maxChars));
        StringBuilder out = new StringBuilder(Math.min(text.length(), limit));
        for (int i = 0; i < text.length() && out.length() < limit; i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\t' || c >= 0x20) out.append(c);
        }
        return out.toString();
    }

    public static String normalizeSource(String source) {
        if (SOURCE_DEVICE.equals(source)) return SOURCE_DEVICE;
        return SOURCE_API;
    }
}
