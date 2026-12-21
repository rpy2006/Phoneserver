package com.yadaventerprise.phoneserver.data.mcp;

import org.json.JSONObject;

/** One bounded developer-activity record for an MCP JSON-RPC request. */
public final class McpActivityEntry {
    public long time;
    public String actor = "";
    public String owner = "";
    public String method = "";
    public String tool = "";
    public String permission = "";
    public int status;
    public long durationMs;
    public boolean error;
    public String detail = "";

    public McpActivityEntry() {}

    public McpActivityEntry(long time, String actor, String owner, String method, String tool,
                            String permission, int status, long durationMs, boolean error, String detail) {
        this.time = time;
        this.actor = actor == null ? "" : actor;
        this.owner = owner == null ? "" : owner;
        this.method = method == null ? "" : method;
        this.tool = tool == null ? "" : tool;
        this.permission = permission == null ? "" : permission;
        this.status = status;
        this.durationMs = Math.max(0, durationMs);
        this.error = error;
        this.detail = detail == null ? "" : detail;
    }

    public JSONObject toJson() throws Exception {
        return new JSONObject()
                .put("time", time)
                .put("actor", actor)
                .put("owner", owner)
                .put("method", method)
                .put("tool", tool)
                .put("permission", permission)
                .put("status", status)
                .put("durationMs", durationMs)
                .put("error", error)
                .put("detail", detail);
    }

    public static McpActivityEntry fromJson(JSONObject json) {
        McpActivityEntry entry = new McpActivityEntry();
        if (json == null) return entry;
        entry.time = json.optLong("time", 0);
        entry.actor = json.optString("actor", "");
        entry.owner = json.optString("owner", "");
        entry.method = json.optString("method", "");
        entry.tool = json.optString("tool", "");
        entry.permission = json.optString("permission", "");
        entry.status = json.optInt("status", 0);
        entry.durationMs = json.optLong("durationMs", 0);
        entry.error = json.optBoolean("error", false);
        entry.detail = json.optString("detail", "");
        return entry;
    }
}
