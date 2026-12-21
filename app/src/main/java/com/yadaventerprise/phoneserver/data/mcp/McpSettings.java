package com.yadaventerprise.phoneserver.data.mcp;

import org.json.JSONObject;

/** Operator-controlled MCP settings. Never exposed through the model/tool channel. */
public final class McpSettings {
    public boolean enabled = true;
    /** Comma-separated exact browser origins. Empty means native clients and loopback only. */
    public String allowedOrigins = "";
    /** Destructive tools are opt-in and still require write permission + confirmation. */
    public boolean exposeDestructiveTools = false;

    public JSONObject toJson() throws Exception {
        return new JSONObject()
                .put("enabled", enabled)
                .put("allowedOrigins", allowedOrigins)
                .put("exposeDestructiveTools", exposeDestructiveTools);
    }

    public static McpSettings fromJson(JSONObject json) {
        McpSettings settings = new McpSettings();
        if (json == null) return settings;
        settings.enabled = json.optBoolean("enabled", true);
        settings.allowedOrigins = json.optString("allowedOrigins", "");
        settings.exposeDestructiveTools = json.optBoolean("exposeDestructiveTools", false);
        return settings;
    }
}
