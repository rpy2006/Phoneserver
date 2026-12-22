package com.yadaventerprise.phoneserver.network.http;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.Records;
import com.yadaventerprise.phoneserver.data.modules.downloads.DownloadManagerService;
import com.yadaventerprise.phoneserver.data.modules.downloads.DownloadPolicy;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHub;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubConfig;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubEntry;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubStore;
import com.yadaventerprise.phoneserver.data.modules.photo.PhotoBackupManager;
import com.yadaventerprise.phoneserver.data.modules.photo.PhotoBackupStore;
import com.yadaventerprise.phoneserver.data.modules.status.StatusIncident;
import com.yadaventerprise.phoneserver.data.modules.status.StatusPageCollector;
import com.yadaventerprise.phoneserver.data.modules.status.StatusPageConfig;
import com.yadaventerprise.phoneserver.data.modules.status.StatusPageRenderer;
import com.yadaventerprise.phoneserver.data.modules.status.StatusPageStore;
import com.yadaventerprise.phoneserver.data.modules.status.StatusSample;
import com.yadaventerprise.phoneserver.data.modules.status.StatusSnapshot;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.security.PathGuard;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** HTTP surface for Phase 1 modules under /api/v1/modules/*. */
public final class ModulesApi {

    private ModulesApi() {
    }

    public static boolean isStatusPagePath(String path) {
        return "/status/page".equals(path) || "/status/page/".equals(path);
    }

    public static void serveStatusPage(Context context, SimpleHttpServer.Request req, OutputStream out)
            throws IOException {
        Context app = context.getApplicationContext();
        StatusPageStore store = StatusPageStore.get(app);
        StatusPageConfig config = store.getConfig();
        if (!config.publicVisible) {
            DataApi.writeRaw(out, 404, "Not Found", "application/json; charset=utf-8",
                    "{\"error\":\"status page is disabled\"}".getBytes(StandardCharsets.UTF_8),
                    context, req, "Cache-Control: no-store");
            return;
        }
        StatusSnapshot snapshot = collectAndSample(app);
        List<StatusSample> samples = store.samples(config.maxSamples);
        List<StatusIncident> incidents = store.incidents(config.maxIncidents);
        String html = StatusPageRenderer.render(snapshot, config, samples, incidents);
        DataApi.writeRaw(out, 200, "OK", "text/html; charset=utf-8",
                html.getBytes(StandardCharsets.UTF_8), context, req, "Cache-Control: no-store");
    }

    /** Called by the legacy /status probe to keep the uptime history fresh. */
    public static void recordLegacyStatusSample(Context context) {
        try {
            collectAndSample(context.getApplicationContext());
        } catch (Exception ignored) {
        }
    }

    private static StatusSnapshot collectAndSample(Context app) {
        StatusSnapshot snapshot = StatusPageCollector.collect(app);
        try {
            StatusPageStore store = StatusPageStore.get(app);
            StatusSample sample = new StatusSample();
            sample.time = snapshot.generatedAt;
            sample.status = snapshot.status;
            sample.healthScore = snapshot.healthScore;
            sample.requestCount = snapshot.requestCount;
            sample.errorCount = snapshot.errorCount;
            store.recordSample(sample, System.currentTimeMillis());
        } catch (Exception ignored) {
        }
        return snapshot;
    }

    public static void handle(Context context, SimpleHttpServer.Request req, OutputStream out,
                              DataApi.Auth auth, List<String> parts) throws Exception {
        String method = req.method == null ? "GET" : req.method.toUpperCase(Locale.US);
        if (parts.size() < 2) {
            DataApi.requireMethod(method, "GET");
            DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
            JSONArray endpoints = new JSONArray();
            endpoints.put("GET " + DataApi.BASE + "/modules");
            endpoints.put("GET/PATCH " + DataApi.BASE + "/modules/notifications");
            endpoints.put("POST " + DataApi.BASE + "/modules/notifications/test");
            endpoints.put("DELETE " + DataApi.BASE + "/modules/notifications/history");
            endpoints.put("GET " + DataApi.BASE + "/modules/status");
            endpoints.put("PATCH " + DataApi.BASE + "/modules/status/config");
            endpoints.put("POST " + DataApi.BASE + "/modules/status/incidents");
            endpoints.put("PATCH " + DataApi.BASE + "/modules/status/incidents/{id}");
            endpoints.put("GET/POST " + DataApi.BASE + "/modules/downloads");
            endpoints.put("POST " + DataApi.BASE + "/modules/downloads/{id}/{pause|resume|retry|cancel}");
            endpoints.put("DELETE " + DataApi.BASE + "/modules/downloads/{id}");
            endpoints.put("GET/PATCH " + DataApi.BASE + "/modules/photo");
            endpoints.put("POST " + DataApi.BASE + "/modules/photo/run");
            endpoints.put("DELETE " + DataApi.BASE + "/modules/photo/index");
            DataApi.sendJson(context, req, out, 200, DataApi.wrap("endpoints", endpoints));
            return;
        }
        String section = parts.get(1);
        if ("notifications".equals(section)) {
            handleNotifications(context, req, out, auth, method, parts);
        } else if ("status".equals(section)) {
            handleStatus(context, req, out, auth, method, parts);
        } else if ("downloads".equals(section)) {
            handleDownloads(context, req, out, auth, method, parts);
        } else if ("photo".equals(section)) {
            handlePhoto(context, req, out, auth, method, parts);
        } else {
            throw DataException.notFound("module");
        }
    }

    // ---- notifications ----

    private static void handleNotifications(Context context, SimpleHttpServer.Request req, OutputStream out,
                                            DataApi.Auth auth, String method, List<String> parts) throws Exception {
        Context app = context.getApplicationContext();
        NotificationHubStore store = NotificationHubStore.get(app);
        if (parts.size() == 2) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                JSONObject json = new JSONObject();
                json.put("config", store.getConfig().toJson());
                JSONArray history = new JSONArray();
                int limit = boundedQuery(req, "limit", 50, 1, 200);
                for (NotificationHubEntry entry : store.history(limit)) history.put(entry.toJson());
                json.put("history", history);
                DataApi.sendJson(context, req, out, 200, json);
                return;
            }
            if (method.equals("PATCH")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                NotificationHubConfig config = store.getConfig();
                if (body.has("enabled")) config.enabled = body.optBoolean("enabled", config.enabled);
                if (body.has("localEnabled")) config.localEnabled = body.optBoolean("localEnabled", config.localEnabled);
                if (body.has("webhookEnabled")) config.webhookEnabled = body.optBoolean("webhookEnabled", config.webhookEnabled);
                if (body.has("systemEventsEnabled")) {
                    config.systemEventsEnabled = body.optBoolean("systemEventsEnabled", config.systemEventsEnabled);
                }
                if (body.has("minSeverity")) config.minSeverity = NotificationHubConfig.normalizeSeverity(body.optString("minSeverity", ""));
                if (body.has("maxHistory")) {
                    config.maxHistory = Math.max(NotificationHubConfig.MIN_HISTORY,
                            Math.min(NotificationHubConfig.MAX_HISTORY, body.optInt("maxHistory", config.maxHistory)));
                }
                store.saveConfig(config);
                DataApi.sendJson(context, req, out, 200, config.toJson());
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        if (parts.size() == 3 && parts.get(2).equals("test") && method.equals("POST")) {
            DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
            JSONObject body = req.body != null && req.body.length > 0 ? DataApi.readJson(req) : new JSONObject();
            String title = sanitizeOptional(body.optString("title", ""), 140);
            String message = sanitizeOptional(body.optString("message", ""), 600);
            if (title.isEmpty()) title = "Notification Hub test";
            if (message.isEmpty()) message = "Test notification from PhoneServer";
            NotificationHubEntry entry = NotificationHub.publish(app, NotificationHub.EVENT_TEST,
                    title, message, body.optString("severity", NotificationHubConfig.SEVERITY_INFO));
            JSONObject response = DataApi.ok();
            response.put("published", entry != null);
            if (entry != null) response.put("entry", entry.toJson());
            DataApi.sendJson(context, req, out, 200, response);
            return;
        }
        if (parts.size() == 3 && parts.get(2).equals("history") && method.equals("DELETE")) {
            requireAdmin(auth);
            store.clearHistory();
            DataApi.sendJson(context, req, out, 200, DataApi.ok());
            return;
        }
        throw DataException.notFound("endpoint");
    }

    // ---- status ----

    private static void handleStatus(Context context, SimpleHttpServer.Request req, OutputStream out,
                                     DataApi.Auth auth, String method, List<String> parts) throws Exception {
        Context app = context.getApplicationContext();
        StatusPageStore store = StatusPageStore.get(app);
        if (parts.size() == 2) {
            DataApi.requireMethod(method, "GET");
            DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
            StatusPageConfig config = store.getConfig();
            JSONObject json = new JSONObject();
            json.put("snapshot", collectAndSample(app).toJson());
            json.put("config", config.toJson());
            json.put("samples", samplesJson(store.samples(config.maxSamples)));
            json.put("incidents", incidentsJson(store.incidents(config.maxIncidents)));
            DataApi.sendJson(context, req, out, 200, json);
            return;
        }
        String action = parts.get(2);
        if (action.equals("config") && method.equals("PATCH")) {
            DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
            JSONObject body = DataApi.readJson(req);
            JSONObject merged = store.getConfig().toJson();
            if (body.has("publicVisible")) merged.put("publicVisible", body.optBoolean("publicVisible"));
            if (body.has("title")) merged.put("title", body.optString("title"));
            if (body.has("refreshSeconds")) merged.put("refreshSeconds", body.optInt("refreshSeconds"));
            if (body.has("sampleIntervalSeconds")) {
                merged.put("sampleIntervalSeconds", body.optInt("sampleIntervalSeconds"));
            }
            if (body.has("maxSamples")) merged.put("maxSamples", body.optInt("maxSamples"));
            if (body.has("maxIncidents")) merged.put("maxIncidents", body.optInt("maxIncidents"));
            StatusPageConfig config = StatusPageConfig.fromJson(merged);
            store.saveConfig(config);
            DataApi.sendJson(context, req, out, 200, config.toJson());
            return;
        }
        if (action.equals("incidents")) {
            if (parts.size() == 3 && method.equals("POST")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                String title = sanitizeOptional(body.optString("title", ""), 120);
                if (title.isEmpty()) throw new DataException("incident title is required", 400);
                StatusIncident incident = StatusIncident.create(StorageLayout.generateId(),
                        System.currentTimeMillis(), title, body.optString("detail", ""),
                        body.optString("severity", StatusIncident.SEVERITY_INFO));
                store.addIncident(incident);
                NotificationHub.publish(app, NotificationHub.EVENT_STATUS_INCIDENT,
                        "Status incident opened", incident.title,
                        StatusIncident.SEVERITY_CRITICAL.equals(incident.severity)
                                ? NotificationHubConfig.SEVERITY_CRITICAL : NotificationHubConfig.SEVERITY_WARNING);
                DataApi.sendJson(context, req, out, 201, incident.toJson());
                return;
            }
            if (parts.size() == 4 && method.equals("PATCH")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                if (!body.optBoolean("resolved", true)) {
                    throw new DataException("only incident resolution is supported", 400);
                }
                StatusIncident updated = store.resolveIncident(parts.get(3), System.currentTimeMillis());
                if (updated == null) throw DataException.notFound("incident");
                NotificationHub.publish(app, NotificationHub.EVENT_STATUS_INCIDENT,
                        "Status incident resolved", updated.title, NotificationHubConfig.SEVERITY_INFO);
                DataApi.sendJson(context, req, out, 200, updated.toJson());
                return;
            }
            throw DataException.notFound("endpoint");
        }
        if (action.equals("history") && method.equals("DELETE")) {
            requireAdmin(auth);
            store.clearHistory();
            DataApi.sendJson(context, req, out, 200, DataApi.ok());
            return;
        }
        throw DataException.notFound("endpoint");
    }

    private static JSONArray samplesJson(List<StatusSample> samples) throws JSONException {
        JSONArray arr = new JSONArray();
        for (StatusSample sample : samples) arr.put(sample.toJson());
        return arr;
    }

    private static JSONArray incidentsJson(List<StatusIncident> incidents) throws JSONException {
        JSONArray arr = new JSONArray();
        for (StatusIncident incident : incidents) arr.put(incident.toJson());
        return arr;
    }

    // ---- downloads ----

    private static void handleDownloads(Context context, SimpleHttpServer.Request req, OutputStream out,
                                        DataApi.Auth auth, String method, List<String> parts) throws Exception {
        if (parts.size() == 2) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                JSONObject json = new JSONObject();
                json.put("downloads", DownloadManagerService.list(context));
                json.put("maxBytes", DownloadPolicy.MAX_DOWNLOAD_BYTES);
                json.put("maxActive", DownloadPolicy.MAX_ACTIVE_DOWNLOADS);
                DataApi.sendJson(context, req, out, 200, json);
                return;
            }
            if (method.equals("POST")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                try {
                    com.yadaventerprise.phoneserver.data.transfer.TransferRecord record =
                            DownloadManagerService.enqueue(context, body.optString("url", ""),
                                    body.optString("name", ""), body.optString("folder", ""));
                    JSONObject response = DataApi.ok();
                    response.put("download", DownloadManagerService.toJson(record));
                    DataApi.sendJson(context, req, out, 202, response);
                    return;
                } catch (IllegalArgumentException | IllegalStateException e) {
                    throw new DataException(e.getMessage(), 400);
                }
            }
            throw new DataException("method not allowed", 405);
        }
        String id = parts.get(2);
        if (parts.size() == 3 && method.equals("DELETE")) {
            requireAdmin(auth);
            if (!DownloadManagerService.remove(context, id)) throw DataException.notFound("download");
            DataApi.sendJson(context, req, out, 200, DataApi.ok());
            return;
        }
        if (parts.size() == 4 && method.equals("POST")) {
            DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
            try {
                JSONObject updated = DownloadManagerService.control(context, id, parts.get(3));
                if (updated == null) throw DataException.notFound("download");
                DataApi.sendJson(context, req, out, 200, updated);
                return;
            } catch (IllegalArgumentException e) {
                DataApi.sendError(context, req, out, 400, e.getMessage());
                return;
            }
        }
        throw DataException.notFound("endpoint");
    }

    // ---- photo backup ----

    private static void handlePhoto(Context context, SimpleHttpServer.Request req, OutputStream out,
                                    DataApi.Auth auth, String method, List<String> parts) throws Exception {
        Context app = context.getApplicationContext();
        PhotoBackupStore store = PhotoBackupStore.get(app);
        if (parts.size() == 2) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                JSONObject json = new JSONObject();
                json.put("config", store.getConfig().toJson());
                List<PhotoBackupStore.BackupEntry> entries = store.entries();
                json.put("indexedCount", entries.size());
                JSONArray recent = new JSONArray();
                int start = Math.max(0, entries.size() - 25);
                for (int i = start; i < entries.size(); i++) {
                    PhotoBackupStore.BackupEntry entry = entries.get(i);
                    JSONObject o = new JSONObject();
                    o.put("mediaId", sanitizeOptional(entry.mediaId, 64));
                    o.put("name", SystemLogSanitizer.sanitize(entry.name));
                    o.put("sizeBytes", entry.sizeBytes);
                    o.put("checksum", entry.checksum);
                    o.put("backedUpAt", entry.backedUpAt);
                    recent.put(o);
                }
                json.put("recent", recent);
                json.put("mediaPermission", PhotoBackupManager.hasMediaPermission(app, store.getConfig().includeVideos));
                DataApi.sendJson(context, req, out, 200, json);
                return;
            }
            if (method.equals("PATCH")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                PhotoBackupStore.PhotoBackupConfig config = store.getConfig();
                if (body.has("enabled")) config.enabled = body.optBoolean("enabled", config.enabled);
                if (body.has("projectId")) config.projectId = body.optString("projectId", config.projectId).trim();
                if (body.has("folderPath")) {
                    String folder = PathGuard.normalizeRelative(body.optString("folderPath", config.folderPath));
                    if (folder == null) throw new DataException("invalid folder path", 400);
                    config.folderPath = folder;
                }
                if (body.has("includeVideos")) config.includeVideos = body.optBoolean("includeVideos", config.includeVideos);
                if (body.has("wifiOnly")) config.wifiOnly = body.optBoolean("wifiOnly", config.wifiOnly);
                if (body.has("maxItemsPerRun")) {
                    config.maxItemsPerRun = Math.max(PhotoBackupStore.MIN_ITEMS_PER_RUN,
                            Math.min(PhotoBackupStore.MAX_ITEMS_PER_RUN,
                                    body.optInt("maxItemsPerRun", config.maxItemsPerRun)));
                }
                if (config.enabled) {
                    try {
                        Records.ProjectRecord project = ProjectStore.require(app, config.projectId);
                        DataApi.requireProjectAccess(auth, project.id);
                    } catch (DataException e) {
                        throw e;
                    } catch (Exception e) {
                        throw new DataException("a valid destination project is required", 400);
                    }
                }
                store.saveConfig(config);
                DataApi.sendJson(context, req, out, 200, config.toJson());
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        if (parts.size() == 3 && parts.get(2).equals("run") && method.equals("POST")) {
            DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
            PhotoBackupStore.PhotoBackupConfig config = store.getConfig();
            if (config.enabled) {
                try {
                    DataApi.requireProjectAccess(auth, ProjectStore.require(app, config.projectId).id);
                } catch (DataException e) {
                    throw e;
                } catch (Exception ignored) {
                }
            }
            PhotoBackupManager.Result result = PhotoBackupManager.runOnce(app);
            DataApi.sendJson(context, req, out, 200, result.toJson());
            return;
        }
        if (parts.size() == 3 && parts.get(2).equals("index") && method.equals("DELETE")) {
            requireAdmin(auth);
            store.clearIndex();
            DataApi.sendJson(context, req, out, 200, DataApi.ok());
            return;
        }
        throw DataException.notFound("endpoint");
    }

    private static String sanitizeOptional(String value, int max) {
        String text = SystemLogSanitizer.sanitize(value == null ? "" : value.trim());
        return text.length() > max ? text.substring(0, max) : text;
    }

    private static int boundedQuery(SimpleHttpServer.Request req, String key, int fallback, int min, int max) {
        try {
            String raw = req.query.get(key);
            if (raw == null) return fallback;
            return Math.max(min, Math.min(max, Integer.parseInt(raw.trim())));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static void requireAdmin(DataApi.Auth auth) throws DataException {
        if (!auth.admin) throw DataException.forbidden("administrator access required");
    }
}
