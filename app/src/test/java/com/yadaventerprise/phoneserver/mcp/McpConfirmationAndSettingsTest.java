package com.yadaventerprise.phoneserver.mcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.mcp.McpConfirmation;
import com.yadaventerprise.phoneserver.data.mcp.McpSettings;
import org.json.JSONObject;
import org.junit.Test;

/** Pure JVM tests for confirmation binding and operator settings serialization. */
public class McpConfirmationAndSettingsTest {

    @Test
    public void confirmationHashIsCanonicalAndIgnoresConfirmationFields() throws Exception {
        JSONObject first = new JSONObject()
                .put("projectId", "p1")
                .put("includeFiles", true)
                .put("confirm", false)
                .put("challenge", "old");
        JSONObject reordered = new JSONObject()
                .put("includeFiles", true)
                .put("projectId", "p1")
                .put("confirm", true)
                .put("challenge", "different");
        assertEquals(McpConfirmation.hash(first), McpConfirmation.hash(reordered));

        JSONObject changed = new JSONObject()
                .put("projectId", "p2")
                .put("includeFiles", true);
        assertNotEquals(McpConfirmation.hash(first), McpConfirmation.hash(changed));
    }

    @Test
    public void settingsDefaultToReadOnlyAndNoBrowserOrigins() throws Exception {
        McpSettings settings = new McpSettings();
        assertTrue(settings.enabled);
        assertEquals("", settings.allowedOrigins);
        assertFalse(settings.exposeDestructiveTools);
        assertFalse(settings.toJson().getBoolean("exposeDestructiveTools"));
    }

    @Test
    public void settingsRoundTripThroughJson() throws Exception {
        JSONObject json = new JSONObject()
                .put("enabled", false)
                .put("allowedOrigins", "https://developer.example.com")
                .put("exposeDestructiveTools", true);
        McpSettings settings = McpSettings.fromJson(json);
        assertFalse(settings.enabled);
        assertEquals("https://developer.example.com", settings.allowedOrigins);
        assertTrue(settings.exposeDestructiveTools);
        assertEquals(json.getString("allowedOrigins"),
                settings.toJson().getString("allowedOrigins"));
    }
}
