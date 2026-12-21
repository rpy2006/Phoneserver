package com.yadaventerprise.phoneserver.network.http;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.ai.AiRedactor;
import com.yadaventerprise.phoneserver.data.database.Records;
import com.yadaventerprise.phoneserver.data.developer.ApiUsageEntry;
import com.yadaventerprise.phoneserver.data.developer.ApiUsageStore;
import com.yadaventerprise.phoneserver.data.mcp.McpAuthContext;
import com.yadaventerprise.phoneserver.data.mcp.McpConfirmation;
import com.yadaventerprise.phoneserver.data.mcp.McpConfirmationStore;
import com.yadaventerprise.phoneserver.data.mcp.McpProtocol;
import com.yadaventerprise.phoneserver.data.mcp.McpTool;
import com.yadaventerprise.phoneserver.data.mcp.McpToolRegistry;
import com.yadaventerprise.phoneserver.data.mcp.McpToolResult;
import com.yadaventerprise.phoneserver.data.reliability.DiagnosticRedactor;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.storage.BackupManager;
import com.yadaventerprise.phoneserver.data.storage.FileStore;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import com.yadaventerprise.phoneserver.data.system.DiagnosticsCenter;
import com.yadaventerprise.phoneserver.data.system.SystemDiagnostics;
import com.yadaventerprise.phoneserver.data.system.SystemMaintenance;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Executes only allow-listed MCP tools against real PhoneServer state. */
final class McpToolExecutor implements McpProtocol.ToolHandler {
    private final Context context;
    private final McpAuthContext auth;

    McpToolExecutor(Context context, McpAuthContext auth) {
        this.context = context;
        this.auth = auth;
    }

    @Override
    public McpToolResult call(String name, JSONObject arguments, McpAuthContext ignored) {
        McpTool tool = McpToolRegistry.find(name);
        if (tool == null) return error("Unknown tool.", "UNKNOWN_TOOL");
        JSONObject args = arguments == null ? new JSONObject() : arguments;
        if (tool.destructive) {
            McpToolResult gate = confirmDestructive(tool, args);
            if (gate != null) return gate;
        }
        try {
            switch (name) {
                case McpToolRegistry.GET_SERVER_STATUS:
                    return serverStatus(args);
                case McpToolRegistry.GET_STORAGE_USAGE:
                    return storageUsage();
                case McpToolRegistry.LIST_FILES:
                    return listFiles(args);
                case McpToolRegistry.SEARCH_FILES:
                    return searchFiles(args);
                case McpToolRegistry.GET_API_USAGE:
                    return apiUsage(args);
                case McpToolRegistry.GET_BACKUP_STATUS:
                    return backupStatus(args);
                case McpToolRegistry.GET_SECURITY_EVENTS:
                    return securityEvents(args);
                case McpToolRegistry.CREATE_BACKUP:
                    return createBackup(args);
                case McpToolRegistry.CLEAN_TEMP_FILES:
                    return cleanTempFiles();
                default:
                    return error("Unknown tool.", "UNKNOWN_TOOL");
            }
        } catch (Exception e) {
            String message = AiRedactor.redact(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            return error("Tool execution failed: " + message, "EXECUTION_FAILED");
        }
    }

    private McpToolResult confirmDestructive(McpTool tool, JSONObject args) {
        if (!auth.exposeDestructiveTools || !auth.can(tool.requiredPermission) || !auth.canWrite) {
            JSONObject extra = new JSONObject();
            try {
                extra.put("errorCode", "FORBIDDEN");
                extra.put("requiredPermission", tool.requiredPermission);
            } catch (Exception ignored) {
            }
            return error("This operation requires " + tool.requiredPermission
                    + " on a write-capable credential.", extra);
        }
        String hash = McpConfirmation.hash(args);
        boolean confirmed = args.optBoolean("confirm", false);
        String challenge = args.optString("challenge", "");
        long now = System.currentTimeMillis();
        McpConfirmationStore store = McpConfirmationStore.get(context);
        if (!confirmed) {
            String issued = store.issue(auth.ownerId, tool.name, hash, now);
            JSONObject extra = new JSONObject();
            try {
                extra.put("errorCode", "CONFIRMATION_REQUIRED")
                        .put("confirmationRequired", true)
                        .put("challenge", issued)
                        .put("expiresInSeconds", McpConfirmation.TTL_MS / 1000)
                        .put("requiredPermission", tool.requiredPermission)
                        .put("operationHash", hash);
            } catch (Exception ignored) {
            }
            return error("No state was changed. Review the operation and call again with "
                    + "confirm=true and the challenge below.", extra);
        }
        if (!store.consume(challenge, auth.ownerId, tool.name, hash, now)) {
            return error("Confirmation challenge is missing, expired, or does not match this operation.",
                    "INVALID_CONFIRMATION");
        }
        return null;
    }

    private McpToolResult serverStatus(JSONObject args) throws Exception {
        JSONObject status = DiagnosticsCenter.collectStatus(context).toJson();
        if (args.optBoolean("detail", false)) {
            JSONObject detailed = DiagnosticsCenter.collect(context, 100);
            status.put("detail", detailed);
        }
        return ok("Server status from recorded diagnostics.", status);
    }

    private McpToolResult storageUsage() throws Exception {
        JSONObject diagnostics = SystemDiagnostics.collect(context);
        JSONObject resources = diagnostics.optJSONObject("resources");
        JSONObject content = diagnostics.optJSONObject("content");
        JSONObject result = new JSONObject();
        result.put("generatedAt", diagnostics.opt("generatedAt"));
        result.put("resources", resources == null ? new JSONObject() : resources);
        result.put("content", content == null ? new JSONObject() : content);
        result.put("note", "Storage figures are device-volume totals. Content counts come from the "
                + "PhoneServer index; no unindexed files are claimed.");
        return ok("Storage usage from recorded device and index state.", result);
    }

    private McpToolResult listFiles(JSONObject args) throws Exception {
        int limit = clamp(args.optInt("limit", 100), 1, 500);
        String folder = emptyToNull(args.optString("folder", ""));
        JSONArray files = new JSONArray();
        boolean truncated = false;
        for (Records.ProjectRecord project : resolveProjects(args.optString("projectId", ""))) {
            List<Records.FileRecord> records = folder == null
                    ? FileStore.listAll(context, project.id)
                    : FileStore.list(context, project.id, folder);
            for (Records.FileRecord record : records) {
                if (files.length() >= limit) {
                    truncated = true;
                    break;
                }
                JSONObject json = DataApi.fileJson(record);
                json.put("projectId", project.id);
                json.put("projectName", AiRedactor.redact(project.name));
                files.put(json);
            }
            if (truncated) break;
        }
        return ok("Indexed files from recorded metadata.", new JSONObject()
                .put("files", files).put("limit", limit).put("truncated", truncated));
    }

    private McpToolResult searchFiles(JSONObject args) throws Exception {
        String query = args.optString("query", "");
        if (query.trim().isEmpty()) return error("query is required.", "INVALID_ARGUMENT");
        String needle = query.toLowerCase(Locale.US);
        int limit = clamp(args.optInt("limit", 100), 1, 500);
        JSONArray files = new JSONArray();
        boolean truncated = false;
        for (Records.ProjectRecord project : resolveProjects(args.optString("projectId", ""))) {
            for (Records.FileRecord record : FileStore.listAll(context, project.id)) {
                String name = record.originalName == null ? "" : record.originalName.toLowerCase(Locale.US);
                if (!name.contains(needle)) continue;
                if (files.length() >= limit) {
                    truncated = true;
                    break;
                }
                JSONObject json = DataApi.fileJson(record);
                json.put("projectId", project.id);
                json.put("projectName", AiRedactor.redact(project.name));
                files.put(json);
            }
            if (truncated) break;
        }
        return ok("Matching indexed file names; file contents were not read.", new JSONObject()
                .put("query", AiRedactor.redact(query)).put("files", files)
                .put("limit", limit).put("truncated", truncated));
    }

    private McpToolResult apiUsage(JSONObject args) throws Exception {
        int hours = clamp(args.optInt("sinceHours", 24), 1, 720);
        int limit = clamp(args.optInt("limit", 25), 0, 100);
        long since = System.currentTimeMillis() - hours * 60L * 60L * 1000L;
        JSONObject summary = ApiUsageStore.get(context).summary(since);
        JSONArray recent = new JSONArray();
        if (limit > 0) {
            for (ApiUsageEntry entry : ApiUsageStore.get(context).list(limit)) {
                JSONObject json = entry.toJson();
                json.put("ip", DiagnosticRedactor.maskIp(entry.ip));
                json.put("tokenName", AiRedactor.redact(entry.tokenName));
                recent.put(json);
            }
        }
        summary.put("recent", recent);
        return ok("API usage from bounded recorded telemetry.", summary);
    }

    private McpToolResult backupStatus(JSONObject args) throws Exception {
        int limit = clamp(args.optInt("limit", 10), 0, 50);
        int backups = 0, valid = 0, invalid = 0;
        long bytes = 0, newest = 0;
        JSONArray samples = new JSONArray();
        for (Records.ProjectRecord project : resolveProjects(args.optString("projectId", ""))) {
            for (Records.BackupRecord backup : BackupManager.list(context, project.id)) {
                backups++;
                if (backup.valid) valid++; else invalid++;
                bytes += Math.max(0, backup.sizeBytes);
                if (backup.createdAt > newest) newest = backup.createdAt;
                if (samples.length() < limit) {
                    samples.put(new JSONObject()
                            .put("projectId", project.id)
                            .put("projectName", AiRedactor.redact(project.name))
                            .put("fileName", AiRedactor.redact(backup.fileName))
                            .put("valid", backup.valid)
                            .put("sizeBytes", backup.sizeBytes)
                            .put("createdAt", backup.createdAt));
                }
            }
        }
        return ok("Backup inventory from recorded backup metadata; contents were not verified.",
                new JSONObject()
                        .put("backups", backups)
                        .put("valid", valid)
                        .put("invalid", invalid)
                        .put("totalBytes", bytes)
                        .put("totalSize", ServerStats.formatBytes(bytes))
                        .put("newestCreatedAt", newest)
                        .put("samples", samples)
                        .put("contentsVerified", false));
    }

    private McpToolResult securityEvents(JSONObject args) throws Exception {
        int limit = clamp(args.optInt("limit", 50), 1, 200);
        JSONArray events = SystemApi.securityEventsJson(context, limit);
        return ok("Redacted durable security events.", new JSONObject().put("events", events));
    }

    private McpToolResult createBackup(JSONObject args) throws Exception {
        String projectId = args.optString("projectId", "");
        if (projectId.trim().isEmpty()) return error("projectId is required.", "INVALID_ARGUMENT");
        Records.ProjectRecord project = resolveProjects(projectId).get(0);
        Records.BackupRecord backup = BackupManager.create(context, project.id,
                args.optBoolean("includeFiles", true), "MCP client requested backup");
        JSONObject result = new JSONObject()
                .put("id", backup.id)
                .put("projectId", backup.projectId)
                .put("fileName", AiRedactor.redact(backup.fileName))
                .put("sizeBytes", backup.sizeBytes)
                .put("includesFiles", backup.includesFiles)
                .put("valid", backup.valid)
                .put("createdAt", backup.createdAt);
        return ok("Backup created after explicit confirmation.", result);
    }

    private McpToolResult cleanTempFiles() throws Exception {
        JSONObject result = SystemMaintenance.cleanTempFiles(context).toJson();
        return ok("App view-cache files cleaned after explicit confirmation.", result);
    }

    private List<Records.ProjectRecord> resolveProjects(String requested) throws Exception {
        String projectId = emptyToNull(requested);
        if (projectId != null) {
            if (auth.projectId != null && !auth.projectId.equals(projectId)) {
                throw new DataException("project is outside this token's scope", 403);
            }
            Records.ProjectRecord project = ProjectStore.require(context, projectId);
            List<Records.ProjectRecord> one = new ArrayList<>();
            one.add(project);
            return one;
        }
        if (auth.projectId != null) {
            List<Records.ProjectRecord> one = new ArrayList<>();
            one.add(ProjectStore.require(context, auth.projectId));
            return one;
        }
        return ProjectStore.list(context);
    }

    private static String emptyToNull(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static McpToolResult ok(String text, JSONObject structured) {
        return McpToolResult.ok(text, structured);
    }

    private static McpToolResult error(String message, String code) {
        JSONObject extra = new JSONObject();
        try {
            extra.put("errorCode", code);
        } catch (Exception ignored) {
        }
        return error(message, extra);
    }

    private static McpToolResult error(String message, JSONObject extra) {
        return McpToolResult.error(AiRedactor.redact(message), extra);
    }
}
