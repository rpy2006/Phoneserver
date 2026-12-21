package com.yadaventerprise.phoneserver.mcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.mcp.McpAuthContext;
import com.yadaventerprise.phoneserver.data.mcp.McpProtocol;
import com.yadaventerprise.phoneserver.data.mcp.McpToolRegistry;
import com.yadaventerprise.phoneserver.data.mcp.McpToolResult;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/** Pure JVM protocol tests: no Android runtime or Robolectric needed. */
public class McpProtocolTest {

    @Test
    public void initializeNegotiatesSupportedVersionAndCapabilities() throws Exception {
        JSONObject request = request("initialize", 1,
                new JSONObject().put("protocolVersion", McpProtocol.FALLBACK_VERSION));
        JSONObject response = exchange(request, admin(), null);
        JSONObject result = response.getJSONObject("result");
        assertEquals("2.0", response.getString("jsonrpc"));
        assertEquals(McpProtocol.FALLBACK_VERSION, result.getString("protocolVersion"));
        assertTrue(result.getJSONObject("capabilities").getJSONObject("tools").getBoolean("listChanged") == false);
        assertEquals("PhoneServer MCP Server", result.getJSONObject("serverInfo").getString("title"));
        assertNotNull(result.getString("instructions"));
    }

    @Test
    public void initializeFallsBackForUnknownVersion() throws Exception {
        JSONObject response = exchange(request("initialize", "init",
                new JSONObject().put("protocolVersion", "1999-01-01")), admin(), null);
        assertEquals(McpProtocol.VERSION,
                response.getJSONObject("result").getString("protocolVersion"));
    }

    @Test
    public void invalidJsonRpcAndUnknownMethodsReturnProtocolErrors() throws Exception {
        JSONObject parse = exchangeRaw("{not-json", admin(), null);
        assertEquals(-32700, parse.getJSONObject("error").getInt("code"));

        JSONObject invalid = exchange(new JSONObject()
                .put("jsonrpc", "1.0").put("method", "ping").put("id", 1), admin(), null);
        assertEquals(-32600, invalid.getJSONObject("error").getInt("code"));

        JSONObject unknown = exchange(request("does/not/exist", 3, null), admin(), null);
        assertEquals(-32601, unknown.getJSONObject("error").getInt("code"));
    }

    @Test
    public void notificationsAreAcknowledgedWithoutBody() throws Exception {
        McpProtocol.Response response = McpProtocol.handle(
                new JSONObject().put("jsonrpc", "2.0")
                        .put("method", "notifications/initialized").toString(), null, admin());
        assertEquals(202, response.status);
        assertNull(response.body);
        assertTrue(response.headers.contains("MCP-Protocol-Version"));
    }

    @Test
    public void toolsListHidesDestructiveToolsUnlessExplicitlyExposed() throws Exception {
        JSONArray readOnly = exchange(request("tools/list", 4, null), admin(), null)
                .getJSONObject("result").getJSONArray("tools");
        assertEquals(McpToolRegistry.READ_TOOLS.size(), readOnly.length());
        assertFalse(hasTool(readOnly, McpToolRegistry.CREATE_BACKUP));
        assertFalse(hasTool(readOnly, McpToolRegistry.CLEAN_TEMP_FILES));

        JSONArray all = exchange(request("tools/list", 5, null), adminExposingDestructive(), null)
                .getJSONObject("result").getJSONArray("tools");
        assertEquals(McpToolRegistry.READ_TOOLS.size() + McpToolRegistry.DESTRUCTIVE_TOOLS.size(),
                all.length());
        assertTrue(hasTool(all, McpToolRegistry.CREATE_BACKUP));
        assertTrue(hasTool(all, McpToolRegistry.CLEAN_TEMP_FILES));
    }

    @Test
    public void readOnlyToolCallReturnsStructuredContent() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        JSONObject structured = new JSONObject().put("healthScore", 91);
        McpProtocol.ToolHandler handler = (name, args, auth) -> {
            calls.incrementAndGet();
            assertEquals(McpToolRegistry.GET_SERVER_STATUS, name);
            return McpToolResult.ok("status text", structured);
        };
        JSONObject result = exchange(request("tools/call", 6,
                new JSONObject().put("name", McpToolRegistry.GET_SERVER_STATUS)
                        .put("arguments", new JSONObject())), admin(), handler)
                .getJSONObject("result");
        assertEquals(1, calls.get());
        assertFalse(result.getBoolean("isError"));
        assertEquals("status text",
                result.getJSONArray("content").getJSONObject(0).getString("text"));
        assertEquals(91, result.getJSONObject("structuredContent").getInt("healthScore"));
    }

    @Test
    public void missingPermissionPreventsToolExecution() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        McpAuthContext viewer = new McpAuthContext("token:1", "token:1", null,
                Collections.emptySet(), false, false, true);
        JSONObject result = exchange(request("tools/call", 7,
                new JSONObject().put("name", McpToolRegistry.GET_SERVER_STATUS)), viewer,
                (name, args, auth) -> {
                    calls.incrementAndGet();
                    return McpToolResult.ok("should not run", new JSONObject());
                }).getJSONObject("result");
        assertEquals(0, calls.get());
        assertTrue(result.getBoolean("isError"));
        JSONObject structured = result.getJSONObject("structuredContent");
        assertEquals("FORBIDDEN", structured.getString("errorCode"));
        assertEquals("system.read", structured.getString("requiredPermission"));
    }

    @Test
    public void destructiveToolsCannotExecuteWhileDisabled() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        JSONObject result = exchange(request("tools/call", 8,
                new JSONObject().put("name", McpToolRegistry.CREATE_BACKUP)
                        .put("arguments", new JSONObject().put("projectId", "p1"))),
                admin(), (name, args, auth) -> {
                    calls.incrementAndGet();
                    return McpToolResult.ok("should not run", new JSONObject());
                }).getJSONObject("result");
        assertEquals(0, calls.get());
        assertTrue(result.getBoolean("isError"));
        assertEquals("TOOL_DISABLED", result.getJSONObject("structuredContent").getString("errorCode"));
    }

    @Test
    public void unknownToolReturnsInvalidParamsError() throws Exception {
        JSONObject response = exchange(request("tools/call", 9,
                new JSONObject().put("name", "made_up_tool")), admin(), null);
        assertTrue(response.has("error"));
        assertEquals(-32602, response.getJSONObject("error").getInt("code"));
        assertFalse(response.has("result"));
    }

    private static JSONObject request(String method, Object id, JSONObject params) throws Exception {
        JSONObject request = new JSONObject().put("jsonrpc", "2.0").put("method", method);
        if (id != null) request.put("id", id);
        if (params != null) request.put("params", params);
        return request;
    }

    private static JSONObject exchange(JSONObject request, McpAuthContext auth,
                                       McpProtocol.ToolHandler handler) throws Exception {
        return exchangeRaw(request.toString(), auth, handler);
    }

    private static JSONObject exchangeRaw(String body, McpAuthContext auth,
                                          McpProtocol.ToolHandler handler) throws Exception {
        McpProtocol.Response response = McpProtocol.handle(body, handler, auth);
        assertEquals(200, response.status);
        assertNotNull(response.body);
        return new JSONObject(response.body);
    }

    private static boolean hasTool(JSONArray tools, String name) throws Exception {
        for (int i = 0; i < tools.length(); i++) {
            if (name.equals(tools.getJSONObject(i).getString("name"))) return true;
        }
        return false;
    }

    private static McpAuthContext admin() {
        return adminWith(false);
    }

    private static McpAuthContext adminExposingDestructive() {
        return adminWith(true);
    }

    private static McpAuthContext adminWith(boolean destructive) {
        Set<String> permissions = new HashSet<>(Arrays.asList("developer.read", "system.read"));
        return new McpAuthContext("admin", "admin:local", null, permissions, true, true, destructive);
    }
}
