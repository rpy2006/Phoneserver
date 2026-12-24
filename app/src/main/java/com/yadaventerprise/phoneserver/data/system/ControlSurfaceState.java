package com.yadaventerprise.phoneserver.data.system;

import org.json.JSONObject;

/** Persisted diagnostics for the Quick Settings tile and home-screen widgets (no secrets). */
public class ControlSurfaceState {

    public int tileClickCount;
    public long lastTileClickMillis;
    public String lastTileAction = "";
    public int widgetUpdateCount;
    public long lastWidgetUpdateMillis;
    public int widgetClickCount;
    public long lastWidgetClickMillis;
    public String lastWidgetAction = "";
    public String lastBlockedReason = "";

    public JSONObject toJson() throws Exception {
        JSONObject j = new JSONObject();
        j.put("tileClickCount", Math.max(0, tileClickCount));
        j.put("lastTileClickMillis", Math.max(0, lastTileClickMillis));
        j.put("lastTileAction", SystemLogSanitizer.sanitize(lastTileAction == null ? "" : lastTileAction));
        j.put("widgetUpdateCount", Math.max(0, widgetUpdateCount));
        j.put("lastWidgetUpdateMillis", Math.max(0, lastWidgetUpdateMillis));
        j.put("widgetClickCount", Math.max(0, widgetClickCount));
        j.put("lastWidgetClickMillis", Math.max(0, lastWidgetClickMillis));
        j.put("lastWidgetAction", SystemLogSanitizer.sanitize(lastWidgetAction == null ? "" : lastWidgetAction));
        j.put("lastBlockedReason", SystemLogSanitizer.sanitize(lastBlockedReason == null ? "" : lastBlockedReason));
        return j;
    }

    public static ControlSurfaceState fromJson(JSONObject j) {
        ControlSurfaceState s = new ControlSurfaceState();
        if (j == null) return s;
        s.tileClickCount = Math.max(0, j.optInt("tileClickCount", 0));
        s.lastTileClickMillis = Math.max(0, j.optLong("lastTileClickMillis", 0));
        s.lastTileAction = SystemLogSanitizer.sanitize(j.optString("lastTileAction", ""));
        s.widgetUpdateCount = Math.max(0, j.optInt("widgetUpdateCount", 0));
        s.lastWidgetUpdateMillis = Math.max(0, j.optLong("lastWidgetUpdateMillis", 0));
        s.widgetClickCount = Math.max(0, j.optInt("widgetClickCount", 0));
        s.lastWidgetClickMillis = Math.max(0, j.optLong("lastWidgetClickMillis", 0));
        s.lastWidgetAction = SystemLogSanitizer.sanitize(j.optString("lastWidgetAction", ""));
        s.lastBlockedReason = SystemLogSanitizer.sanitize(j.optString("lastBlockedReason", ""));
        return s;
    }

    public static ControlSurfaceState copy(ControlSurfaceState src) {
        if (src == null) return new ControlSurfaceState();
        try {
            return fromJson(src.toJson());
        } catch (Exception e) {
            return new ControlSurfaceState();
        }
    }
}
