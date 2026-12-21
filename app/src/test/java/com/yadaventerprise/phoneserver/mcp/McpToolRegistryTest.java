package com.yadaventerprise.phoneserver.mcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.mcp.McpAuthContext;
import com.yadaventerprise.phoneserver.data.mcp.McpTool;
import com.yadaventerprise.phoneserver.data.mcp.McpToolRegistry;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;

/** Pure JVM allow-list and authorization metadata tests. */
public class McpToolRegistryTest {

    @Test
    public void exactReadOnlyToolSetIsExposedByDefault() throws Exception {
        assertEquals(7, McpToolRegistry.READ_TOOLS.size());
        List<McpTool> visible = McpToolRegistry.visibleTools(false);
        assertEquals(McpToolRegistry.READ_TOOLS, visible);
        assertNull(McpToolRegistry.find("not_a_tool"));
        for (String name : Arrays.asList(
                McpToolRegistry.GET_SERVER_STATUS,
                McpToolRegistry.GET_STORAGE_USAGE,
                McpToolRegistry.LIST_FILES,
                McpToolRegistry.SEARCH_FILES,
                McpToolRegistry.GET_API_USAGE,
                McpToolRegistry.GET_BACKUP_STATUS,
                McpToolRegistry.GET_SECURITY_EVENTS)) {
            assertNotNull(name, McpToolRegistry.find(name));
        }
    }

    @Test
    public void destructiveToolsAreSeparateAndOptIn() {
        assertEquals(2, McpToolRegistry.DESTRUCTIVE_TOOLS.size());
        assertEquals(9, McpToolRegistry.visibleTools(true).size());
        for (McpTool tool : McpToolRegistry.READ_TOOLS) {
            assertFalse(tool.destructive);
        }
        for (McpTool tool : McpToolRegistry.DESTRUCTIVE_TOOLS) {
            assertTrue(tool.destructive);
        }
    }

    @Test
    public void everyToolPublishesValidMetadata() throws Exception {
        List<McpTool> tools = McpToolRegistry.visibleTools(true);
        for (McpTool tool : tools) {
            JSONObject json = tool.toJson();
            assertEquals(tool.name, json.getString("name"));
            assertFalse(json.getString("description").isEmpty());
            assertEquals("object", json.getJSONObject("inputSchema").getString("type"));
            assertNotNull(json.getJSONObject("inputSchema").getJSONObject("properties"));
            assertFalse(json.getJSONObject("inputSchema").getBoolean("additionalProperties"));
            JSONObject annotations = json.getJSONObject("annotations");
            assertEquals(!tool.destructive, annotations.getBoolean("readOnlyHint"));
            assertEquals(tool.destructive, annotations.getBoolean("destructiveHint"));
            assertFalse(annotations.getBoolean("openWorldHint"));
        }
    }

    @Test
    public void toolsRequireExistingActionSpecificPermissions() {
        assertEquals(TokenPolicy.SYSTEM_READ,
                McpToolRegistry.find(McpToolRegistry.GET_SERVER_STATUS).requiredPermission);
        assertEquals(TokenPolicy.FILES_READ,
                McpToolRegistry.find(McpToolRegistry.LIST_FILES).requiredPermission);
        assertEquals(TokenPolicy.ANALYTICS_READ,
                McpToolRegistry.find(McpToolRegistry.GET_API_USAGE).requiredPermission);
        assertEquals(TokenPolicy.BACKUPS_READ,
                McpToolRegistry.find(McpToolRegistry.GET_BACKUP_STATUS).requiredPermission);
        assertEquals(TokenPolicy.BACKUPS_WRITE,
                McpToolRegistry.find(McpToolRegistry.CREATE_BACKUP).requiredPermission);
        assertEquals(TokenPolicy.SYSTEM_WRITE,
                McpToolRegistry.find(McpToolRegistry.CLEAN_TEMP_FILES).requiredPermission);
        for (McpTool tool : McpToolRegistry.visibleTools(true)) {
            assertTrue(TokenPolicy.allPermissions().contains(tool.requiredPermission));
        }
    }

    @Test
    public void authContextDoesNotInferPermissionFromWriteCapability() {
        McpAuthContext readOnly = new McpAuthContext("token:1", "token:1", null,
                Collections.emptySet(), true, false, true);
        assertFalse(readOnly.can(TokenPolicy.SYSTEM_READ));
        assertFalse(readOnly.can(TokenPolicy.SYSTEM_WRITE));

        McpAuthContext scoped = new McpAuthContext("token:2", "token:2", null,
                new HashSet<>(Arrays.asList(TokenPolicy.SYSTEM_READ)), false, false, true);
        assertTrue(scoped.can(TokenPolicy.SYSTEM_READ));
        assertFalse(scoped.can(TokenPolicy.SYSTEM_WRITE));

        McpAuthContext admin = new McpAuthContext("admin", "admin:local", null,
                Collections.emptySet(), true, true, true);
        assertTrue(admin.can(TokenPolicy.SYSTEM_WRITE));
    }
}
