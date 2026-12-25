package com.yadaventerprise.phoneserver.network.http;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.files.TrashStore;
import com.yadaventerprise.phoneserver.data.monitor.ResourceMonitor;
import com.yadaventerprise.phoneserver.data.monitor.ResourceSample;
import com.yadaventerprise.phoneserver.data.network.ConnectionHistoryStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteAuditEntry;
import com.yadaventerprise.phoneserver.data.remote.RemoteAuditStore;
import com.yadaventerprise.phoneserver.data.security.AccessLogStore;
import com.yadaventerprise.phoneserver.data.security.AdminSession;
import com.yadaventerprise.phoneserver.data.security.AdminSessionStore;
import com.yadaventerprise.phoneserver.data.security.IntrusionDetector;
import com.yadaventerprise.phoneserver.data.security.IpBlockStore;
import com.yadaventerprise.phoneserver.data.security.MfaGate;
import com.yadaventerprise.phoneserver.data.security.SecurityEvent;
import com.yadaventerprise.phoneserver.data.security.SecurityEventStore;
import com.yadaventerprise.phoneserver.data.security.SecuritySettings;
import com.yadaventerprise.phoneserver.data.security.SecuritySettingsStore;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import com.yadaventerprise.phoneserver.data.security.TokenPolicyStore;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.storage.BackupManager;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import com.yadaventerprise.phoneserver.data.system.SystemDiagnostics;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTask;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTaskStore;
import com.yadaventerprise.phoneserver.data.tokens.TokenStore;
import com.yadaventerprise.phoneserver.data.webhooks.WebhookConfig;
import com.yadaventerprise.phoneserver.data.webhooks.WebhookStore;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfigStore;
import com.yadaventerprise.phoneserver.security.RateLimiter;
import com.yadaventerprise.phoneserver.service.ServerRestartManager;
import com.yadaventerprise.phoneserver.service.ServerService;
import java.io.OutputStream;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

public final class AdminApi {
    public static final String SESSION_COOKIE = "ps_admin_session";
    public static final String CSRF_HEADER = "x-admin-csrf";
    private static final RateLimiter LOGIN_LIMITER = new RateLimiter(10, 60_000L);

    private AdminApi() {
    }

    public static boolean isAdminApiPath(String path) {
        return path != null && (path.equals(DataApi.BASE + "/admin") || path.startsWith(DataApi.BASE + "/admin/"));
    }

    public static void handle(Context context, SimpleHttpServer.Request req, OutputStream out, List<String> parts) throws Exception {
        String method = req.method == null ? "GET" : req.method.toUpperCase(Locale.US);
        if ("OPTIONS".equals(method)) {
            sendPreflight(context, req, out);
            return;
        }
        String section = parts.size() > 1 ? parts.get(1) : "";
        String action = parts.size() > 2 ? parts.get(2) : "";

        if ("auth".equals(section)) {
            handleAuth(context, req, out, method, action);
            return;
        }

        AdminSession session = requireSession(context, req, out);
        if (session == null) return; // response already sent

        switch (section) {
            case "overview":
                DataApi.requireMethod(method, "GET");
                DataApi.sendJson(context, req, out, 200, overview(context));
                return;
            case "capabilities":
                DataApi.requireMethod(method, "GET");
                DataApi.sendJson(context, req, out, 200, capabilities(context, session));
                return;
            default:
                throw DataException.notFound("admin endpoint");
        }
    }

    private static void handleAuth(Context context, SimpleHttpServer.Request req, OutputStream out, String method, String action) throws Exception {
        switch (action) {
            case "login":
                DataApi.requireMethod(method, "POST");
                login(context, req, out);
                return;
            case "logout":
                DataApi.requireMethod(method, "POST");
                logout(context, req, out);
                return;
            case "session":
                DataApi.requireMethod(method, "GET");
                sessionInfo(context, req, out);
                return;
            default:
                throw DataException.notFound("admin auth endpoint");
        }
    }

    private static void login(Context context, SimpleHttpServer.Request req, OutputStream out) throws Exception {
        if (!LOGIN_LIMITER.tryAcquire(req.remoteIp)) {
            IntrusionDetector.recordRateLimit(context, req.remoteIp, req.method, req.path);
            throw new DataException("too many login attempts", 429);
        }
        String stored = ContentStore.getPassword(context);
        if (stored == null || stored.isEmpty()) {
            IntrusionDetector.recordAuthFailure(context, req.remoteIp, req.method, req.path, "admin password not configured");
            throw DataException.forbidden("admin password is not configured on this device");
        }
        JSONObject body = DataApi.readJson(req);
        String password = body.optString("password", "");
        if (!com.yadaventerprise.phoneserver.security.TokenUtil.constantTimeEquals(stored, password)) {
            IntrusionDetector.recordAuthFailure(context, req.remoteIp, req.method, req.path, "wrong admin password");
            RemoteAuditStore.get(context).append(RemoteAuditEntry.AUTH_FAILED, "admin", "local-admin", req.remoteIp, "admin panel login rejected", false);
            throw new DataException("invalid password", 401);
        }
        if (MfaGate.isEnabled(context)) {
            long now = System.currentTimeMillis();
            String challengeId = body.optString("mfaChallengeId", "");
            String code = body.optString("mfaCode", "");
            if (code.isEmpty()) code = body.optString("recoveryCode", "");
            if (challengeId.trim().isEmpty() || code.trim().isEmpty()) {
                MfaGate.Started started = MfaGate.begin(context, "admin:local", req.remoteIp, now);
                JSONObject json = new JSONObject();
                json.put("error", "second factor required");
                json.put("mfaRequired", true);
                json.put("challengeId", started == null ? "" : started.challengeId);
                json.put("expiresAt", started == null ? 0 : started.expiresAt);
                JSONArray methods = new JSONArray();
                methods.put("totp");
                methods.put("recovery");
                json.put("methods", methods);
                DataApi.sendJson(context, req, out, 401, json);
                return;
            }
            MfaGate.Outcome mfa = MfaGate.complete(context, "admin:local", req.remoteIp, challengeId.trim(), code, now);
            if (mfa != MfaGate.Outcome.OK) {
                IntrusionDetector.recordAuthFailure(context, req.remoteIp, req.method, req.path, "admin MFA rejected");
                throw new DataException("second factor rejected", 401);
            }
        }
        AdminSessionStore.Created created = AdminSessionStore.get(context).create(req.remoteIp, req.headers.get("user-agent"), AdminSessionStore.DEFAULT_TTL_MS);
        RemoteAuditStore.get(context).append(RemoteAuditEntry.AUTH_LOGIN, "admin", "local-admin", req.remoteIp, "admin panel session created", true);
        JSONObject json = DataApi.ok();
        json.put("authenticated", true);
        json.put("csrfToken", created.session.csrfToken);
        json.put("expiresAt", created.session.expiresAt);
        json.put("user", userJson());
        DataApi.sendJsonWithHeaders(context, req, out, 200, json, cookieHeader(created.token, req.secure, AdminSessionStore.DEFAULT_TTL_MS / 1000L));
    }

    private static void logout(Context context, SimpleHttpServer.Request req, OutputStream out) throws Exception {
        String token = cookie(req.headers.get("cookie"), SESSION_COOKIE);
        if (token != null) AdminSessionStore.get(context).revokeByToken(token);
        RemoteAuditStore.get(context).append(RemoteAuditEntry.AUTH_LOGOUT, "admin", "local-admin", req.remoteIp, "admin panel logout", true);
        JSONObject json = DataApi.ok();
        json.put("authenticated", false);
        DataApi.sendJsonWithHeaders(context, req, out, 200, json, clearCookieHeader(req.secure));
    }

    private static void sessionInfo(Context context, SimpleHttpServer.Request req, OutputStream out) throws Exception {
        AdminSession session = currentSession(context, req);
        JSONObject json = new JSONObject();
        if (session == null) {
            json.put("authenticated", false);
            DataApi.sendJson(context, req, out, 200, json);
            return;
        }
        json.put("authenticated", true);
        json.put("csrfToken", session.csrfToken);
        json.put("expiresAt", session.expiresAt);
        json.put("user", userJson());
        json.put("passwordConfigured", isPasswordConfigured(context));
        DataApi.sendJson(context, req, out, 200, json);
    }

    private static AdminSession requireSession(Context context, SimpleHttpServer.Request req, OutputStream out) throws Exception {
        AdminSession session = currentSession(context, req);
        if (session == null) {
            DataApi.sendError(context, req, out, 401, "admin authentication required");
            return null;
        }
        if (isUnsafe(req.method) && !csrfValid(req, session)) {
            DataApi.sendError(context, req, out, 403, "invalid admin CSRF token");
            return null;
        }
        return session;
    }

    private static AdminSession currentSession(Context context, SimpleHttpServer.Request req) {
        String token = cookie(req.headers.get("cookie"), SESSION_COOKIE);
        if (token == null || token.isEmpty()) return null;
        return AdminSessionStore.get(context).verify(token, AdminSessionStore.DEFAULT_IDLE_MS);
    }

    private static boolean csrfValid(SimpleHttpServer.Request req, AdminSession session) {
        String header = req.headers.get(CSRF_HEADER);
        if (header == null || session.csrfToken == null || session.csrfToken.isEmpty()) return false;
        if (!com.yadaventerprise.phoneserver.security.TokenUtil.constantTimeEquals(session.csrfToken, header.trim())) return false;
        // Same-origin guard when browser provides Origin/Referer.
        String origin = req.headers.get("origin");
        String host = req.headers.get("host");
        if (origin != null && !origin.isEmpty() && host != null && !host.isEmpty()) {
            String expectedHttp = "http://" + host;
            String expectedHttps = "https://" + host;
            if (!origin.equalsIgnoreCase(expectedHttp) && !origin.equalsIgnoreCase(expectedHttps)) return false;
        }
        return true;
    }

    private static boolean isUnsafe(String method) {
        if (method == null) return false;
        String m = method.toUpperCase(Locale.US);
        return "POST".equals(m) || "PUT".equals(m) || "PATCH".equals(m) || "DELETE".equals(m);
    }

    private static JSONObject userJson() throws Exception {
        JSONObject user = new JSONObject();
        user.put("username", "admin");
        user.put("role", "admin");
        user.put("displayName", "Administrator");
        return user;
    }

    private static boolean isPasswordConfigured(Context context) {
        String stored = ContentStore.getPassword(context);
        return stored != null && !stored.isEmpty();
    }

    private static JSONObject capabilities(Context context, AdminSession session) throws Exception {
        JSONObject json = DataApi.ok();
        json.put("authenticated", true);
        json.put("admin", true);
        json.put("csrfToken", session.csrfToken);
        JSONArray commands = new JSONArray();
        commands.put(cmd("open-overview", "Open Overview", "navigation", false));
        commands.put(cmd("refresh-overview", "Refresh dashboard", "navigation", false));
        commands.put(cmd("toggle-theme", "Toggle theme", "appearance", false));
        commands.put(cmd("logout", "Log out", "session", false));
        commands.put(cmd("server-start", "Start server", "infrastructure", true));
        commands.put(cmd("server-stop", "Stop server", "infrastructure", true));
        commands.put(cmd("server-restart", "Restart server", "infrastructure", true));
        json.put("commands", commands);
        return json;
    }

    private static JSONObject cmd(String id, String label, String category, boolean destructive) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("label", label);
        o.put("category", category);
        o.put("destructive", destructive);
        o.put("implemented", true);
        return o;
    }

    private static JSONObject overview(Context context) throws Exception {
        JSONObject root = new JSONObject();
        root.put("generatedAt", System.currentTimeMillis());

        JSONObject server = new JSONObject();
        boolean running = ServerService.isServerRunning();
        server.put("running", running);
        server.put("httpsRunning", ServerService.isHttpsRunning());
        server.put("port", ServerService.PORT);
        server.put("httpsPort", HttpsConfigStore.get(context).get().port);
        server.put("uptimeMillis", Math.max(0, ServerService.getUptimeMillis()));
        server.put("restart", ServerRestartManager.getStatusJson(context));
        root.put("server", server);

        ServerStats stats = ServerStats.get();
        JSONObject requests = new JSONObject();
        requests.put("requestCount", stats.getRequestCount());
        requests.put("errorCount", stats.getErrorCount());
        requests.put("clientErrorCount", stats.getClientErrorCount());
        requests.put("serverErrorCount", stats.getServerErrorCount());
        requests.put("blockedCount", stats.getBlockedCount());
        requests.put("averageLatencyMillis", stats.getAverageLatencyMillis());
        requests.put("maxLatencyMillis", stats.getMaxLatencyMillis());
        requests.put("bytesUp", stats.getBytesUp());
        requests.put("bytesDown", stats.getBytesDown());
        requests.put("activeClients", stats.getActiveClientCount());
        root.put("requests", requests);

        ResourceSample sample = ResourceMonitor.sample(context);
        JSONObject resources = new JSONObject();
        resources.put("cpuPercent", sample.cpuPercent);
        resources.put("cpuLoad1m", sample.cpuLoad1m);
        resources.put("ramUsedBytes", sample.ramUsedBytes);
        resources.put("ramTotalBytes", sample.ramTotalBytes);
        resources.put("ramAvailableBytes", sample.ramAvailableBytes);
        resources.put("ramPercent", sample.ramPercent);
        resources.put("storageUsedBytes", sample.storageUsedBytes);
        resources.put("storageAvailableBytes", sample.storageAvailableBytes);
        resources.put("storageTotalBytes", sample.storageTotalBytes);
        resources.put("storagePercent", sample.storagePercent);
        resources.put("phoneServerBytes", sample.phoneServerBytes);
        resources.put("networkType", sample.networkType);
        resources.put("connected", sample.connected);
        resources.put("rxBps", sample.rxBps);
        resources.put("txBps", sample.txBps);
        resources.put("rxBytes", sample.rxBytes);
        resources.put("txBytes", sample.txBytes);
        resources.put("batteryPercent", sample.batteryPercent);
        resources.put("charging", sample.charging);
        resources.put("thermalStatus", sample.thermalStatus);
        root.put("resources", resources);

        JSONObject network = NetworkOverviewApi.overviewJson(context);
        root.put("network", network);

        JSONObject connections = NetworkApi.connectionsJson(context);
        root.put("connections", connections);

        JSONObject security = new JSONObject();
        security.put("passwordConfigured", isPasswordConfigured(context));
        security.put("mfaEnabled", MfaGate.isEnabled(context));
        security.put("allowRemoteAccess", ContentStore.getAllowRemoteAccess(context));
        security.put("corsOriginsConfigured", !ContentStore.getAllowedOrigins(context).trim().isEmpty());
        SecuritySettings settings = null;
        try {
            SecuritySettings sset = SecuritySettingsStore.get(context).get();
            security.put("accessLogEnabled", sset.accessLogEnabled);
            security.put("autoBlockEnabled", sset.autoBlockEnabled);
        } catch (Exception ignored) {}

        try { security.put("blockedIpCount", IpBlockStore.get(context).list().size()); } catch (Exception e) { security.put("blockedIpCount", JSONObject.NULL); }
        try { security.put("tokenCount", TokenStore.list(context).size()); } catch (Exception e) { security.put("tokenCount", JSONObject.NULL); }
        try {
            // recent security events count (last 24h best-effort by scanning returned list)
            JSONArray events = new JSONArray();
            int critical = 0; int warnings = 0;
            long since = System.currentTimeMillis() - 24L * 60L * 60L * 1000L;
            for (SecurityEvent e : SecurityEventStore.get(context).read(new SecurityEventStore.Query())) {
                if (e.time < since) continue;
                if ("high".equalsIgnoreCase(e.severity) || "critical".equalsIgnoreCase(e.severity)) critical++;
                else warnings++;
            }
            security.put("securityEvents24h", critical + warnings);
            security.put("securityCritical24h", critical);
            security.put("securityWarnings24h", warnings);
        } catch (Exception e) {
            security.put("securityEvents24h", JSONObject.NULL);
        }
        root.put("security", security);

        root.put("storage", storageSummary(context));

        JSONObject automation = new JSONObject();
        try {
            int taskCount = 0; int failedTasks = 0; int enabledTasks = 0;
            for (ScheduledTask t : ScheduledTaskStore.get(context).all()) { taskCount++; if (t.enabled) enabledTasks++; if ("failed".equals(t.lastStatus)) failedTasks++; }
            automation.put("taskCount", taskCount);
            automation.put("enabledTasks", enabledTasks);
            automation.put("failedTasks", failedTasks);
        } catch (Exception e) { automation.put("taskCount", JSONObject.NULL); }
        try {
            int hooks = 0; int enabledHooks = 0;
            for (WebhookConfig h : WebhookStore.get(context).all()) { hooks++; if (h.enabled) enabledHooks++; }
            automation.put("webhookCount", hooks);
            automation.put("enabledWebhooks", enabledHooks);
        } catch (Exception e) { automation.put("webhookCount", JSONObject.NULL); }
        root.put("automation", automation);

        root.put("recentActivity", recentActivity(context));
        root.put("alerts", alerts(context, sample, stats));
        return root;
    }

    private static JSONObject storageSummary(Context context) throws Exception {
        JSONObject storage = new JSONObject();
        try {
            ProjectStore.GlobalStats gs = ProjectStore.globalStats(context);
            storage.put("projectCount", gs.projectCount);
            storage.put("databaseCount", gs.databaseCount);
            storage.put("fileCount", gs.fileCount);
            storage.put("fileBytes", gs.fileBytes);
            storage.put("databaseBytes", gs.databaseBytes);
        } catch (Exception e) {
            storage.put("projectCount", JSONObject.NULL);
        }
        try {
            storage.put("trashCount", TrashStore.get(context).list().size());
        } catch (Exception e) {
            storage.put("trashCount", JSONObject.NULL);
        }
        return storage;
    }

    private static JSONArray recentActivity(Context context) throws Exception {
        JSONArray arr = new JSONArray();
        try {
            for (ServerStats.ActivityEvent event : ServerStats.get().getRecentActivity()) {
                JSONObject o = new JSONObject();
                o.put("time", event.timeMillis);
                o.put("type", event.type);
                o.put("message", SystemLogSanitizer.sanitize(event.message));
                o.put("source", "server");
                arr.put(o);
                if (arr.length() >= 15) break;
            }
        } catch (Exception ignored) {}
        // append recent security events
        try {
            int added = 0;
            for (SecurityEvent e : SecurityEventStore.get(context).read(new SecurityEventStore.Query())) {
                JSONObject o = new JSONObject();
                o.put("time", e.time);
                o.put("type", e.type == null ? "security" : e.type);
                String detail = e.detail == null ? "" : e.detail;
                if (detail.length() > 140) detail = detail.substring(0, 140) + "...";
                o.put("message", SystemLogSanitizer.sanitize(detail));
                o.put("source", "security");
                o.put("severity", e.severity);
                arr.put(o);
                if (++added >= 10) break;
            }
        } catch (Exception ignored) {}
        return arr;
    }

    private static JSONArray alerts(Context context, ResourceSample sample, ServerStats stats) throws Exception {
        JSONArray alerts = new JSONArray();
        if (!ServerService.isServerRunning()) alerts.put(alert("warning", "Server is not running", "The HTTP server is currently stopped."));
        if (!isPasswordConfigured(context)) alerts.put(alert("critical", "Admin password not configured", "Set an access password before exposing admin or file access."));
        if (sample.storagePercent >= 90) alerts.put(alert("warning", "Storage nearly full", "Device storage usage is above 90%."));
        if (sample.ramPercent >= 90) alerts.put(alert("warning", "RAM pressure", "RAM usage is above 90%."));
        if (stats.getErrorCount() > 0 && stats.getRequestCount() > 0) {
            double errorRate = (double) stats.getErrorCount() / (double) stats.getRequestCount();
            if (errorRate >= 0.2) alerts.put(alert("warning", "Elevated error rate", "More than 20% of recorded requests returned errors."));
        }
        try {
            int blocked = IpBlockStore.get(context).list().size();
            if (blocked > 0) alerts.put(alert("info", "Blocked IP rules active", blocked + " IP rule(s) are currently configured."));
        } catch (Exception ignored) {}
        return alerts;
    }

    private static JSONObject alert(String severity, String title, String message) throws Exception {
        JSONObject o = new JSONObject();
        o.put("severity", severity);
        o.put("title", title);
        o.put("message", message);
        return o;
    }


    private static void sendPreflight(Context context, SimpleHttpServer.Request req, OutputStream out) throws Exception {
        String origin = req.headers.get("origin");
        String host = req.headers.get("host");
        String allowOrigin = null;
        if (origin != null && host != null && (origin.equalsIgnoreCase("http://" + host) || origin.equalsIgnoreCase("https://" + host))) {
            allowOrigin = origin;
        }
        StringBuilder extra = new StringBuilder();
        extra.append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n");
        extra.append("Access-Control-Allow-Headers: Content-Type, ").append(CSRF_HEADER).append("\r\n");
        if (allowOrigin != null) {
            extra.append("Access-Control-Allow-Origin: ").append(allowOrigin).append("\r\n");
            extra.append("Access-Control-Allow-Credentials: true\r\n");
            extra.append("Vary: Origin\r\n");
        }
        extra.append("Access-Control-Max-Age: 600");
        DataApi.writeRaw(out, 204, "No Content", "text/plain", new byte[0], null, req, extra.toString());
    }
    private static String cookie(String header, String name) {
        if (header == null || name == null) return null;
        String[] parts = header.split(";");
        for (String part : parts) {
            String p = part.trim();
            int eq = p.indexOf('=');
            if (eq <= 0) continue;
            String k = p.substring(0, eq).trim();
            if (name.equals(k)) return p.substring(eq + 1).trim();
        }
        return null;
    }

    private static String cookieHeader(String value, boolean secure, long maxAgeSeconds) {
        StringBuilder sb = new StringBuilder();
        sb.append("Set-Cookie: ").append(SESSION_COOKIE).append("=").append(value)
                .append("; Path=/; HttpOnly; SameSite=Strict; Max-Age=").append(maxAgeSeconds);
        if (secure) sb.append("; Secure");
        return sb.toString();
    }

    private static String clearCookieHeader(boolean secure) {
        StringBuilder sb = new StringBuilder();
        sb.append("Set-Cookie: ").append(SESSION_COOKIE).append("=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0");
        if (secure) sb.append("; Secure");
        return sb.toString();
    }
}
