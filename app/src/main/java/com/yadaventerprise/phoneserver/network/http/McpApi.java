package com.yadaventerprise.phoneserver.network.http;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.ai.AiRedactor;
import com.yadaventerprise.phoneserver.data.mcp.McpActivityEntry;
import com.yadaventerprise.phoneserver.data.mcp.McpActivityStore;
import com.yadaventerprise.phoneserver.data.mcp.McpAuthContext;
import com.yadaventerprise.phoneserver.data.mcp.McpOriginGuard;
import com.yadaventerprise.phoneserver.data.mcp.McpProtocol;
import com.yadaventerprise.phoneserver.data.mcp.McpSettings;
import com.yadaventerprise.phoneserver.data.mcp.McpSettingsStore;
import com.yadaventerprise.phoneserver.data.mcp.McpTool;
import com.yadaventerprise.phoneserver.data.mcp.McpToolRegistry;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import org.json.JSONObject;

/**
 * Secure MCP Streamable-HTTP endpoint on the existing authenticated /api/v1
 * surface. It answers single JSON objects and notification acknowledgements;
 * no SSE streams, no sessions, and no server-to-client tool calls.
 */
final class McpApi {
    private McpApi() {}

    static void handle(Context context, SimpleHttpServer.Request req, OutputStream out,
                       DataApi.Auth auth) throws Exception {
        DataApi.requirePermission(auth, TokenPolicy.DEVELOPER_READ);
        McpSettings settings = McpSettingsStore.get(context).get();
        if (!settings.enabled) {
            DataApi.sendError(context, req, out, 404, "MCP endpoint is disabled");
            return;
        }
        String method = req.method == null ? "GET" : req.method.toUpperCase(Locale.US);
        if (!method.equals("POST")) {
            DataApi.writeRaw(out, 405, "Method Not Allowed", "application/json",
                    "{\"error\":\"MCP endpoint accepts POST only\"}".getBytes(StandardCharsets.UTF_8),
                    context, req, "Allow: POST\r\nMCP-Protocol-Version: " + McpProtocol.VERSION + "\r\n");
            return;
        }
        if (!McpOriginGuard.isAllowed(req.headers.get("origin"), settings.allowedOrigins)) {
            DataApi.sendError(context, req, out, 403, "MCP origin is not allowed");
            return;
        }
        String version = req.headers.get("mcp-protocol-version");
        if (version != null && !version.trim().isEmpty()
                && !McpProtocol.isSupportedVersion(version.trim())) {
            DataApi.sendError(context, req, out, 400, "Unsupported MCP-Protocol-Version");
            return;
        }

        long started = System.currentTimeMillis();
        McpAuthContext mcpAuth = new McpAuthContext(
                auth.tokenId != null ? "token:" + auth.tokenId : auth.ownerId(),
                auth.ownerId(),
                auth.projectId,
                auth.policy == null ? Collections.emptySet() : auth.policy.permissions,
                auth.canWrite,
                auth.admin,
                settings.exposeDestructiveTools);
        McpProtocol.Response response;
        try {
            String body = new String(req.body == null ? new byte[0] : req.body, StandardCharsets.UTF_8);
            response = McpProtocol.handle(body, new McpToolExecutor(context, mcpAuth), mcpAuth);
        } catch (Exception e) {
            response = new McpProtocol.Response(200,
                    "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32603,\"message\":\"internal error\"}}",
                    "MCP-Protocol-Version: " + McpProtocol.VERSION + "\r\nCache-Control: no-store\r\n",
                    "", null, true);
        }
        recordActivity(context, mcpAuth, response, System.currentTimeMillis() - started);

        if (response.body == null) {
            DataApi.writeRaw(out, 202, "Accepted", "application/json", new byte[0],
                    context, req, response.headers);
            return;
        }
        try {
            Object json = new JSONObject(response.body);
            DataApi.sendJsonWithHeaders(context, req, out, response.status, json, response.headers);
        } catch (Exception e) {
            DataApi.sendError(context, req, out, 500, "invalid MCP response");
        }
    }

    private static void recordActivity(Context context, McpAuthContext auth,
                                       McpProtocol.Response response, long durationMs) {
        String permission = "";
        if (response.toolName != null) {
            McpTool tool = McpToolRegistry.find(response.toolName);
            if (tool != null) permission = tool.requiredPermission;
        }
        String detail = response.error ? "request returned an error" : "";
        McpActivityStore.get(context).append(new McpActivityEntry(
                System.currentTimeMillis(), auth.actor, auth.ownerId, response.rpcMethod,
                response.toolName, permission, response.status, durationMs, response.error,
                AiRedactor.redact(detail)));
    }
}
