package com.yadaventerprise.phoneserver.data.system;

import org.json.JSONObject;

/** Persisted diagnostics for the foreground server service and boot startup. */
public class ForegroundServiceState {

    public static final String STATUS_STOPPED = "stopped";
    public static final String STATUS_STARTING = "starting";
    public static final String STATUS_RUNNING = "running";
    public static final String STATUS_FAILED = "failed";

    public String status = STATUS_STOPPED;
    public long lastStartAttemptMillis;
    public long lastSuccessfulStartMillis;
    public long lastStopMillis;
    public long lastBootAttemptMillis;
    public long lastForegroundBlockedMillis;
    public long lastStartErrorMillis;
    public int consecutiveStartFailures;
    public int bootBlockedCount;
    public String lastStartError = "";

    public JSONObject toJson() throws Exception {
        JSONObject json = new JSONObject();
        json.put("status", status == null ? STATUS_STOPPED : status);
        json.put("lastStartAttemptMillis", lastStartAttemptMillis);
        json.put("lastSuccessfulStartMillis", lastSuccessfulStartMillis);
        json.put("lastStopMillis", lastStopMillis);
        json.put("lastBootAttemptMillis", lastBootAttemptMillis);
        json.put("lastForegroundBlockedMillis", lastForegroundBlockedMillis);
        json.put("lastStartErrorMillis", lastStartErrorMillis);
        json.put("consecutiveStartFailures", consecutiveStartFailures);
        json.put("bootBlockedCount", bootBlockedCount);
        json.put("lastStartError", lastStartError == null ? "" : lastStartError);
        return json;
    }

    public static ForegroundServiceState fromJson(JSONObject json) {
        ForegroundServiceState state = new ForegroundServiceState();
        if (json == null) return state;
        String savedStatus = json.optString("status", STATUS_STOPPED);
        if (STATUS_STARTING.equals(savedStatus) || STATUS_RUNNING.equals(savedStatus)
                || STATUS_FAILED.equals(savedStatus)) {
            state.status = savedStatus;
        }
        state.lastStartAttemptMillis = json.optLong("lastStartAttemptMillis", 0);
        state.lastSuccessfulStartMillis = json.optLong("lastSuccessfulStartMillis", 0);
        state.lastStopMillis = json.optLong("lastStopMillis", 0);
        state.lastBootAttemptMillis = json.optLong("lastBootAttemptMillis", 0);
        state.lastForegroundBlockedMillis = json.optLong("lastForegroundBlockedMillis", 0);
        state.lastStartErrorMillis = json.optLong("lastStartErrorMillis", 0);
        state.consecutiveStartFailures = Math.max(0, json.optInt("consecutiveStartFailures", 0));
        state.bootBlockedCount = Math.max(0, json.optInt("bootBlockedCount", 0));
        state.lastStartError = SystemLogSanitizer.sanitize(json.optString("lastStartError", ""));
        return state;
    }

    public static ForegroundServiceState copy(ForegroundServiceState source) {
        if (source == null) return new ForegroundServiceState();
        try {
            return fromJson(source.toJson());
        } catch (Exception e) {
            return new ForegroundServiceState();
        }
    }
}
