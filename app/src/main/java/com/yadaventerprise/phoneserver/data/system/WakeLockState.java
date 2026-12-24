package com.yadaventerprise.phoneserver.data.system;

import org.json.JSONObject;

/** Persisted diagnostics for the configurable partial wake-lock policy (no secrets). */
public class WakeLockState {
    public boolean lastEnabled = true;
    public int lastTimeoutMinutes = 30;
    public boolean held;
    public long lastAcquireMillis;
    public long lastRenewMillis;
    public long lastReleaseMillis;
    public int acquireCount;
    public int failureCount;
    public String lastError = "";

    public JSONObject toJson() throws Exception {
        JSONObject j = new JSONObject();
        j.put("lastEnabled", lastEnabled);
        j.put("lastTimeoutMinutes", AutomationSettings.clampWakeLockTimeoutMinutes(lastTimeoutMinutes));
        j.put("held", held);
        j.put("lastAcquireMillis", lastAcquireMillis);
        j.put("lastRenewMillis", lastRenewMillis);
        j.put("lastReleaseMillis", lastReleaseMillis);
        j.put("acquireCount", acquireCount);
        j.put("failureCount", failureCount);
        j.put("lastError", lastError == null ? "" : lastError);
        return j;
    }

    public static WakeLockState fromJson(JSONObject j) {
        WakeLockState s = new WakeLockState();
        if (j == null) return s;
        s.lastEnabled = j.optBoolean("lastEnabled", true);
        s.lastTimeoutMinutes = AutomationSettings.clampWakeLockTimeoutMinutes(j.optInt("lastTimeoutMinutes", 30));
        s.held = j.optBoolean("held", false);
        s.lastAcquireMillis = Math.max(0, j.optLong("lastAcquireMillis", 0));
        s.lastRenewMillis = Math.max(0, j.optLong("lastRenewMillis", 0));
        s.lastReleaseMillis = Math.max(0, j.optLong("lastReleaseMillis", 0));
        s.acquireCount = Math.max(0, j.optInt("acquireCount", 0));
        s.failureCount = Math.max(0, j.optInt("failureCount", 0));
        s.lastError = SystemLogSanitizer.sanitize(j.optString("lastError", ""));
        return s;
    }

    public static WakeLockState copy(WakeLockState src) {
        if (src == null) return new WakeLockState();
        try { return fromJson(src.toJson()); } catch (Exception e) { return new WakeLockState(); }
    }
}
