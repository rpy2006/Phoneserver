package com.yadaventerprise.phoneserver.data.system;

import org.json.JSONObject;

public class AutomationSettings {
    public boolean autoRestartEnabled = true;
    public int watchdogIntervalMinutes = 5;
    public boolean notifyServerFailures = true;
    public boolean notifyServerRecovery = true;
    public boolean notifyTaskResults = true;
    public boolean notifyStorageWarnings = true;
    public int storageWarningMb = 500;
    public int logRetentionDays = 30;
    public boolean serverFailureActive;

    // Phase 2: network monitoring / reconnection / transfer notifications.
    public boolean networkMonitoringEnabled = true;
    public boolean autoReconnectEnabled = true;
    public int reconnectMaxAttempts = 5;
    public int reconnectBaseDelaySeconds = 10;
    public boolean notifyTransfers = true;
    public boolean notifyTransferCompletion = true;
    public boolean notifyTransferFailure = true;

    // Phase 3: configurable partial wake-lock policy.
    public boolean wakeLockEnabled = true;
    public int wakeLockTimeoutMinutes = 30;

    // Phase 4: opt-in local biometric app lock (independent from server auth).
    public boolean appLockEnabled = false;
    public int appLockTimeoutMinutes = 5;

    public JSONObject toJson() throws Exception {
        JSONObject json = new JSONObject();
        json.put("autoRestartEnabled", autoRestartEnabled);
        json.put("watchdogIntervalMinutes", watchdogIntervalMinutes);
        json.put("notifyServerFailures", notifyServerFailures);
        json.put("notifyServerRecovery", notifyServerRecovery);
        json.put("notifyTaskResults", notifyTaskResults);
        json.put("notifyStorageWarnings", notifyStorageWarnings);
        json.put("storageWarningMb", storageWarningMb);
        json.put("logRetentionDays", logRetentionDays);
        json.put("serverFailureActive", serverFailureActive);
        json.put("networkMonitoringEnabled", networkMonitoringEnabled);
        json.put("autoReconnectEnabled", autoReconnectEnabled);
        json.put("reconnectMaxAttempts", clampReconnectAttempts(reconnectMaxAttempts));
        json.put("reconnectBaseDelaySeconds", clampReconnectDelay(reconnectBaseDelaySeconds));
        json.put("notifyTransfers", notifyTransfers);
        json.put("notifyTransferCompletion", notifyTransferCompletion);
        json.put("notifyTransferFailure", notifyTransferFailure);
        json.put("wakeLockEnabled", wakeLockEnabled);
        json.put("wakeLockTimeoutMinutes", clampWakeLockTimeoutMinutes(wakeLockTimeoutMinutes));
        json.put("appLockEnabled", appLockEnabled);
        json.put("appLockTimeoutMinutes", clampAppLockTimeoutMinutes(appLockTimeoutMinutes));
        return json;
    }

    public static AutomationSettings fromJson(JSONObject json) {
        AutomationSettings settings = new AutomationSettings();
        if (json == null) return settings;
        settings.autoRestartEnabled = json.optBoolean("autoRestartEnabled", true);
        settings.watchdogIntervalMinutes = Math.max(1, json.optInt("watchdogIntervalMinutes", 5));
        settings.notifyServerFailures = json.optBoolean("notifyServerFailures", true);
        settings.notifyServerRecovery = json.optBoolean("notifyServerRecovery", true);
        settings.notifyTaskResults = json.optBoolean("notifyTaskResults", true);
        settings.notifyStorageWarnings = json.optBoolean("notifyStorageWarnings", true);
        settings.storageWarningMb = Math.max(10, json.optInt("storageWarningMb", 500));
        settings.logRetentionDays = Math.max(1, json.optInt("logRetentionDays", 30));
        settings.serverFailureActive = json.optBoolean("serverFailureActive", false);
        settings.networkMonitoringEnabled = json.optBoolean("networkMonitoringEnabled", true);
        settings.autoReconnectEnabled = json.optBoolean("autoReconnectEnabled", true);
        settings.reconnectMaxAttempts = clampReconnectAttempts(json.optInt("reconnectMaxAttempts", 5));
        settings.reconnectBaseDelaySeconds = clampReconnectDelay(json.optInt("reconnectBaseDelaySeconds", 10));
        settings.notifyTransfers = json.optBoolean("notifyTransfers", true);
        settings.notifyTransferCompletion = json.optBoolean("notifyTransferCompletion", true);
        settings.notifyTransferFailure = json.optBoolean("notifyTransferFailure", true);
        settings.wakeLockEnabled = json.optBoolean("wakeLockEnabled", true);
        settings.wakeLockTimeoutMinutes = clampWakeLockTimeoutMinutes(json.optInt("wakeLockTimeoutMinutes", 30));
        settings.appLockEnabled = json.optBoolean("appLockEnabled", false);
        settings.appLockTimeoutMinutes = clampAppLockTimeoutMinutes(json.optInt("appLockTimeoutMinutes", 5));
        return settings;
    }

    public static int clampReconnectAttempts(int value) {
        if (value < 1) return 1;
        if (value > 10) return 10;
        return value;
    }

    public static int clampReconnectDelay(int value) {
        if (value < 5) return 5;
        if (value > 300) return 300;
        return value;
    }

    public static int clampWakeLockTimeoutMinutes(int value) {
        if (value < 1) return 1;
        if (value > 240) return 240;
        return value;
    }

    public static int clampAppLockTimeoutMinutes(int value) {
        if (value < 1) return 1;
        if (value > 60) return 60;
        return value;
    }

    public static AutomationSettings copy(AutomationSettings source) {
        return fromJson(source == null ? null : toJsonOrNull(source));
    }

    private static JSONObject toJsonOrNull(AutomationSettings source) {
        try {
            return source.toJson();
        } catch (Exception e) {
            return null;
        }
    }
}
