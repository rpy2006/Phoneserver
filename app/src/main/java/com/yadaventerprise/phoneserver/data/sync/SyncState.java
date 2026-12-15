package com.yadaventerprise.phoneserver.data.sync;

import org.json.JSONObject;

/** Last-known signatures for one synced file. Stored app-private, encrypted JSON. */
public class SyncState {
    public String path = "";
    public String localSig = "";
    public String remoteSig = "";
    public long lastSyncAt;
    public String status = "";

    public JSONObject toJson() {
        JSONObject out = new JSONObject();
        try {
            out.put("path", path);
            out.put("localSig", localSig);
            out.put("remoteSig", remoteSig);
            out.put("lastSyncAt", lastSyncAt);
            out.put("status", status);
        } catch (Exception ignored) {
        }
        return out;
    }

    public static SyncState fromJson(JSONObject json) {
        SyncState state = new SyncState();
        if (json == null) return state;
        state.path = json.optString("path", "");
        state.localSig = json.optString("localSig", "");
        state.remoteSig = json.optString("remoteSig", "");
        state.lastSyncAt = json.optLong("lastSyncAt", 0);
        state.status = json.optString("status", "");
        return state;
    }
}
