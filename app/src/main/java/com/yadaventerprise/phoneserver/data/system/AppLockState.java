package com.yadaventerprise.phoneserver.data.system;

import org.json.JSONObject;

/** Persisted diagnostics for the opt-in local biometric app lock (no secrets). */
public class AppLockState {

    public boolean lastEnabled;
    public int lastTimeoutMinutes = 5;
    public long lastUnlockMillis;
    public long lastLockMillis;
    public int lockCount;
    public int unlockCount;
    public int failedUnlockCount;
    public String lastError = "";

    public JSONObject toJson() throws Exception {
        JSONObject j = new JSONObject();
        j.put("lastEnabled", lastEnabled);
        j.put("lastTimeoutMinutes", AutomationSettings.clampAppLockTimeoutMinutes(lastTimeoutMinutes));
        j.put("lastUnlockMillis", Math.max(0, lastUnlockMillis));
        j.put("lastLockMillis", Math.max(0, lastLockMillis));
        j.put("lockCount", Math.max(0, lockCount));
        j.put("unlockCount", Math.max(0, unlockCount));
        j.put("failedUnlockCount", Math.max(0, failedUnlockCount));
        j.put("lastError", SystemLogSanitizer.sanitize(lastError == null ? "" : lastError));
        return j;
    }

    public static AppLockState fromJson(JSONObject j) {
        AppLockState s = new AppLockState();
        if (j == null) return s;
        s.lastEnabled = j.optBoolean("lastEnabled", false);
        s.lastTimeoutMinutes = AutomationSettings.clampAppLockTimeoutMinutes(j.optInt("lastTimeoutMinutes", 5));
        s.lastUnlockMillis = Math.max(0, j.optLong("lastUnlockMillis", 0));
        s.lastLockMillis = Math.max(0, j.optLong("lastLockMillis", 0));
        s.lockCount = Math.max(0, j.optInt("lockCount", 0));
        s.unlockCount = Math.max(0, j.optInt("unlockCount", 0));
        s.failedUnlockCount = Math.max(0, j.optInt("failedUnlockCount", 0));
        s.lastError = SystemLogSanitizer.sanitize(j.optString("lastError", ""));
        return s;
    }

    public static AppLockState copy(AppLockState src) {
        if (src == null) return new AppLockState();
        try {
            return fromJson(src.toJson());
        } catch (Exception e) {
            return new AppLockState();
        }
    }
}
