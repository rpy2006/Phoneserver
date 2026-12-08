package com.yadaventerprise.phoneserver.data.system;

import org.json.JSONObject;

/** Persisted state and progress of the server's safe restart lifecycle. */
public class ServerRestartState {

    public static final String STATUS_IDLE = "idle";
    public static final String STATUS_STOPPING = "stopping";
    public static final String STATUS_RESTARTING = "restarting";
    public static final String STATUS_VERIFYING = "verifying";
    public static final String STATUS_COMPLETED = "completed";
    public static final String STATUS_FAILED = "failed";

    public String status = STATUS_IDLE;
    public boolean inProgress = false;
    public String restartId = "";
    public String progressMessage = "";
    public long lastRestartRequestMillis;
    public long lastRestartCompletedMillis;
    public boolean lastRestartSuccess;
    public String lastRestartActor = "";
    public String lastRestartSource = "";
    public String lastRestartError = "";

    public JSONObject toJson() throws Exception {
        JSONObject json = new JSONObject();
        json.put("status", status == null ? STATUS_IDLE : status);
        json.put("inProgress", inProgress);
        json.put("restartId", restartId == null ? "" : restartId);
        json.put("progressMessage", progressMessage == null ? "" : progressMessage);
        json.put("lastRestartRequestMillis", lastRestartRequestMillis);
        json.put("lastRestartCompletedMillis", lastRestartCompletedMillis);
        json.put("lastRestartSuccess", lastRestartSuccess);
        json.put("lastRestartActor", lastRestartActor == null ? "" : lastRestartActor);
        json.put("lastRestartSource", lastRestartSource == null ? "" : lastRestartSource);
        json.put("lastRestartError", lastRestartError == null ? "" : lastRestartError);
        return json;
    }

    public static ServerRestartState fromJson(JSONObject json) {
        ServerRestartState state = new ServerRestartState();
        if (json == null) return state;
        state.status = json.optString("status", STATUS_IDLE);
        state.inProgress = json.optBoolean("inProgress", false);
        state.restartId = json.optString("restartId", "");
        state.progressMessage = SystemLogSanitizer.sanitize(json.optString("progressMessage", ""));
        state.lastRestartRequestMillis = json.optLong("lastRestartRequestMillis", 0);
        state.lastRestartCompletedMillis = json.optLong("lastRestartCompletedMillis", 0);
        state.lastRestartSuccess = json.optBoolean("lastRestartSuccess", false);
        state.lastRestartActor = SystemLogSanitizer.sanitize(json.optString("lastRestartActor", ""));
        state.lastRestartSource = SystemLogSanitizer.sanitize(json.optString("lastRestartSource", ""));
        state.lastRestartError = SystemLogSanitizer.sanitize(json.optString("lastRestartError", ""));
        return state;
    }

    public static ServerRestartState copy(ServerRestartState source) {
        if (source == null) return new ServerRestartState();
        try {
            return fromJson(source.toJson());
        } catch (Exception e) {
            return new ServerRestartState();
        }
    }
}
