package com.yadaventerprise.phoneserver.data.mcp;

import org.json.JSONObject;

/** A backend-owned MCP tool definition. The model cannot invent or widen these. */
public final class McpTool {
    public final String name;
    public final String title;
    public final String description;
    public final String requiredPermission;
    public final boolean destructive;
    public final JSONObject inputSchema;

    public McpTool(String name, String title, String description, String requiredPermission,
                   boolean destructive, JSONObject inputSchema) {
        this.name = name;
        this.title = title;
        this.description = description;
        this.requiredPermission = requiredPermission;
        this.destructive = destructive;
        this.inputSchema = inputSchema;
    }

    public JSONObject toJson() throws Exception {
        JSONObject json = new JSONObject();
        json.put("name", name);
        json.put("title", title);
        json.put("description", description);
        json.put("inputSchema", inputSchema);
        if (destructive) {
            json.put("annotations", new JSONObject()
                    .put("readOnlyHint", false)
                    .put("destructiveHint", true)
                    .put("openWorldHint", false));
        } else {
            json.put("annotations", new JSONObject()
                    .put("readOnlyHint", true)
                    .put("destructiveHint", false)
                    .put("openWorldHint", false));
        }
        return json;
    }
}
