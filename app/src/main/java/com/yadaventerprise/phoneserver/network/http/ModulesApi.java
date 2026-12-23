package com.yadaventerprise.phoneserver.network.http;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.Records;
import com.yadaventerprise.phoneserver.data.modules.automation.AutomationConfig;
import com.yadaventerprise.phoneserver.data.modules.automation.AutomationEngine;
import com.yadaventerprise.phoneserver.data.modules.automation.AutomationPolicy;
import com.yadaventerprise.phoneserver.data.modules.automation.AutomationRule;
import com.yadaventerprise.phoneserver.data.modules.automation.AutomationRunEntry;
import com.yadaventerprise.phoneserver.data.modules.automation.AutomationStore;
import com.yadaventerprise.phoneserver.data.modules.clipboard.ClipboardConfig;
import com.yadaventerprise.phoneserver.data.modules.clipboard.ClipboardEntry;
import com.yadaventerprise.phoneserver.data.modules.clipboard.ClipboardPolicy;
import com.yadaventerprise.phoneserver.data.modules.clipboard.ClipboardStore;
import com.yadaventerprise.phoneserver.data.modules.clipboard.ClipboardSyncService;
import com.yadaventerprise.phoneserver.data.modules.dbbrowser.DbBrowserPolicy;
import com.yadaventerprise.phoneserver.data.modules.dbbrowser.DbBrowserStore;
import com.yadaventerprise.phoneserver.data.modules.dbbrowser.SavedQuery;
import com.yadaventerprise.phoneserver.data.modules.downloads.DownloadManagerService;
import com.yadaventerprise.phoneserver.data.modules.notes.NoteEntry;
import com.yadaventerprise.phoneserver.data.modules.qr.QrConfig;
import com.yadaventerprise.phoneserver.data.modules.qr.QrEntry;
import com.yadaventerprise.phoneserver.data.modules.qr.QrPolicy;
import com.yadaventerprise.phoneserver.data.modules.qr.QrService;
import com.yadaventerprise.phoneserver.data.modules.qr.QrStore;
import com.yadaventerprise.phoneserver.data.modules.notes.NoteRevision;
import com.yadaventerprise.phoneserver.data.modules.notes.NotesConfig;
import com.yadaventerprise.phoneserver.data.modules.notes.NotesPolicy;
import com.yadaventerprise.phoneserver.data.modules.notes.NotesService;
import com.yadaventerprise.phoneserver.data.modules.notes.NotesStore;
import com.yadaventerprise.phoneserver.data.modules.media.MediaIndexEntry;
import com.yadaventerprise.phoneserver.data.modules.media.MediaIndexer;
import com.yadaventerprise.phoneserver.data.modules.media.MediaPlayEntry;
import com.yadaventerprise.phoneserver.data.modules.media.MediaPlaylist;
import com.yadaventerprise.phoneserver.data.modules.media.MediaServerConfig;
import com.yadaventerprise.phoneserver.data.modules.media.MediaServerService;
import com.yadaventerprise.phoneserver.data.modules.media.MediaServerStore;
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
import com.yadaventerprise.phoneserver.data.modules.vault.VaultAuditEntry;
import com.yadaventerprise.phoneserver.data.modules.vault.VaultConfig;
import com.yadaventerprise.phoneserver.data.modules.vault.VaultEntry;
import com.yadaventerprise.phoneserver.data.modules.vault.VaultPasswordGenerator;
import com.yadaventerprise.phoneserver.data.modules.vault.VaultPolicy;
import com.yadaventerprise.phoneserver.data.modules.vault.VaultService;
import com.yadaventerprise.phoneserver.data.modules.vault.VaultStore;
import com.yadaventerprise.phoneserver.data.modules.website.HostedSite;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteAccessEntry;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingConfig;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingPolicy;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingService;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingStore;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import com.yadaventerprise.phoneserver.data.storage.FileStore;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTask;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTaskStore;
import com.yadaventerprise.phoneserver.data.webhooks.WebhookStore;
import com.yadaventerprise.phoneserver.model.KeyValue;
import com.yadaventerprise.phoneserver.security.PathGuard;
import com.yadaventerprise.phoneserver.security.RateLimiter;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** HTTP surface for expansion modules under /api/v1/modules/*. */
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

    private static final RateLimiter SITE_LIMITER = new RateLimiter(300, 60_000L);
    private static final RateLimiter MEDIA_LIMITER = new RateLimiter(240, 60_000L);
    private static final RateLimiter VAULT_UNLOCK_LIMITER = new RateLimiter(10, 60_000L);
    private static final RateLimiter CLIPBOARD_LIMITER = new RateLimiter(60, 60_000L);
    private static final String NO_STORE_HEADERS =
            "Cache-Control: no-store\r\nPragma: no-cache\r\nReferrer-Policy: no-referrer\r\n";

    /** Signed, short-lived browser streaming route at /media/stream. */
    public static void serveMediaStream(Context context, SimpleHttpServer.Request req,
                                        OutputStream out, SimpleHttpServer server) throws IOException {
        Context app = context.getApplicationContext();
        String ip = req == null || req.remoteIp == null ? "unknown" : req.remoteIp;
        if (!MEDIA_LIMITER.tryAcquire(ip)) {
            server.writeResponse(out, 429, "application/json",
                    "{\"error\":\"rate limit exceeded\"}".getBytes(StandardCharsets.UTF_8), null);
            return;
        }
        MediaIndexEntry entry = MediaServerService.verifyTicket(app,
                req.query.get("file"), req.query.get("exp"), req.query.get("sig"),
                System.currentTimeMillis());
        if (entry == null) {
            ZeroTrustPipeline.recordDecision(app, req, false, "media_stream_denied", "invalid stream ticket");
            server.writeResponse(out, 403, "application/json",
                    "{\"error\":\"invalid or expired stream ticket\"}".getBytes(StandardCharsets.UTF_8), null);
            return;
        }
        streamEntry(app, req, out, entry, "signed stream ticket");
    }

    private static void streamEntry(Context app, SimpleHttpServer.Request req, OutputStream out,
                                    MediaIndexEntry entry, String deniedDetail) throws IOException {
        try {
            Records.FileRecord record = FileStore.get(app, entry.projectId, entry.fileId);
            if (record == null) {
                throw DataException.notFound("file");
            }
            File content = FileStore.contentFile(app, record);
            boolean range = req != null && req.headers.get("range") != null;
            SimpleHttpServer.serveFileWithRange(app, out, req, content, entry.mime, entry.name, false);
            MediaServerService.recordPlay(app, entry, range ? 206 : 200, range);
        } catch (Exception e) {
            if (deniedDetail != null) {
                ZeroTrustPipeline.recordDecision(app, req, false, "media_stream_denied", deniedDetail);
            }
            int status = e instanceof DataException ? ((DataException) e).httpStatus() : 404;
            byte[] body = "{\"error\":\"media unavailable\"}".getBytes(StandardCharsets.UTF_8);
            out.write(("HTTP/1.1 " + status + " " + reasonFor(status) + "\r\n"
                    + "Content-Type: application/json\r\n"
                    + "Content-Length: " + body.length + "\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8));
            out.write(body);
            out.flush();
        }
    }

    private static String reasonFor(int status) {
        if (status == 404) return "Not Found";
        if (status == 403) return "Forbidden";
        if (status == 401) return "Unauthorized";
        if (status == 429) return "Too Many Requests";
        return "Error";
    }

    /** Serves a hosted site by slug under /sites/{slug}/... with visibility checks. */
    public static void serveHostedSiteBySlug(Context context, SimpleHttpServer.Request req,
                                             OutputStream out, SimpleHttpServer server,
                                             String slug, String assetPath) throws IOException {
        Context app = context.getApplicationContext();
        WebsiteHostingConfig config = WebsiteHostingStore.get(app).getConfig();
        if (!config.enabled) {
            siteError(server, out, app, null, assetPath, 404, "Not Found", "hosting disabled", false);
            return;
        }
        HostedSite site = WebsiteHostingStore.get(app).findBySlug(slug);
        if (site == null || !site.enabled) {
            siteError(server, out, app, null, assetPath, 404, "Not Found", "site not found", false);
            return;
        }
        serveHostedSite(app, req, out, server, site, assetPath);
    }

    /** Serves a site asset with access control, nosniff and CSP headers. */
    public static void serveHostedSite(Context context, SimpleHttpServer.Request req,
                                       OutputStream out, SimpleHttpServer server,
                                       HostedSite site, String assetPath) throws IOException {
        Context app = context.getApplicationContext();
        WebsiteHostingStore store = WebsiteHostingStore.get(app);
        WebsiteHostingConfig config = store.getConfig();
        String path = assetPath == null ? "index.html" : assetPath;
        String ip = req == null || req.remoteIp == null ? "unknown" : req.remoteIp;
        if (!SITE_LIMITER.tryAcquire(ip)) {
            siteError(server, out, app, site, path, 429, "Too Many Requests",
                    "rate limit exceeded", false);
            return;
        }
        String visibility = site.visibility;
        if (WebsiteHostingPolicy.VISIBILITY_PRIVATE.equals(visibility)) {
            if (req == null || !server.isAuthorizedForSite(req, false, true)) {
                siteError(server, out, app, site, path, 403, "Forbidden",
                        "private site", false);
                return;
            }
        } else if (WebsiteHostingPolicy.VISIBILITY_PASSWORD.equals(visibility)) {
            if (req == null || !server.isAuthorizedForSite(req, false, false)) {
                siteError(server, out, app, site, path, 401, "Unauthorized",
                        "password required", true);
                return;
            }
        }
        String normalized = WebsiteHostingPolicy.normalizeAssetPath(path);
        if (normalized == null || !WebsiteHostingPolicy.isAllowedAssetPath(normalized)) {
            siteError(server, out, app, site, path, 404, "Not Found", "invalid asset", false);
            return;
        }
        File file = WebsiteHostingService.resolveAsset(app, site, normalized);
        if (file == null || !file.exists() || !file.isFile() || file.length() > config.maxAssetBytes) {
            siteError(server, out, app, site, normalized, 404, "Not Found", "asset not found", false);
            return;
        }
        byte[] bytes;
        try {
            bytes = readHostedFile(file);
        } catch (Exception e) {
            siteError(server, out, app, site, normalized, 500, "Internal Server Error",
                    "read failure", false);
            return;
        }
        List<KeyValue> headers = new ArrayList<>();
        headers.add(new KeyValue("X-Content-Type-Options", "nosniff"));
        headers.add(new KeyValue("Content-Security-Policy", WebsiteHostingPolicy.contentSecurityPolicy()));
        headers.add(new KeyValue("Cache-Control", "no-store"));
        headers.add(new KeyValue("Referrer-Policy", "no-referrer"));
        server.writeResponse(out, 200, WebsiteHostingPolicy.mimeFor(normalized), bytes, headers);
        WebsiteHostingService.recordAccess(app, site, normalized, 200, "served");
    }

    private static byte[] readHostedFile(File file) throws IOException {
        try (java.io.FileInputStream in = new java.io.FileInputStream(file);
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            return out.toByteArray();
        }
    }

    private static void siteError(SimpleHttpServer server, OutputStream out, Context app,
                                  HostedSite site, String path, int status, String reason,
                                  String detail, boolean basicChallenge) throws IOException {
        List<KeyValue> headers = new ArrayList<>();
        headers.add(new KeyValue("X-Content-Type-Options", "nosniff"));
        headers.add(new KeyValue("Cache-Control", "no-store"));
        if (basicChallenge) headers.add(new KeyValue("WWW-Authenticate", "Basic realm=\"PhoneServer site\""));
        server.writeResponse(out, status, "application/json; charset=utf-8",
                ("{\"error\":\"" + reason + "\"}").getBytes(StandardCharsets.UTF_8), headers);
        if (site != null) WebsiteHostingService.recordAccess(app, site, path, status, detail);
        if (status == 401 || status == 403) {
            ZeroTrustPipeline.recordDecision(app, null, false, "hosted_site_denied", detail);
        }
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
            endpoints.put("GET/PATCH " + DataApi.BASE + "/modules/automation");
            endpoints.put("GET " + DataApi.BASE + "/modules/automation/matrix");
            endpoints.put("POST " + DataApi.BASE + "/modules/automation/rules");
            endpoints.put("PATCH/DELETE " + DataApi.BASE + "/modules/automation/rules/{id}");
            endpoints.put("POST " + DataApi.BASE + "/modules/automation/rules/{id}/run");
            endpoints.put("DELETE " + DataApi.BASE + "/modules/automation/history");
            endpoints.put("GET/PATCH " + DataApi.BASE + "/modules/website");
            endpoints.put("POST " + DataApi.BASE + "/modules/website/sites");
            endpoints.put("PATCH/DELETE " + DataApi.BASE + "/modules/website/sites/{id}");
            endpoints.put("GET/POST/DELETE " + DataApi.BASE + "/modules/website/sites/{id}/files");
            endpoints.put("DELETE " + DataApi.BASE + "/modules/website/log");
            endpoints.put("GET/PATCH " + DataApi.BASE + "/modules/media");
            endpoints.put("POST " + DataApi.BASE + "/modules/media/scan");
            endpoints.put("POST " + DataApi.BASE + "/modules/media/tickets");
            endpoints.put("GET " + DataApi.BASE + "/modules/media/stream/{fileId}");
            endpoints.put("GET/POST " + DataApi.BASE + "/modules/media/playlists");
            endpoints.put("PATCH/DELETE " + DataApi.BASE + "/modules/media/playlists/{id}");
            endpoints.put("POST " + DataApi.BASE + "/modules/media/playlists/{id}/items");
            endpoints.put("DELETE " + DataApi.BASE + "/modules/media/playlists/{id}/items/{fileId}");
            endpoints.put("DELETE " + DataApi.BASE + "/modules/media/history");
            endpoints.put("GET/PATCH/POST " + DataApi.BASE + "/modules/notes");
            endpoints.put("GET/PATCH/DELETE " + DataApi.BASE + "/modules/notes/{id}");
            endpoints.put("GET " + DataApi.BASE + "/modules/notes/{id}/history");
            endpoints.put("POST " + DataApi.BASE + "/modules/notes/{id}/restore");
            endpoints.put("GET/DELETE " + DataApi.BASE + "/modules/notes/history");
            endpoints.put("GET/PATCH " + DataApi.BASE + "/modules/vault");
            endpoints.put("POST " + DataApi.BASE + "/modules/vault/init");
            endpoints.put("POST " + DataApi.BASE + "/modules/vault/unlock");
            endpoints.put("PATCH " + DataApi.BASE + "/modules/vault/passphrase");
            endpoints.put("GET/POST " + DataApi.BASE + "/modules/vault/entries");
            endpoints.put("GET/PATCH/DELETE " + DataApi.BASE + "/modules/vault/entries/{id}");
            endpoints.put("POST " + DataApi.BASE + "/modules/vault/entries/{id}/reveal");
            endpoints.put("POST " + DataApi.BASE + "/modules/vault/generate");
            endpoints.put("GET/DELETE " + DataApi.BASE + "/modules/vault/audit");
            endpoints.put("GET/PATCH/POST/DELETE " + DataApi.BASE + "/modules/clipboard");
            endpoints.put("POST " + DataApi.BASE + "/modules/clipboard/capture");
            endpoints.put("GET/DELETE " + DataApi.BASE + "/modules/clipboard/{id}");
            endpoints.put("POST " + DataApi.BASE + "/modules/clipboard/apply/{id}");
            endpoints.put("GET/PATCH " + DataApi.BASE + "/modules/qr");
            endpoints.put("POST " + DataApi.BASE + "/modules/qr/render");
            endpoints.put("GET/POST " + DataApi.BASE + "/modules/qr/items");
            endpoints.put("GET/PATCH/DELETE " + DataApi.BASE + "/modules/qr/items/{id}");
            endpoints.put("GET " + DataApi.BASE + "/modules/qr/items/{id}/image");
            endpoints.put("GET " + DataApi.BASE + "/modules/dbbrowser");
            endpoints.put("GET " + DataApi.BASE + "/modules/dbbrowser/{projectId}/databases");
            endpoints.put("GET " + DataApi.BASE + "/modules/dbbrowser/{projectId}/databases/{db}/tables");
            endpoints.put("GET " + DataApi.BASE + "/modules/dbbrowser/{projectId}/databases/{db}/tables/{table}");
            endpoints.put("POST " + DataApi.BASE + "/modules/dbbrowser/{projectId}/databases/{db}/query");
            endpoints.put("GET/POST " + DataApi.BASE + "/modules/dbbrowser/{projectId}/saved-queries");
            endpoints.put("DELETE " + DataApi.BASE + "/modules/dbbrowser/{projectId}/saved-queries/{id}");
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
        } else if ("automation".equals(section)) {
            handleAutomation(context, req, out, auth, method, parts);
        } else if ("website".equals(section)) {
            handleWebsite(context, req, out, auth, method, parts);
        } else if ("media".equals(section)) {
            handleMedia(context, req, out, auth, method, parts);
        } else if ("notes".equals(section)) {
            handleNotes(context, req, out, auth, method, parts);
        } else if ("vault".equals(section)) {
            handleVault(context, req, out, auth, method, parts);
        } else if ("clipboard".equals(section)) {
            handleClipboard(context, req, out, auth, method, parts);
        } else if ("qr".equals(section)) {
            handleQr(context, req, out, auth, method, parts);
        } else if ("dbbrowser".equals(section)) {
            handleDbBrowser(context, req, out, auth, method, parts);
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

    // ---- automation hub ----

    private static void handleAutomation(Context context, SimpleHttpServer.Request req, OutputStream out,
                                         DataApi.Auth auth, String method, List<String> parts) throws Exception {
        Context app = context.getApplicationContext();
        AutomationStore store = AutomationStore.get(app);
        if (parts.size() == 2) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                JSONArray rules = new JSONArray();
                for (AutomationRule rule : store.rules()) rules.put(rule.toJson());
                JSONArray history = new JSONArray();
                int limit = boundedQuery(req, "limit", 50, 1, 200);
                for (AutomationRunEntry entry : store.history(limit)) history.put(entry.toJson());
                JSONObject json = new JSONObject();
                json.put("config", store.getConfig().toJson());
                json.put("rules", rules);
                json.put("history", history);
                json.put("matrix", AutomationPolicy.buildMatrix(store.rules(), ScheduledTaskStore.get(app).enabled()));
                DataApi.sendJson(context, req, out, 200, json);
                return;
            }
            if (method.equals("PATCH")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                AutomationConfig config = store.getConfig();
                if (body.has("enabled")) config.enabled = body.optBoolean("enabled", config.enabled);
                if (body.has("maxHistory")) {
                    config.maxHistory = Math.max(AutomationConfig.MIN_HISTORY,
                            Math.min(AutomationConfig.MAX_HISTORY, body.optInt("maxHistory", config.maxHistory)));
                }
                store.saveConfig(config);
                DataApi.sendJson(context, req, out, 200, config.toJson());
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        String action = parts.get(2);
        if (action.equals("matrix") && parts.size() == 3 && method.equals("GET")) {
            DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
            DataApi.sendJson(context, req, out, 200,
                    AutomationPolicy.buildMatrix(store.rules(), ScheduledTaskStore.get(app).enabled()));
            return;
        }
        if (action.equals("history") && parts.size() == 3 && method.equals("DELETE")) {
            requireAdmin(auth);
            store.clearHistory();
            DataApi.sendJson(context, req, out, 200, DataApi.ok());
            return;
        }
        if (action.equals("rules")) {
            if (parts.size() == 3 && method.equals("POST")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                AutomationRule rule = AutomationRule.create(StorageLayout.generateId(),
                        System.currentTimeMillis(), body.optString("name", ""),
                        body.optString("triggerEvent", ""), body.optString("action", ""),
                        body.optString("targetId", ""), body.optString("severity", ""),
                        body.optInt("cooldownSeconds", 0));
                if (body.has("enabled")) rule.enabled = body.optBoolean("enabled", true);
                validateAutomationRule(app, auth, rule);
                if (!store.saveRule(rule)) {
                    throw new DataException("automation rule limit reached", 400);
                }
                DataApi.sendJson(context, req, out, 201, rule.toJson());
                return;
            }
            if (parts.size() == 4) {
                String id = parts.get(3);
                AutomationRule existing = store.getRule(id);
                if (existing == null) throw DataException.notFound("rule");
                if (method.equals("PATCH")) {
                    DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                    JSONObject body = DataApi.readJson(req);
                    AutomationRule updated = AutomationRule.copy(existing);
                    if (body.has("name")) updated.name = AutomationPolicy.sanitizeName(body.optString("name"), 80);
                    if (body.has("enabled")) updated.enabled = body.optBoolean("enabled", updated.enabled);
                    if (body.has("triggerEvent")) updated.triggerEvent = body.optString("triggerEvent", "").trim();
                    if (body.has("action")) updated.action = AutomationPolicy.normalizeAction(body.optString("action"));
                    if (body.has("targetId")) updated.targetId = body.optString("targetId", "").trim();
                    if (body.has("severity")) updated.severity = AutomationPolicy.normalizeSeverity(body.optString("severity"));
                    if (body.has("cooldownSeconds")) {
                        updated.cooldownSeconds = AutomationPolicy.clampCooldown(body.optInt("cooldownSeconds"));
                    }
                    updated.updatedAt = System.currentTimeMillis();
                    validateAutomationRule(app, auth, updated);
                    store.saveRule(updated);
                    DataApi.sendJson(context, req, out, 200, updated.toJson());
                    return;
                }
                if (method.equals("DELETE")) {
                    requireAdmin(auth);
                    store.deleteRule(id);
                    DataApi.sendJson(context, req, out, 200, DataApi.ok());
                    return;
                }
            }
            if (parts.size() == 5 && parts.get(4).equals("run") && method.equals("POST")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                AutomationRule rule = store.getRule(parts.get(3));
                if (rule == null) throw DataException.notFound("rule");
                validateAutomationRule(app, auth, rule);
                AutomationRunEntry entry = AutomationEngine.runRuleNow(app, rule.id);
                DataApi.sendJson(context, req, out, entry != null && entry.success ? 200 : 400,
                        entry == null ? DataApi.ok() : entry.toJson());
                return;
            }
        }
        throw DataException.notFound("endpoint");
    }

    // ---- media server ----

    private static void handleMedia(Context context, SimpleHttpServer.Request req, OutputStream out,
                                    DataApi.Auth auth, String method, List<String> parts) throws Exception {
        Context app = context.getApplicationContext();
        MediaServerStore store = MediaServerStore.get(app);
        if (parts.size() == 2) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                JSONArray index = new JSONArray();
                for (MediaIndexEntry entry : visibleMedia(store.index(), auth)) index.put(entry.toJson());
                JSONArray playlists = new JSONArray();
                for (MediaPlaylist playlist : store.playlists()) playlists.put(playlist.toJson());
                JSONArray history = new JSONArray();
                int limit = boundedQuery(req, "limit", 50, 1, MediaServerConfig.MAX_HISTORY);
                for (MediaPlayEntry play : store.history(limit)) history.put(play.toJson());
                JSONObject json = new JSONObject();
                json.put("config", store.getConfig().publicJson());
                json.put("index", index);
                json.put("playlists", playlists);
                json.put("history", history);
                DataApi.sendJson(context, req, out, 200, json);
                return;
            }
            if (method.equals("PATCH")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                MediaServerConfig config = store.getConfig();
                if (body.has("enabled")) config.enabled = body.optBoolean("enabled", config.enabled);
                if (body.has("projectId")) {
                    String projectId = body.optString("projectId", "").trim();
                    if (!projectId.isEmpty()) {
                        ProjectStore.require(app, projectId);
                        DataApi.requireProjectAccess(auth, projectId);
                    }
                    config.projectId = projectId;
                }
                if (body.has("maxItems")) {
                    config.maxItems = Math.max(MediaServerConfig.MIN_ITEMS,
                            Math.min(MediaServerConfig.MAX_ITEMS, body.optInt("maxItems", config.maxItems)));
                }
                if (body.has("maxPlaylists")) {
                    config.maxPlaylists = Math.max(MediaServerConfig.MIN_PLAYLISTS,
                            Math.min(MediaServerConfig.MAX_PLAYLISTS,
                                    body.optInt("maxPlaylists", config.maxPlaylists)));
                }
                if (body.has("maxHistory")) {
                    config.maxHistory = Math.max(MediaServerConfig.MIN_HISTORY,
                            Math.min(MediaServerConfig.MAX_HISTORY, body.optInt("maxHistory", config.maxHistory)));
                }
                if (body.has("ticketTtlSeconds")) {
                    config.ticketTtlSeconds = Math.max(MediaServerConfig.MIN_TICKET_SECONDS,
                            Math.min(MediaServerConfig.MAX_TICKET_SECONDS,
                                    body.optInt("ticketTtlSeconds", config.ticketTtlSeconds)));
                }
                store.saveConfig(config);
                DataApi.sendJson(context, req, out, 200, config.publicJson());
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        String action = parts.get(2);
        if (action.equals("history") && parts.size() == 3 && method.equals("DELETE")) {
            requireAdmin(auth);
            store.clearHistory();
            DataApi.sendJson(context, req, out, 200, DataApi.ok());
            return;
        }
        if (action.equals("scan") && parts.size() == 3 && method.equals("POST")) {
            DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
            JSONObject body = req.body != null && req.body.length > 0 ? DataApi.readJson(req) : new JSONObject();
            String projectId = body.optString("projectId", store.getConfig().projectId).trim();
            if (!projectId.isEmpty()) DataApi.requireProjectAccess(auth, projectId);
            JSONObject result = MediaIndexer.scan(app, projectId, store.getConfig().maxItems);
            DataApi.sendJson(context, req, out, 200, result);
            return;
        }
        if (action.equals("tickets") && parts.size() == 3 && method.equals("POST")) {
            DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
            JSONObject body = DataApi.readJson(req);
            MediaIndexEntry entry = store.find(body.optString("fileId", ""));
            if (entry == null) throw DataException.notFound("media item");
            DataApi.requireProjectAccess(auth, entry.projectId);
            DataApi.sendJson(context, req, out, 201,
                    MediaServerService.createTicket(app, entry.fileId, System.currentTimeMillis()));
            return;
        }
        if (action.equals("stream") && parts.size() == 4 && method.equals("GET")) {
            DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
            MediaIndexEntry entry = store.find(parts.get(3));
            if (entry == null) throw DataException.notFound("media item");
            DataApi.requireProjectAccess(auth, entry.projectId);
            streamEntry(app, req, out, entry, null);
            return;
        }
        if (action.equals("playlists")) {
            if (parts.size() == 3) {
                if (method.equals("GET")) {
                    DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                    JSONArray arr = new JSONArray();
                    for (MediaPlaylist playlist : store.playlists()) arr.put(playlist.toJson());
                    DataApi.sendJson(context, req, out, 200, DataApi.wrap("playlists", arr));
                    return;
                }
                if (method.equals("POST")) {
                    DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                    JSONObject body = DataApi.readJson(req);
                    MediaPlaylist playlist = MediaPlaylist.create(StorageLayout.generateId(),
                            System.currentTimeMillis(), body.optString("name", ""));
                    if (playlist.name.isEmpty()) throw new DataException("playlist name is required", 400);
                    if (!store.savePlaylist(playlist, true)) {
                        throw new DataException("playlist limit reached", 400);
                    }
                    DataApi.sendJson(context, req, out, 201, playlist.toJson());
                    return;
                }
                throw new DataException("method not allowed", 405);
            }
            String id = parts.get(3);
            MediaPlaylist playlist = store.getPlaylist(id);
            if (playlist == null) throw DataException.notFound("playlist");
            if (parts.size() == 4) {
                if (method.equals("PATCH")) {
                    DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                    JSONObject body = DataApi.readJson(req);
                    MediaPlaylist updated = MediaPlaylist.copy(playlist);
                    if (body.has("name")) updated.name = com.yadaventerprise.phoneserver.data.modules.media.MediaServerPolicy.normalizePlaylistName(body.optString("name"));
                    if (updated.name.isEmpty()) throw new DataException("playlist name is required", 400);
                    updated.updatedAt = System.currentTimeMillis();
                    store.savePlaylist(updated, false);
                    DataApi.sendJson(context, req, out, 200, updated.toJson());
                    return;
                }
                if (method.equals("DELETE")) {
                    requireAdmin(auth);
                    store.deletePlaylist(playlist.id);
                    DataApi.sendJson(context, req, out, 200, DataApi.ok());
                    return;
                }
            }
            if (parts.size() == 5 && parts.get(4).equals("items") && method.equals("POST")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                String fileId = body.optString("fileId", "");
                MediaIndexEntry entry = store.find(fileId);
                if (entry == null) throw new DataException("media item not found", 400);
                DataApi.requireProjectAccess(auth, entry.projectId);
                MediaPlaylist updated = MediaPlaylist.copy(playlist);
                if (!updated.add(entry.fileId)) throw new DataException("cannot add item to playlist", 400);
                updated.updatedAt = System.currentTimeMillis();
                store.savePlaylist(updated, false);
                DataApi.sendJson(context, req, out, 200, updated.toJson());
                return;
            }
            if (parts.size() == 6 && parts.get(4).equals("items") && method.equals("DELETE")) {
                requireAdmin(auth);
                MediaPlaylist updated = MediaPlaylist.copy(playlist);
                if (!updated.remove(parts.get(5))) throw DataException.notFound("playlist item");
                updated.updatedAt = System.currentTimeMillis();
                store.savePlaylist(updated, false);
                DataApi.sendJson(context, req, out, 200, updated.toJson());
                return;
            }
        }
        throw DataException.notFound("endpoint");
    }

    private static List<MediaIndexEntry> visibleMedia(List<MediaIndexEntry> entries, DataApi.Auth auth) {
        if (auth == null || auth.admin || auth.projectId == null) return entries;
        List<MediaIndexEntry> out = new ArrayList<>();
        for (MediaIndexEntry entry : entries) {
            if (auth.projectId.equals(entry.projectId)) out.add(entry);
        }
        return out;
    }

    // ---- website hosting ----

    private static void handleWebsite(Context context, SimpleHttpServer.Request req, OutputStream out,
                                      DataApi.Auth auth, String method, List<String> parts) throws Exception {
        Context app = context.getApplicationContext();
        WebsiteHostingStore store = WebsiteHostingStore.get(app);
        if (parts.size() == 2) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                JSONArray sites = new JSONArray();
                for (HostedSite site : store.sites()) sites.put(site.toJson());
                JSONArray log = new JSONArray();
                int limit = boundedQuery(req, "limit", 50, 1, WebsiteHostingConfig.MAX_LOG);
                for (WebsiteAccessEntry entry : store.accessLog(limit)) log.put(entry.toJson());
                JSONObject json = new JSONObject();
                json.put("config", store.getConfig().toJson());
                json.put("sites", sites);
                json.put("accessLog", log);
                DataApi.sendJson(context, req, out, 200, json);
                return;
            }
            if (method.equals("PATCH")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                WebsiteHostingConfig config = store.getConfig();
                if (body.has("enabled")) config.enabled = body.optBoolean("enabled", config.enabled);
                if (body.has("defaultSiteId")) {
                    String id = WebsiteHostingPolicy.sanitizeId(body.optString("defaultSiteId"));
                    if (!id.isEmpty() && store.getSite(id) == null) {
                        throw new DataException("default site not found", 400);
                    }
                    config.defaultSiteId = id;
                }
                if (body.has("maxSites")) {
                    config.maxSites = Math.max(WebsiteHostingConfig.MIN_SITES,
                            Math.min(WebsiteHostingConfig.MAX_SITES, body.optInt("maxSites", config.maxSites)));
                }
                if (body.has("maxAssetBytes")) {
                    config.maxAssetBytes = Math.max(WebsiteHostingConfig.MIN_ASSET_BYTES,
                            Math.min(WebsiteHostingConfig.MAX_ASSET_BYTES,
                                    body.optInt("maxAssetBytes", config.maxAssetBytes)));
                }
                if (body.has("maxLog")) {
                    config.maxLog = Math.max(WebsiteHostingConfig.MIN_LOG,
                            Math.min(WebsiteHostingConfig.MAX_LOG, body.optInt("maxLog", config.maxLog)));
                }
                store.saveConfig(config);
                DataApi.sendJson(context, req, out, 200, config.toJson());
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        String action = parts.get(2);
        if (action.equals("log") && parts.size() == 3 && method.equals("DELETE")) {
            requireAdmin(auth);
            store.clearLog();
            DataApi.sendJson(context, req, out, 200, DataApi.ok());
            return;
        }
        if (!action.equals("sites") || parts.size() < 4) throw DataException.notFound("endpoint");
        String id = parts.get(3);
        if (parts.size() == 4 && method.equals("POST")) {
            DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
            JSONObject body = DataApi.readJson(req);
            try {
                HostedSite site = WebsiteHostingService.createSite(app,
                        body.optString("slug", ""), body.optString("name", ""),
                        body.optString("visibility", WebsiteHostingPolicy.VISIBILITY_PUBLIC));
                DataApi.sendJson(context, req, out, 201, site.toJson());
            } catch (IllegalArgumentException | IllegalStateException e) {
                throw new DataException(e.getMessage(), 400);
            }
            return;
        }
        HostedSite site = store.getSite(id);
        if (site == null) throw DataException.notFound("site");
        if (parts.size() == 4) {
            if (method.equals("PATCH")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                HostedSite updated = HostedSite.copy(site);
                if (body.has("name")) updated.name = WebsiteHostingPolicy.sanitizeName(body.optString("name"), 80);
                if (body.has("enabled")) updated.enabled = body.optBoolean("enabled", updated.enabled);
                if (body.has("visibility")) {
                    String visibility = WebsiteHostingPolicy.normalizeVisibility(body.optString("visibility"));
                    if (visibility.isEmpty()) throw new DataException("invalid visibility", 400);
                    updated.visibility = visibility;
                }
                updated.updatedAt = System.currentTimeMillis();
                if (!store.saveSite(updated, false)) throw new DataException("could not update site", 400);
                DataApi.sendJson(context, req, out, 200, updated.toJson());
                return;
            }
            if (method.equals("DELETE")) {
                requireAdmin(auth);
                WebsiteHostingService.deleteSite(app, site.id);
                DataApi.sendJson(context, req, out, 200, DataApi.ok());
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        if (parts.size() == 5 && parts.get(4).equals("files")) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                DataApi.sendJson(context, req, out, 200,
                        DataApi.wrap("files", WebsiteHostingService.listAssets(app, site)));
                return;
            }
            if (method.equals("POST")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                String path = body.optString("path", "");
                byte[] bytes;
                if (body.has("contentBase64")) {
                    try {
                        bytes = android.util.Base64.decode(body.optString("contentBase64"), android.util.Base64.DEFAULT);
                    } catch (Exception e) {
                        throw new DataException("invalid base64 content", 400);
                    }
                } else if (body.has("content")) {
                    bytes = body.optString("content", "").getBytes(StandardCharsets.UTF_8);
                } else {
                    throw new DataException("content is required", 400);
                }
                try {
                    WebsiteHostingService.writeAsset(app, site, path, bytes);
                } catch (IllegalArgumentException e) {
                    throw new DataException(e.getMessage(), 400);
                } catch (IllegalStateException e) {
                    throw new DataException(e.getMessage(), 400);
                }
                JSONObject response = DataApi.ok();
                response.put("path", WebsiteHostingPolicy.normalizeAssetPath(path));
                response.put("sizeBytes", bytes.length);
                DataApi.sendJson(context, req, out, 201, response);
                return;
            }
            if (method.equals("DELETE")) {
                requireAdmin(auth);
                String path = req.query.get("path");
                if (path == null) path = DataApi.readJson(req).optString("path", "");
                try {
                    WebsiteHostingService.deleteAsset(app, site, path);
                } catch (IllegalArgumentException e) {
                    throw new DataException(e.getMessage(), 400);
                }
                DataApi.sendJson(context, req, out, 200, DataApi.ok());
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        throw DataException.notFound("endpoint");
    }

    private static void validateAutomationRule(Context app, DataApi.Auth auth, AutomationRule rule)
            throws DataException {
        if (rule.name.isEmpty()) throw new DataException("rule name is required", 400);
        if (!AutomationPolicy.isValidTrigger(rule.triggerEvent)) {
            throw new DataException("unsupported trigger event", 400);
        }
        if (!AutomationPolicy.isValidAction(rule.action)) {
            throw new DataException("unsupported automation action", 400);
        }
        if (!AutomationPolicy.isValidTarget(rule.action, rule.targetId)) {
            throw new DataException("invalid action target", 400);
        }
        if (AutomationPolicy.ACTION_TASK.equals(rule.action)) {
            ScheduledTask task = ScheduledTaskStore.get(app).get(rule.targetId);
            if (task == null) throw new DataException("scheduled task not found", 400);
            if (!task.projectId.isEmpty()) DataApi.requireProjectAccess(auth, task.projectId);
        } else if (AutomationPolicy.ACTION_WEBHOOK.equals(rule.action)) {
            if (WebhookStore.get(app).get(rule.targetId) == null) {
                throw new DataException("webhook not found", 400);
            }
        }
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


    // ---- vault ----

    private static void handleVault(Context context, SimpleHttpServer.Request req, OutputStream out,
                                    DataApi.Auth auth, String method, List<String> parts) throws Exception {
        Context app = context.getApplicationContext();
        VaultStore store = VaultStore.get(app);
        if (parts.size() == 2) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                JSONObject json = new JSONObject();
                json.put("config", store.getConfig().publicJson());
                json.put("entries", publicVaultEntries(store.entries(), auth));
                sendNoStoreJson(context, req, out, 200, json);
                return;
            }
            if (method.equals("PATCH")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                VaultConfig config = store.getConfig();
                if (body.has("enabled")) config.enabled = body.optBoolean("enabled", config.enabled);
                if (body.has("maxEntries")) config.maxEntries = Math.max(VaultConfig.MIN_ENTRIES,
                        Math.min(VaultConfig.MAX_ENTRIES, body.optInt("maxEntries", config.maxEntries)));
                if (body.has("maxSecretChars")) config.maxSecretChars = Math.max(VaultConfig.MIN_SECRET_CHARS,
                        Math.min(VaultConfig.MAX_SECRET_CHARS, body.optInt("maxSecretChars", config.maxSecretChars)));
                if (body.has("maxAudit")) config.maxAudit = Math.max(VaultConfig.MIN_AUDIT,
                        Math.min(VaultConfig.MAX_AUDIT, body.optInt("maxAudit", config.maxAudit)));
                store.saveConfig(config);
                DataApi.sendJson(context, req, out, 200, config.publicJson());
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        String action = parts.get(2);
        if (parts.size() == 3 && "init".equals(action)) {
            DataApi.requireMethod(method, "POST");
            DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
            JSONObject body = DataApi.readJson(req);
            try {
                boolean created = VaultService.initialize(app, body.optString("passphrase", ""));
                if (!created) throw new DataException("vault is already initialized", 409);
                sendNoStoreJson(context, req, out, 201, DataApi.ok());
            } catch (IllegalArgumentException e) {
                throw new DataException(redactError(e), 400);
            }
            return;
        }
        if (parts.size() == 3 && "unlock".equals(action)) {
            DataApi.requireMethod(method, "POST");
            DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
            rateLimitOrThrow(VAULT_UNLOCK_LIMITER, clientIp(req) + ":vault", "too many vault attempts");
            JSONObject body = DataApi.readJson(req);
            try {
                VaultService.unlock(app, body.optString("passphrase", ""));
                VaultService.audit(app, "unlock_ok", "", true);
                sendNoStoreJson(context, req, out, 200, DataApi.ok());
            } catch (IllegalArgumentException | IllegalStateException e) {
                throw new DataException("vault unlock failed", 403);
            }
            return;
        }
        if (parts.size() == 3 && "passphrase".equals(action)) {
            DataApi.requireMethod(method, "PATCH");
            DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
            rateLimitOrThrow(VAULT_UNLOCK_LIMITER, clientIp(req) + ":vault-rotate", "too many vault attempts");
            JSONObject body = DataApi.readJson(req);
            try {
                VaultService.rotatePassphrase(app, body.optString("currentPassphrase", ""),
                        body.optString("newPassphrase", ""));
                DataApi.sendJson(context, req, out, 200, DataApi.ok());
            } catch (IllegalArgumentException | IllegalStateException e) {
                throw new DataException("vault passphrase change failed", 400);
            }
            return;
        }
        if (parts.size() == 3 && "generate".equals(action)) {
            DataApi.requireMethod(method, "POST");
            DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
            JSONObject body = req.body != null && req.body.length > 0 ? DataApi.readJson(req) : new JSONObject();
            int length = Math.max(VaultPasswordGenerator.MIN_LENGTH,
                    Math.min(VaultPasswordGenerator.MAX_LENGTH, body.optInt("length", 20)));
            boolean symbols = body.optBoolean("symbols", true);
            JSONObject json = new JSONObject();
            json.put("password", VaultPasswordGenerator.generate(length, symbols));
            json.put("length", length);
            json.put("symbols", symbols);
            sendNoStoreJson(context, req, out, 200, json);
            return;
        }
        if (parts.size() == 3 && "audit".equals(action)) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                int limit = boundedQuery(req, "limit", 50, 1, VaultConfig.MAX_AUDIT);
                JSONArray arr = new JSONArray();
                List<VaultAuditEntry> audit = store.audit();
                for (int i = 0; i < audit.size() && i < limit; i++) arr.put(audit.get(i).toJson());
                sendNoStoreJson(context, req, out, 200, DataApi.wrap("audit", arr));
                return;
            }
            if (method.equals("DELETE")) {
                requireAdmin(auth);
                store.clearAudit();
                DataApi.sendJson(context, req, out, 200, DataApi.ok());
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        if ("entries".equals(action)) {
            if (parts.size() == 3) {
                if (method.equals("GET")) {
                    DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                    sendNoStoreJson(context, req, out, 200,
                            DataApi.wrap("entries", publicVaultEntries(store.entries(), auth)));
                    return;
                }
                if (method.equals("POST")) {
                    DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                    rateLimitOrThrow(VAULT_UNLOCK_LIMITER, clientIp(req) + ":vault-write", "too many vault attempts");
                    JSONObject body = DataApi.readJson(req);
                    String projectId = body.optString("projectId", "").trim();
                    requireProjectAccessIfPresent(app, auth, projectId);
                    try {
                        VaultEntry entry = VaultService.createEntry(app,
                                body.optString("passphrase", ""), projectId,
                                body.optString("title", ""), body.optString("username", ""),
                                body.optString("url", ""), body.optString("secret", ""),
                                body.optString("notes", ""), body.optString("tags", ""),
                                body.optBoolean("favorite", false));
                        sendNoStoreJson(context, req, out, 201, entry.toPublicJson());
                    } catch (IllegalArgumentException e) {
                        throw new DataException("vault entry rejected", 400);
                    } catch (IllegalStateException e) {
                        throw new DataException(redactError(e), e.getMessage() != null && e.getMessage().contains("limit") ? 400 : 409);
                    }
                    return;
                }
                throw new DataException("method not allowed", 405);
            }
            String entryId = parts.get(3);
            VaultEntry entry = store.find(entryId);
            if (entry == null) throw DataException.notFound("vault entry");
            DataApi.requireProjectAccess(auth, entry.projectId);
            if (parts.size() == 4) {
                if (method.equals("GET")) {
                    DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                    sendNoStoreJson(context, req, out, 200, entry.toPublicJson());
                    return;
                }
                if (method.equals("PATCH")) {
                    DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                    rateLimitOrThrow(VAULT_UNLOCK_LIMITER, clientIp(req) + ":vault-write", "too many vault attempts");
                    JSONObject body = DataApi.readJson(req);
                    try {
                        VaultEntry updated = VaultService.updateEntry(app, body.optString("passphrase", ""), entry,
                                body.has("title") ? body.optString("title", "") : null,
                                body.has("username") ? body.optString("username", "") : null,
                                body.has("url") ? body.optString("url", "") : null,
                                body.has("secret") ? body.optString("secret", "") : null,
                                body.has("notes") ? body.optString("notes", "") : null,
                                body.has("tags") ? body.optString("tags", "") : null,
                                body.has("favorite") ? Boolean.valueOf(body.optBoolean("favorite", entry.favorite)) : null);
                        sendNoStoreJson(context, req, out, 200, updated.toPublicJson());
                    } catch (IllegalArgumentException | IllegalStateException e) {
                        throw new DataException("vault update failed", 400);
                    }
                    return;
                }
                if (method.equals("DELETE")) {
                    DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                    rateLimitOrThrow(VAULT_UNLOCK_LIMITER, clientIp(req) + ":vault-write", "too many vault attempts");
                    JSONObject body = req.body != null && req.body.length > 0 ? DataApi.readJson(req) : new JSONObject();
                    try {
                        boolean removed = VaultService.deleteEntry(app, body.optString("passphrase", ""), entry.id);
                        if (!removed) throw DataException.notFound("vault entry");
                        DataApi.sendJson(context, req, out, 200, DataApi.ok());
                    } catch (IllegalArgumentException | IllegalStateException e) {
                        throw new DataException("vault delete failed", 400);
                    }
                    return;
                }
                throw new DataException("method not allowed", 405);
            }
            if (parts.size() == 5 && "reveal".equals(parts.get(4))) {
                DataApi.requireMethod(method, "POST");
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                rateLimitOrThrow(VAULT_UNLOCK_LIMITER, clientIp(req) + ":vault-reveal", "too many vault attempts");
                JSONObject body = DataApi.readJson(req);
                try {
                    VaultService.Reveal reveal = VaultService.reveal(app, body.optString("passphrase", ""), entry);
                    sendNoStoreJson(context, req, out, 200, reveal.toJson());
                } catch (IllegalArgumentException | IllegalStateException e) {
                    throw new DataException("vault reveal failed", 403);
                }
                return;
            }
        }
        throw DataException.notFound("endpoint");
    }


    // ---- qr ----

    private static void handleQr(Context context, SimpleHttpServer.Request req, OutputStream out,
                                 DataApi.Auth auth, String method, List<String> parts) throws Exception {
        Context app = context.getApplicationContext();
        QrStore store = QrStore.get(app);
        if (parts.size() == 2) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                JSONObject json = new JSONObject();
                json.put("config", store.getConfig().publicJson());
                JSONArray items = new JSONArray();
                for (QrEntry e : store.entries()) items.put(e.toPublicJson());
                json.put("items", items);
                sendNoStoreJson(context, req, out, 200, json);
                return;
            }
            if (method.equals("PATCH")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                QrConfig config = store.getConfig();
                if (body.has("enabled")) config.enabled = body.optBoolean("enabled", config.enabled);
                if (body.has("maxItems")) config.maxItems = Math.max(QrConfig.MIN_ITEMS, Math.min(QrConfig.MAX_ITEMS, body.optInt("maxItems", config.maxItems)));
                if (body.has("defaultSize")) config.defaultSize = QrPolicy.clampSize(body.optInt("defaultSize", config.defaultSize));
                store.saveConfig(config);
                DataApi.sendJson(context, req, out, 200, config.publicJson());
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        String action = parts.get(2);
        if ("render".equals(action) && parts.size() == 3) {
            DataApi.requireMethod(method, "POST");
            DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
            JSONObject body = DataApi.readJson(req);
            try {
                byte[] png = QrService.renderPng(body.optString("content", ""), body.optInt("size", QrPolicy.DEFAULT_SIZE), body.optInt("margin", QrPolicy.DEFAULT_MARGIN));
                DataApi.writeRaw(out, 200, "OK", "image/png", png, context, req, "Cache-Control: no-store\r\nX-Content-Type-Options: nosniff");
            } catch (IllegalArgumentException e) {
                throw new DataException("qr content is invalid", 400);
            } catch (Exception e) {
                throw new DataException("qr render failed", 400);
            }
            return;
        }
        if ("items".equals(action)) {
            if (parts.size() == 3) {
                if (method.equals("GET")) {
                    DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                    JSONArray arr = new JSONArray(); for (QrEntry e : store.entries()) arr.put(e.toPublicJson());
                    sendNoStoreJson(context, req, out, 200, DataApi.wrap("items", arr));
                    return;
                }
                if (method.equals("POST")) {
                    DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                    JSONObject body = DataApi.readJson(req);
                    try {
                        QrEntry entry = QrService.create(app, body.optString("name", ""), body.optString("content", ""), body.optInt("size", 0), body.optInt("margin", QrPolicy.DEFAULT_MARGIN));
                        sendNoStoreJson(context, req, out, 201, entry.toPublicJson());
                    } catch (IllegalArgumentException e) { throw new DataException("qr content is invalid", 400); }
                    catch (IllegalStateException e) { throw new DataException(redactError(e), 409); }
                    return;
                }
                throw new DataException("method not allowed", 405);
            }
            QrEntry entry = store.find(parts.get(3));
            if (entry == null) throw DataException.notFound("qr item");
            if (parts.size() == 4) {
                if (method.equals("GET")) { DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ); sendNoStoreJson(context, req, out, 200, entry.toPublicJson()); return; }
                if (method.equals("PATCH")) {
                    DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                    JSONObject body = DataApi.readJson(req);
                    try {
                        QrEntry updated = QrService.update(app, entry, body.has("name") ? body.optString("name", "") : null,
                                body.has("content") ? body.optString("content", "") : null,
                                body.has("size") ? Integer.valueOf(body.optInt("size", entry.size)) : null,
                                body.has("margin") ? Integer.valueOf(body.optInt("margin", entry.margin)) : null);
                        sendNoStoreJson(context, req, out, 200, updated.toPublicJson());
                    } catch (IllegalArgumentException e) { throw new DataException("qr content is invalid", 400); }
                    catch (IllegalStateException e) { throw new DataException(redactError(e), 409); }
                    return;
                }
                if (method.equals("DELETE")) { requireAdmin(auth); store.delete(entry.id); DataApi.sendJson(context, req, out, 200, DataApi.ok()); return; }
                throw new DataException("method not allowed", 405);
            }
            if (parts.size() == 5 && "image".equals(parts.get(4))) {
                DataApi.requireMethod(method, "GET");
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                try {
                    byte[] png = QrService.renderPng(entry.plainContent(), entry.size, entry.margin);
                    DataApi.writeRaw(out, 200, "OK", "image/png", png, context, req, "Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nContent-Disposition: inline; filename=\"qr-" + entry.id + ".png\"");
                } catch (Exception e) { throw new DataException("qr render failed", 400); }
                return;
            }
        }
        throw DataException.notFound("endpoint");
    }

    // ---- db browser ----

    private static void handleDbBrowser(Context context, SimpleHttpServer.Request req, OutputStream out,
                                        DataApi.Auth auth, String method, List<String> parts) throws Exception {
        Context app = context.getApplicationContext();
        if (parts.size() == 2) {
            DataApi.requireMethod(method, "GET");
            DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
            JSONObject json = new JSONObject();
            json.put("limits", new JSONObject().put("defaultRowLimit", com.yadaventerprise.phoneserver.data.database.DatabaseManager.DEFAULT_ROW_LIMIT)
                    .put("maxRowLimit", com.yadaventerprise.phoneserver.data.database.DatabaseManager.MAX_ROW_LIMIT)
                    .put("maxSavedQueries", DbBrowserPolicy.MAX_SAVED));
            json.put("note", "Use /api/v1/projects/{projectId}/databases for create/delete and raw SQL; this module adds browsing and saved queries.");
            DataApi.sendJson(context, req, out, 200, json);
            return;
        }
        String projectId = parts.get(2);
        ProjectStore.require(app, projectId);
        DataApi.requireProjectAccess(auth, projectId);
        DbBrowserStore store = DbBrowserStore.get(app);
        if (parts.size() == 4 && "saved-queries".equals(parts.get(3))) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                JSONArray arr = new JSONArray();
                for (SavedQuery q : store.list()) if (projectId.equals(q.projectId)) arr.put(q.toJson());
                DataApi.sendJson(context, req, out, 200, DataApi.wrap("queries", arr));
                return;
            }
            if (method.equals("POST")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                SavedQuery q = SavedQuery.create(projectId, body.optString("dbName", ""), body.optString("name", ""), body.optString("sql", ""), body.optBoolean("readOnly", true), System.currentTimeMillis());
                if (q.name.isEmpty()) throw new DataException("query name is required", 400);
                String err = DbBrowserPolicy.validateSql(q.sql, !q.readOnly);
                if (err != null) throw new DataException(err, 400);
                if (!q.dbName.isEmpty()) com.yadaventerprise.phoneserver.data.database.DatabaseManager.require(app, projectId, q.dbName);
                if (!store.save(q)) throw new DataException("saved query limit reached", 400);
                DataApi.sendJson(context, req, out, 201, q.toJson());
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        if (parts.size() == 5 && "saved-queries".equals(parts.get(3))) {
            if (method.equals("DELETE")) {
                requireAdmin(auth);
                SavedQuery q = store.find(parts.get(4));
                if (q == null || !projectId.equals(q.projectId)) throw DataException.notFound("saved query");
                store.delete(q.id);
                DataApi.sendJson(context, req, out, 200, DataApi.ok());
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        if (parts.size() == 4 && "databases".equals(parts.get(3))) {
            DataApi.requireMethod(method, "GET");
            DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
            JSONArray arr = new JSONArray();
            for (com.yadaventerprise.phoneserver.data.database.Records.DbRecord db : com.yadaventerprise.phoneserver.data.database.DatabaseManager.list(app, projectId)) {
                JSONObject o = new JSONObject();
                o.put("id", db.id); o.put("name", db.name); o.put("fileName", db.fileName); o.put("sizeBytes", db.sizeBytes); o.put("updatedAt", db.updatedAt);
                arr.put(o);
            }
            DataApi.sendJson(context, req, out, 200, DataApi.wrap("databases", arr));
            return;
        }
        if (parts.size() >= 5 && "databases".equals(parts.get(3))) {
            String dbName = parts.get(4);
            com.yadaventerprise.phoneserver.data.database.DatabaseManager.require(app, projectId, dbName);
            if (parts.size() == 6 && "tables".equals(parts.get(5))) {
                DataApi.requireMethod(method, "GET");
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                JSONArray arr = new JSONArray();
                for (com.yadaventerprise.phoneserver.data.database.Records.TableInfo t : com.yadaventerprise.phoneserver.data.database.DatabaseManager.listTables(app, projectId, dbName)) {
                    JSONObject o = new JSONObject(); o.put("name", t.name); o.put("type", t.type); o.put("rowCount", t.rowCount); arr.put(o);
                }
                DataApi.sendJson(context, req, out, 200, DataApi.wrap("tables", arr));
                return;
            }
            if (parts.size() == 7 && "tables".equals(parts.get(5))) {
                DataApi.requireMethod(method, "GET");
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                com.yadaventerprise.phoneserver.data.database.Records.TableInfo t = com.yadaventerprise.phoneserver.data.database.DatabaseManager.tableInfo(app, projectId, dbName, parts.get(6));
                if (t == null) throw DataException.notFound("table");
                JSONObject o = new JSONObject(); o.put("name", t.name); o.put("type", t.type); o.put("rowCount", t.rowCount);
                JSONArray cols = new JSONArray();
                for (com.yadaventerprise.phoneserver.data.database.Records.ColumnInfo c : t.columns) {
                    JSONObject cj = new JSONObject(); cj.put("name", c.name); cj.put("type", c.type); cj.put("notNull", c.notNull); cj.put("primaryKey", c.primaryKey); cj.put("defaultValue", c.defaultValue); cols.put(cj);
                }
                o.put("columns", cols);
                JSONArray idx = new JSONArray();
                for (com.yadaventerprise.phoneserver.data.database.Records.IndexInfo i : t.indexes) { JSONObject ij = new JSONObject(); ij.put("name", i.name); ij.put("unique", i.unique); idx.put(ij); }
                o.put("indexes", idx);
                DataApi.sendJson(context, req, out, 200, o);
                return;
            }
            if (parts.size() == 6 && "query".equals(parts.get(5))) {
                DataApi.requireMethod(method, "POST");
                JSONObject body = DataApi.readJson(req);
                String sql = body.optString("sql", "");
                boolean readOnly = body.optBoolean("readOnly", true);
                String err = DbBrowserPolicy.validateSql(sql, !readOnly);
                if (err != null) throw new DataException(err, 400);
                java.util.List<Object> params = toParams(body.optJSONArray("params"));
                Integer limit = body.has("limit") ? Integer.valueOf(Math.max(1, body.optInt("limit", com.yadaventerprise.phoneserver.data.database.DatabaseManager.DEFAULT_ROW_LIMIT))) : Integer.valueOf(com.yadaventerprise.phoneserver.data.database.DatabaseManager.DEFAULT_ROW_LIMIT);
                Integer offset = body.has("offset") ? Integer.valueOf(Math.max(0, body.optInt("offset", 0))) : Integer.valueOf(0);
                if (readOnly) {
                    DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                    com.yadaventerprise.phoneserver.data.database.Records.QueryResult r = com.yadaventerprise.phoneserver.data.database.DatabaseManager.execute(app, projectId, dbName, sql, params, limit, offset, null, false);
                    sendNoStoreJson(context, req, out, 200, queryResultJson(r));
                } else {
                    DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                    com.yadaventerprise.phoneserver.data.database.Records.QueryResult r = com.yadaventerprise.phoneserver.data.database.DatabaseManager.execute(app, projectId, dbName, sql, params, null, null, null, true);
                    sendNoStoreJson(context, req, out, 200, queryResultJson(r));
                }
                return;
            }
        }
        throw DataException.notFound("endpoint");
    }

    private static java.util.List<Object> toParams(org.json.JSONArray array) {
        java.util.List<Object> out = new java.util.ArrayList<>();
        if (array == null) return out;
        for (int i = 0; i < array.length(); i++) {
            Object v = array.opt(i);
            if (v == null || v == JSONObject.NULL) out.add(null);
            else out.add(v);
        }
        return out;
    }

    private static JSONObject queryResultJson(com.yadaventerprise.phoneserver.data.database.Records.QueryResult r) throws Exception {
        JSONObject o = new JSONObject();
        o.put("type", r.isSelect ? "rows" : "write");
        o.put("keyword", r.keyword == null ? "" : r.keyword);
        o.put("rowCount", r.rows == null ? 0 : r.rows.size());
        o.put("rowsAffected", r.rowsAffected);
        o.put("truncated", r.truncated);
        o.put("durationMs", r.durationMs);
        o.put("columns", r.columns == null ? new JSONArray() : new JSONArray(r.columns));
        JSONArray rows = new JSONArray();
        if (r.rows != null) {
            for (java.util.List<Object> row : r.rows) {
                JSONArray jr = new JSONArray();
                if (row != null) for (Object v : row) jr.put(v);
                rows.put(jr);
            }
        }
        o.put("rows", rows);
        return o;
    }
    private static JSONArray publicVaultEntries(List<VaultEntry> entries, DataApi.Auth auth) throws Exception {
        JSONArray arr = new JSONArray();
        for (VaultEntry entry : entries) {
            if (!canAccessProject(auth, entry.projectId)) continue;
            arr.put(entry.toPublicJson());
        }
        return arr;
    }

    // ---- clipboard ----

    private static void handleClipboard(Context context, SimpleHttpServer.Request req, OutputStream out,
                                        DataApi.Auth auth, String method, List<String> parts) throws Exception {
        Context app = context.getApplicationContext();
        ClipboardStore store = ClipboardStore.get(app);
        rateLimitOrThrow(CLIPBOARD_LIMITER, clientIp(req) + ":clipboard", "clipboard rate limit exceeded");
        if (parts.size() == 2) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                ClipboardConfig config = store.getConfig();
                if (!config.enabled || !config.allowRead) throw new DataException("clipboard sync is disabled", 409);
                int limit = boundedQuery(req, "limit", 10, 1, config.historySize);
                JSONObject json = new JSONObject();
                json.put("config", config.publicJson());
                json.put("items", ClipboardSyncService.summaries(app, limit, System.currentTimeMillis()));
                sendNoStoreJson(context, req, out, 200, json);
                return;
            }
            if (method.equals("PATCH")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                ClipboardConfig config = store.getConfig();
                if (body.has("enabled")) config.enabled = body.optBoolean("enabled", config.enabled);
                if (body.has("allowRead")) config.allowRead = body.optBoolean("allowRead", config.allowRead);
                if (body.has("allowWrite")) config.allowWrite = body.optBoolean("allowWrite", config.allowWrite);
                if (body.has("maxChars")) config.maxChars = Math.max(ClipboardConfig.MIN_CHARS,
                        Math.min(ClipboardConfig.MAX_CHARS, body.optInt("maxChars", config.maxChars)));
                if (body.has("historySize")) config.historySize = Math.max(ClipboardConfig.MIN_HISTORY,
                        Math.min(ClipboardConfig.MAX_HISTORY, body.optInt("historySize", config.historySize)));
                if (body.has("ttlSeconds")) config.ttlSeconds = Math.max(ClipboardConfig.MIN_TTL_SECONDS,
                        Math.min(ClipboardConfig.MAX_TTL_SECONDS, body.optInt("ttlSeconds", config.ttlSeconds)));
                store.saveConfig(config);
                DataApi.sendJson(context, req, out, 200, config.publicJson());
                return;
            }
            if (method.equals("POST")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                try {
                    ClipboardEntry entry = ClipboardSyncService.post(app,
                            body.optString("content", ""), ClipboardPolicy.SOURCE_API, System.currentTimeMillis());
                    sendNoStoreJson(context, req, out, 201, entry.toSummaryJson());
                } catch (IllegalArgumentException e) {
                    throw new DataException("clipboard content is invalid", 400);
                } catch (IllegalStateException e) {
                    throw new DataException("clipboard sync is disabled", 409);
                }
                return;
            }
            if (method.equals("DELETE")) {
                requireAdmin(auth);
                store.clear();
                DataApi.sendJson(context, req, out, 200, DataApi.ok());
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        String action = parts.get(2);
        if (parts.size() == 3 && "capture".equals(action)) {
            DataApi.requireMethod(method, "POST");
            DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
            try {
                ClipboardEntry entry = ClipboardSyncService.captureFromDevice(app, System.currentTimeMillis());
                sendNoStoreJson(context, req, out, 201, entry.toSummaryJson());
            } catch (IllegalArgumentException e) {
                throw new DataException("device clipboard is empty", 400);
            } catch (IllegalStateException e) {
                throw new DataException("clipboard capture failed", 409);
            }
            return;
        }
        if (parts.size() == 4 && "apply".equals(action)) {
            DataApi.requireMethod(method, "POST");
            DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
            ClipboardConfig config = store.getConfig();
            if (!config.enabled || !config.allowRead) throw new DataException("clipboard sync is disabled", 409);
            ClipboardEntry entry = store.find(parts.get(3), System.currentTimeMillis());
            if (entry == null) throw DataException.notFound("clipboard entry");
            try {
                ClipboardSyncService.applyToDevice(app, entry);
                DataApi.sendJson(context, req, out, 200, DataApi.ok());
            } catch (IllegalStateException e) {
                throw new DataException("clipboard apply failed", 409);
            }
            return;
        }
        if (parts.size() == 3) {
            ClipboardConfig config = store.getConfig();
            if (!config.enabled || !config.allowRead) throw new DataException("clipboard sync is disabled", 409);
            ClipboardEntry entry = store.find(action, System.currentTimeMillis());
            if (entry == null) throw DataException.notFound("clipboard entry");
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                sendNoStoreJson(context, req, out, 200, entry.toPublicJson());
                return;
            }
            if (method.equals("DELETE")) {
                requireAdmin(auth);
                store.delete(entry.id);
                DataApi.sendJson(context, req, out, 200, DataApi.ok());
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        throw DataException.notFound("endpoint");
    }
    private static void requireAdmin(DataApi.Auth auth) throws DataException {
        if (!auth.admin) throw DataException.forbidden("administrator access required");
    }

    private static void sendNoStoreJson(Context context, SimpleHttpServer.Request req, OutputStream out,
                                        int code, Object body) throws Exception {
        DataApi.sendJsonWithHeaders(context, req, out, code, body, NO_STORE_HEADERS);
    }

    private static String clientIp(SimpleHttpServer.Request req) {
        return req == null || req.remoteIp == null ? "unknown" : req.remoteIp;
    }

    private static void rateLimitOrThrow(RateLimiter limiter, String key, String message) throws DataException {
        if (!limiter.tryAcquire(key)) throw new DataException(message, 429);
    }

    private static String redactError(Throwable t) {
        return SystemLogSanitizer.sanitize(t == null ? "error" : String.valueOf(t.getMessage()));
    }

    private static boolean canAccessProject(DataApi.Auth auth, String projectId) {
        if (auth == null || auth.admin || auth.projectId == null) return true;
        return auth.projectId.equals(projectId == null ? "" : projectId);
    }

    private static void requireProjectAccessIfPresent(Context app, DataApi.Auth auth, String projectId) throws DataException {
        if (projectId == null || projectId.trim().isEmpty()) {
            DataApi.requireProjectAccess(auth, "");
            return;
        }
        ProjectStore.require(app, projectId.trim());
        DataApi.requireProjectAccess(auth, projectId.trim());
    }

    // ---- notes ----

    private static void handleNotes(Context context, SimpleHttpServer.Request req, OutputStream out,
                                    DataApi.Auth auth, String method, List<String> parts) throws Exception {
        Context app = context.getApplicationContext();
        NotesStore store = NotesStore.get(app);
        if (parts.size() == 2) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                int limit = boundedQuery(req, "limit", 100, 1, NotesConfig.MAX_NOTES);
                String projectId = req.query.get("projectId");
                String query = req.query.get("q");
                List<NoteEntry> notes = store.notes();
                if (projectId != null && !projectId.trim().isEmpty()) {
                    ProjectStore.require(app, projectId.trim());
                    DataApi.requireProjectAccess(auth, projectId.trim());
                    List<NoteEntry> scoped = new ArrayList<>();
                    for (NoteEntry note : notes) if (projectId.trim().equals(note.projectId)) scoped.add(note);
                    notes = scoped;
                } else if (auth != null && !auth.admin && auth.projectId != null) {
                    List<NoteEntry> scoped = new ArrayList<>();
                    for (NoteEntry note : notes) if (auth.projectId.equals(note.projectId)) scoped.add(note);
                    notes = scoped;
                }
                notes = NotesService.search(notes, query);
                JSONArray arr = new JSONArray();
                for (int i = 0; i < notes.size() && i < limit; i++) arr.put(notes.get(i).toPublicJson());
                JSONObject json = new JSONObject();
                json.put("config", store.getConfig().publicJson());
                json.put("notes", arr);
                json.put("count", notes.size());
                sendNoStoreJson(context, req, out, 200, json);
                return;
            }
            if (method.equals("PATCH")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                NotesConfig config = store.getConfig();
                if (body.has("enabled")) config.enabled = body.optBoolean("enabled", config.enabled);
                if (body.has("maxNotes")) config.maxNotes = Math.max(NotesConfig.MIN_NOTES,
                        Math.min(NotesConfig.MAX_NOTES, body.optInt("maxNotes", config.maxNotes)));
                if (body.has("maxBodyChars")) config.maxBodyChars = Math.max(NotesConfig.MIN_BODY_CHARS,
                        Math.min(NotesConfig.MAX_BODY_CHARS, body.optInt("maxBodyChars", config.maxBodyChars)));
                if (body.has("maxHistory")) config.maxHistory = Math.max(NotesConfig.MIN_HISTORY,
                        Math.min(NotesConfig.MAX_HISTORY, body.optInt("maxHistory", config.maxHistory)));
                store.saveConfig(config);
                DataApi.sendJson(context, req, out, 200, config.publicJson());
                return;
            }
            if (method.equals("POST")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                String projectId = body.optString("projectId", "").trim();
                if (!projectId.isEmpty()) {
                    ProjectStore.require(app, projectId);
                    DataApi.requireProjectAccess(auth, projectId);
                } else {
                    DataApi.requireProjectAccess(auth, "");
                }
                try {
                    NoteEntry entry = NotesService.create(app, projectId,
                            body.optString("title", ""), body.optString("body", ""),
                            body.optString("tags", ""), body.optBoolean("pinned", false));
                    sendNoStoreJson(context, req, out, 201, entry.toPublicJson());
                } catch (IllegalStateException e) {
                    throw new DataException(redactError(e), e.getMessage() != null && e.getMessage().contains("disabled") ? 409 : 400);
                }
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        if (parts.size() == 3 && "history".equals(parts.get(2))) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                int limit = boundedQuery(req, "limit", 30, 1, NotesConfig.MAX_HISTORY);
                JSONArray arr = new JSONArray();
                for (NoteRevision rev : store.revisions()) {
                    NoteEntry owner = store.find(rev.noteId);
                    if (owner != null && !canAccessProject(auth, owner.projectId)) continue;
                    if (arr.length() >= limit) break;
                    arr.put(rev.toSummaryJson());
                }
                sendNoStoreJson(context, req, out, 200, DataApi.wrap("history", arr));
                return;
            }
            if (method.equals("DELETE")) {
                requireAdmin(auth);
                store.clearHistory();
                DataApi.sendJson(context, req, out, 200, DataApi.ok());
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        String noteId = parts.get(2);
        NoteEntry note = store.find(noteId);
        if (note == null) throw DataException.notFound("note");
        DataApi.requireProjectAccess(auth, note.projectId);
        if (parts.size() == 3) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
                sendNoStoreJson(context, req, out, 200, note.toPublicJson());
                return;
            }
            if (method.equals("PATCH")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                JSONObject body = DataApi.readJson(req);
                Integer expected = body.has("revision") ? Integer.valueOf(body.optInt("revision", -1)) : null;
                try {
                    NoteEntry updated = NotesService.update(app, note, expected,
                            body.has("title") ? body.optString("title", "") : null,
                            body.has("body") ? body.optString("body", "") : null,
                            body.has("tags") ? body.optString("tags", "") : null,
                            body.has("pinned") ? Boolean.valueOf(body.optBoolean("pinned", note.pinned)) : null);
                    sendNoStoreJson(context, req, out, 200, updated.toPublicJson());
                } catch (IllegalStateException e) {
                    String msg = e.getMessage() == null ? "conflict" : e.getMessage();
                    throw new DataException(redactError(e), msg.contains("conflict") ? 409 : 400);
                }
                return;
            }
            if (method.equals("DELETE")) {
                DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
                NotesService.delete(app, note.id);
                DataApi.sendJson(context, req, out, 200, DataApi.ok());
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        if (parts.size() == 4 && "history".equals(parts.get(3))) {
            DataApi.requireMethod(method, "GET");
            DataApi.requirePermission(auth, TokenPolicy.SYSTEM_READ);
            int limit = boundedQuery(req, "limit", 20, 1, NotesConfig.MAX_HISTORY);
            JSONArray arr = new JSONArray();
            for (NoteRevision rev : store.revisions()) {
                if (!note.id.equals(rev.noteId)) continue;
                if (arr.length() >= limit) break;
                arr.put(rev.toSummaryJson());
            }
            sendNoStoreJson(context, req, out, 200, DataApi.wrap("history", arr));
            return;
        }
        if (parts.size() == 4 && "restore".equals(parts.get(3))) {
            DataApi.requireMethod(method, "POST");
            DataApi.requireWrite(auth, TokenPolicy.SYSTEM_WRITE);
            JSONObject body = DataApi.readJson(req);
            NoteRevision revision = store.findRevision(body.optString("revisionId", ""));
            if (revision == null) throw DataException.notFound("note revision");
            try {
                NoteEntry restored = NotesService.restore(app, note, revision);
                sendNoStoreJson(context, req, out, 200, restored.toPublicJson());
            } catch (IllegalArgumentException e) {
                throw new DataException(redactError(e), 400);
            } catch (IllegalStateException e) {
                throw new DataException(redactError(e), 409);
            }
            return;
        }
        throw DataException.notFound("endpoint");
    }

}
