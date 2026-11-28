package com.yadaventerprise.phoneserver.network.http;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.admin.AdminAccess;
import com.yadaventerprise.phoneserver.data.admin.AdminAudit;
import com.yadaventerprise.phoneserver.data.admin.AdminCatalog;
import com.yadaventerprise.phoneserver.data.admin.AdminRole;
import com.yadaventerprise.phoneserver.data.developer.ExtensionRecord;
import com.yadaventerprise.phoneserver.data.developer.ExtensionStore;
import com.yadaventerprise.phoneserver.data.database.Records;
import com.yadaventerprise.phoneserver.data.remote.RemoteAuditEntry;
import com.yadaventerprise.phoneserver.data.remote.RemoteAuditStore;
import com.yadaventerprise.phoneserver.data.remote.RemotePermissions;
import com.yadaventerprise.phoneserver.data.remote.RemoteRole;
import com.yadaventerprise.phoneserver.data.remote.RemoteSession;
import com.yadaventerprise.phoneserver.data.remote.RemoteSessionStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettings;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettingsStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteUser;
import com.yadaventerprise.phoneserver.data.remote.RemoteUserStore;
import com.yadaventerprise.phoneserver.data.security.IntrusionDetector;
import com.yadaventerprise.phoneserver.data.security.IpBlockStore;
import com.yadaventerprise.phoneserver.data.security.SecurityEvent;
import com.yadaventerprise.phoneserver.data.security.SecurityEventStore;
import com.yadaventerprise.phoneserver.data.security.SecuritySettings;
import com.yadaventerprise.phoneserver.data.security.SecuritySettingsStore;
import com.yadaventerprise.phoneserver.data.sharing.ShareAccessEvent;
import com.yadaventerprise.phoneserver.data.sharing.ShareAccessLogStore;
import com.yadaventerprise.phoneserver.data.sharing.ShareLink;
import com.yadaventerprise.phoneserver.data.sharing.ShareSettingsStore;
import com.yadaventerprise.phoneserver.data.sharing.ShareStore;
import com.yadaventerprise.phoneserver.data.sharing.ShareUrlBuilder;
import com.yadaventerprise.phoneserver.data.storage.BackupManager;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import com.yadaventerprise.phoneserver.data.system.DiagnosticsCenter;
import com.yadaventerprise.phoneserver.data.tokens.TokenStore;
import com.yadaventerprise.phoneserver.security.TokenUtil;
import com.yadaventerprise.phoneserver.service.ServerService;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class AdminApi {
    private static final Map<String, LoginAttempts> LOGIN_ATTEMPTS = new LinkedHashMap<>();

    private AdminApi() {
    }

    static boolean isPublicPath(List<String> parts, String method) {
        return parts.size() == 3 && "auth".equals(parts.get(1)) && "login".equals(parts.get(2))
                && "POST".equalsIgnoreCase(method == null ? "" : method);
    }

    static void handlePublic(Context context, SimpleHttpServer.Request req, OutputStream out,
                             List<String> parts) throws Exception {
        if (isPublicPath(parts, req.method)) {
            login(context, req, out);
            return;
        }
        DataApi.sendError(context, req, out, 401, "admin authentication required");
    }

    static void handle(Context context, SimpleHttpServer.Request req, OutputStream out,
                       DataApi.Auth auth, List<String> parts) throws Exception {
        String method = req.method == null ? "GET" : req.method.toUpperCase(Locale.US);
        String section = parts.size() > 1 ? parts.get(1) : "";
        switch (section) {
            case "session":
                DataApi.requireMethod(method, "GET");
                DataApi.sendJson(context, req, out, 200,
                        AdminAccess.sessionJson(auth.adminSession, auth.adminUser));
                return;
            case "auth":
                if (parts.size() == 3 && "logout".equals(parts.get(2))) {
                    DataApi.requireMethod(method, "POST");
                    logout(context, req, out, auth);
                    return;
                }
                throw DataException.notFound("endpoint");
            case "routes":
                DataApi.requireMethod(method, "GET");
                DataApi.sendJson(context, req, out, 200, routes(auth));
                return;
            case "overview":
                DataApi.requireMethod(method, "GET");
                DataApi.requirePermission(auth, com.yadaventerprise.phoneserver.data.security.TokenPolicy.DASHBOARD_READ);
                DataApi.sendJson(context, req, out, 200, overview(context));
                return;
            case "users":
                handleUsers(context, req, out, auth, method, parts);
                return;
            case "roles":
                DataApi.requireMethod(method, "GET");
                DataApi.requirePermission(auth, RemotePermissions.ROLES_READ);
                DataApi.sendJson(context, req, out, 200, roles());
                return;
            case "sessions":
                handleSessions(context, req, out, auth, method, parts);
                return;
            case "audit":
                DataApi.requireMethod(method, "GET");
                DataApi.requirePermission(auth, RemotePermissions.AUDIT_READ);
                DataApi.sendJson(context, req, out, 200, audit(context, req));
                return;
            case "settings":
                handleSettings(context, req, out, auth, method);
                return;
            case "sharing":
                handleSharing(context, req, out, auth, method, parts);
                return;
            case "security":
                handleSecurity(context, req, out, auth, method, parts);
                return;
            case "backups":
                DataApi.requireMethod(method, "GET");
                DataApi.requirePermission(auth, com.yadaventerprise.phoneserver.data.security.TokenPolicy.BACKUPS_READ);
                DataApi.sendJson(context, req, out, 200, backups(context));
                return;
            case "ads":
                DataApi.requireMethod(method, "GET");
                DataApi.requirePermission(auth, com.yadaventerprise.phoneserver.data.security.TokenPolicy.ADS_READ);
                DataApi.sendJson(context, req, out, 200, ads());
                return;
            case "mail":
                DataApi.requireMethod(method, "GET");
                DataApi.requirePermission(auth, com.yadaventerprise.phoneserver.data.security.TokenPolicy.MAIL_READ);
                DataApi.sendJson(context, req, out, 200, mail(context));
                return;
            case "extensions":
                DataApi.requireMethod(method, "GET");
                DataApi.requirePermission(auth, com.yadaventerprise.phoneserver.data.security.TokenPolicy.DEVELOPER_READ);
                DataApi.sendJson(context, req, out, 200, extensions(context));
                return;
            default:
                throw DataException.notFound("endpoint");
        }
    }

    private static void login(Context context, SimpleHttpServer.Request req, OutputStream out) throws Exception {
        JSONObject body = DataApi.readJson(req);
        String username = RemoteUser.normalizeUsername(body.optString("username", ""));
        String password = body.optString("password", "");
        String storedPassword = ContentStore.getPassword(context);
        if (storedPassword == null || storedPassword.isEmpty()) {
            DataApi.sendError(context, req, out, 403,
                    "set an access password in the Android app before using the admin console");
            return;
        }
        RemoteSettings settings = RemoteSettingsStore.get(context).get();
        LoginAttempts attempts = LOGIN_ATTEMPTS.get(req.remoteIp);
        if (attempts != null && attempts.locked(System.currentTimeMillis())) {
            recordLoginFailure(context, req, username, "too many attempts", false);
            DataApi.sendError(context, req, out, 403, "too many login attempts; try again later");
            return;
        }
        RemoteUserStore userStore = RemoteUserStore.get(context);
        RemoteUser user = userStore.findByUsername(username);
        if (user == null && (username.equals("admin") || username.equals("owner"))) {
            user = userStore.ensureOwner(context);
        }
        boolean passwordMatches = user != null && user.verifyPassword(password);
        boolean owner = user != null && (RemoteRole.OWNER.equals(user.role)
                || AdminRole.SUPER_ADMIN.equals(user.role));
        boolean accessPasswordMatches = owner && TokenUtil.constantTimeEquals(storedPassword, password);
        if (accessPasswordMatches && !passwordMatches) {
            user.passwordHash = com.yadaventerprise.phoneserver.data.sharing.SharePassword.hash(password);
            user.failedAttempts = 0;
            user.lockedUntil = 0;
            user = userStore.save(user);
            passwordMatches = true;
        }
        if (user == null || !user.isActive() || !passwordMatches) {
            if (attempts == null) {
                attempts = new LoginAttempts();
                LOGIN_ATTEMPTS.put(req.remoteIp, attempts);
            }
            attempts.failed++;
            if (attempts.firstFailureAt == 0) attempts.firstFailureAt = System.currentTimeMillis();
            if (user != null) {
                user.failedAttempts++;
                if (user.failedAttempts >= settings.maxFailedLoginAttempts) {
                    user.lockedUntil = System.currentTimeMillis() + settings.lockoutMinutes * 60_000L;
                    user.failedAttempts = 0;
                }
                userStore.save(user);
            }
            recordLoginFailure(context, req, username, "invalid credentials", false);
            if (attempts.locked(System.currentTimeMillis())) {
                DataApi.sendError(context, req, out, 403, "too many login attempts; try again later");
                return;
            }
            DataApi.sendError(context, req, out, 401, "invalid username or password");
            return;
        }
        LOGIN_ATTEMPTS.remove(req.remoteIp);
        user.failedAttempts = 0;
        user.lockedUntil = 0;
        user.lastLoginAt = System.currentTimeMillis();
        user = userStore.save(user);
        Set<String> granted = new LinkedHashSet<>(user.grantedPermissions);
        granted.add(RemotePermissions.ADMIN_SESSION);
        long ttl = settings.sessionTtlMinutes * 60_000L;
        RemoteSessionStore.Created created = RemoteSessionStore.get(context).create(
                RemoteSession.SUBJECT_USER, user.id, ttl, req.remoteIp, granted, user.deniedPermissions);
        if (created == null) {
            DataApi.sendError(context, req, out, 500, "could not create admin session");
            return;
        }
        SimpleHttpServer.noteActor("admin:" + user.username, user.id);
        RemoteAuditStore.get(context).append(AdminAudit.LOGIN, user.username, user.id, req.remoteIp,
                "admin console session created", true);
        JSONObject json = AdminAccess.sessionJson(created.session, user);
        json.put("csrfToken", AdminAccess.csrfToken(created.token));
        json.put("expiresAt", created.session.expiresAt);
        String headers = AdminAccess.cookieHeader(context, req, created.token,
                AdminAccess.csrfToken(created.token), (int) Math.min(Integer.MAX_VALUE, ttl / 1000L));
        DataApi.sendJsonWithHeaders(context, req, out, 200, json, headers);
    }

    private static void recordLoginFailure(Context context, SimpleHttpServer.Request req,
                                           String username, String detail, boolean allowed) {
        RemoteAuditStore.get(context).append(AdminAudit.LOGIN_FAILED, username, username,
                req.remoteIp, detail, allowed);
        IntrusionDetector.recordAuthFailure(context, req.remoteIp, req.method, req.path, detail);
    }

    private static void logout(Context context, SimpleHttpServer.Request req, OutputStream out,
                               DataApi.Auth auth) throws Exception {
        RemoteSession session = auth.adminSession;
        if (session == null) throw DataException.forbidden("admin session required");
        RemoteSessionStore.get(context).revoke(session.id);
        SimpleHttpServer.noteActor("admin:" + (auth.adminUser == null ? "" : auth.adminUser.username),
                auth.adminUser == null ? "" : auth.adminUser.id);
        AdminAccess.audit(context, req, AdminAudit.LOGOUT, auth.adminUser == null ? "" : auth.adminUser.id,
                "admin console session revoked", true);
        DataApi.sendJsonWithHeaders(context, req, out, 200, DataApi.ok(),
                AdminAccess.expiredCookieHeader());
    }

    private static JSONObject routes(DataApi.Auth auth) throws JSONException {
        JSONArray array = new JSONArray();
        for (AdminCatalog.Route route : AdminCatalog.all()) {
            if (AdminAccess.hasPermission(auth.adminUser, route.permission)) array.put(route.toJson());
        }
        JSONObject result = new JSONObject();
        result.put("routes", array);
        result.put("all", AdminCatalog.toJson());
        return result;
    }

    private static JSONObject overview(Context context) throws Exception {
        JSONObject json = new JSONObject();
        json.put("generatedAt", System.currentTimeMillis());
        json.put("serverRunning", ServerService.isServerRunning());
        json.put("httpsRunning", ServerService.isHttpsRunning());
        long uptime = ServerService.getUptimeMillis();
        json.put("uptimeMillis", uptime < 0 ? 0 : uptime);
        json.put("reliability", DiagnosticsCenter.collectStatus(context).toJson());
        ProjectStore.GlobalStats stats = ProjectStore.globalStats(context);
        JSONObject content = new JSONObject();
        content.put("projects", stats.projectCount);
        content.put("databases", stats.databaseCount);
        content.put("files", stats.fileCount);
        content.put("fileBytes", stats.fileBytes);
        content.put("databaseBytes", stats.databaseBytes);
        json.put("content", content);
        json.put("tokens", TokenStore.list(context).size());
        json.put("adminUsers", RemoteUserStore.get(context).all().size());
        json.put("activeSessions", activeSessions(context).size());
        json.put("sharedLinks", ShareStore.get(context).all().size());
        json.put("extensions", ExtensionStore.get(context).list().size());
        json.put("routeCount", AdminCatalog.all().size());
        try {
            json.put("backups", BackupManager.list(context, null).size());
        } catch (Exception ignored) {
            json.put("backups", 0);
        }
        SecurityEventStore.Query query = new SecurityEventStore.Query();
        query.limit = 200;
        json.put("securityEventsLastHour", SecurityEventStore.get(context).countSince(
                System.currentTimeMillis() - 60L * 60L * 1000L));
        json.put("recentSecurityEvents", securityEvents(context, query));
        return json;
    }

    private static void handleUsers(Context context, SimpleHttpServer.Request req, OutputStream out,
                                    DataApi.Auth auth, String method, List<String> parts) throws Exception {
        RemoteUserStore store = RemoteUserStore.get(context);
        if (parts.size() == 2) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, RemotePermissions.USERS_READ);
                JSONArray array = new JSONArray();
                for (RemoteUser user : store.all()) array.put(userJson(user));
                DataApi.sendJson(context, req, out, 200, DataApi.wrap("users", array));
                return;
            }
            DataApi.requireMethod(method, "POST");
            DataApi.requirePermission(auth, RemotePermissions.USERS_WRITE);
            JSONObject body = DataApi.readJson(req);
            String password = body.optString("password", "");
            if (password.length() < 10) throw new DataException("password must be at least 10 characters", 400);
            String role = RemoteRole.normalize(body.optString("role", RemoteRole.VIEWER));
            requireRoleManagement(auth, role);
            RemoteUser draft = new RemoteUser();
            draft.username = body.optString("username", "");
            draft.displayName = body.optString("displayName", "");
            draft.role = role;
            applyPermissions(body.optJSONArray("grantedPermissions"), draft.grantedPermissions);
            applyPermissions(body.optJSONArray("deniedPermissions"), draft.deniedPermissions);
            RemoteUser created = store.create(draft, password);
            if (created == null) throw new DataException("could not create user; username may be invalid or in use", 400);
            AdminAccess.audit(context, req, AdminAudit.USER_CREATED, created.id, created.username, true);
            DataApi.sendJson(context, req, out, 201, userJson(created));
            return;
        }
        String id = DataApi.decode(parts.get(2));
        RemoteUser user = store.get(id);
        if (user == null) throw DataException.notFound("user");
        if (parts.size() == 4 && "sessions".equals(parts.get(3))) {
            DataApi.requireMethod(method, "DELETE");
            DataApi.requirePermission(auth, RemotePermissions.USERS_WRITE);
            RemoteSessionStore.get(context).revokeSubject(RemoteSession.SUBJECT_USER, id);
            AdminAccess.audit(context, req, AdminAudit.SESSION_REVOKED, id, "all user sessions revoked", true);
            DataApi.sendJson(context, req, out, 200, DataApi.ok());
            return;
        }
        if (parts.size() != 3) throw DataException.notFound("endpoint");
        if (method.equals("GET")) {
            DataApi.requirePermission(auth, RemotePermissions.USERS_READ);
            DataApi.sendJson(context, req, out, 200, userJson(user));
            return;
        }
        if (method.equals("PATCH") || method.equals("PUT")) {
            DataApi.requirePermission(auth, RemotePermissions.USERS_WRITE);
            JSONObject body = DataApi.readJson(req);
            if (body.has("username")) user.username = RemoteUser.normalizeUsername(body.optString("username", user.username));
            if (body.has("displayName")) user.displayName = body.optString("displayName", user.displayName);
            if (body.has("role")) {
                String role = RemoteRole.normalize(body.optString("role", user.role));
                requireRoleManagement(auth, role);
                user.role = role;
            }
            if (body.has("status")) {
                String status = body.optString("status", user.status);
                user.status = RemoteUser.STATUS_ACTIVE.equals(status) || RemoteUser.STATUS_SUSPENDED.equals(status)
                        || RemoteUser.STATUS_REVOKED.equals(status) ? status : user.status;
            }
            if (body.has("grantedPermissions")) {
                user.grantedPermissions.clear();
                applyPermissions(body.optJSONArray("grantedPermissions"), user.grantedPermissions);
            }
            if (body.has("deniedPermissions")) {
                user.deniedPermissions.clear();
                applyPermissions(body.optJSONArray("deniedPermissions"), user.deniedPermissions);
            }
            if (body.has("password")) {
                String password = body.optString("password", "");
                if (password.length() < 10) throw new DataException("password must be at least 10 characters", 400);
                user.passwordHash = com.yadaventerprise.phoneserver.data.sharing.SharePassword.hash(password);
            }
            RemoteUser updated = store.save(user);
            AdminAccess.audit(context, req, AdminAudit.USER_UPDATED, id, updated.username, true);
            DataApi.sendJson(context, req, out, 200, userJson(updated));
            return;
        }
        DataApi.requireMethod(method, "DELETE");
        DataApi.requirePermission(auth, RemotePermissions.USERS_WRITE);
        if (RemoteRole.OWNER.equals(user.role) || AdminRole.SUPER_ADMIN.equals(user.role)) {
            throw DataException.forbidden("the super administrator cannot be deleted");
        }
        store.delete(id);
        RemoteSessionStore.get(context).revokeSubject(RemoteSession.SUBJECT_USER, id);
        AdminAccess.audit(context, req, AdminAudit.USER_DELETED, id, user.username, true);
        DataApi.sendJson(context, req, out, 200, DataApi.ok());
    }

    private static void handleSessions(Context context, SimpleHttpServer.Request req, OutputStream out,
                                       DataApi.Auth auth, String method, List<String> parts) throws Exception {
        DataApi.requirePermission(auth, RemotePermissions.USERS_READ);
        RemoteSessionStore store = RemoteSessionStore.get(context);
        if (parts.size() == 2) {
            DataApi.requireMethod(method, "GET");
            JSONArray array = new JSONArray();
            for (RemoteSession session : store.all()) array.put(sessionJson(session));
            DataApi.sendJson(context, req, out, 200, DataApi.wrap("sessions", array));
            return;
        }
        if (parts.size() == 4 && "revoke".equals(parts.get(3))) {
            DataApi.requireMethod(method, "POST");
            DataApi.requirePermission(auth, RemotePermissions.USERS_WRITE);
            String id = DataApi.decode(parts.get(2));
            store.revoke(id);
            AdminAccess.audit(context, req, AdminAudit.SESSION_REVOKED, id, "session revoked", true);
            DataApi.sendJson(context, req, out, 200, DataApi.ok());
            return;
        }
        throw DataException.notFound("endpoint");
    }

    private static void handleSettings(Context context, SimpleHttpServer.Request req, OutputStream out,
                                       DataApi.Auth auth, String method) throws Exception {
        if (method.equals("GET")) {
            DataApi.requirePermission(auth, RemotePermissions.SETTINGS_READ);
            DataApi.sendJson(context, req, out, 200, settingsJson(context));
            return;
        }
        DataApi.requireMethod(method, "PATCH");
        DataApi.requirePermission(auth, RemotePermissions.SETTINGS_WRITE);
        JSONObject body = DataApi.readJson(req);
        if (body.has("username")) ContentStore.setUsername(context, body.optString("username", ""));
        if (body.has("startOnBoot")) ContentStore.setStartOnBoot(context, body.optBoolean("startOnBoot"));
        if (body.has("allowRemoteAccess")) ContentStore.setAllowRemoteAccess(context, body.optBoolean("allowRemoteAccess"));
        if (body.has("showHiddenFiles")) ContentStore.setShowHiddenFiles(context, body.optBoolean("showHiddenFiles"));
        if (body.has("allowedOrigins")) ContentStore.setAllowedOrigins(context, body.optString("allowedOrigins", ""));
        if (body.has("apiRateLimitPerMinute")) {
            ContentStore.setApiRateLimitPerMinute(context, body.optInt("apiRateLimitPerMinute", 60));
        }
        if (body.has("accessPassword")) {
            String password = body.optString("accessPassword", "");
            if (!password.isEmpty()) ContentStore.setPassword(context, password);
        }
        JSONObject remote = body.optJSONObject("remoteSettings");
        if (remote != null) {
            RemoteSettings settings = RemoteSettingsStore.get(context).get();
            settings.apply(remote);
            RemoteSettingsStore.get(context).save(settings);
        }
        JSONObject security = body.optJSONObject("securitySettings");
        if (security != null) {
            SecuritySettings settings = SecuritySettingsStore.get(context).get().copy();
            if (security.has("autoBlockEnabled")) settings.autoBlockEnabled = security.optBoolean("autoBlockEnabled");
            if (security.has("accessLogEnabled")) settings.accessLogEnabled = security.optBoolean("accessLogEnabled");
            if (security.has("failedLoginThreshold")) settings.failedLoginThreshold = bounded(security, "failedLoginThreshold", 2, 50);
            if (security.has("failedLoginWindowMinutes")) settings.failedLoginWindowMinutes = bounded(security, "failedLoginWindowMinutes", 1, 1440);
            if (security.has("blockDurationMinutes")) settings.blockDurationMinutes = bounded(security, "blockDurationMinutes", 1, 10080);
            if (security.has("suspiciousPathThreshold")) settings.suspiciousPathThreshold = bounded(security, "suspiciousPathThreshold", 1, 50);
            if (security.has("authFailureAlerts")) settings.authFailureAlerts = security.optBoolean("authFailureAlerts");
            if (security.has("suspiciousActivityAlerts")) settings.suspiciousActivityAlerts = security.optBoolean("suspiciousActivityAlerts");
            if (security.has("alertMinimumSeverity")) {
                String value = security.optString("alertMinimumSeverity", "medium").toLowerCase(Locale.US);
                settings.alertMinimumSeverity = value.equals("low") || value.equals("high") ? value : "medium";
            }
            if (security.has("maxAlertsPerHour")) settings.maxAlertsPerHour = bounded(security, "maxAlertsPerHour", 1, 500);
            SecuritySettingsStore.get(context).save(settings);
        }
        AdminAccess.audit(context, req, AdminAudit.SETTINGS_CHANGED, "", "settings updated", true);
        DataApi.sendJson(context, req, out, 200, settingsJson(context));
    }

    private static JSONObject settingsJson(Context context) throws JSONException {
        JSONObject json = new JSONObject();
        json.put("username", ContentStore.getUsername(context));
        json.put("startOnBoot", ContentStore.getStartOnBoot(context));
        json.put("allowRemoteAccess", ContentStore.getAllowRemoteAccess(context));
        json.put("showHiddenFiles", ContentStore.getShowHiddenFiles(context));
        json.put("allowedOrigins", ContentStore.getAllowedOrigins(context));
        json.put("apiRateLimitPerMinute", ContentStore.getApiRateLimitPerMinute(context));
        json.put("remoteSettings", RemoteSettingsStore.get(context).get().toJson());
        json.put("securitySettings", SecuritySettingsStore.get(context).get().toJson());
        return json;
    }

    private static void handleSharing(Context context, SimpleHttpServer.Request req, OutputStream out,
                                      DataApi.Auth auth, String method, List<String> parts) throws Exception {
        ShareStore store = ShareStore.get(context);
        if (parts.size() == 2) {
            if (method.equals("GET")) {
                DataApi.requirePermission(auth, com.yadaventerprise.phoneserver.data.security.TokenPolicy.SHARING_READ);
                DataApi.sendJson(context, req, out, 200, sharing(context));
                return;
            }
            DataApi.requireMethod(method, "POST");
            DataApi.requirePermission(auth, com.yadaventerprise.phoneserver.data.security.TokenPolicy.SHARING_WRITE);
            JSONObject body = DataApi.readJson(req);
            ShareLink draft = new ShareLink();
            draft.name = body.optString("name", "");
            draft.rootPath = body.optString("rootPath", "");
            draft.type = ShareLink.TYPE_FOLDER.equals(body.optString("type")) ? ShareLink.TYPE_FOLDER : ShareLink.TYPE_FILE;
            draft.permission = ShareLink.PERMISSION_VIEW.equals(body.optString("permission"))
                    ? ShareLink.PERMISSION_VIEW : ShareLink.PERMISSION_DOWNLOAD;
            draft.expiresAt = Math.max(0, body.optLong("expiresAt", 0));
            draft.maxDownloads = Math.max(0, body.optInt("maxDownloads", 0));
            ShareStore.Created created = store.create(draft, body.optString("password", ""));
            if (created == null) throw new DataException("could not create share link", 400);
            ShareUrlBuilder.Result url = ShareUrlBuilder.build(context, created.token);
            JSONObject result = shareJson(created.link);
            result.put("url", url.url);
            result.put("warning", url.warning);
            AdminAccess.audit(context, req, AdminAudit.SHARING_CHANGED, created.link.id, "share link created", true);
            DataApi.sendJson(context, req, out, 201, result);
            return;
        }
        String id = DataApi.decode(parts.get(2));
        ShareLink link = store.get(id);
        if (link == null) throw DataException.notFound("share link");
        if (parts.size() == 4 && "rotate".equals(parts.get(3))) {
            DataApi.requireMethod(method, "POST");
            DataApi.requirePermission(auth, com.yadaventerprise.phoneserver.data.security.TokenPolicy.SHARING_WRITE);
            ShareStore.Created rotated = store.rotateToken(id);
            JSONObject result = shareJson(rotated.link);
            ShareUrlBuilder.Result url = ShareUrlBuilder.build(context, rotated.token);
            result.put("url", url.url);
            result.put("warning", url.warning);
            AdminAccess.audit(context, req, AdminAudit.SHARING_CHANGED, id, "share token rotated", true);
            DataApi.sendJson(context, req, out, 200, result);
            return;
        }
        if (parts.size() != 3) throw DataException.notFound("endpoint");
        if (method.equals("GET")) {
            DataApi.requirePermission(auth, com.yadaventerprise.phoneserver.data.security.TokenPolicy.SHARING_READ);
            DataApi.sendJson(context, req, out, 200, shareJson(link));
            return;
        }
        if (method.equals("PATCH") || method.equals("PUT")) {
            DataApi.requirePermission(auth, com.yadaventerprise.phoneserver.data.security.TokenPolicy.SHARING_WRITE);
            JSONObject body = DataApi.readJson(req);
            ShareLink changes = link.copy();
            if (body.has("name")) changes.name = body.optString("name", changes.name);
            if (body.has("rootPath")) changes.rootPath = body.optString("rootPath", changes.rootPath);
            if (body.has("type")) changes.type = ShareLink.TYPE_FOLDER.equals(body.optString("type"))
                    ? ShareLink.TYPE_FOLDER : ShareLink.TYPE_FILE;
            if (body.has("permission")) changes.permission = ShareLink.PERMISSION_VIEW.equals(body.optString("permission"))
                    ? ShareLink.PERMISSION_VIEW : ShareLink.PERMISSION_DOWNLOAD;
            if (body.has("expiresAt")) changes.expiresAt = Math.max(0, body.optLong("expiresAt", 0));
            if (body.has("maxDownloads")) changes.maxDownloads = Math.max(0, body.optInt("maxDownloads", 0));
            if (body.has("revoked")) changes.revoked = body.optBoolean("revoked", changes.revoked);
            String password = body.has("password") ? body.optString("password", "") : null;
            boolean clearPassword = body.optBoolean("clearPassword", false);
            ShareLink updated = store.update(id, changes, password, clearPassword);
            AdminAccess.audit(context, req, AdminAudit.SHARING_CHANGED, id, "share link updated", true);
            DataApi.sendJson(context, req, out, 200, shareJson(updated));
            return;
        }
        DataApi.requireMethod(method, "DELETE");
        DataApi.requirePermission(auth, com.yadaventerprise.phoneserver.data.security.TokenPolicy.SHARING_WRITE);
        store.delete(id);
        AdminAccess.audit(context, req, AdminAudit.SHARING_CHANGED, id, "share link deleted", true);
        DataApi.sendJson(context, req, out, 200, DataApi.ok());
    }

    private static JSONObject sharing(Context context) throws Exception {
        JSONObject json = new JSONObject();
        JSONArray links = new JSONArray();
        for (ShareLink link : ShareStore.get(context).all()) links.put(shareJson(link));
        json.put("links", links);
        JSONArray access = new JSONArray();
        ShareAccessLogStore.Query query = new ShareAccessLogStore.Query();
        query.limit = 200;
        for (ShareAccessEvent event : ShareAccessLogStore.get(context).read(query)) access.put(event.toJson());
        json.put("access", access);
        json.put("settings", ShareSettingsStore.get(context).get().toJson());
        return json;
    }

    private static JSONObject shareJson(ShareLink link) throws JSONException {
        JSONObject json = new JSONObject();
        json.put("id", link.id);
        json.put("name", link.name);
        json.put("rootPath", link.rootPath);
        json.put("type", link.type);
        json.put("permission", link.permission);
        json.put("createdAt", link.createdAt);
        json.put("updatedAt", link.updatedAt);
        json.put("expiresAt", link.expiresAt);
        json.put("maxDownloads", link.maxDownloads);
        json.put("downloadCount", link.downloadCount);
        json.put("revoked", link.revoked);
        json.put("passwordProtected", link.isPasswordProtected());
        json.put("status", link.status(System.currentTimeMillis()));
        json.put("lastAccessAt", link.lastAccessAt);
        return json;
    }

    private static void handleSecurity(Context context, SimpleHttpServer.Request req, OutputStream out,
                                       DataApi.Auth auth, String method, List<String> parts) throws Exception {
        if (parts.size() == 2) {
            DataApi.requireMethod(method, "GET");
            DataApi.requirePermission(auth, com.yadaventerprise.phoneserver.data.security.TokenPolicy.SYSTEM_READ);
            DataApi.sendJson(context, req, out, 200, security(context));
            return;
        }
        if (parts.size() == 4 && "unblock".equals(parts.get(3))) {
            DataApi.requireMethod(method, "POST");
            DataApi.requireSystemWrite(auth);
            String ip = DataApi.decode(parts.get(2));
            IpBlockStore.get(context).unblock(ip);
            AdminAccess.audit(context, req, AdminAudit.SETTINGS_CHANGED, ip, "IP unblocked", true);
            DataApi.sendJson(context, req, out, 200, DataApi.ok());
            return;
        }
        throw DataException.notFound("endpoint");
    }

    private static JSONObject security(Context context) throws Exception {
        JSONObject json = new JSONObject();
        SecurityEventStore.Query query = new SecurityEventStore.Query();
        query.limit = 200;
        json.put("events", securityEvents(context, query));
        JSONArray blocks = new JSONArray();
        for (IpBlockStore.Block block : IpBlockStore.get(context).list()) {
            JSONObject item = new JSONObject();
            item.put("ip", block.ip);
            item.put("reason", block.reason);
            item.put("createdAt", block.createdAt);
            item.put("expiresAt", block.expiresAt);
            item.put("blockedBy", block.blockedBy);
            blocks.put(item);
        }
        json.put("blocks", blocks);
        json.put("settings", SecuritySettingsStore.get(context).get().toJson());
        json.put("remoteSettings", RemoteSettingsStore.get(context).get().toJson());
        return json;
    }

    private static JSONArray securityEvents(Context context, SecurityEventStore.Query query) throws JSONException {
        JSONArray array = new JSONArray();
        for (SecurityEvent event : SecurityEventStore.get(context).read(query)) array.put(event.toJson());
        return array;
    }

    private static JSONObject backups(Context context) throws Exception {
        JSONObject json = new JSONObject();
        JSONArray array = new JSONArray();
        for (Records.BackupRecord backup : BackupManager.list(context, null)) array.put(backupJson(backup));
        json.put("backups", array);
        json.put("maintenance", com.yadaventerprise.phoneserver.data.system.SystemMaintenance.inspect(context).toJson());
        return json;
    }

    private static JSONObject backupJson(Records.BackupRecord backup) throws JSONException {
        JSONObject json = new JSONObject();
        json.put("id", backup.id);
        json.put("projectId", backup.projectId);
        json.put("fileName", backup.fileName);
        json.put("sizeBytes", backup.sizeBytes);
        json.put("includesFiles", backup.includesFiles);
        json.put("valid", backup.valid);
        json.put("encrypted", backup.encrypted);
        json.put("backupType", backup.backupType == null ? "full" : backup.backupType);
        json.put("checksum", backup.checksum == null ? "" : backup.checksum);
        json.put("note", backup.note == null ? "" : backup.note);
        json.put("createdAt", backup.createdAt);
        return json;
    }

    private static JSONObject ads() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("available", false);
        json.put("endpoint", "http://<phone-ip>:8090");
        json.put("note", "The ad network service runs on its own port and uses its own account store.");
        return json;
    }

    private static JSONObject mail(Context context) throws Exception {
        JSONObject json = new JSONObject();
        JSONArray accounts = new JSONArray();
        com.yadaventerprise.phoneserver.mail.MailStore store =
                new com.yadaventerprise.phoneserver.mail.MailStore(context);
        for (com.yadaventerprise.phoneserver.mail.MailAccount account : store.listAccounts()) {
            accounts.put(account.toPublicJson());
        }
        json.put("accounts", accounts);
        return json;
    }

    private static JSONObject extensions(Context context) throws Exception {
        JSONObject json = new JSONObject();
        JSONArray array = new JSONArray();
        for (ExtensionRecord extension : ExtensionStore.get(context).list()) array.put(extension.toJson());
        json.put("extensions", array);
        json.put("activity", new JSONArray(ExtensionStore.get(context).activity(100)));
        return json;
    }

    private static JSONObject audit(Context context, SimpleHttpServer.Request req) throws JSONException {
        int limit = 200;
        String raw = req.query.get("limit");
        if (raw != null) {
            try {
                limit = Integer.parseInt(raw);
            } catch (NumberFormatException ignored) {
            }
        }
        limit = Math.max(1, Math.min(limit, 2000));
        JSONArray array = new JSONArray();
        for (RemoteAuditEntry entry : RemoteAuditStore.get(context).all(limit)) {
            array.put(entry.toJson());
        }
        JSONObject json = new JSONObject();
        json.put("entries", array);
        return json;
    }

    private static JSONObject roles() throws JSONException {
        JSONArray array = new JSONArray();
        String[] roles = new String[]{
                AdminRole.SUPER_ADMIN, AdminRole.ADMINISTRATOR, AdminRole.DEVELOPER,
                AdminRole.SECURITY_MANAGER, AdminRole.PUBLISHER_MANAGER, AdminRole.VIEWER};
        for (String role : roles) {
            JSONObject item = new JSONObject();
            item.put("role", role);
            item.put("label", AdminRole.displayName(role));
            item.put("permissions", new JSONArray(AdminRole.permissionsForRole(role)));
            array.put(item);
        }
        JSONObject json = new JSONObject();
        json.put("roles", array);
        return json;
    }

    private static JSONObject userJson(RemoteUser user) throws JSONException {
        JSONObject json = new JSONObject();
        json.put("id", user.id);
        json.put("username", user.username);
        json.put("displayName", user.displayName);
        json.put("role", AdminRole.normalize(user.role));
        json.put("roleLabel", AdminRole.displayName(user.role));
        json.put("status", user.status);
        json.put("createdAt", user.createdAt);
        json.put("updatedAt", user.updatedAt);
        json.put("lastLoginAt", user.lastLoginAt);
        json.put("isActive", user.isActive());
        json.put("permissions", new JSONArray(AdminAccess.permissionsFor(user)));
        json.put("grantedPermissions", new JSONArray(user.grantedPermissions));
        json.put("deniedPermissions", new JSONArray(user.deniedPermissions));
        return json;
    }

    private static JSONObject sessionJson(RemoteSession session) throws JSONException {
        JSONObject json = new JSONObject();
        json.put("id", session.id);
        json.put("subjectType", session.subjectType);
        json.put("subjectId", session.subjectId);
        json.put("createdAt", session.createdAt);
        json.put("expiresAt", session.expiresAt);
        json.put("lastSeenAt", session.lastSeenAt);
        json.put("ip", session.ip);
        json.put("active", session.isActive());
        json.put("revoked", session.revoked);
        return json;
    }

    private static List<RemoteSession> activeSessions(Context context) {
        List<RemoteSession> result = new ArrayList<>();
        for (RemoteSession session : RemoteSessionStore.get(context).all()) {
            if (session.isActive()) result.add(session);
        }
        return result;
    }

    private static void applyPermissions(JSONArray array, Set<String> target) {
        if (array == null) return;
        target.clear();
        for (int i = 0; i < array.length(); i++) {
            String permission = array.optString(i, "");
            if (RemotePermissions.isValid(permission)) target.add(permission);
        }
    }

    private static void requireRoleManagement(DataApi.Auth auth, String role) throws DataException {
        if (!AdminRole.SUPER_ADMIN.equals(role) && !RemoteRole.OWNER.equals(role)) return;
        RemoteUser user = auth.adminUser;
        if (auth.admin || (user != null && (AdminRole.SUPER_ADMIN.equals(user.role)
                || RemoteRole.OWNER.equals(user.role)))) return;
        throw DataException.forbidden("only a super admin can manage super admin accounts");
    }

    private static int bounded(JSONObject json, String key, int min, int max) {
        return Math.max(min, Math.min(max, json.optInt(key, min)));
    }

    private static final class LoginAttempts {
        int failed;
        long firstFailureAt;

        boolean locked(long now) {
            return failed >= 5 && firstFailureAt > 0 && now - firstFailureAt < 15L * 60L * 1000L;
        }
    }
}
