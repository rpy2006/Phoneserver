package com.yadaventerprise.phoneserver.data.mcp;

import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.json.JSONObject;

/**
 * Allow-list of MCP tools. Read-only tools are exposed by default. Mutating tools
 * live in a separate list and are never advertised unless an administrator opts in,
 * and still require write permission plus a one-use confirmation challenge.
 */
public final class McpToolRegistry {
    private McpToolRegistry() {}

    public static final String GET_SERVER_STATUS = "get_server_status";
    public static final String GET_STORAGE_USAGE = "get_storage_usage";
    public static final String LIST_FILES = "list_files";
    public static final String SEARCH_FILES = "search_files";
    public static final String GET_API_USAGE = "get_api_usage";
    public static final String GET_BACKUP_STATUS = "get_backup_status";
    public static final String GET_SECURITY_EVENTS = "get_security_events";
    public static final String CREATE_BACKUP = "create_backup";
    public static final String CLEAN_TEMP_FILES = "clean_temp_files";

    public static final List<McpTool> READ_TOOLS = Collections.unmodifiableList(Arrays.asList(
            new McpTool(GET_SERVER_STATUS, "Server status",
                    "Return the recorded server status, health score, request outcomes and warnings. "
                            + "Uses live diagnostics only; does not infer an unrecorded cause.",
                    TokenPolicy.SYSTEM_READ, false,
                    object(props("detail", bool("Include full diagnostics detail", false)))),
            new McpTool(GET_STORAGE_USAGE, "Storage usage",
                    "Return recorded device storage totals, free space and PhoneServer content counts.",
                    TokenPolicy.SYSTEM_READ, false, object(props())),
            new McpTool(LIST_FILES, "List files",
                    "List indexed PhoneServer files from recorded file metadata. Omit projectId to use "
                            + "the token's project scope; an unscoped token may read all projects.",
                    TokenPolicy.FILES_READ, false, object(props(
                            "projectId", str("Optional project id; restricted to the token's scope"),
                            "folder", str("Optional exact folder path"),
                            "limit", intRange("Maximum files to return (1-500)", 100, 1, 500)))),
            new McpTool(SEARCH_FILES, "Search files",
                    "Search indexed file names by a case-insensitive substring. No file contents are read.",
                    TokenPolicy.FILES_READ, false, object(props(
                            "query", str("Required file-name substring"),
                            "projectId", str("Optional project id; restricted to the token's scope"),
                            "limit", intRange("Maximum matches to return (1-500)", 100, 1, 500)))),
            new McpTool(GET_API_USAGE, "API usage",
                    "Return bounded API request analytics: totals, failures, rate-limit violations, "
                            + "top endpoints and recent redacted samples.",
                    TokenPolicy.ANALYTICS_READ, false, object(props(
                            "sinceHours", intRange("Look-back window in hours (1-720)", 24, 1, 720),
                            "limit", intRange("Recent samples to include (0-100)", 25, 0, 100)))),
            new McpTool(GET_BACKUP_STATUS, "Backup status",
                    "Return the recorded backup inventory and validity flags. This tool does not create, "
                            + "alter or verify backup contents.",
                    TokenPolicy.BACKUPS_READ, false, object(props(
                            "projectId", str("Optional project id; restricted to the token's scope"),
                            "limit", intRange("Maximum backup samples to return (0-50)", 10, 0, 50)))),
            new McpTool(GET_SECURITY_EVENTS, "Security events",
                    "Return redacted durable auth, block and rate-limit events. IP addresses and log "
                            + "detail are masked before they leave the server.",
                    TokenPolicy.SYSTEM_READ, false, object(props(
                            "limit", intRange("Maximum events to return (1-200)", 50, 1, 200))))
    ));

    public static final List<McpTool> DESTRUCTIVE_TOOLS = Collections.unmodifiableList(Arrays.asList(
            new McpTool(CREATE_BACKUP, "Create backup (confirmation required)",
                    "Create a project backup. Requires backups.write and a one-use confirmation challenge; "
                            + "the first call returns confirmationRequired without changing state.",
                    TokenPolicy.BACKUPS_WRITE, true, object(props(
                            "projectId", str("Required project id"),
                            "includeFiles", bool("Include project files", true),
                            "confirm", bool("Set true on the final call after reviewing the challenge", false),
                            "challenge", str("Challenge returned by the first call")))),
            new McpTool(CLEAN_TEMP_FILES, "Clean temporary files (confirmation required)",
                    "Delete only PhoneServer app view-cache files. Requires system.write and a one-use "
                            + "confirmation challenge; no other paths are touched.",
                    TokenPolicy.SYSTEM_WRITE, true, object(props(
                            "confirm", bool("Set true on the final call after reviewing the challenge", false),
                            "challenge", str("Challenge returned by the first call"))))
    ));

    public static List<McpTool> visibleTools(boolean exposeDestructiveTools) {
        if (!exposeDestructiveTools) return READ_TOOLS;
        List<McpTool> all = new ArrayList<>(READ_TOOLS);
        all.addAll(DESTRUCTIVE_TOOLS);
        return Collections.unmodifiableList(all);
    }

    public static McpTool find(String name) {
        if (name == null) return null;
        for (McpTool tool : READ_TOOLS) if (tool.name.equals(name)) return tool;
        for (McpTool tool : DESTRUCTIVE_TOOLS) if (tool.name.equals(name)) return tool;
        return null;
    }

    private static JSONObject props(Object... pairs) {
        JSONObject json = new JSONObject();
        try {
            for (int i = 0; i + 1 < pairs.length; i += 2) {
                json.put(String.valueOf(pairs[i]), pairs[i + 1]);
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return json;
    }

    private static JSONObject str(String description) {
        try {
            return new JSONObject().put("type", "string").put("description", description);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static JSONObject bool(String description, boolean defaultValue) {
        try {
            return new JSONObject().put("type", "boolean")
                    .put("description", description).put("default", defaultValue);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static JSONObject intRange(String description, int defaultValue, int min, int max) {
        try {
            return new JSONObject().put("type", "integer")
                    .put("description", description).put("default", defaultValue)
                    .put("minimum", min).put("maximum", max);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static JSONObject object(JSONObject properties) {
        try {
            return new JSONObject().put("type", "object").put("properties", properties)
                    .put("additionalProperties", false);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
