package com.yadaventerprise.phoneserver.network.http;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.files.TrashEntry;
import com.yadaventerprise.phoneserver.data.files.TrashStore;
import com.yadaventerprise.phoneserver.data.monitor.ResourceMonitor;
import com.yadaventerprise.phoneserver.data.monitor.ResourceSample;
import com.yadaventerprise.phoneserver.data.network.ConnectionHistoryStore;
import com.yadaventerprise.phoneserver.data.network.ddns.DdnsStore;
import com.yadaventerprise.phoneserver.data.network.proxy.ProxyRule;
import com.yadaventerprise.phoneserver.data.network.proxy.ProxyRuleStore;
import com.yadaventerprise.phoneserver.network.http.ConnectionMonitor;
import com.yadaventerprise.phoneserver.data.ai.AiAssistantService;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubStore;
import com.yadaventerprise.phoneserver.data.modules.status.StatusPageStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteAuditEntry;
import com.yadaventerprise.phoneserver.data.remote.RemoteDevice;
import com.yadaventerprise.phoneserver.data.remote.RemotePermissions;
import com.yadaventerprise.phoneserver.data.remote.RemoteRole;
import com.yadaventerprise.phoneserver.data.remote.RemoteUser;
import com.yadaventerprise.phoneserver.data.remote.RemoteUserStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteAuditStore;
import com.yadaventerprise.phoneserver.data.security.AccessLogStore;
import com.yadaventerprise.phoneserver.data.security.AdminSession;
import com.yadaventerprise.phoneserver.data.security.AdminSessionStore;
import com.yadaventerprise.phoneserver.data.security.IntrusionDetector;
import com.yadaventerprise.phoneserver.data.security.IpBlockStore;
import com.yadaventerprise.phoneserver.data.security.MfaGate;
import com.yadaventerprise.phoneserver.data.security.SecurityConfig;
import com.yadaventerprise.phoneserver.data.security.SecurityEvent;
import com.yadaventerprise.phoneserver.data.security.SecurityFinding;
import com.yadaventerprise.phoneserver.data.security.SecurityReport;
import com.yadaventerprise.phoneserver.data.security.SecurityReportStore;
import com.yadaventerprise.phoneserver.data.security.SecurityScanner;
import com.yadaventerprise.phoneserver.data.security.SecurityEventStore;
import com.yadaventerprise.phoneserver.data.security.SecuritySettings;
import com.yadaventerprise.phoneserver.data.security.AccessLogEntry;
import com.yadaventerprise.phoneserver.data.reliability.ReliabilityStatus;
import com.yadaventerprise.phoneserver.data.security.SecuritySettingsStore;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import com.yadaventerprise.phoneserver.data.security.TokenPolicyStore;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.database.Records;
import com.yadaventerprise.phoneserver.data.developer.ApiUsageStore;
import com.yadaventerprise.phoneserver.data.developer.ExtensionRecord;
import com.yadaventerprise.phoneserver.data.developer.ExtensionStore;
import com.yadaventerprise.phoneserver.data.storage.BackupManager;
import com.yadaventerprise.phoneserver.data.storage.BackupScheduleStore;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import java.io.File;
import com.yadaventerprise.phoneserver.data.reliability.DiagnosticRedactor;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.system.DiagnosticsCenter;
import com.yadaventerprise.phoneserver.data.system.CrashDiagnosticStore;
import com.yadaventerprise.phoneserver.data.system.SystemDiagnostics;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTask;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTaskStore;
import com.yadaventerprise.phoneserver.data.tasks.TaskHistoryEntry;
import com.yadaventerprise.phoneserver.data.tasks.TaskHistoryStore;
import com.yadaventerprise.phoneserver.data.webhooks.WebhookHistoryEntry;
import com.yadaventerprise.phoneserver.data.webhooks.WebhookHistoryStore;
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
    private static final String ADMIN_ACTION = "admin.action";
    private static final RateLimiter LOGIN_LIMITER = new RateLimiter(10, 60_000L);
    static final String[] ADMIN_SECTIONS = {"infrastructure", "storage", "network", "security",
            "developer", "automation", "ai", "backups", "applications", "analytics", "activity",
            "general", "permissions"};
    static final java.util.Map<String, String> SECTION_LABELS = sectionLabels();

    private static java.util.Map<String, String> sectionLabels() {
        java.util.Map<String, String> labels = new java.util.LinkedHashMap<>();
        labels.put("overview", "Overview");
        labels.put("infrastructure", "Infrastructure");
        labels.put("storage", "Storage");
        labels.put("network", "Network");
        labels.put("security", "Security");
        labels.put("developer", "Developer");
        labels.put("automation", "Automation");
        labels.put("ai", "AI Center");
        labels.put("backups", "Backups");
        labels.put("applications", "Applications");
        labels.put("analytics", "Analytics");
        labels.put("activity", "Activity");
        labels.put("general", "General Settings");
        labels.put("permissions", "Account and Permissions");
        return java.util.Collections.unmodifiableMap(labels);
    }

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
            case "sections":
                DataApi.requireMethod(method, "GET");
                if (action.isEmpty()) throw DataException.notFound("admin section");
                DataApi.sendJson(context, req, out, 200, section(context, action));
                return;
            case "security":
                handleSecurityAction(context, req, out, method, action);
                return;
            case "tailscale":
                handleTailscaleAction(context, req, out, method, action);
                return;
            case "ngrok":
                handleNgrokAction(context, req, out, method, action);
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
        AdminSession active = currentSession(context, req);
        if (active != null && !csrfValid(req, active)) {
            DataApi.sendError(context, req, out, 403, "invalid admin CSRF token");
            return;
        }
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

    static boolean csrfValid(SimpleHttpServer.Request req, AdminSession session) {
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
        JSONArray sections = new JSONArray();
        for (String section : ADMIN_SECTIONS) {
            sections.put(section);
        }
        json.put("sections", sections);

        boolean running = ServerService.isServerRunning();
        JSONArray commands = new JSONArray();
        commands.put(cmd("open-overview", "Open Overview", "Navigation", "overview", false, true));
        commands.put(cmd("refresh", "Refresh current view", "Navigation", "", false, true));
        commands.put(cmd("toggle-theme", "Toggle theme", "Appearance", "", false, true));
        commands.put(cmd("logout", "Log out", "Session", "", false, true));
        for (String section : ADMIN_SECTIONS) {
            commands.put(cmd("open-" + section, "Open " + SECTION_LABELS.get(section), "Navigation",
                    section, false, true));
        }
        commands.put(cmd("server-start", "Start server", "Infrastructure", "infrastructure", true, !running));
        commands.put(cmd("server-stop", "Stop server", "Infrastructure", "infrastructure", true, running));
        commands.put(cmd("server-restart", "Restart server", "Infrastructure", "infrastructure", true, running));
        commands.put(cmd("maintenance-verify-backups", "Verify backups", "Storage", "backups", false, true));
        commands.put(cmd("maintenance-clean", "Clean temporary files", "Storage", "storage", true, true));
        commands.put(cmd("network-diagnostics", "Run network diagnostics", "Network", "network", false, true));
        commands.put(cmd("tailscale-test", "Test Tailscale server link", "Network", "network", false, true));
        commands.put(cmd("tailscale-create-link", "Create Tailscale public link", "Network", "network", false, true));
        commands.put(cmd("ngrok-start", "Create ngrok public tunnel", "Network", "network",
                true, true));
        commands.put(cmd("ngrok-stop", "Stop ngrok public tunnel", "Network", "network",
                false, true));
        commands.put(cmd("ngrok-reconnect", "Reconnect ngrok tunnel", "Network", "network",
                false, true));
        commands.put(cmd("ngrok-test", "Test ngrok connection", "Network", "network",
                false, true));
        commands.put(cmd("security-scan", "Run security scan", "Security", "security", false, true));
        commands.put(cmd("security-revoke-sessions", "Revoke other admin sessions", "Security",
                "activity", true, adminSessionsJson(context).length() > 1));
        json.put("commands", commands);
        return json;
    }

    static JSONObject cmd(String id, String label, String category, String section,
                                  boolean destructive, boolean available) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("label", label);
        o.put("category", category);
        if (!section.isEmpty()) o.put("section", section);
        o.put("destructive", destructive);
        o.put("implemented", true);
        o.put("available", available);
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

        root.put("network", redactedNetworkJson(NetworkOverviewApi.overviewJson(context)));
        root.put("connections", redactedConnectionsJson(NetworkApi.connectionsJson(context)));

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

    /** Admin-safe projection of the existing network overview; every address is masked. */
    static JSONObject redactedNetworkJson(JSONObject source) throws Exception {
        JSONObject out = new JSONObject();
        JSONObject listeners = new JSONObject();
        JSONObject srcListeners = source.optJSONObject("listeners");
        if (srcListeners != null) {
            for (String key : new String[] {"http", "https"}) {
                JSONObject s = srcListeners.optJSONObject(key);
                if (s == null) continue;
                JSONObject d = new JSONObject();
                d.put("running", s.optBoolean("running"));
                d.put("port", s.opt("port"));
                d.put("localUrl", safeText(s.optString("localUrl", ""), 160));
                if (s.has("enabledInConfig")) d.put("enabledInConfig", s.optBoolean("enabledInConfig"));
                if (s.has("certificateAvailable")) d.put("certificateAvailable", s.optBoolean("certificateAvailable"));
                if (s.has("publicUrl")) d.put("publicUrl", safeText(s.optString("publicUrl", ""), 160));
                listeners.put(key, d);
            }
        }
        out.put("listeners", listeners);
        Object local = source.opt("localAddress");
        out.put("localAddress", local == JSONObject.NULL || local == null
                ? JSONObject.NULL : DiagnosticRedactor.maskIp(String.valueOf(local)));
        Object pub = source.opt("publicAddress");
        out.put("publicAddress", pub == JSONObject.NULL || pub == null
                ? JSONObject.NULL : safeText(String.valueOf(pub), 160));
        JSONArray addresses = safeArray(source, "addresses");
        JSONArray outAddresses = new JSONArray();
        for (int i = 0; i < addresses.length(); i++) {
            JSONObject a = addresses.optJSONObject(i);
            if (a == null) continue;
            outAddresses.put(new JSONObject()
                    .put("interface", safeText(a.optString("interface", ""), 60))
                    .put("address", DiagnosticRedactor.maskIp(a.optString("address", "")))
                    .put("family", safeText(a.optString("family", ""), 20))
                    .put("kind", safeText(a.optString("kind", ""), 40)));
        }
        out.put("addresses", outAddresses);
        out.put("uptimeMillis", source.optLong("uptimeMillis", 0));
        JSONObject remote = source.optJSONObject("remoteAccess");
        if (remote != null) {
            out.put("remoteAccess", new JSONObject()
                    .put("enabled", remote.optBoolean("enabled"))
                    .put("requireHttps", remote.optBoolean("requireHttps"))
                    .put("allowPairing", remote.optBoolean("allowPairing"))
                    .put("allowRemoteFiles", remote.optBoolean("allowRemoteFiles"))
                    .put("allowServerControl", remote.optBoolean("allowServerControl"))
                    .put("safeForPublicUse", remote.optBoolean("safeForPublicUse")));
        }
        return out;
    }

    /** Admin-safe projection of live connection records; IPs and request paths are redacted. */
    static JSONObject redactedConnectionsJson(JSONObject source) throws Exception {
        JSONObject out = new JSONObject();
        out.put("generatedAt", source.opt("generatedAt"));
        out.put("activeCount", source.opt("activeCount"));
        out.put("summary", source.optJSONObject("summary"));
        for (String key : new String[] {"active", "recent"}) {
            JSONArray rows = safeArray(source, key);
            JSONArray outRows = new JSONArray();
            for (int i = 0; i < Math.min(100, rows.length()); i++) {
                JSONObject c = rows.optJSONObject(i);
                if (c == null) continue;
                outRows.put(new JSONObject()
                        .put("id", safeText(c.optString("id", ""), 40))
                        .put("ip", DiagnosticRedactor.maskIp(c.optString("ip", "")))
                        .put("method", safeText(c.optString("method", ""), 12))
                        .put("path", safeText(c.optString("path", ""), 120))
                        .put("startedAt", c.optLong("startedAt", 0))
                        .put("endedAt", c.opt("endedAt") == null ? JSONObject.NULL : c.opt("endedAt"))
                        .put("durationMillis", c.optLong("durationMillis", 0))
                        .put("bytesIn", c.optLong("bytesIn", 0))
                        .put("bytesOut", c.optLong("bytesOut", 0))
                        .put("status", c.optInt("status", 0))
                        .put("blocked", c.optBoolean("blocked"))
                        .put("state", safeText(c.optString("state", ""), 20))
                        .put("closeReason", safeText(c.optString("closeReason", ""), 80)));
            }
            out.put(key, outRows);
        }
        return out;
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

    // ---- section rendering helpers (server-composed, redacted real data only) ----

    private static JSONObject section(Context context, String name) throws Exception {
        JSONObject root = new JSONObject();
        root.put("generatedAt", System.currentTimeMillis());
        root.put("section", name);
        root.put("cards", new JSONArray());
        root.put("blocks", new JSONArray());
        switch (name) {
            case "infrastructure": sectionInfrastructure(context, root); break;
            case "storage": sectionStorage(context, root); break;
            case "network": sectionNetwork(context, root); break;
            case "security": sectionSecurity(context, root); break;
            case "developer": sectionDeveloper(context, root); break;
            case "automation": sectionAutomation(context, root); break;
            case "ai": sectionAi(context, root); break;
            case "backups": sectionBackups(context, root); break;
            case "applications": sectionApplications(context, root); break;
            case "analytics": sectionAnalytics(context, root); break;
            case "activity": sectionActivity(context, root); break;
            case "general": sectionGeneral(context, root); break;
            case "permissions": sectionPermissions(context, root); break;
            default: throw DataException.notFound("admin section");
        }
        return root;
    }

    private static void card(JSONArray cards, String label, Object value, String meta) throws Exception {
        JSONObject c = new JSONObject();
        c.put("label", label);
        c.put("value", value == null ? JSONObject.NULL : value);
        c.put("meta", meta == null ? "" : meta);
        cards.put(c);
    }

    private static JSONObject block(String type, String title, String subtitle) throws Exception {
        JSONObject b = new JSONObject();
        b.put("type", type);
        b.put("title", title);
        b.put("subtitle", subtitle == null ? "" : subtitle);
        return b;
    }

    static JSONArray kvRows(Object... pairs) throws Exception {
        JSONArray rows = new JSONArray();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            rows.put(new JSONArray().put(safeCell(pairs[i])).put(pairs[i + 1] == null ? "-" : safeCell(pairs[i + 1])));
        }
        return rows;
    }

    private static void kvBlock(JSONArray blocks, String title, String subtitle, Object... pairs) throws Exception {
        JSONObject b = block("kv", title, subtitle);
        b.put("rows", kvRows(pairs));
        blocks.put(b);
    }

    static void tableBlock(JSONArray blocks, String title, String subtitle,
                                   String[] columns, JSONArray rows) throws Exception {
        JSONObject b = block("table", title, subtitle);
        b.put("columns", new JSONArray(columns));
        JSONArray safeRows = new JSONArray();
        if (rows != null) {
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                JSONObject clean = new JSONObject();
                for (String col : columns) {
                    clean.put(col, row.has(col) ? safeCell(row.opt(col)) : JSONObject.NULL);
                }
                safeRows.put(clean);
            }
        }
        b.put("rows", safeRows);
        blocks.put(b);
    }

    private static void activityBlock(JSONArray blocks, String title, String subtitle,
                                      JSONArray items, String empty) throws Exception {
        JSONObject b = block("activity", title, subtitle);
        b.put("items", items == null ? new JSONArray() : items);
        b.put("empty", empty);
        blocks.put(b);
    }

    private static void alertsBlock(JSONArray blocks, String title, String subtitle,
                                    JSONArray items, String empty) throws Exception {
        JSONObject b = block("alerts", title, subtitle);
        b.put("items", items == null ? new JSONArray() : items);
        b.put("empty", empty);
        blocks.put(b);
    }

    private static void actionsBlock(JSONArray blocks, JSONArray actions) throws Exception {
        JSONObject b = block("actions", "Actions", "Implemented server-backed controls. Destructive actions require confirmation.");
        b.put("actions", actions);
        blocks.put(b);
    }

    private static JSONObject action(String id, String label, String method, String path,
                                     JSONObject body, boolean destructive, String confirmTitle,
                                     String confirmBody) throws Exception {
        JSONObject a = new JSONObject();
        a.put("id", id);
        a.put("label", label);
        a.put("method", method);
        a.put("path", path);
        if (body != null) a.put("body", body);
        a.put("destructive", destructive);
        a.put("implemented", true);
        if (confirmTitle != null) a.put("confirmTitle", confirmTitle);
        if (confirmBody != null) a.put("confirmBody", confirmBody);
        return a;

    }

    private static JSONObject actionWithInputs(String id, String label, String method, String path,
                                               JSONArray inputs, boolean destructive, String confirmTitle,
                                               String confirmBody) throws Exception {
        JSONObject a = action(id, label, method, path, null, destructive, confirmTitle, confirmBody);
        a.put("inputs", inputs == null ? new JSONArray() : inputs);
        return a;

    }

    private static JSONObject input(String name, String label, String type, String placeholder,
                                    boolean required) throws Exception {
        JSONObject i = new JSONObject();
        i.put("name", name);
        i.put("label", label);
        i.put("type", type);
        i.put("placeholder", placeholder == null ? "" : placeholder);
        i.put("required", required);
        return i;
    }

    private static JSONArray safeArray(JSONObject source, String key) {
        if (source == null) return new JSONArray();
        JSONArray a = source.optJSONArray(key);
        return a == null ? new JSONArray() : a;
    }

    private static Object safeCell(Object value) {
        if (value == null || value == JSONObject.NULL) return JSONObject.NULL;
        if (value instanceof String) return safeText((String) value, 400);
        if (value instanceof JSONObject || value instanceof JSONArray) return safeText(value.toString(), 400);
        return value;
    }

    static String safeText(String value, int max) {
        if (value == null) return "";
        String v = DiagnosticRedactor.sanitize(value.trim());
        // Mask IPv4 literals embedded in free-text diagnostic details.
        v = v.replaceAll("\\b(\\d{1,3})\\.(\\d{1,3})\\.\\d{1,3}\\.\\d{1,3}\\b", "$1.$2.*.*");
        return v.length() > max ? v.substring(0, max) + "..." : v;
    }

    private static String timeText(long millis) {
        return millis > 0 ? new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new java.util.Date(millis)) : "-";
    }

    private static JSONObject activityItem(long time, String type, String message, String source) throws Exception {
        JSONObject o = new JSONObject();
        o.put("time", time > 0 ? time : JSONObject.NULL);
        o.put("timeText", timeText(time));
        o.put("type", type == null ? "event" : type);
        o.put("message", safeText(message, 220));
        o.put("source", source == null ? "" : source);
        return o;
    }

    private static void sectionNetwork(Context context, JSONObject root) throws Exception {
        JSONObject overview = NetworkOverviewApi.overviewJson(context);
        JSONObject listeners = overview.optJSONObject("listeners");
        JSONObject http = listeners == null ? new JSONObject() : listeners.optJSONObject("http");
        JSONObject https = listeners == null ? new JSONObject() : listeners.optJSONObject("https");
        JSONObject remote = overview.optJSONObject("remoteAccess");
        JSONArray cards = root.getJSONArray("cards");
        JSONArray blocks = root.getJSONArray("blocks");
        root.put("subtitle", "Source: NetworkOverviewApi, ConnectionMonitor, ConnectionHistoryStore, DdnsStore, ProxyRuleStore");

        card(cards, "HTTP listener", http != null && http.optBoolean("running") ? "Running" : "Stopped",
                http == null ? "" : String.valueOf(http.opt("port")));
        card(cards, "HTTPS listener", https != null && https.optBoolean("running") ? "Running"
                : (https != null && https.optBoolean("enabledInConfig") ? "Configured" : "Disabled"),
                https == null ? "" : String.valueOf(https.opt("port")));
        card(cards, "Local address", overview.opt("localAddress") == JSONObject.NULL || !overview.has("localAddress")
                ? "Unknown" : DiagnosticRedactor.maskIp(String.valueOf(overview.opt("localAddress"))), "Device LAN address (masked)");
        card(cards, "Remote access", remote != null && remote.optBoolean("enabled") ? "Enabled" : "Disabled",
                remote != null && remote.optBoolean("requireHttps") ? "HTTPS required" : "No HTTPS requirement");

        kvBlock(blocks, "Listeners & remote access", "Live state from existing network services",
                "HTTP URL", http == null ? "-" : http.opt("localUrl"),
                "HTTPS URL", https == null ? "-" : https.opt("localUrl"),
                "HTTPS certificate", https != null && https.optBoolean("certificateAvailable") ? "Available" : "Not available",
                "Public URL", overview.opt("publicAddress") == JSONObject.NULL ? "None" : overview.opt("publicAddress"),
                "Remote pairing", remote != null && remote.optBoolean("allowPairing") ? "Enabled" : "Disabled",
                "Remote file access", remote != null && remote.optBoolean("allowRemoteFiles") ? "Enabled" : "Disabled",
                "Remote server control", remote != null && remote.optBoolean("allowServerControl") ? "Enabled" : "Disabled",
                "Safe for public use", remote != null && remote.optBoolean("safeForPublicUse") ? "Yes" : "No");

        JSONArray addresses = safeArray(overview, "addresses");
        JSONArray addrRows = new JSONArray();
        for (int i = 0; i < addresses.length(); i++) {
            JSONObject a = addresses.optJSONObject(i);
            if (a == null) continue;
            addrRows.put(new JSONObject()
                    .put("interface", a.optString("interface", "-"))
                    .put("address", DiagnosticRedactor.maskIp(a.optString("address", "")))
                    .put("family", a.optString("family", "-"))
                    .put("kind", a.optString("kind", "-")));
        }
        tableBlock(blocks, "Network addresses", "Reported by the device",
                new String[] {"interface", "address", "family", "kind"}, addrRows);

        JSONObject connections = NetworkApi.connectionsJson(context);
        JSONArray recent = safeArray(connections, "recent");
        JSONArray connRows = new JSONArray();
        for (int i = 0; i < Math.min(20, recent.length()); i++) {
            JSONObject c = recent.optJSONObject(i);
            if (c == null) continue;
            connRows.put(new JSONObject()
                    .put("ip", DiagnosticRedactor.maskIp(c.optString("ip", "")))
                    .put("method", c.optString("method", "-"))
                    .put("path", safeText(c.optString("path", ""), 80))
                    .put("status", c.opt("status") == JSONObject.NULL ? "-" : c.opt("status"))
                    .put("state", c.optString("state", "-"))
                    .put("duration", c.optLong("durationMillis", 0) + " ms"));
        }
        tableBlock(blocks, "Recent connections", "Most recent 20 recorded requests (IP masked)",
                new String[] {"ip", "method", "path", "status", "state", "duration"}, connRows);

        JSONArray history = ConnectionHistoryStore.get(context).list(20);
        JSONArray histRows = new JSONArray();
        for (int i = 0; i < history.length(); i++) {
            JSONObject h = history.optJSONObject(i);
            if (h == null) continue;
            histRows.put(new JSONObject()
                    .put("time", timeText(h.optLong("generatedAt", 0)))
                    .put("active", h.opt("activeCount"))
                    .put("recent", h.opt("recentCount"))
                    .put("requests", h.opt("requestCount"))
                    .put("errors", h.opt("errorCount"))
                    .put("avgLatency", h.opt("averageLatencyMillis")));
        }
        tableBlock(blocks, "Connection history", "Bounded sampled history",
                new String[] {"time", "active", "recent", "requests", "errors", "avgLatency"}, histRows);

        try {
            JSONObject ddns = DdnsStore.get(context).get().toSafeJson();
            kvBlock(blocks, "Dynamic DNS", "Current DDNS configuration (secrets omitted)",
                    "Enabled", ddns.optBoolean("enabled") ? "Yes" : "No",
                    "Provider", safeText(ddns.optString("providerId", ""), 60),
                    "Hostname", safeText(ddns.optString("hostname", ""), 120),
                    "Last status", safeText(ddns.optString("lastStatus", ""), 100),
                    "Last success", ddns.optLong("lastSuccessAt", 0) > 0 ? timeText(ddns.optLong("lastSuccessAt", 0)) : "Never",
                    "Last error", safeText(ddns.optString("lastError", ""), 140));
        } catch (Exception ignored) {
        }

        try {
            ProxyRuleStore proxy = ProxyRuleStore.get(context);
            JSONArray rules = new JSONArray();
            for (ProxyRule rule : proxy.list()) rules.put(rule.toJson());
            JSONArray proxyRows = new JSONArray();
            for (int i = 0; i < rules.length(); i++) {
                JSONObject r = rules.optJSONObject(i);
                if (r == null) continue;
                proxyRows.put(new JSONObject()
                        .put("publicHost", safeText(r.optString("publicHost", ""), 100))
                        .put("upstream", safeText(r.optString("upstreamHost", ""), 100) + ":" + r.optInt("upstreamPort", 0))
                        .put("pathPrefix", safeText(r.optString("pathPrefix", ""), 80))
                        .put("requireTls", r.optBoolean("requireTls") ? "Yes" : "No")
                        .put("requireAuth", r.optBoolean("requireAuth") ? "Yes" : "No")
                        .put("enabled", r.optBoolean("enabled") ? "Yes" : "No"));
            }
            tableBlock(blocks, "Reverse proxy rules", "Enabled: " + (proxy.isEnabled() ? "Yes" : "No"),
                    new String[] {"publicHost", "upstream", "pathPrefix", "requireTls", "requireAuth", "enabled"}, proxyRows);
        } catch (Exception ignored) {
        }

        JSONObject ts = com.yadaventerprise.phoneserver.data.network.tunnel.TailscaleLinkBuilder
                .statusJson(context);
        JSONObject tsResolved = com.yadaventerprise.phoneserver.data.network.tunnel.TailscaleLinkBuilder
                .resolve(context, true);
        String tailscaleBase = tsResolved.optString("baseUrl", "");
        boolean tsReachable = tsResolved.optBoolean("reachable", false);
        card(cards, "Tailscale", tsReachable ? "Connected" : "Not connected",
                tsReachable ? "Server verified at " + tailscaleBase : "Install and connect Tailscale");
        kvBlock(blocks, "Tailscale remote access", "Tailscale app owns the VPN; PhoneServer uses its 100.x address",
                "Tailscale app", ts.optString("clientDescription", "not installed"),
                "Tailnet address(es)", ts.optJSONArray("addresses") == null
                        || ts.optJSONArray("addresses").length() == 0 ? "None" : ts.optJSONArray("addresses").toString(),
                "Configured MagicDNS host", ts.optString("configuredHost", "").isEmpty()
                        ? "None" : ts.optString("configuredHost"),
                "Server URL (tailnet)", tailscaleBase,
                "Reachability", tsReachable ? "PhoneServer answered on " + tailscaleBase + "/api/v1/health"
                        : tsResolved.optString("error", "Not verified"),
                "Direct LAN URL", ts.optString("localUrl", ""),
                "Local server", ts.optBoolean("serverRunning") ? "Running" : "Stopped");
        textBlock(blocks, "Tailscale usage", "How to connect from another device",
                "Install and log in to Tailscale on this phone and on the other device using the same tailnet. "
                        + "PhoneServer listens on all interfaces at port " + ServerService.PORT
                        + ", so no tunnel process or ngrok token is needed. Use the verified tailnet URL above "
                        + "or create a Tailscale link for a hosted site or file share. Keep Tailscale connected "
                        + "and allow local network access for PhoneServer.");

        JSONObject ngrok = com.yadaventerprise.phoneserver.data.network.ngrok.NgrokTunnelManager
                .get(context).statusJson();
        card(cards, "ngrok tunnel (optional)", ngrok.optString("status", "Disconnected"),
                ngrok.optBoolean("connected") ? "Public HTTPS active" : "Local access unaffected");
        kvBlock(blocks, "ngrok public tunnel", "Official agent forwarding to the existing HTTP listener",
                "Tunnel status", ngrok.optString("status", "Disconnected"),
                "Public ngrok URL", ngrok.optString("publicUrl", "").isEmpty()
                        ? (ngrok.optString("lastPublicUrl", "").isEmpty() ? "None" : ngrok.optString("lastPublicUrl") + " (offline)")
                        : ngrok.optString("publicUrl"),
                "Local upstream", ngrok.optString("upstream", ""),
                "Direct LAN URL", ngrok.optString("localUrl", ""),
                "Connection duration", fmtDurationShort(Math.max(0, ngrok.optLong("durationSeconds", 0) * 1000L)),
                "Last connection attempt", ngrok.optString("lastAttemptText", "-"),
                "Last error", safeText(ngrok.optString("lastError", ""), 160),
                "Authtoken stored", ngrok.optBoolean("hasToken") ? "Yes (Keystore-encrypted)" : "No",
                "Auto-reconnect", ngrok.optBoolean("autoReconnect") ? "Enabled" : "Disabled",
                "Agent", ngrok.optBoolean("agentInstalled") ? "Official arm64 v" + ngrok.optString("agentVersion") : "Not available",
                "Inspection API", "127.0.0.1:4040 (loopback only)");
        textBlock(blocks, "Public exposure warning", "Public tunnel safety",
                "An active ngrok tunnel exposes PhoneServer to the public internet. Admin dashboard "
                        + "and admin API paths are blocked over public hostnames, and website visibility "
                        + "plus file share tokens, expiry and permissions remain enforced. Only create a "
                        + "tunnel when you intend to share this device publicly.");

        JSONArray publicRows = new JSONArray();
        try {
            String lanHost = com.yadaventerprise.phoneserver.data.network.ngrok.NgrokTunnelManager
                    .safeHost(overview.opt("localAddress") == JSONObject.NULL
                            ? "" : String.valueOf(overview.opt("localAddress")));
            for (com.yadaventerprise.phoneserver.data.modules.website.HostedSite site :
                    com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingStore.get(context).sites()) {
                String route = site.urlPath();
                String local = "http://" + lanHost + ":" + ServerService.PORT + route;
                String pub = com.yadaventerprise.phoneserver.data.network.tunnel.TailscaleLinkBuilder
                        .link(tailscaleBase, route);
                publicRows.put(new JSONObject()
                        .put("type", "Website")
                        .put("name", safeText(site.name, 60))
                        .put("route", safeText(route, 100))
                        .put("localUrl", safeText(local, 200))
                        .put("tailnetUrl", pub.isEmpty() ? "Connect Tailscale first" : safeText(pub, 300)));
            }
            publicRows.put(new JSONObject()
                    .put("type", "File share")
                    .put("name", "Token-protected /s/<secret>")
                    .put("route", "/s/<token>")
                    .put("localUrl", "http://" + lanHost + ":" + ServerService.PORT + "/s/<token>")
                    .put("tailnetUrl", com.yadaventerprise.phoneserver.data.network.tunnel.TailscaleLinkBuilder
                            .link(tailscaleBase, "/s/<token>").isEmpty()
                            ? "Connect Tailscale first"
                            : safeText(com.yadaventerprise.phoneserver.data.network.tunnel.TailscaleLinkBuilder
                                    .link(tailscaleBase, "/s/<token>"), 300)));
        } catch (Exception ignored) {
        }
        tableBlock(blocks, "Tailscale link routes", "Website visibility and file share tokens, expiry and permissions are enforced on tailnet links",
                new String[] {"type", "name", "route", "localUrl", "tailnetUrl"}, publicRows);
        kvBlock(blocks, "Last created public link", "Generated by Create Public Link",
                "Public link", ngrok.optString("lastPublicLink", "").isEmpty()
                        ? "None" : safeText(ngrok.optString("lastPublicLink"), 300));

        JSONArray actions = new JSONArray();
        actions.put(actionWithInputs("tailscale-create-link", "Create Tailscale Link", "POST",
                DataApi.BASE + "/admin/tailscale/create-link",
                new JSONArray().put(input("path", "Website path or share route", "text", "landing or s/TOKEN", true)),
                false, null, null));
        actions.put(action("tailscale-test", "Test Tailscale connection", "POST",
                DataApi.BASE + "/admin/tailscale/test", new JSONObject(), false, null, null));
        actions.put(actionWithInputs("tailscale-set-host", "Set Tailscale host or MagicDNS name", "POST",
                DataApi.BASE + "/admin/tailscale/set-host",
                new JSONArray().put(input("host", "100.x.y.z or phone.tailnet.ts.net", "text", "", true)),
                false, null, null));
        actions.put(actionWithInputs("ngrok-public-link", "Create ngrok Public Link (optional)", "POST",
                DataApi.BASE + "/admin/ngrok/public-link",
                new JSONArray().put(input("path", "Website path or share route", "text", "landing or s/TOKEN", true)),
                false, null, null));
        actions.put(actionWithInputs("ngrok-configure-token", "Configure ngrok authtoken", "POST",
                DataApi.BASE + "/admin/ngrok/configure-token",
                new JSONArray()
                        .put(input("token", "ngrok authtoken", "password", "Paste your token from ngrok dashboard", true))
                        .put(input("confirmPublicExposure", "Confirm public exposure (true/false)", "text", "true", false))
                        .put(input("autoReconnect", "Auto-reconnect (true/false)", "text", "true", false)),
                false, null, null));
        actions.put(action("ngrok-confirm-exposure", "Acknowledge public exposure", "POST",
                DataApi.BASE + "/admin/ngrok/confirm-exposure", new JSONObject(),
                false, "Expose PhoneServer publicly?", "An active tunnel makes hosted websites and shared links reachable from any device on the internet."));
        actions.put(action("ngrok-set-auto-reconnect", "Toggle auto-reconnect", "POST",
                DataApi.BASE + "/admin/ngrok/set-auto-reconnect",
                new JSONObject().put("enabled", !ngrok.optBoolean("autoReconnect")),
                false, null, null));
        actions.put(action("ngrok-start", "Create public tunnel", "POST",
                DataApi.BASE + "/admin/ngrok/start", new JSONObject(),
                true, "Create public ngrok tunnel?", "This exposes the PhoneServer HTTP listener to the public internet."));
        actions.put(action("ngrok-reconnect", "Reconnect tunnel", "POST",
                DataApi.BASE + "/admin/ngrok/reconnect", new JSONObject(), false, null, null));
        actions.put(action("ngrok-test", "Test connection", "POST",
                DataApi.BASE + "/admin/ngrok/test", new JSONObject(), false, null, null));
        actions.put(action("ngrok-stop", "Stop tunnel", "POST",
                DataApi.BASE + "/admin/ngrok/stop", new JSONObject(), false, null, null));
        actions.put(action("ngrok-remove-token", "Remove authtoken", "POST",
                DataApi.BASE + "/admin/ngrok/remove-token", new JSONObject(),
                true, "Remove ngrok authtoken?", "This also stops the active public tunnel."));
        actionsBlock(blocks, actions);
    }

    private static void sectionInfrastructure(Context context, JSONObject root) throws Exception {
        root.put("subtitle", "Source: ServerService, ServerRestartManager, SystemDiagnostics, DiagnosticsCenter, CrashDiagnosticStore");
        JSONArray cards = root.getJSONArray("cards");
        JSONArray blocks = root.getJSONArray("blocks");
        boolean running = ServerService.isServerRunning();
        boolean httpsRunning = ServerService.isHttpsRunning();
        JSONObject restart = ServerRestartManager.getStatusJson(context);
        JSONObject diag = SystemDiagnostics.collect(context);
        JSONObject reliability = DiagnosticsCenter.collectStatus(context).toJson();
        com.yadaventerprise.phoneserver.network.tls.HttpsConfig https = HttpsConfigStore.get(context).get();

        card(cards, "Server", running ? "Running" : "Stopped",
                "HTTP port " + ServerService.PORT);
        card(cards, "Uptime", fmtDurationShort(Math.max(0, ServerService.getUptimeMillis())),
                "Since last start");
        card(cards, "HTTPS / TLS", httpsRunning ? "Running" : (https.enabled ? "Configured" : "Disabled"),
                "Port " + https.port);
        card(cards, "Restart state", restart.optString("status", "idle"),
                restart.optLong("lastRestartCompletedMillis", 0) > 0 ? timeText(restart.optLong("lastRestartCompletedMillis", 0)) : "No restart recorded");

        kvBlock(blocks, "Runtime", "Live server and restart state",
                "HTTP running", running ? "Yes" : "No",
                "HTTPS running", httpsRunning ? "Yes" : "No",
                "HTTPS enabled in config", https.enabled ? "Yes" : "No",
                "HTTPS port", https.port,
                "Public URL", https.publicUrl == null || https.publicUrl.trim().isEmpty() ? "None" : https.publicUrl,
                "Active request handlers", ServerService.getActiveHandlerCount(),
                "Restart state", restart.optString("status", "idle"),
                "Last restart result", restart.has("lastRestartSuccess") ? (restart.optBoolean("lastRestartSuccess") ? "Success" : "Failed") : "-",
                "Last restart error", safeText(restart.optString("lastRestartError", ""), 160));

        JSONArray checks = safeArray(diag, "checks");
        JSONArray checkRows = new JSONArray();
        for (int i = 0; i < checks.length(); i++) {
            JSONObject c = checks.optJSONObject(i);
            if (c == null) continue;
            checkRows.put(new JSONObject()
                    .put("name", safeText(c.optString("name", ""), 80))
                    .put("ok", c.optBoolean("ok") ? "Pass" : "Attention")
                    .put("detail", safeText(c.optString("detail", ""), 160)));
        }
        tableBlock(blocks, "System diagnostics checks", "Real checks evaluated by SystemDiagnostics",
                new String[] {"name", "ok", "detail"}, checkRows);

        JSONObject relReq = reliability.optJSONObject("requests");
        JSONObject relBackup = reliability.optJSONObject("backup");
        kvBlock(blocks, "Reliability status", "Derived from DiagnosticsCenter real snapshots",
                "Status", safeText(reliability.optString("status", "-"), 80),
                "Health score", reliability.opt("healthScore"),
                "Desired running", reliability.optBoolean("desiredRunning") ? "Yes" : "No",
                "Requests", relReq == null ? "-" : relReq.opt("total"),
                "Errors", relReq == null ? "-" : relReq.opt("errors"),
                "Blocked", relReq == null ? "-" : relReq.opt("blocked"),
                "Valid backups", relBackup == null ? "-" : relBackup.opt("valid"),
                "Invalid backups", relBackup == null ? "-" : relBackup.opt("invalid"));

        JSONArray crashes = CrashDiagnosticStore.get(context).toJson(25);
        JSONArray crashRows = new JSONArray();
        for (int i = 0; i < crashes.length(); i++) {
            JSONObject c = crashes.optJSONObject(i);
            if (c == null) continue;
            crashRows.put(new JSONObject()
                    .put("time", timeText(c.optLong("time", 0)))
                    .put("kind", safeText(c.optString("kind", "crash"), 40))
                    .put("message", safeText(c.optString("message", ""), 220)));
        }
        tableBlock(blocks, "Recent crash diagnostics", "Sanitized records kept on device",
                new String[] {"time", "kind", "message"}, crashRows);

        JSONArray actions = new JSONArray();
        actions.put(action("server-start", "Start server", "POST", DataApi.BASE + "/system/start",
                new JSONObject(), false, null, null));
        actions.put(action("server-stop", "Stop server", "POST", DataApi.BASE + "/system/stop",
                new JSONObject(), true, "Stop server?", "This stops the local HTTP/HTTPS server. The admin page will be unavailable until the server is started again."));
        actions.put(action("server-restart", "Restart server", "POST", DataApi.BASE + "/system/restart",
                new JSONObject().put("confirm", true), true, "Restart server?", "This restarts the PhoneServer service. Active connections may be interrupted briefly."));
        actions.put(action("maintenance-verify-backups", "Verify backups", "POST",
                DataApi.BASE + "/system/maintenance/verify-backups", new JSONObject(), false, null, null));
        actions.put(action("maintenance-clean", "Clean temporary files", "POST",
                DataApi.BASE + "/system/maintenance/clean", new JSONObject().put("confirm", true),
                true, "Clean temporary files?", "This removes temporary files identified by the existing maintenance engine."));
        actionsBlock(blocks, actions);
    }

    private static String fmtDurationShort(long ms) {
        long s = ms / 1000;
        long d = s / 86400;
        long h = (s % 86400) / 3600;
        long m = (s % 3600) / 60;
        if (d > 0) return d + "d " + h + "h";
        if (h > 0) return h + "h " + m + "m";
        return m + "m " + (s % 60) + "s";
    }

    private static void sectionStorage(Context context, JSONObject root) throws Exception {
        root.put("subtitle", "Source: ProjectStore, FileStore, TrashStore, ContentStore, ResourceMonitor");
        JSONArray cards = root.getJSONArray("cards");
        JSONArray blocks = root.getJSONArray("blocks");
        ProjectStore.GlobalStats gs = ProjectStore.globalStats(context);
        File dataRoot = ContentStore.getDataRoot(context);
        ResourceSample sample = ResourceMonitor.sample(context);

        card(cards, "Projects", gs.projectCount, gs.databaseCount + " databases");
        card(cards, "Files", gs.fileCount, compactBytes(gs.fileBytes));
        card(cards, "Database bytes", compactBytes(gs.databaseBytes), "Stored project data");
        card(cards, "Device storage", sample.storagePercent >= 0 ? fmtPct(sample.storagePercent) : "-",
                compactBytes(sample.storageUsedBytes) + " of " + compactBytes(sample.storageTotalBytes));

        kvBlock(blocks, "Data volume", "Real filesystem capacity for PhoneServer content",
                "Data root free", compactBytes(dataRoot.getUsableSpace()),
                "Data root total", compactBytes(dataRoot.getTotalSpace()),
                "Project file bytes", compactBytes(gs.fileBytes),
                "Project database bytes", compactBytes(gs.databaseBytes),
                "Trash entries", safeCount(() -> TrashStore.get(context).list().size()),
                "Backup count", safeCount(() -> BackupManager.countAll(context)));

        JSONArray projectRows = new JSONArray();
        for (Records.ProjectRecord p : ProjectStore.list(context)) {
            ProjectStore.Stats st = ProjectStore.stats(context, p.id);
            projectRows.put(new JSONObject()
                    .put("name", safeText(p.name, 80))
                    .put("databases", st.databaseCount)
                    .put("files", st.fileCount)
                    .put("folders", st.folderCount)
                    .put("fileBytes", compactBytes(st.fileBytes))
                    .put("databaseBytes", compactBytes(st.databaseBytes))
                    .put("backupBytes", compactBytes(st.backupBytes)));
        }
        tableBlock(blocks, "Projects", "Real project usage from ProjectStore",
                new String[] {"name", "databases", "files", "folders", "fileBytes", "databaseBytes", "backupBytes"}, projectRows);

        JSONArray trashRows = new JSONArray();
        try {
            for (TrashEntry e : TrashStore.get(context).list()) {
                trashRows.put(new JSONObject()
                        .put("name", safeText(e.originalName, 80))
                        .put("path", safeText(e.originalPath, 120))
                        .put("size", compactBytes(e.sizeBytes))
                        .put("deletedAt", timeText(e.deletedAt)));
            }
        } catch (Exception ignored) {
        }
        tableBlock(blocks, "Recycle bin", "Public-file trash entries kept on device",
                new String[] {"name", "path", "size", "deletedAt"}, trashRows);

        JSONArray actions = new JSONArray();
        actions.put(action("storage-verify-backups", "Verify backups", "POST",
                DataApi.BASE + "/system/maintenance/verify-backups", new JSONObject(), false, null, null));
        actions.put(action("storage-clean", "Clean temporary files", "POST",
                DataApi.BASE + "/system/maintenance/clean", new JSONObject().put("confirm", true),
                true, "Clean temporary files?", "This removes temporary files identified by the existing maintenance engine."));
        actionsBlock(blocks, actions);
    }

    private static void sectionBackups(Context context, JSONObject root) throws Exception {
        root.put("subtitle", "Source: BackupManager, BackupScheduleStore, ProjectStore, SystemMaintenance");
        JSONArray cards = root.getJSONArray("cards");
        JSONArray blocks = root.getJSONArray("blocks");
        JSONObject schedule = BackupScheduleStore.get(context).get().toJson();
        int total = 0, valid = 0, invalid = 0;
        long totalBytes = 0;
        JSONArray backupRows = new JSONArray();
        JSONArray actions = new JSONArray();
        for (Records.ProjectRecord p : ProjectStore.list(context)) {
            for (Records.BackupRecord b : BackupManager.list(context, p.id)) {
                total++;
                if (b.valid) valid++; else invalid++;
                totalBytes += b.sizeBytes;
                backupRows.put(new JSONObject()
                        .put("project", safeText(p.name, 60))
                        .put("createdAt", timeText(b.createdAt))
                        .put("type", safeText(b.backupType, 30))
                        .put("size", compactBytes(b.sizeBytes))
                        .put("valid", b.valid ? "Valid" : "Invalid")
                        .put("encrypted", b.encrypted ? "Yes" : "No")
                        .put("note", safeText(b.note, 100)));
            }
            JSONObject body = new JSONObject().put("includeFiles", true).put("type", "full");
            actions.put(action("backup-create-" + p.id, "Create backup: " + safeText(p.name, 40), "POST",
                    DataApi.BASE + "/projects/" + encodeUrl(p.id) + "/backups", body,
                    false, null, null));
        }
        card(cards, "Total backups", total, compactBytes(totalBytes));
        card(cards, "Valid", valid, "Verified records");
        card(cards, "Invalid", invalid, invalid > 0 ? "Needs attention" : "None");
        card(cards, "Schedule", schedule.optBoolean("enabled") ? "Enabled" : "Disabled",
                schedule.optInt("intervalHours", 0) + "h interval");

        kvBlock(blocks, "Backup schedule", "Existing BackupScheduleStore configuration",
                "Enabled", schedule.optBoolean("enabled") ? "Yes" : "No",
                "Interval (hours)", schedule.opt("intervalHours"),
                "Include files", schedule.optBoolean("includeFiles") ? "Yes" : "No",
                "Retain per project", schedule.opt("retainPerProject"),
                "Last run", schedule.optLong("lastRunAt", 0) > 0 ? timeText(schedule.optLong("lastRunAt", 0)) : "Never",
                "Next run", schedule.optLong("nextRunAt", 0) > 0 ? timeText(schedule.optLong("nextRunAt", 0)) : "Not scheduled",
                "Last success count", schedule.opt("lastSuccessCount"),
                "Last failure count", schedule.opt("lastFailureCount"),
                "Last result", safeText(schedule.optString("lastResult", ""), 120),
                "Last error", safeText(schedule.optString("lastError", ""), 160));

        tableBlock(blocks, "Backup records", "Backups listed from BackupManager",
                new String[] {"project", "createdAt", "type", "size", "valid", "encrypted", "note"}, backupRows);

        actions.put(action("backups-verify", "Verify backups", "POST",
                DataApi.BASE + "/system/maintenance/verify-backups", new JSONObject(), false, null, null));
        actionsBlock(blocks, actions);
    }

    private static String encodeUrl(String value) throws Exception {
        return java.net.URLEncoder.encode(value == null ? "" : value, "UTF-8").replace("+", "%20");
    }

    private static String compactBytes(long bytes) {
        if (bytes <= 0) return "0 B";
        String[] u = {"B", "KB", "MB", "GB", "TB"};
        double v = bytes;
        int i = 0;
        while (v >= 1024 && i < u.length - 1) { v /= 1024; i++; }
        return (v >= 10 || i == 0 ? (long) v : Math.round(v * 10) / 10.0) + " " + u[i];
    }

    private static String fmtPct(double pct) {
        return String.format(Locale.US, "%.0f%%", Math.max(0, Math.min(100, pct)));
    }

    private static Object safeCount(java.util.concurrent.Callable<Integer> supplier) {
        try { return supplier.call(); } catch (Exception e) { return JSONObject.NULL; }
    }

    private static void sectionSecurity(Context context, JSONObject root) throws Exception {
        root.put("subtitle", "Source: SecurityScanner, SecurityReportStore, IpBlockStore, SecurityEventStore, SecuritySettingsStore, RemoteAuditStore");
        JSONArray cards = root.getJSONArray("cards");
        JSONArray blocks = root.getJSONArray("blocks");
        SecurityReportStore reports = SecurityReportStore.get(context);
        SecurityReport latest = reports.latest();
        JSONObject reportJson = latest == null ? null : latest.toJson();
        SecuritySettings settings = SecuritySettingsStore.get(context).get();
        IpBlockStore ipStore = IpBlockStore.get(context);
        List<IpBlockStore.Block> ipRules = ipStore.list();
        JSONArray events = SystemApi.securityEventsJson(context, 30);
        int highEvents = 0;
        for (int i = 0; i < events.length(); i++) {
            JSONObject e = events.optJSONObject(i);
            if (e != null && ("high".equalsIgnoreCase(e.optString("severity")) || "critical".equalsIgnoreCase(e.optString("severity")))) highEvents++;
        }

        card(cards, "Security score", reportJson == null ? "Not scanned" : reportJson.opt("score"),
                reportJson == null ? "Run a security scan" : "Grade " + reportJson.optString("grade", "-"));
        card(cards, "IP rules", ipRules.size(), ipStore.countActive() + " active");
        card(cards, "Recent security events", events.length(), highEvents + " high/critical");
        card(cards, "MFA", MfaGate.isEnabled(context) ? "Enabled" : "Disabled",
                isPasswordConfigured(context) ? "Admin password configured" : "Password missing");

        kvBlock(blocks, "Protection settings", "Existing SecuritySettingsStore & MFA state",
                "Auto-block", settings.autoBlockEnabled ? "Enabled" : "Disabled",
                "Access log", settings.accessLogEnabled ? "Enabled" : "Disabled",
                "Failed login threshold", settings.failedLoginThreshold + " in " + settings.failedLoginWindowMinutes + " min",
                "Block duration", settings.blockDurationMinutes + " min",
                "Auth failure alerts", settings.authFailureAlerts ? "Enabled" : "Disabled",
                "Suspicious activity alerts", settings.suspiciousActivityAlerts ? "Enabled" : "Disabled",
                "Minimum alert severity", settings.alertMinimumSeverity,
                "Max alerts per hour", settings.maxAlertsPerHour,
                "MFA gate", MfaGate.isEnabled(context) ? "Enabled" : "Disabled",
                "Remote access", ContentStore.getAllowRemoteAccess(context) ? "Allowed" : "Blocked");

        if (reportJson != null) {
            JSONArray findings = safeArray(reportJson, "findings");
            JSONArray findingRows = new JSONArray();
            for (int i = 0; i < findings.length(); i++) {
                JSONObject f = findings.optJSONObject(i);
                if (f == null) continue;
                findingRows.put(new JSONObject()
                        .put("severity", safeText(f.optString("severity", ""), 20))
                        .put("title", safeText(f.optString("title", ""), 100))
                        .put("detail", safeText(f.optString("detail", ""), 200))
                        .put("remediation", safeText(f.optString("remediation", ""), 180)));
            }
            tableBlock(blocks, "Latest security scan findings", "Generated " + timeText(reportJson.optLong("generatedAt", 0)),
                    new String[] {"severity", "title", "detail", "remediation"}, findingRows);
        } else {
            kvBlock(blocks, "Security scan", "No scan report is stored on this device");
        }

        JSONArray ipRows = new JSONArray();
        for (IpBlockStore.Block b : ipRules) {
            ipRows.put(new JSONObject()
                    .put("value", DiagnosticRedactor.maskIp(b.value))
                    .put("action", safeText(b.action, 20))
                    .put("reason", safeText(b.reason, 100))
                    .put("createdBy", safeText(b.blockedBy, 40))
                    .put("expiresAt", b.expiresAt > 0 ? timeText(b.expiresAt) : "Permanent"));
        }
        tableBlock(blocks, "IP rules", "Block and allow rules (IP masked in UI)",
                new String[] {"value", "action", "reason", "createdBy", "expiresAt"}, ipRows);

        JSONArray eventRows = new JSONArray();
        for (int i = 0; i < events.length(); i++) {
            JSONObject e = events.optJSONObject(i);
            if (e == null) continue;
            eventRows.put(new JSONObject()
                    .put("time", timeText(e.optLong("time", 0)))
                    .put("severity", safeText(e.optString("severity", ""), 20))
                    .put("type", safeText(e.optString("type", ""), 50))
                    .put("ip", DiagnosticRedactor.maskIp(e.optString("ip", "")))
                    .put("detail", safeText(e.optString("detail", ""), 200)));
        }
        tableBlock(blocks, "Recent security events", "Redacted from SecurityEventStore",
                new String[] {"time", "severity", "type", "ip", "detail"}, eventRows);

        JSONArray actions = new JSONArray();
        actions.put(action("security-scan", "Run security scan", "POST",
                DataApi.BASE + "/admin/security/scan", new JSONObject(), false, null, null));
        JSONArray blockInputs = new JSONArray()
                .put(input("value", "IP or CIDR", "text", "192.0.2.10 or 192.0.2.0/24", true))
                .put(input("minutes", "Duration (minutes)", "number", "60", false))
                .put(input("reason", "Reason", "text", "Blocked from admin panel", false));
        actions.put(actionWithInputs("security-block-ip", "Block IP / CIDR", "POST",
                DataApi.BASE + "/admin/security/block-ip", blockInputs,
                true, "Block IP address?", "This blocks matching non-loopback client IP addresses."));
        JSONArray unblockInputs = new JSONArray()
                .put(input("value", "IP or CIDR", "text", "192.0.2.10", true));
        actions.put(actionWithInputs("security-unblock-ip", "Remove IP rule", "POST",
                DataApi.BASE + "/admin/security/unblock-ip", unblockInputs, false, null, null));
        actionsBlock(blocks, actions);
    }

    private static void handleSecurityAction(Context context, SimpleHttpServer.Request req,
                                             OutputStream out, String method, String action) throws Exception {
        DataApi.requireMethod(method, "POST");
        JSONObject body = req.body != null && req.body.length > 0 ? DataApi.readJson(req) : new JSONObject();
        switch (action) {
            case "scan": {
                SecurityReport report = SecurityScanner.scan(SecurityConfig.collect(context));
                SecurityReportStore.get(context).save(report);
                RemoteAuditStore.get(context).append(ADMIN_ACTION, "admin", "security.scan",
                        req.remoteIp, "security scan completed score=" + report.score, true);
                DataApi.sendJson(context, req, out, 200, report.toJson());
                return;
            }
            case "block-ip": {
                String value = body.optString("value", "").trim();
                int minutes = Math.max(1, Math.min(60 * 24 * 30, body.optInt("minutes", 60)));
                String reason = safeText(body.optString("reason", "blocked from admin panel"), 120);
                if (!IpBlockStore.isValidRule(value)) throw new DataException("invalid IP or CIDR rule", 400);
                IpBlockStore store = IpBlockStore.get(context);
                IpBlockStore.Block block = store.addRule(value, IpBlockStore.ACTION_BLOCK, reason,
                        minutes * 60_000L, "admin");
                if (block == null) throw new DataException("IP rule rejected", 400);
                RemoteAuditStore.get(context).append(ADMIN_ACTION, "admin", "security.block_ip",
                        req.remoteIp, "blocked " + DiagnosticRedactor.maskIp(value) + " for " + minutes + " min", true);
                DataApi.sendJson(context, req, out, 200, DataApi.ok().put("value", DiagnosticRedactor.maskIp(value)));
                return;
            }
            case "revoke-sessions": {
                String currentToken = cookie(req.headers.get("cookie"), SESSION_COOKIE);
                int count = AdminSessionStore.get(context).revokeOthers(currentToken);
                RemoteAuditStore.get(context).append(ADMIN_ACTION, "admin", "security.revoke_sessions",
                        req.remoteIp, "revoked " + count + " other admin session(s)", true);
                DataApi.sendJson(context, req, out, 200, DataApi.ok().put("revoked", count));
                return;
            }
            case "unblock-ip": {
                String value = body.optString("value", "").trim();
                if (!IpBlockStore.isValidRule(value)) throw new DataException("invalid IP or CIDR rule", 400);
                IpBlockStore store = IpBlockStore.get(context);
                store.unblock(value);
                RemoteAuditStore.get(context).append(ADMIN_ACTION, "admin", "security.unblock_ip",
                        req.remoteIp, "removed rule " + DiagnosticRedactor.maskIp(value), true);
                DataApi.sendJson(context, req, out, 200, DataApi.ok());
                return;
            }
            default:
                throw DataException.notFound("admin security action");
        }
    }

    private static void handleTailscaleAction(Context context, SimpleHttpServer.Request req,
                                              OutputStream out, String method, String action) throws Exception {
        if ("status".equals(action)) {
            DataApi.requireMethod(method, "GET");
            DataApi.sendJson(context, req, out, 200,
                    com.yadaventerprise.phoneserver.data.network.tunnel.TailscaleLinkBuilder.statusJson(context));
            return;
        }
        DataApi.requireMethod(method, "POST");
        JSONObject body = req.body != null && req.body.length > 0 ? DataApi.readJson(req) : new JSONObject();
        switch (action) {
            case "test": {
                JSONObject result = com.yadaventerprise.phoneserver.data.network.tunnel.TailscaleLinkBuilder
                        .resolve(context, true);
                RemoteAuditStore.get(context).append(ADMIN_ACTION, "admin", "tailscale.test",
                        req.remoteIp, result.optBoolean("reachable") ? "reachable" : "not reachable",
                        result.optBoolean("reachable"));
                DataApi.sendJson(context, req, out, 200, result);
                return;
            }
            case "set-host": {
                String host = com.yadaventerprise.phoneserver.data.network.tunnel.TailscaleLinkBuilder
                        .normalizeHost(body.optString("host", ""));
                if (host.isEmpty()) throw new DataException("invalid Tailscale host", 400);
                com.yadaventerprise.phoneserver.data.network.tunnel.TunnelSettingsStore.get(context)
                        .setTailscaleHost(host);
                RemoteAuditStore.get(context).append(ADMIN_ACTION, "admin", "tailscale.set_host",
                        req.remoteIp, "host " + safeText(host, 100), true);
                DataApi.sendJson(context, req, out, 200,
                        com.yadaventerprise.phoneserver.data.network.tunnel.TailscaleLinkBuilder.statusJson(context));
                return;
            }
            case "create-link": {
                String path = body.optString("path", "").trim();
                JSONObject result = com.yadaventerprise.phoneserver.data.network.tunnel.TailscaleLinkBuilder
                        .createLink(context, path);
                if (!result.optBoolean("ok")) {
                    throw new DataException(result.optString("error", "could not create Tailscale link"), 409);
                }
                RemoteAuditStore.get(context).append(ADMIN_ACTION, "admin", "tailscale.create_link",
                        req.remoteIp, "path " + safeText(path, 120), true);
                DataApi.sendJson(context, req, out, 200,
                        DataApi.ok().put("url", result.optString("url", ""))
                                .put("baseUrl", result.optString("baseUrl", "")));
                return;
            }
            default:
                throw DataException.notFound("admin tailscale action");
        }
    }

    private static void handleNgrokAction(Context context, SimpleHttpServer.Request req,
                                          OutputStream out, String method, String action) throws Exception {
        com.yadaventerprise.phoneserver.data.network.ngrok.NgrokTunnelManager manager =
                com.yadaventerprise.phoneserver.data.network.ngrok.NgrokTunnelManager.get(context);
        if ("status".equals(action)) {
            DataApi.requireMethod(method, "GET");
            DataApi.sendJson(context, req, out, 200, manager.statusJson());
            return;
        }
        DataApi.requireMethod(method, "POST");
        JSONObject body = req.body != null && req.body.length > 0 ? DataApi.readJson(req) : new JSONObject();
        switch (action) {
            case "configure-token": {
                String token = body.optString("token", "").trim();
                if (!com.yadaventerprise.phoneserver.data.network.ngrok.NgrokTunnelManager.isValidToken(token)) {
                    RemoteAuditStore.get(context).append(ADMIN_ACTION, "admin", "ngrok.configure_token",
                            req.remoteIp, "invalid ngrok authtoken rejected", false);
                    throw new DataException("invalid ngrok authtoken", 400);
                }
                manager.setToken(token);
                if (!manager.hasToken()) {
                    throw new DataException("could not store ngrok authtoken securely", 500);
                }
                if (body.optBoolean("confirmPublicExposure", false)) manager.setPublicExposureConfirmed(true);
                if (body.has("autoReconnect")) manager.setAutoReconnect(body.optBoolean("autoReconnect", true));
                RemoteAuditStore.get(context).append(ADMIN_ACTION, "admin", "ngrok.configure_token",
                        req.remoteIp, "ngrok authtoken stored encrypted", true);
                DataApi.sendJson(context, req, out, 200, manager.statusJson());
                return;
            }
            case "remove-token": {
                manager.clearToken("admin", req.remoteIp);
                DataApi.sendJson(context, req, out, 200, DataApi.ok());
                return;
            }
            case "confirm-exposure": {
                manager.setPublicExposureConfirmed(true);
                RemoteAuditStore.get(context).append(ADMIN_ACTION, "admin", "ngrok.confirm_exposure",
                        req.remoteIp, "public exposure acknowledged", true);
                DataApi.sendJson(context, req, out, 200, manager.statusJson());
                return;
            }
            case "set-auto-reconnect": {
                boolean enabled = body.optBoolean("enabled", true);
                manager.setAutoReconnect(enabled);
                RemoteAuditStore.get(context).append(ADMIN_ACTION, "admin", "ngrok.auto_reconnect",
                        req.remoteIp, "auto-reconnect " + (enabled ? "enabled" : "disabled"), true);
                DataApi.sendJson(context, req, out, 200, manager.statusJson());
                return;
            }
            case "start": {
                manager.start("admin", req.remoteIp);
                RemoteAuditStore.get(context).append(ADMIN_ACTION, "admin", "ngrok.start_requested",
                        req.remoteIp, "public tunnel start requested", true);
                DataApi.sendJson(context, req, out, 200, manager.statusJson());
                return;
            }
            case "stop": {
                manager.stop("admin", req.remoteIp);
                DataApi.sendJson(context, req, out, 200, manager.statusJson());
                return;
            }
            case "reconnect": {
                manager.reconnect("admin", req.remoteIp);
                RemoteAuditStore.get(context).append(ADMIN_ACTION, "admin", "ngrok.reconnect_requested",
                        req.remoteIp, "public tunnel reconnect requested", true);
                DataApi.sendJson(context, req, out, 200, manager.statusJson());
                return;
            }
            case "test": {
                DataApi.sendJson(context, req, out, 200, manager.testConnection());
                return;
            }
            case "public-link": {
                String path = body.optString("path", "").trim();
                String normalized = path.startsWith("/") ? path : "/" + path;
                if (path.length() > 300 || path.contains("..") || path.contains("\\")
                        || normalized.startsWith("/admin") || normalized.startsWith("/api/v1/admin")) {
                    throw new DataException("invalid public link path", 400);
                }
                String url = manager.publicLink(path);
                if (url.isEmpty()) throw new DataException("ngrok tunnel is not connected", 409);
                DataApi.sendJson(context, req, out, 200, DataApi.ok().put("publicUrl", url));
                return;
            }
            default:
                throw DataException.notFound("admin ngrok action");
        }
    }

    private static void sectionDeveloper(Context context, JSONObject root) throws Exception {
        root.put("subtitle", "Source: TokenStore, TokenPolicyStore, ApiUsageStore, WebhookStore, ExtensionStore");
        JSONArray cards = root.getJSONArray("cards");
        JSONArray blocks = root.getJSONArray("blocks");
        List<Records.ApiTokenRecord> tokens = TokenStore.list(context);
        TokenPolicyStore policies = TokenPolicyStore.get(context);
        int active = 0, suspended = 0, revoked = 0;
        JSONArray tokenRows = new JSONArray();
        for (Records.ApiTokenRecord t : tokens) {
            if (t.revoked) revoked++; else if (t.suspended) suspended++; else active++;
            TokenPolicy p = policies.get(t.id, t);
            tokenRows.put(new JSONObject()
                    .put("name", safeText(t.name, 60))
                    .put("prefix", safeText(t.keyPrefix, 20))
                    .put("role", safeText(p.role, 30))
                    .put("status", t.revoked ? "revoked" : (t.suspended ? "suspended" : "active"))
                    .put("rateLimit", p.rateLimitPerMinute + "/min")
                    .put("lastUsed", t.lastUsedAt > 0 ? timeText(t.lastUsedAt) : "Never")
                    .put("expires", t.expiresAt > 0 ? timeText(t.expiresAt) : "Never"));
        }
        JSONObject usage = ApiUsageStore.get(context).summary(System.currentTimeMillis() - 24L * 60L * 60L * 1000L);
        List<WebhookConfig> hooks = WebhookStore.get(context).all();
        int enabledHooks = 0;
        for (WebhookConfig h : hooks) if (h.enabled) enabledHooks++;
        List<ExtensionRecord> extensions =
                ExtensionStore.get(context).list();

        card(cards, "API keys", active, suspended + " suspended, " + revoked + " revoked");
        card(cards, "Requests (24h)", usage.opt("totalRequests"), usage.opt("failedRequests") + " failed");
        card(cards, "Webhooks", hooks.size(), enabledHooks + " enabled");
        card(cards, "Extensions", extensions.size(), "Installed records");

        tableBlock(blocks, "API keys", "Key secrets are never displayed; prefix only",
                new String[] {"name", "prefix", "role", "status", "rateLimit", "lastUsed", "expires"}, tokenRows);

        JSONArray endpointRows = new JSONArray();
        JSONArray topEndpoints = safeArray(usage, "topEndpoints");
        for (int i = 0; i < topEndpoints.length(); i++) {
            JSONObject e = topEndpoints.optJSONObject(i);
            if (e == null) continue;
            endpointRows.put(new JSONObject()
                    .put("endpoint", safeText(e.optString("endpoint", ""), 100))
                    .put("requests", e.opt("count")));
        }
        kvBlock(blocks, "API usage (24h)", "Actual ApiUsageStore summary",
                "Total requests", usage.opt("totalRequests"),
                "Successful", usage.opt("successRequests"),
                "Failed", usage.opt("failedRequests"),
                "Rate limit violations", usage.opt("rateLimitViolations"),
                "Average response (ms)", usage.opt("averageResponseMs"));
        tableBlock(blocks, "Top endpoints", "Normalized paths from real request logs",
                new String[] {"endpoint", "requests"}, endpointRows);

        JSONArray hookRows = new JSONArray();
        for (WebhookConfig h : hooks) {
            JSONObject safe = h.toJson();
            safe.remove("secret");
            hookRows.put(new JSONObject()
                    .put("name", safeText(safe.optString("name", ""), 60))
                    .put("url", safeText(safe.optString("url", ""), 120))
                    .put("enabled", h.enabled ? "Yes" : "No")
                    .put("events", safeText(safe.optJSONArray("events") == null ? "" : safe.optJSONArray("events").toString(), 100))
                    .put("lastStatus", safeText(h.lastStatus, 40))
                    .put("failures", h.failureCount));
        }
        tableBlock(blocks, "Webhooks", "Secrets and header values redacted",
                new String[] {"name", "url", "enabled", "events", "lastStatus", "failures"}, hookRows);

        JSONArray extRows = new JSONArray();
        for (ExtensionRecord ext : extensions) {
            JSONObject e = ext.toJson();
            extRows.put(new JSONObject()
                    .put("name", safeText(e.optString("name", ""), 60))
                    .put("version", safeText(e.optString("version", ""), 30))
                    .put("status", safeText(e.optString("status", ""), 30))
                    .put("enabled", e.optBoolean("enabled") ? "Yes" : "No")
                    .put("approved", e.optBoolean("approved") ? "Yes" : "No"));
        }
        tableBlock(blocks, "Extensions", "Registered extension records",
                new String[] {"name", "version", "status", "enabled", "approved"}, extRows);
    }

    private static void sectionAutomation(Context context, JSONObject root) throws Exception {
        root.put("subtitle", "Source: ScheduledTaskStore, TaskHistoryStore, WebhookStore, WebhookHistoryStore, AutomationSettingsStore");
        JSONArray cards = root.getJSONArray("cards");
        JSONArray blocks = root.getJSONArray("blocks");
        List<ScheduledTask> tasks = ScheduledTaskStore.get(context).all();
        int enabledTasks = 0, failedTasks = 0;
        JSONArray taskRows = new JSONArray();
        for (ScheduledTask t : tasks) {
            if (t.enabled) enabledTasks++;
            if ("failed".equalsIgnoreCase(t.lastStatus)) failedTasks++;
            JSONObject j = t.toJson();
            taskRows.put(new JSONObject()
                    .put("name", safeText(j.optString("name", ""), 60))
                    .put("action", safeText(j.optString("action", ""), 40))
                    .put("enabled", t.enabled ? "Yes" : "No")
                    .put("lastStatus", safeText(j.optString("lastStatus", ""), 30))
                    .put("lastRun", t.lastRunAt > 0 ? timeText(t.lastRunAt) : "Never")
                    .put("nextRun", t.nextRunAt > 0 ? timeText(t.nextRunAt) : "Not scheduled")
                    .put("failures", j.opt("failureCount")));
        }
        List<com.yadaventerprise.phoneserver.data.tasks.TaskHistoryEntry> history =
                com.yadaventerprise.phoneserver.data.tasks.TaskHistoryStore.get(context).list();
        List<com.yadaventerprise.phoneserver.data.webhooks.WebhookHistoryEntry> deliveries =
                com.yadaventerprise.phoneserver.data.webhooks.WebhookHistoryStore.get(context).list();
        int okDeliveries = 0, failedDeliveries = 0;
        for (com.yadaventerprise.phoneserver.data.webhooks.WebhookHistoryEntry d : deliveries) {
            if (d.success) okDeliveries++; else failedDeliveries++;
        }
        JSONObject automation = com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore.get(context).get().toJson();

        card(cards, "Scheduled tasks", tasks.size(), enabledTasks + " enabled");
        card(cards, "Failed tasks", failedTasks, "From last status");
        card(cards, "Task runs", history.size(), "Stored history");
        card(cards, "Webhook deliveries", deliveries.size(), okDeliveries + " ok, " + failedDeliveries + " failed");

        tableBlock(blocks, "Scheduled tasks", "Real ScheduledTaskStore entries",
                new String[] {"name", "action", "enabled", "lastStatus", "lastRun", "nextRun", "failures"}, taskRows);

        JSONArray historyRows = new JSONArray();
        for (int i = 0; i < Math.min(25, history.size()); i++) {
            com.yadaventerprise.phoneserver.data.tasks.TaskHistoryEntry e = history.get(i);
            JSONObject j = e.toJson();
            historyRows.put(new JSONObject()
                    .put("time", timeText(j.optLong("time", 0)))
                    .put("task", safeText(j.optString("taskName", ""), 60))
                    .put("result", j.optBoolean("success") ? "Success" : "Failed")
                    .put("attempt", j.opt("attempt"))
                    .put("duration", j.optLong("durationMs", 0) + " ms")
                    .put("error", safeText(j.optString("error", ""), 160)));
        }
        tableBlock(blocks, "Task execution history", "Most recent 25 recorded runs",
                new String[] {"time", "task", "result", "attempt", "duration", "error"}, historyRows);

        JSONArray deliveryRows = new JSONArray();
        for (int i = 0; i < Math.min(25, deliveries.size()); i++) {
            com.yadaventerprise.phoneserver.data.webhooks.WebhookHistoryEntry e = deliveries.get(i);
            JSONObject j = e.toJson();
            deliveryRows.put(new JSONObject()
                    .put("time", timeText(j.optLong("createdAt", 0)))
                    .put("webhook", safeText(j.optString("webhookName", ""), 60))
                    .put("event", safeText(j.optString("event", ""), 40))
                    .put("result", j.optBoolean("success") ? "Success" : "Failed")
                    .put("response", j.opt("responseCode") == JSONObject.NULL ? "-" : j.opt("responseCode"))
                    .put("error", safeText(j.optString("error", ""), 160)));
        }
        tableBlock(blocks, "Webhook deliveries", "Most recent 25 recorded deliveries",
                new String[] {"time", "webhook", "event", "result", "response", "error"}, deliveryRows);

        kvBlock(blocks, "Automation settings", "Existing AutomationSettingsStore configuration",
                "Auto-restart", automation.optBoolean("autoRestartEnabled") ? "Yes" : "No",
                "Watchdog interval (min)", automation.opt("watchdogIntervalMinutes"),
                "Network monitoring", automation.optBoolean("networkMonitoringEnabled") ? "Yes" : "No",
                "Log retention (days)", automation.opt("logRetentionDays"),
                "Storage warning (MB)", automation.opt("storageWarningMb"),
                "Wake lock", automation.optBoolean("wakeLockEnabled") ? "Yes" : "No");
    }

    private static void sectionAi(Context context, JSONObject root) throws Exception {
        root.put("subtitle", "Source: AiAssistantService, AiSettingsStore (safe subset), AiActionAuditStore, AiActionCatalog");
        JSONArray cards = root.getJSONArray("cards");
        JSONArray blocks = root.getJSONArray("blocks");
        com.yadaventerprise.phoneserver.data.ai.AiSettings s =
                com.yadaventerprise.phoneserver.data.ai.AiSettingsStore.get(context).get();
        JSONArray catalog = com.yadaventerprise.phoneserver.data.ai.AiActionCatalog.describe();
        List<JSONObject> audit = com.yadaventerprise.phoneserver.data.ai.AiActionAuditStore.get(context).list(25);
        JSONArray auditRows = new JSONArray();
        for (JSONObject e : audit) {
            auditRows.put(new JSONObject()
                    .put("time", timeText(e.optLong("time", 0)))
                    .put("actor", safeText(e.optString("actor", ""), 50))
                    .put("action", safeText(e.optString("action", ""), 60))
                    .put("target", safeText(e.optString("target", ""), 80))
                    .put("confirmed", e.optBoolean("confirmed") ? "Yes" : "No")
                    .put("success", e.optBoolean("success") ? "Yes" : "No")
                    .put("detail", com.yadaventerprise.phoneserver.data.ai.AiRedactor.redact(
                            safeText(e.optString("detail", ""), 160))));
        }
        JSONArray catalogRows = new JSONArray();
        for (int i = 0; i < catalog.length(); i++) {
            JSONObject c = catalog.optJSONObject(i);
            if (c == null) continue;
            catalogRows.put(new JSONObject()
                    .put("type", safeText(c.optString("type", ""), 60))
                    .put("label", safeText(c.optString("label", ""), 80))
                    .put("confirmation", c.optBoolean("confirm") ? "Required" : "None")
                    .put("permission", safeText(c.optString("permission", ""), 60)));
        }

        card(cards, "Assistant", s.enabled ? "Enabled" : "Disabled",
                s.localInference ? "Local inference" : safeText(s.provider, 40));
        card(cards, "AI actions", catalog.length(), "Catalog entries");
        card(cards, "Action audit", audit.size(), "Recent entries");
        card(cards, "External sharing", s.consentExternalSharing ? "Consented" : "Off",
                "Logs: " + (s.shareLogs ? "yes" : "no") + ", diagnostics: " + (s.shareDiagnostics ? "yes" : "no"));

        kvBlock(blocks, "AI settings", "Safe projection; API key and secrets are never shown",
                "Enabled", s.enabled ? "Yes" : "No",
                "Provider", safeText(s.provider, 60),
                "Model", safeText(s.model, 60),
                "Endpoint", safeText(s.endpoint, 120),
                "Local inference", s.localInference ? "Yes" : "No",
                "Timeout (seconds)", s.timeoutSeconds,
                "API key configured", s.apiKey != null && !s.apiKey.isEmpty() ? "Yes (hidden)" : "No",
                "Save history", s.saveHistory ? "Yes" : "No",
                "Share logs", s.shareLogs ? "Yes" : "No",
                "Share security events", s.shareSecurityEvents ? "Yes" : "No",
                "Share diagnostics", s.shareDiagnostics ? "Yes" : "No",
                "External sharing consent", s.consentExternalSharing ? "Yes" : "No");

        textBlock(blocks, "Real-data insights", "Generated locally from PhoneServer records (no external call)",
                AiAssistantService.insights(context));
        textBlock(blocks, "Security insights", "Generated locally from stored security and access records",
                AiAssistantService.securityInsights(context));

        tableBlock(blocks, "Recent AI action audit", "Redacted details from AiActionAuditStore",
                new String[] {"time", "actor", "action", "target", "confirmed", "success", "detail"}, auditRows);
        tableBlock(blocks, "Action catalog", "Permissions and confirmation requirements",
                new String[] {"type", "label", "confirmation", "permission"}, catalogRows);
    }

    private static void sectionApplications(Context context, JSONObject root) throws Exception {
        root.put("subtitle", "Source: ProjectStore, ExtensionStore, RemoteDeviceStore, RemoteUserStore, StatusPageStore, NotificationHubStore");
        JSONArray cards = root.getJSONArray("cards");
        JSONArray blocks = root.getJSONArray("blocks");
        List<Records.ProjectRecord> projects = ProjectStore.list(context);
        List<ExtensionRecord> extensions = ExtensionStore.get(context).list();
        List<com.yadaventerprise.phoneserver.data.remote.RemoteDevice> devices =
                com.yadaventerprise.phoneserver.data.remote.RemoteDeviceStore.get(context).all();
        List<com.yadaventerprise.phoneserver.data.remote.RemoteUser> users =
                com.yadaventerprise.phoneserver.data.remote.RemoteUserStore.get(context).all();
        JSONObject statusConfig = StatusPageStore.get(context).getConfig().toJson();
        JSONObject notifConfig = NotificationHubStore.get(context).getConfig().toJson();

        card(cards, "Projects", projects.size(), "Hosted data spaces");
        card(cards, "Extensions", extensions.size(), "Installed records");
        card(cards, "Paired devices", devices.size(), "Remote management");
        card(cards, "Remote users", users.size(), "Accounts");

        JSONArray projectRows = new JSONArray();
        for (Records.ProjectRecord p : projects) {
            projectRows.put(new JSONObject()
                    .put("name", safeText(p.name, 60))
                    .put("id", safeText(p.id, 60))
                    .put("createdAt", timeText(p.createdAt))
                    .put("updatedAt", timeText(p.updatedAt)));
        }
        tableBlock(blocks, "Projects", "Configured PhoneServer projects",
                new String[] {"name", "id", "createdAt", "updatedAt"}, projectRows);

        JSONArray deviceRows = new JSONArray();
        for (com.yadaventerprise.phoneserver.data.remote.RemoteDevice d : devices) {
            JSONObject j = d.toJson();
            deviceRows.put(new JSONObject()
                    .put("name", safeText(j.optString("name", ""), 60))
                    .put("model", safeText(j.optString("model", ""), 60))
                    .put("appVersion", safeText(j.optString("appVersion", ""), 30))
                    .put("host", DiagnosticRedactor.maskIp(j.optString("host", "")))
                    .put("lastSeen", timeText(j.optLong("lastSeenAt", 0)))
                    .put("state", j.optBoolean("revoked") ? "Revoked" : (j.optBoolean("disconnected") ? "Disconnected" : "Paired")));
        }
        tableBlock(blocks, "Paired remote devices", "Hosts masked; no pairing credentials shown",
                new String[] {"name", "model", "appVersion", "host", "lastSeen", "state"}, deviceRows);

        JSONArray userRows = new JSONArray();
        for (com.yadaventerprise.phoneserver.data.remote.RemoteUser u : users) {
            JSONObject j = u.toJson();
            userRows.put(new JSONObject()
                    .put("username", safeText(j.optString("username", ""), 50))
                    .put("displayName", safeText(j.optString("displayName", ""), 60))
                    .put("role", safeText(j.optString("role", ""), 40))
                    .put("status", safeText(j.optString("status", ""), 30))
                    .put("locked", j.optBoolean("locked") ? "Yes" : "No")
                    .put("lastLogin", timeText(j.optLong("lastLoginAt", 0))));
        }
        tableBlock(blocks, "Remote user accounts", "Safe fields only; password hashes are never shown",
                new String[] {"username", "displayName", "role", "status", "locked", "lastLogin"}, userRows);

        JSONArray extRows = new JSONArray();
        for (ExtensionRecord ext : extensions) {
            JSONObject e = ext.toJson();
            extRows.put(new JSONObject()
                    .put("name", safeText(e.optString("name", ""), 60))
                    .put("version", safeText(e.optString("version", ""), 30))
                    .put("status", safeText(e.optString("status", ""), 30))
                    .put("enabled", e.optBoolean("enabled") ? "Yes" : "No"));
        }
        tableBlock(blocks, "Extensions", "Installed extension records",
                new String[] {"name", "version", "status", "enabled"}, extRows);

        kvBlock(blocks, "Built-in application modules", "Current configuration of device-hosted modules",
                "Status page public", statusConfig.optBoolean("publicVisible") ? "Yes" : "No",
                "Status page title", safeText(statusConfig.optString("title", ""), 80),
                "Status refresh (s)", statusConfig.opt("refreshSeconds"),
                "Notification hub enabled", notifConfig.optBoolean("enabled") ? "Yes" : "No",
                "Remote control", ContentStore.getAllowRemoteAccess(context) ? "Allowed" : "Blocked");
    }

    private static void sectionAnalytics(Context context, JSONObject root) throws Exception {
        root.put("subtitle", "Source: AiAssistantService, DiagnosticsCenter, ServerStats, ApiUsageStore, ResourceMonitor");
        JSONArray cards = root.getJSONArray("cards");
        JSONArray blocks = root.getJSONArray("blocks");
        ReliabilityStatus rel = DiagnosticsCenter.collectStatus(context);
        JSONObject relJson = rel.toJson();
        ServerStats stats = ServerStats.get();
        JSONObject usage = ApiUsageStore.get(context).summary(System.currentTimeMillis() - 24L * 60L * 60L * 1000L);
        ResourceSample sample = ResourceMonitor.sample(context);

        card(cards, "Health score", relJson.opt("healthScore"), safeText(relJson.optString("status", ""), 40));
        card(cards, "Requests", stats.getRequestCount(), stats.getErrorCount() + " errors");
        card(cards, "API 24h", usage.opt("totalRequests"), usage.opt("failedRequests") + " failed");
        card(cards, "Avg latency", stats.getAverageLatencyMillis() + " ms",
                "Max " + stats.getMaxLatencyMillis() + " ms");

        JSONObject req = relJson.optJSONObject("requests");
        JSONObject res = relJson.optJSONObject("resources");
        kvBlock(blocks, "Reliability snapshot", "DiagnosticsCenter measured values only",
                "Total requests", req == null ? "-" : req.opt("total"),
                "Client errors", req == null ? "-" : req.opt("clientErrors"),
                "Server errors", req == null ? "-" : req.opt("serverErrors"),
                "Blocked requests", req == null ? "-" : req.opt("blocked"),
                "Average latency (ms)", req == null ? "-" : req.opt("averageLatencyMillis"),
                "RAM usage", res == null ? "-" : fmtPct(res.optDouble("ramUsedPercent", -1)),
                "Storage usage", sample.storagePercent >= 0 ? fmtPct(sample.storagePercent) : "-",
                "Network RX bytes", res == null ? "-" : res.opt("networkRxBytes"),
                "Network TX bytes", res == null ? "-" : res.opt("networkTxBytes"));

        JSONArray statusRows = new JSONArray();
        JSONArray statusDist = safeArray(usage, "statusDistribution");
        for (int i = 0; i < statusDist.length(); i++) {
            JSONObject d = statusDist.optJSONObject(i);
            if (d == null) continue;
            statusRows.put(new JSONObject()
                    .put("status", d.opt("status"))
                    .put("requests", d.opt("count")));
        }
        tableBlock(blocks, "API status distribution (24h)", "Actual ApiUsageStore records",
                new String[] {"status", "requests"}, statusRows);

        textBlock(blocks, "Local insights", "Computed from stored records; no predictions without sufficient history",
                AiAssistantService.insights(context));
        textBlock(blocks, "Analytics report", "Actual stored API, webhook and project counts",
                AiAssistantService.analytics(context));
    }

    private static void sectionActivity(Context context, JSONObject root) throws Exception {
        root.put("subtitle", "Source: RemoteAuditStore, SecurityEventStore, AccessLogStore, ServerStats, AdminSessionStore");
        JSONArray cards = root.getJSONArray("cards");
        JSONArray blocks = root.getJSONArray("blocks");
        List<RemoteAuditEntry> audits = RemoteAuditStore.get(context).all(100);
        JSONArray events = SystemApi.securityEventsJson(context, 30);
        AccessLogStore.Query q = new AccessLogStore.Query();
        q.limit = 30;
        List<AccessLogEntry> access = AccessLogStore.get(context).read(q);
        JSONArray sessions = adminSessionsJson(context);

        card(cards, "Audit entries", audits.size(), "Remote & admin operations");
        card(cards, "Security events", events.length(), "Recent redacted events");
        card(cards, "Access log entries", access.size(), "Recent requests");
        card(cards, "Admin sessions", sessions.length(), "Active browser sessions");

        JSONArray auditRows = new JSONArray();
        for (int i = 0; i < Math.min(40, audits.size()); i++) {
            RemoteAuditEntry e = audits.get(i);
            JSONObject j = e.toJson();
            auditRows.put(new JSONObject()
                    .put("time", timeText(j.optLong("timestamp", 0)))
                    .put("event", safeText(j.optString("event", ""), 60))
                    .put("actor", safeText(j.optString("actor", ""), 50))
                    .put("subject", safeText(j.optString("subject", ""), 60))
                    .put("ip", DiagnosticRedactor.maskIp(j.optString("ip", "")))
                    .put("allowed", j.optBoolean("allowed") ? "Yes" : "No")
                    .put("details", safeText(j.optString("details", ""), 200)));
        }
        tableBlock(blocks, "Unified audit trail", "Remote management and admin actions (IP masked)",
                new String[] {"time", "event", "actor", "subject", "ip", "allowed", "details"}, auditRows);

        JSONArray accessRows = new JSONArray();
        for (int i = 0; i < Math.min(30, access.size()); i++) {
            AccessLogEntry e = access.get(i);
            JSONObject j = e.toJson();
            accessRows.put(new JSONObject()
                    .put("time", timeText(j.optLong("time", 0)))
                    .put("method", safeText(j.optString("method", ""), 12))
                    .put("path", safeText(j.optString("path", ""), 100))
                    .put("status", j.opt("status"))
                    .put("actor", safeText(j.optString("actor", ""), 50))
                    .put("ip", DiagnosticRedactor.maskIp(j.optString("ip", "")))
                    .put("blocked", j.optBoolean("blocked") ? "Yes" : "No"));
        }
        tableBlock(blocks, "Recent access log", "Sanitized paths and masked IPs",
                new String[] {"time", "method", "path", "status", "actor", "ip", "blocked"}, accessRows);

        tableBlock(blocks, "Admin browser sessions", "Hashed tokens and CSRF secrets are never shown",
                new String[] {"createdAt", "expiresAt", "lastSeenAt", "ip", "userAgent"}, sessions);

        JSONArray securityItems = new JSONArray();
        for (int i = 0; i < events.length(); i++) {
            JSONObject e = events.optJSONObject(i);
            if (e == null) continue;
            securityItems.put(activityItem(e.optLong("time", 0), e.optString("type", "security"),
                    e.optString("detail", ""), e.optString("severity", "")));
        }
        activityBlock(blocks, "Security event stream", "Redacted from SecurityEventStore",
                securityItems, "No security events recorded.");

        JSONArray actions = new JSONArray();
        actions.put(action("security-revoke-sessions", "Revoke other admin sessions", "POST",
                DataApi.BASE + "/admin/security/revoke-sessions", new JSONObject(),
                true, "Revoke other admin sessions?",
                "Other browser sessions signed in to the admin panel will be signed out immediately."));
        actionsBlock(blocks, actions);
    }

    private static void sectionGeneral(Context context, JSONObject root) throws Exception {
        root.put("subtitle", "Source: ContentStore, ServerService, MfaGate");
        JSONArray cards = root.getJSONArray("cards");
        JSONArray blocks = root.getJSONArray("blocks");
        boolean running = ServerService.isServerRunning();
        card(cards, "Server state", running ? "Running" : "Stopped",
                ServerService.isHttpsRunning() ? "HTTP and HTTPS" : "HTTP only");
        card(cards, "HTTP port", ServerService.PORT, "Local server port");
        card(cards, "API rate limit", ContentStore.getApiRateLimitPerMinute(context), "Requests per minute");
        card(cards, "Admin password", isPasswordConfigured(context) ? "Configured" : "Missing",
                MfaGate.isEnabled(context) ? "MFA enabled" : "MFA disabled");

        kvBlock(blocks, "Server configuration", "Stored in existing ContentStore preferences",
                "Admin username", safeText(ContentStore.getUsername(context), 80),
                "Start on boot", ContentStore.getStartOnBoot(context) ? "Enabled" : "Disabled",
                "Remote access", ContentStore.getAllowRemoteAccess(context) ? "Allowed" : "Blocked",
                "Query password endpoint", ContentStore.getAllowQueryPassword(context) ? "Enabled" : "Disabled",
                "Show hidden files", ContentStore.getShowHiddenFiles(context) ? "Enabled" : "Disabled",
                "Allowed origins", safeText(ContentStore.getAllowedOrigins(context), 240),
                "API rate limit", ContentStore.getApiRateLimitPerMinute(context) + " req/min",
                "Max upload", compactBytes(ContentStore.DEFAULT_MAX_UPLOAD_BYTES),
                "Data root", safeText(ContentStore.getDataRoot(context).getAbsolutePath(), 200),
                "Storage layout", String.valueOf(ContentStore.getStorageLayout(context)),
                "Full storage access", ContentStore.hasFullStorageAccess(context) ? "Granted" : "Not granted",
                "MFA gate", MfaGate.isEnabled(context) ? "Enabled" : "Disabled");

        kvBlock(blocks, "Runtime", "Live values from ServerService",
                "Uptime", fmtDurationShort(ServerService.getUptimeMillis()),
                "Active handlers", ServerService.getActiveHandlerCount(),
                "HTTPS", ServerService.isHttpsRunning() ? "Running" : "Stopped");

        JSONArray actions = new JSONArray();
        actions.put(action("server-start", "Start server", "POST",
                DataApi.BASE + "/system/start", new JSONObject(),
                true, "Start server?", "PhoneServer will start using the existing service lifecycle."));
        actions.put(action("server-stop", "Stop server", "POST",
                DataApi.BASE + "/system/stop", new JSONObject(),
                true, "Stop server?", "Active HTTP connections will be interrupted."));
        actions.put(action("server-restart", "Restart server", "POST",
                DataApi.BASE + "/system/restart", new JSONObject(),
                true, "Restart server?", "PhoneServer will restart using the existing service lifecycle."));
        actionsBlock(blocks, actions);
    }

    private static void sectionPermissions(Context context, JSONObject root) throws Exception {
        root.put("subtitle", "Source: AdminSessionStore, RemoteUserStore, RemotePermissions, RemoteAuditStore");
        JSONArray cards = root.getJSONArray("cards");
        JSONArray blocks = root.getJSONArray("blocks");
        List<RemoteUser> users = RemoteUserStore.get(context).all();
        JSONArray sessions = adminSessionsJson(context);

        card(cards, "Admin role", "admin", "Local device administrator");
        card(cards, "Defined permissions", RemotePermissions.ALL.size(), "Remote API permission catalog");
        card(cards, "Remote users", users.size(), "Stored in RemoteUserStore");
        card(cards, "Active admin sessions", sessions.length(), "Browser sessions");

        kvBlock(blocks, "Current administrator", "Admin API session identity",
                "Username", "admin",
                "Role", "admin",
                "Password", isPasswordConfigured(context) ? "Configured" : "Missing",
                "MFA", MfaGate.isEnabled(context) ? "Enabled" : "Disabled",
                "Session cookie", "HttpOnly; SameSite=Strict",
                "CSRF protection", "Enabled for all unsafe requests");

        JSONArray roleRows = new JSONArray();
        String[] roles = {RemoteRole.OWNER, RemoteRole.ADMINISTRATOR, RemoteRole.MANAGER,
                RemoteRole.VIEWER, RemoteRole.DEVICE};
        for (String role : roles) {
            java.util.Set<String> perms = RemotePermissions.forRole(role);
            roleRows.put(new JSONObject()
                    .put("role", role)
                    .put("count", perms.size())
                    .put("permissions", String.join(", ", perms)));
        }
        tableBlock(blocks, "Role permissions", "Effective permissions from RemotePermissions.forRole",
                new String[] {"role", "count", "permissions"}, roleRows);

        JSONArray userRows = new JSONArray();
        for (RemoteUser u : users) {
            userRows.put(new JSONObject()
                    .put("username", safeText(u.username, 80))
                    .put("displayName", safeText(u.displayName, 100))
                    .put("role", safeText(u.role, 40))
                    .put("status", safeText(u.status, 40))
                    .put("locked", u.lockedUntil > System.currentTimeMillis() ? "Yes" : "No")
                    .put("lastLoginAt", timeText(u.lastLoginAt)));
        }
        tableBlock(blocks, "Remote users", "Redacted projection (no password hashes or tokens)",
                new String[] {"username", "displayName", "role", "status", "locked", "lastLoginAt"}, userRows);

        tableBlock(blocks, "Active admin sessions", "Hashed tokens only; IP masked",
                new String[] {"createdAt", "expiresAt", "lastSeenAt", "ip", "userAgent"}, sessions);

        JSONArray auditItems = new JSONArray();
        for (RemoteAuditEntry e : RemoteAuditStore.get(context).all(25)) {
            auditItems.put(activityItem(e.timestamp, e.allowed ? "allowed" : "denied",
                    safeText(e.event, 80) + (e.subject == null || e.subject.isEmpty() ? "" : " · " + safeText(e.subject, 80)),
                    safeText(e.actor, 60) + " · " + DiagnosticRedactor.maskIp(e.ip)));
        }
        activityBlock(blocks, "Recent authorization events", "Redacted from RemoteAuditStore",
                auditItems, "No authorization events recorded.");
    }

    private static JSONArray adminSessionsJson(Context context) throws Exception {
        JSONArray array = new JSONArray();
        try {
            AdminSessionStore store = AdminSessionStore.get(context);
            for (AdminSession s : store.list()) {
                if (s.revoked || !s.isActive(System.currentTimeMillis(), AdminSessionStore.DEFAULT_IDLE_MS)) continue;
                array.put(new JSONObject()
                        .put("createdAt", timeText(s.createdAt))
                        .put("expiresAt", timeText(s.expiresAt))
                        .put("lastSeenAt", timeText(s.lastSeenAt))
                        .put("ip", DiagnosticRedactor.maskIp(s.ip))
                        .put("userAgent", safeText(s.userAgent, 100)));
            }
        } catch (Exception ignored) {
        }
        return array;
    }

    private static void textBlock(JSONArray blocks, String title, String subtitle, String text) throws Exception {
        JSONObject b = block("text", title, subtitle);
        b.put("text", safeText(text, 4000));
        blocks.put(b);
    }

    static String cookie(String header, String name) {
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
