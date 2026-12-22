package com.yadaventerprise.phoneserver.data.modules.status;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import org.json.JSONException;
import org.json.JSONObject;

/** Persisted configuration for the public status page. */
public class StatusPageConfig {

    public static final int MIN_REFRESH_SECONDS = 30;
    public static final int MAX_REFRESH_SECONDS = 600;
    public static final int MIN_SAMPLE_INTERVAL_SECONDS = 60;
    public static final int MAX_SAMPLE_INTERVAL_SECONDS = 3600;
    public static final int MIN_SAMPLES = 24;
    public static final int MAX_SAMPLES = 288;
    public static final int MIN_INCIDENTS = 10;
    public static final int MAX_INCIDENTS = 100;

    public boolean publicVisible = true;
    public String title = "PhoneServer Status";
    public int refreshSeconds = 60;
    public int sampleIntervalSeconds = 300;
    public int maxSamples = 144;
    public int maxIncidents = 50;

    public JSONObject toJson() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("publicVisible", publicVisible);
        json.put("title", title);
        json.put("refreshSeconds", refreshSeconds);
        json.put("sampleIntervalSeconds", sampleIntervalSeconds);
        json.put("maxSamples", maxSamples);
        json.put("maxIncidents", maxIncidents);
        return json;
    }

    public static StatusPageConfig fromJson(JSONObject json) {
        StatusPageConfig config = new StatusPageConfig();
        if (json == null) return config;
        config.publicVisible = json.optBoolean("publicVisible", config.publicVisible);
        String title = SystemLogSanitizer.sanitize(json.optString("title", config.title)).trim();
        if (!title.isEmpty()) config.title = title.substring(0, Math.min(80, title.length()));
        config.refreshSeconds = clamp(json.optInt("refreshSeconds", config.refreshSeconds),
                MIN_REFRESH_SECONDS, MAX_REFRESH_SECONDS);
        config.sampleIntervalSeconds = clamp(json.optInt("sampleIntervalSeconds", config.sampleIntervalSeconds),
                MIN_SAMPLE_INTERVAL_SECONDS, MAX_SAMPLE_INTERVAL_SECONDS);
        config.maxSamples = clamp(json.optInt("maxSamples", config.maxSamples), MIN_SAMPLES, MAX_SAMPLES);
        config.maxIncidents = clamp(json.optInt("maxIncidents", config.maxIncidents), MIN_INCIDENTS, MAX_INCIDENTS);
        return config;
    }

    public static StatusPageConfig copy(StatusPageConfig source) {
        if (source == null) return new StatusPageConfig();
        StatusPageConfig copy = new StatusPageConfig();
        copy.publicVisible = source.publicVisible;
        copy.title = source.title;
        copy.refreshSeconds = source.refreshSeconds;
        copy.sampleIntervalSeconds = source.sampleIntervalSeconds;
        copy.maxSamples = source.maxSamples;
        copy.maxIncidents = source.maxIncidents;
        return copy;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
