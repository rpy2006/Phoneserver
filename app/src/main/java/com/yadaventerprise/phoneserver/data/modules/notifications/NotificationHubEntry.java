package com.yadaventerprise.phoneserver.data.modules.notifications;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import org.json.JSONException;
import org.json.JSONObject;

/** One redacted, bounded notification delivery record. */
public class NotificationHubEntry {

    public String id = "";
    public long time;
    public String event = "";
    public String title = "";
    public String message = "";
    public String severity = NotificationHubConfig.SEVERITY_INFO;
    public boolean deliveredLocal;
    public boolean deliveredWebhook;
    public boolean loggedEvent;

    private static String clean(String value, int maxLength) {
        String sanitized = SystemLogSanitizer.sanitize(value == null ? "" : value.trim());
        return sanitized.length() > maxLength ? sanitized.substring(0, maxLength) : sanitized;
    }

    public static NotificationHubEntry create(String id, long time, String event,
                                              String title, String message, String severity) {
        NotificationHubEntry entry = new NotificationHubEntry();
        entry.id = clean(id, 64);
        entry.time = time;
        entry.event = clean(event, 64);
        entry.title = clean(title, 160);
        entry.message = clean(message, 800);
        entry.severity = NotificationHubConfig.normalizeSeverity(severity);
        return entry;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("id", id);
        json.put("time", time);
        json.put("event", event);
        json.put("title", title);
        json.put("message", message);
        json.put("severity", severity);
        json.put("deliveredLocal", deliveredLocal);
        json.put("deliveredWebhook", deliveredWebhook);
        json.put("loggedEvent", loggedEvent);
        return json;
    }

    public static NotificationHubEntry fromJson(JSONObject json) {
        if (json == null) return null;
        NotificationHubEntry entry = new NotificationHubEntry();
        entry.id = json.optString("id", "");
        entry.time = json.optLong("time", 0);
        entry.event = json.optString("event", "");
        entry.title = json.optString("title", "");
        entry.message = json.optString("message", "");
        entry.severity = NotificationHubConfig.normalizeSeverity(json.optString("severity", ""));
        entry.deliveredLocal = json.optBoolean("deliveredLocal", false);
        entry.deliveredWebhook = json.optBoolean("deliveredWebhook", false);
        entry.loggedEvent = json.optBoolean("loggedEvent", false);
        return entry;
    }
}
