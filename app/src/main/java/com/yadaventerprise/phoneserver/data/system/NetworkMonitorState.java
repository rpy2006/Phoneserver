package com.yadaventerprise.phoneserver.data.system;

import org.json.JSONObject;

/** Persisted diagnostics for network monitoring/reconnection (no secrets). */
public class NetworkMonitorState {
    public String lastNetworkType = "unknown";
    public String lastNetworkStatus = "unknown"; // available|lost|unavailable|unknown
    public long lastChangeMillis;
    public long lastReconnectAttemptMillis;
    public long lastReconnectSuccessMillis;
    public int reconnectAttemptCount;
    public int reconnectFailureCount;
    public String lastReconnectError = "";
    public boolean reconnectPaused;

    public JSONObject toJson() throws Exception {
        JSONObject j = new JSONObject();
        j.put("lastNetworkType", lastNetworkType == null ? "unknown" : lastNetworkType);
        j.put("lastNetworkStatus", lastNetworkStatus == null ? "unknown" : lastNetworkStatus);
        j.put("lastChangeMillis", lastChangeMillis);
        j.put("lastReconnectAttemptMillis", lastReconnectAttemptMillis);
        j.put("lastReconnectSuccessMillis", lastReconnectSuccessMillis);
        j.put("reconnectAttemptCount", reconnectAttemptCount);
        j.put("reconnectFailureCount", reconnectFailureCount);
        j.put("lastReconnectError", lastReconnectError == null ? "" : lastReconnectError);
        j.put("reconnectPaused", reconnectPaused);
        return j;
    }

    public static NetworkMonitorState fromJson(JSONObject j) {
        NetworkMonitorState s = new NetworkMonitorState();
        if (j == null) return s;
        s.lastNetworkType = j.optString("lastNetworkType", "unknown");
        s.lastNetworkStatus = j.optString("lastNetworkStatus", "unknown");
        s.lastChangeMillis = j.optLong("lastChangeMillis", 0);
        s.lastReconnectAttemptMillis = j.optLong("lastReconnectAttemptMillis", 0);
        s.lastReconnectSuccessMillis = j.optLong("lastReconnectSuccessMillis", 0);
        s.reconnectAttemptCount = Math.max(0, j.optInt("reconnectAttemptCount", 0));
        s.reconnectFailureCount = Math.max(0, j.optInt("reconnectFailureCount", 0));
        s.lastReconnectError = SystemLogSanitizer.sanitize(j.optString("lastReconnectError", ""));
        s.reconnectPaused = j.optBoolean("reconnectPaused", false);
        return s;
    }

    public static NetworkMonitorState copy(NetworkMonitorState src) {
        if (src == null) return new NetworkMonitorState();
        try { return fromJson(src.toJson()); } catch (Exception e) { return new NetworkMonitorState(); }
    }
}
