package com.yadaventerprise.phoneserver.data.watchdog;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import org.json.JSONObject;

/** Persisted watchdog outcome counters and the current recovery attempt. */
public class WatchdogState {

    public static final String STATUS_IDLE = "idle";
    public static final String STATUS_HEALTHY = "healthy";
    public static final String STATUS_UNHEALTHY = "unhealthy";
    public static final String STATUS_RECOVERING = "recovering";
    public static final String STATUS_WAITING_RETRY = "waiting_retry";
    public static final String STATUS_RECOVERY_FAILED = "recovery_failed";
    public static final String STATUS_STOPPED = "stopped";
    public static final String STATUS_DISABLED = "disabled";

    public String status = STATUS_IDLE;
    public long lastCheckMillis;
    public long lastHealthyMillis;
    public long lastHeartbeatMillis;
    public long lastFailureMillis;
    public long lastRecoveryMillis;
    public long lastAttemptMillis;
    public long lastLatencyMillis;
    public long nextRetryMillis;
    public int consecutiveFailures;
    public int successfulRecoveries;
    public int failedRecoveries;
    public int recoveryAttempts;
    public int retryAttempt;
    public String lastMessage = "";
    public String lastError = "";

    public JSONObject toJson() throws Exception {
        JSONObject json = new JSONObject();
        json.put("status", status);
        json.put("lastCheckMillis", lastCheckMillis);
        json.put("lastHealthyMillis", lastHealthyMillis);
        json.put("lastHeartbeatMillis", lastHeartbeatMillis);
        json.put("lastFailureMillis", lastFailureMillis);
        json.put("lastRecoveryMillis", lastRecoveryMillis);
        json.put("lastAttemptMillis", lastAttemptMillis);
        json.put("lastLatencyMillis", lastLatencyMillis);
        json.put("nextRetryMillis", nextRetryMillis);
        json.put("consecutiveFailures", consecutiveFailures);
        json.put("successfulRecoveries", successfulRecoveries);
        json.put("failedRecoveries", failedRecoveries);
        json.put("recoveryAttempts", recoveryAttempts);
        json.put("retryAttempt", retryAttempt);
        json.put("lastMessage", lastMessage == null ? "" : lastMessage);
        json.put("lastError", lastError == null ? "" : lastError);
        return json;
    }

    public static WatchdogState fromJson(JSONObject json) {
        WatchdogState state = new WatchdogState();
        if (json == null) return state;
        state.status = json.optString("status", STATUS_IDLE);
        state.lastCheckMillis = json.optLong("lastCheckMillis");
        state.lastHealthyMillis = json.optLong("lastHealthyMillis");
        state.lastHeartbeatMillis = json.optLong("lastHeartbeatMillis");
        state.lastFailureMillis = json.optLong("lastFailureMillis");
        state.lastRecoveryMillis = json.optLong("lastRecoveryMillis");
        state.lastAttemptMillis = json.optLong("lastAttemptMillis");
        state.lastLatencyMillis = json.optLong("lastLatencyMillis");
        state.nextRetryMillis = json.optLong("nextRetryMillis");
        state.consecutiveFailures = Math.max(0, json.optInt("consecutiveFailures"));
        state.successfulRecoveries = Math.max(0, json.optInt("successfulRecoveries"));
        state.failedRecoveries = Math.max(0, json.optInt("failedRecoveries"));
        state.recoveryAttempts = Math.max(0, json.optInt("recoveryAttempts"));
        state.retryAttempt = Math.max(0, json.optInt("retryAttempt"));
        state.lastMessage = SystemLogSanitizer.sanitize(json.optString("lastMessage"));
        state.lastError = SystemLogSanitizer.sanitize(json.optString("lastError"));
        return state;
    }

    public static WatchdogState copy(WatchdogState source) {
        if (source == null) return new WatchdogState();
        try {
            return fromJson(source.toJson());
        } catch (Exception e) {
            return new WatchdogState();
        }
    }
}
