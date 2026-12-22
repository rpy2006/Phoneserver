package com.yadaventerprise.phoneserver.data.modules.notifications;

import org.json.JSONException;
import org.json.JSONObject;

/** Persistent policy for the Notification Hub. */
public class NotificationHubConfig {

    public static final String SEVERITY_INFO = "info";
    public static final String SEVERITY_WARNING = "warning";
    public static final String SEVERITY_CRITICAL = "critical";

    public static final int MIN_HISTORY = 20;
    public static final int MAX_HISTORY = 500;
    public static final int DEFAULT_HISTORY = 150;

    public boolean enabled = true;
    public boolean localEnabled = true;
    public boolean webhookEnabled = true;
    public boolean systemEventsEnabled = true;
    public String minSeverity = SEVERITY_INFO;
    public int maxHistory = DEFAULT_HISTORY;

    public static int rank(String severity) {
        if (SEVERITY_CRITICAL.equalsIgnoreCase(severity)) return 3;
        if (SEVERITY_WARNING.equalsIgnoreCase(severity)) return 2;
        if (SEVERITY_INFO.equalsIgnoreCase(severity)) return 1;
        return 0;
    }

    public static String normalizeSeverity(String value) {
        if (SEVERITY_CRITICAL.equalsIgnoreCase(value)) return SEVERITY_CRITICAL;
        if (SEVERITY_WARNING.equalsIgnoreCase(value)) return SEVERITY_WARNING;
        return SEVERITY_INFO;
    }

    public boolean allows(String severity) {
        return enabled && rank(severity) >= rank(minSeverity);
    }

    public JSONObject toJson() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("enabled", enabled);
        json.put("localEnabled", localEnabled);
        json.put("webhookEnabled", webhookEnabled);
        json.put("systemEventsEnabled", systemEventsEnabled);
        json.put("minSeverity", minSeverity);
        json.put("maxHistory", maxHistory);
        return json;
    }

    public static NotificationHubConfig fromJson(JSONObject json) {
        NotificationHubConfig config = new NotificationHubConfig();
        if (json == null) return config;
        config.enabled = json.optBoolean("enabled", config.enabled);
        config.localEnabled = json.optBoolean("localEnabled", config.localEnabled);
        config.webhookEnabled = json.optBoolean("webhookEnabled", config.webhookEnabled);
        config.systemEventsEnabled = json.optBoolean("systemEventsEnabled", config.systemEventsEnabled);
        config.minSeverity = normalizeSeverity(json.optString("minSeverity", config.minSeverity));
        config.maxHistory = Math.max(MIN_HISTORY,
                Math.min(MAX_HISTORY, json.optInt("maxHistory", DEFAULT_HISTORY)));
        return config;
    }

    public static NotificationHubConfig copy(NotificationHubConfig source) {
        if (source == null) return new NotificationHubConfig();
        NotificationHubConfig copy = new NotificationHubConfig();
        copy.enabled = source.enabled;
        copy.localEnabled = source.localEnabled;
        copy.webhookEnabled = source.webhookEnabled;
        copy.systemEventsEnabled = source.systemEventsEnabled;
        copy.minSeverity = source.minSeverity;
        copy.maxHistory = source.maxHistory;
        return copy;
    }
}
