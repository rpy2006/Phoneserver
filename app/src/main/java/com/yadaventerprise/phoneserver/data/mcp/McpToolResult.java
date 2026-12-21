package com.yadaventerprise.phoneserver.data.mcp;

import org.json.JSONObject;

/** MCP tools/call result. Extra fields carry confirmation challenges and safety metadata. */
public final class McpToolResult {
    public final String text;
    public final JSONObject structuredContent;
    public final boolean error;
    public final JSONObject extra;

    private McpToolResult(String text, JSONObject structuredContent, boolean error, JSONObject extra) {
        this.text = text;
        this.structuredContent = structuredContent;
        this.error = error;
        this.extra = extra;
    }

    public static McpToolResult ok(String text, JSONObject structuredContent) {
        return new McpToolResult(text, structuredContent, false, new JSONObject());
    }

    public static McpToolResult error(String text) {
        return error(text, new JSONObject());
    }

    public static McpToolResult error(String text, JSONObject extra) {
        return new McpToolResult(text, null, true, extra == null ? new JSONObject() : extra);
    }

    public JSONObject toResultJson() throws Exception {
        JSONObject result = new JSONObject();
        result.put("content", new org.json.JSONArray().put(new JSONObject()
                .put("type", "text").put("text", text)));
        JSONObject structured = structuredContent;
        if (structured == null && extra != null && extra.length() > 0) {
            structured = new JSONObject(extra.toString());
        }
        if (structured != null) result.put("structuredContent", structured);
        result.put("isError", error);
        return result;
    }
}
