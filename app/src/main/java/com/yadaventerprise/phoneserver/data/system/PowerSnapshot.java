package com.yadaventerprise.phoneserver.data.system;

import org.json.JSONObject;

/** Real, sanitized battery/thermal/CPU/memory/power-policy snapshot (no secrets). */
public class PowerSnapshot {
    public long timestampMillis;
    public int batteryPercent = -1;
    public boolean charging;
    public boolean batteryStatusKnown;
    public float batteryTempC = Float.NaN;
    public int thermalStatus = -1;
    public String thermalLabel = "Unavailable";
    public int cpuPercent = -1;
    public float cpuLoad1m = -1f;
    public long ramTotalBytes = -1;
    public long ramUsedBytes = -1;
    public long ramAvailableBytes = -1;
    public long appMemoryBytes = -1;
    public int ramPercent = -1;
    public boolean ignoringBatteryOptimizations;
    public boolean wakeLockHeld;
    public boolean wakeLockEnabled = true;
    public int wakeLockTimeoutMinutes = 30;
    public String manufacturer = "Unknown";

    public JSONObject toJson() throws Exception {
        JSONObject j = new JSONObject();
        j.put("timestampMillis", timestampMillis);
        j.put("batteryPercent", batteryPercent);
        j.put("charging", charging);
        j.put("batteryStatusKnown", batteryStatusKnown);
        j.put("batteryTempC", finiteOrNull(batteryTempC));
        j.put("thermalStatus", thermalStatus);
        j.put("thermalLabel", thermalLabel == null ? "Unavailable" : thermalLabel);
        j.put("cpuPercent", cpuPercent);
        j.put("cpuLoad1m", finiteOrNull(cpuLoad1m));
        j.put("ramTotalBytes", ramTotalBytes);
        j.put("ramUsedBytes", ramUsedBytes);
        j.put("ramAvailableBytes", ramAvailableBytes);
        j.put("appMemoryBytes", appMemoryBytes);
        j.put("ramPercent", ramPercent);
        j.put("ignoringBatteryOptimizations", ignoringBatteryOptimizations);
        j.put("wakeLockHeld", wakeLockHeld);
        j.put("wakeLockEnabled", wakeLockEnabled);
        j.put("wakeLockTimeoutMinutes", AutomationSettings.clampWakeLockTimeoutMinutes(wakeLockTimeoutMinutes));
        j.put("manufacturer", manufacturer == null ? "Unknown" : manufacturer);
        return j;
    }

    public static PowerSnapshot fromJson(JSONObject j) {
        PowerSnapshot s = new PowerSnapshot();
        if (j == null) return s;
        s.timestampMillis = Math.max(0, j.optLong("timestampMillis", 0));
        s.batteryPercent = j.optInt("batteryPercent", -1);
        s.charging = j.optBoolean("charging", false);
        s.batteryStatusKnown = j.optBoolean("batteryStatusKnown", false);
        double temp = j.isNull("batteryTempC") ? Double.NaN : j.optDouble("batteryTempC", Double.NaN);
        s.batteryTempC = Double.isNaN(temp) ? Float.NaN : (float) temp;
        s.thermalStatus = j.optInt("thermalStatus", -1);
        s.thermalLabel = SystemLogSanitizer.sanitize(j.optString("thermalLabel", "Unavailable"));
        s.cpuPercent = j.optInt("cpuPercent", -1);
        s.cpuLoad1m = j.isNull("cpuLoad1m") ? -1f : (float) j.optDouble("cpuLoad1m", -1);
        s.ramTotalBytes = j.optLong("ramTotalBytes", -1);
        s.ramUsedBytes = j.optLong("ramUsedBytes", -1);
        s.ramAvailableBytes = j.optLong("ramAvailableBytes", -1);
        s.appMemoryBytes = j.optLong("appMemoryBytes", -1);
        s.ramPercent = j.optInt("ramPercent", -1);
        s.ignoringBatteryOptimizations = j.optBoolean("ignoringBatteryOptimizations", false);
        s.wakeLockHeld = j.optBoolean("wakeLockHeld", false);
        s.wakeLockEnabled = j.optBoolean("wakeLockEnabled", true);
        s.wakeLockTimeoutMinutes = AutomationSettings.clampWakeLockTimeoutMinutes(
                j.optInt("wakeLockTimeoutMinutes", 30));
        s.manufacturer = SystemLogSanitizer.sanitize(j.optString("manufacturer", "Unknown"));
        return s;
    }

    public static PowerSnapshot copy(PowerSnapshot src) {
        if (src == null) return new PowerSnapshot();
        try { return fromJson(src.toJson()); } catch (Exception e) { return new PowerSnapshot(); }
    }

    private static Object finiteOrNull(float value) {
        return Float.isNaN(value) || Float.isInfinite(value) ? JSONObject.NULL : (double) value;
    }
}
