package com.yadaventerprise.phoneserver.data.mcp;

import com.yadaventerprise.phoneserver.data.ai.AiRedactor;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Minimal MCP Streamable-HTTP JSON-RPC layer: base protocol, lifecycle and tools.
 * It deliberately does not implement SSE or server-to-client requests, so every
 * request is answered with a single JSON object or HTTP 202 for notifications.
 */
public final class McpProtocol {
    private McpProtocol() {}

    public static final String VERSION = "2025-06-18";
    public static final String FALLBACK_VERSION = "2025-03-26";
    private static final Set<String> SUPPORTED = new HashSet<>(Arrays.asList(VERSION, FALLBACK_VERSION));

    public interface ToolHandler {
        McpToolResult call(String name, JSONObject arguments, McpAuthContext auth);
    }

    public static final class Response {
        public final int status;
        public final String body;
        public final String headers;
        public final String rpcMethod;
        public final String toolName;
        public final boolean error;

        public Response(int status, String body, String headers, String rpcMethod, String toolName, boolean error) {
            this.status = status;
            this.body = body;
            this.headers = headers;
            this.rpcMethod = rpcMethod;
            this.toolName = toolName;
            this.error = error;
        }
    }

    public static boolean isSupportedVersion(String version) {
        return version != null && SUPPORTED.contains(version);
    }

    public static String negotiatedVersion(String requested) {
        return isSupportedVersion(requested) ? requested : VERSION;
    }

    public static Response handle(String rawBody, ToolHandler handler, McpAuthContext auth) {
        JSONObject request;
        try {
            request = new JSONObject(rawBody == null || rawBody.trim().isEmpty() ? "{}" : rawBody);
        } catch (Exception e) {
            return errorResponse(JSONObject.NULL, -32700, "parse error", null, "", null, false);
        }
        if (!"2.0".equals(request.optString("jsonrpc", ""))) {
            return errorResponse(idOf(request), -32600, "invalid Request: jsonrpc must be 2.0",
                    null, "", null, false);
        }
        String method = request.optString("method", "");
        if (method.isEmpty()) {
            return errorResponse(idOf(request), -32600, "invalid Request: method is required",
                    null, "", null, false);
        }
        boolean notification = !request.has("id");
        Object id = idOf(request);

        if ("initialize".equals(method)) {
            if (notification) return accepted(method, null);
            JSONObject result = initializeResult(request.optJSONObject("params"));
            return successResponse(id, result, method, null);
        }
        if ("notifications/initialized".equals(method)
                || "notifications/cancelled".equals(method)) {
            return accepted(method, null);
        }
        if ("ping".equals(method)) {
            return notification ? accepted(method, null) : successResponse(id, new JSONObject(), method, null);
        }
        if ("tools/list".equals(method)) {
            if (notification) return accepted(method, null);
            try {
                JSONArray tools = new JSONArray();
                for (McpTool tool : McpToolRegistry.visibleTools(auth != null && auth.exposeDestructiveTools)) {
                    tools.put(tool.toJson());
                }
                return successResponse(id, new JSONObject().put("tools", tools), method, null);
            } catch (Exception e) {
                return errorResponse(id, -32603, "internal error while listing tools", null, method, null, true);
            }
        }
        if ("tools/call".equals(method)) {
            return handleToolCall(id, notification, request.optJSONObject("params"), handler, auth);
        }
        if (method.startsWith("notifications/")) {
            return accepted(method, null);
        }
        return errorResponse(id, -32601, "Method not found: " + AiRedactor.redact(method),
                null, method, null, false);
    }

    private static Response handleToolCall(Object id, boolean notification, JSONObject params,
                                           ToolHandler handler, McpAuthContext auth) {
        String name = params == null ? "" : params.optString("name", "");
        if (notification) return accepted("tools/call", name);
        McpTool tool = McpToolRegistry.find(name);
        if (tool == null) {
            return errorResponse(id, -32602, "Unknown tool: " + AiRedactor.redact(name),
                    null, "tools/call", name, false);
        }
        if (handler == null) {
            return toolErrorResponse(id, "Tool execution is unavailable.",
                    extra("errorCode", "UNAVAILABLE"), name, true);
        }
        JSONObject arguments = params == null ? null : params.optJSONObject("arguments");
        if (arguments == null) arguments = new JSONObject();
        try {
            if (auth != null && !auth.can(tool.requiredPermission)) {
                return toolErrorResponse(id,
                        "Missing required permission: " + tool.requiredPermission,
                        new JSONObject().put("errorCode", "FORBIDDEN")
                                .put("requiredPermission", tool.requiredPermission), name, true);
            }
            if (tool.destructive && (auth == null || !auth.exposeDestructiveTools)) {
                return toolErrorResponse(id,
                        "This tool is disabled. An administrator must enable destructive MCP tools.",
                        new JSONObject().put("errorCode", "TOOL_DISABLED"), name, true);
            }
            McpToolResult result = handler.call(name, arguments, auth);
            return toolResultResponse(id, result, name);
        } catch (Exception e) {
            String detail = AiRedactor.redact(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            return toolErrorResponse(id, "Tool execution failed: " + detail,
                    extra("errorCode", "EXECUTION_FAILED"), name, true);
        }
    }

    private static JSONObject initializeResult(JSONObject params) {
        String requested = params == null ? VERSION : params.optString("protocolVersion", VERSION);
        String negotiated = negotiatedVersion(requested);
        JSONObject result = new JSONObject();
        try {
            result.put("protocolVersion", negotiated);
            result.put("capabilities", new JSONObject()
                    .put("tools", new JSONObject().put("listChanged", false)));
            result.put("serverInfo", new JSONObject()
                    .put("name", "PhoneServer")
                    .put("title", "PhoneServer MCP Server")
                    .put("version", "2.0.0"));
            result.put("instructions", "Read-only tools are exposed by default. Each tool is backed by "
                    + "recorded PhoneServer state and checked against the caller's permissions. "
                    + "Destructive tools are hidden unless enabled by an administrator and require a "
                    + "one-use confirmation challenge plus an action-specific write permission.");
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return result;
    }

    private static Response successResponse(Object id, JSONObject result, String method, String tool) {
        try {
            return new Response(200, envelope(id, result, null).toString(), responseHeaders(),
                    method, tool, false);
        } catch (JSONException e) {
            return errorResponse(id, -32603, "internal error", null, method, tool, true);
        }
    }

    private static Response toolResultResponse(Object id, McpToolResult result, String tool) {
        try {
            return new Response(200, envelope(id, result.toResultJson(), null).toString(),
                    responseHeaders(), "tools/call", tool, result != null && result.error);
        } catch (Exception e) {
            return errorResponse(id, -32603, "internal error while encoding tool result",
                    null, "tools/call", tool, true);
        }
    }

    private static Response toolErrorResponse(Object id, String message, JSONObject extra,
                                              String tool, boolean error) {
        try {
            McpToolResult result = McpToolResult.error(message, extra);
            return new Response(200, envelope(id, result.toResultJson(), null).toString(),
                    responseHeaders(), "tools/call", tool, error);
        } catch (Exception e) {
            return errorResponse(id, -32603, "internal error while encoding tool error",
                    null, "tools/call", tool, true);
        }
    }

    private static Response errorResponse(Object id, int code, String message, JSONObject data,
                                          String method, String tool, boolean error) {
        try {
            JSONObject errorObject = new JSONObject().put("code", code).put("message", AiRedactor.redact(message));
            if (data != null) errorObject.put("data", data);
            return new Response(200, envelope(id, null, errorObject).toString(), responseHeaders(),
                    method, tool, error);
        } catch (Exception e) {
            return new Response(200, "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32603,"
                    + "\"message\":\"internal error\"}}", responseHeaders(), method, tool, true);
        }
    }

    private static JSONObject envelope(Object id, JSONObject result, JSONObject error) throws JSONException {
        JSONObject envelope = new JSONObject();
        envelope.put("jsonrpc", "2.0");
        envelope.put("id", id == null ? JSONObject.NULL : id);
        if (error != null) envelope.put("error", error);
        else envelope.put("result", result);
        return envelope;
    }

    private static Response accepted(String method, String tool) {
        return new Response(202, null, responseHeaders(), method, tool, false);
    }

    private static JSONObject extra(String key, String value) {
        JSONObject json = new JSONObject();
        try {
            json.put(key, value);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return json;
    }

    private static String responseHeaders() {
        return "MCP-Protocol-Version: " + VERSION + "\r\nCache-Control: no-store\r\n";
    }

    private static Object idOf(JSONObject request) {
        if (!request.has("id")) return JSONObject.NULL;
        Object id = request.opt("id");
        return id == null ? JSONObject.NULL : id;
    }

    public static List<McpTool> toolsFor(McpAuthContext auth) {
        return McpToolRegistry.visibleTools(auth != null && auth.exposeDestructiveTools);
    }
}
