package com.yadaventerprise.phoneserver.data.modules.clipboard;

import org.json.JSONObject;

/** Policy bounds for Clipboard Sync; disabled by default for privacy. */
public final class ClipboardConfig {

    public static final int MIN_CHARS = 100;
    public static final int MAX_CHARS = 4096;
    public static final int MIN_HISTORY = 5;
    public static final int MAX_HISTORY = 100;
    public static final int MIN_TTL_SECONDS = 30;
    public static final int MAX_TTL_SECONDS = 3600;

    public boolean enabled;
    public boolean allowRead = true;
    public boolean allowWrite = true;
    public int maxChars = 1000;
    public int historySize = 20;
    public int ttlSeconds = 300;

    public static ClipboardConfig fromJson(JSONObject json) {
        ClipboardConfig config = new ClipboardConfig();
        if (json == null) return config;
        config.enabled = json.optBoolean("enabled", false);
        config.allowRead = json.optBoolean("allowRead", true);
        config.allowWrite = json.optBoolean("allowWrite", true);
        config.maxChars = clamp(json.optInt("maxChars", config.maxChars), MIN_CHARS, MAX_CHARS);
        config.historySize = clamp(json.optInt("historySize", config.historySize),
                MIN_HISTORY, MAX_HISTORY);
        config.ttlSeconds = clamp(json.optInt("ttlSeconds", config.ttlSeconds),
                MIN_TTL_SECONDS, MAX_TTL_SECONDS);
        return config;
    }

    public JSONObject toJson() throws org.json.JSONException {
        return publicJson();
    }

    public JSONObject publicJson() throws org.json.JSONException {
        return new JSONObject()
                .put("enabled", enabled)
                .put("allowRead", allowRead)
                .put("allowWrite", allowWrite)
                .put("maxChars", maxChars)
                .put("historySize", historySize)
                .put("ttlSeconds", ttlSeconds);
    }

    public static ClipboardConfig copy(ClipboardConfig source) {
        if (source == null) return new ClipboardConfig();
        try { return fromJson(source.toJson()); } catch (Exception e) { return fromJson(null); }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
