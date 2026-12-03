package com.yadaventerprise.phoneserver.data.watchdog;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import org.json.JSONObject;

/** One bounded watchdog history record, newest first in storage. */
public class WatchdogHistoryEntry {

    public static final String EVENT_CHECK = "check";
    public static final String EVENT_FAILURE = "failure";
    public static final String EVENT_RECOVERY_STARTED = "recovery_started";
    public static final String EVENT_RECOVERED = "recovered";
    public static final String EVENT_RECOVERY_FAILED = "recovery_failed";
    public static final String EVENT_DISABLED = "disabled";

    public long time;
    public String event = EVENT_CHECK;
    public boolean success;
    public String message = "";
    public String error = "";
    public int attempt;
    public int maxRetries;
    public long latencyMillis;
    public boolean serverRunning;
    public boolean desiredRunning;

    public JSONObject toJson() throws Exception {
        JSONObject json = new JSONObject();
        json.put("time", time);
        json.put("event", event == null ? EVENT_CHECK : event);
        json.put("success", success);
        json.put("message", SystemLogSanitizer.sanitize(message));
        json.put("error", SystemLogSanitizer.sanitize(error));
        json.put("attempt", attempt);
        json.put("maxRetries", maxRetries);
        json.put("latencyMillis", latencyMillis);
        json.put("serverRunning", serverRunning);
        json.put("desiredRunning", desiredRunning);
        return json;
    }

    public static WatchdogHistoryEntry fromJson(JSONObject json) {
        WatchdogHistoryEntry entry = new WatchdogHistoryEntry();
        if (json == null) return entry;
        entry.time = json.optLong("time");
        entry.event = json.optString("event", EVENT_CHECK);
        entry.success = json.optBoolean("success");
        entry.message = SystemLogSanitizer.sanitize(json.optString("message"));
        entry.error = SystemLogSanitizer.sanitize(json.optString("error"));
        entry.attempt = Math.max(0, json.optInt("attempt"));
        entry.maxRetries = Math.max(0, json.optInt("maxRetries"));
        entry.latencyMillis = Math.max(0, json.optLong("latencyMillis"));
        entry.serverRunning = json.optBoolean("serverRunning");
        entry.desiredRunning = json.optBoolean("desiredRunning");
        return entry;
    }
}
