package com.yadaventerprise.phoneserver.data.monitor;

import org.json.JSONObject;

public class ResourceMonitorSettings {
    public static final int MIN_INTERVAL_SECONDS = 5;
    public static final int MAX_INTERVAL_SECONDS = 300;
    public static final int DEFAULT_INTERVAL_SECONDS = 10;
    public static final int MAX_HISTORY = 120;

    public int intervalSeconds = DEFAULT_INTERVAL_SECONDS;
    public boolean notifyOnThreshold = true;
    public int cpuWarnPercent = 85;
    public int ramWarnPercent = 85;
    public int storageWarnPercent = 90;
    public float batteryTempWarnC = 42f;

    public JSONObject toJson() throws Exception {
        JSONObject j = new JSONObject();
        j.put("intervalSeconds", intervalSeconds);
        j.put("notifyOnThreshold", notifyOnThreshold);
        j.put("cpuWarnPercent", cpuWarnPercent);
        j.put("ramWarnPercent", ramWarnPercent);
        j.put("storageWarnPercent", storageWarnPercent);
        j.put("batteryTempWarnC", (double) batteryTempWarnC);
        return j;
    }

    public static ResourceMonitorSettings fromJson(JSONObject j) {
        ResourceMonitorSettings s = new ResourceMonitorSettings();
        if (j == null) return s;
        s.intervalSeconds = clamp(optInt(j, "intervalSeconds", DEFAULT_INTERVAL_SECONDS),
                MIN_INTERVAL_SECONDS, MAX_INTERVAL_SECONDS);
        s.notifyOnThreshold = optBool(j, "notifyOnThreshold", true);
        s.cpuWarnPercent = clamp(optInt(j, "cpuWarnPercent", 85), 50, 100);
        s.ramWarnPercent = clamp(optInt(j, "ramWarnPercent", 85), 50, 100);
        s.storageWarnPercent = clamp(optInt(j, "storageWarnPercent", 90), 50, 100);
        s.batteryTempWarnC = (float) optDouble(j, "batteryTempWarnC", 42f);
        if (s.batteryTempWarnC < 35f || s.batteryTempWarnC > 70f) s.batteryTempWarnC = 42f;
        return s;
    }

    private static int optInt(JSONObject j, String key, int def) {
        try { if (j.has(key)) return j.getInt(key); } catch (Exception ignored) {}
        return def;
    }
    private static boolean optBool(JSONObject j, String key, boolean def) {
        try { if (j.has(key)) return j.getBoolean(key); } catch (Exception ignored) {}
        return def;
    }
    private static double optDouble(JSONObject j, String key, double def) {
        try { if (j.has(key)) return j.getDouble(key); } catch (Exception ignored) {}
        return def;
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    public static ResourceMonitorSettings copy(ResourceMonitorSettings in) {
        return fromJson(in == null ? null : toJsonOrNull(in));
    }

    private static JSONObject toJsonOrNull(ResourceMonitorSettings s) {
        try { return s.toJson(); } catch (Exception e) { return null; }
    }
}
