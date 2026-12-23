package com.yadaventerprise.phoneserver.data.modules.notes;

import org.json.JSONObject;

/** Policy bounds for the Notes Server. */
public final class NotesConfig {

    public static final int MIN_NOTES = 20;
    public static final int MAX_NOTES = 1000;
    public static final int MIN_BODY_CHARS = 500;
    public static final int MAX_BODY_CHARS = 100_000;
    public static final int MIN_HISTORY = 5;
    public static final int MAX_HISTORY = 100;

    public boolean enabled = true;
    public int maxNotes = 200;
    public int maxBodyChars = 20_000;
    public int maxHistory = 30;

    public static NotesConfig fromJson(JSONObject json) {
        NotesConfig config = new NotesConfig();
        if (json == null) return config;
        config.enabled = json.optBoolean("enabled", config.enabled);
        config.maxNotes = clamp(json.optInt("maxNotes", config.maxNotes), MIN_NOTES, MAX_NOTES);
        config.maxBodyChars = clamp(json.optInt("maxBodyChars", config.maxBodyChars),
                MIN_BODY_CHARS, MAX_BODY_CHARS);
        config.maxHistory = clamp(json.optInt("maxHistory", config.maxHistory), MIN_HISTORY, MAX_HISTORY);
        return config;
    }

    public JSONObject toJson() throws org.json.JSONException {
        return publicJson();
    }

    /** No secret material is held in config; the public view is identical. */
    public JSONObject publicJson() throws org.json.JSONException {
        return new JSONObject()
                .put("enabled", enabled)
                .put("maxNotes", maxNotes)
                .put("maxBodyChars", maxBodyChars)
                .put("maxHistory", maxHistory);
    }

    public static NotesConfig copy(NotesConfig source) {
        if (source == null) return new NotesConfig();
        try { return fromJson(source.toJson()); } catch (Exception e) { return fromJson(null); }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
