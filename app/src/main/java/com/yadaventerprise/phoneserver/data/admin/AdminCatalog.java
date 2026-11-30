package com.yadaventerprise.phoneserver.data.admin;

import com.yadaventerprise.phoneserver.data.remote.RemotePermissions;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

public final class AdminCatalog {
    public static final class Route {
        public final String path;
        public final String title;
        public final String section;
        public final String permission;
        public final String api;
        public final boolean implemented;
        public final String note;

        Route(String path, String title, String section, String permission, String api,
              boolean implemented, String note) {
            this.path = path;
            this.title = title;
            this.section = section;
            this.permission = permission;
            this.api = api;
            this.implemented = implemented;
            this.note = note;
        }

        public JSONObject toJson() {
            JSONObject json = new JSONObject();
            try {
                json.put("path", path);
                json.put("title", title);
                json.put("section", section);
                json.put("permission", permission);
                json.put("api", api);
                json.put("implemented", implemented);
                json.put("note", note);
            } catch (org.json.JSONException ignored) {
            }
            return json;
        }
    }

    private static final List<Route> ROUTES;
    private static final Map<String, Route> BY_PATH;

    static {
        List<Route> routes = new ArrayList<>();
        routes.add(new Route("/admin", "Dashboard", "Overview", TokenPolicy.DASHBOARD_READ,
                "/api/v1/admin/bootstrap", true, "Live device, storage, reliability and security summary."));
        routes.add(new Route("/admin/server", "Server", "Operations", TokenPolicy.SYSTEM_READ,
                "/api/v1/system/monitor", true, "Server control and live monitoring."));
        routes.add(new Route("/admin/files", "File Manager", "Operations", TokenPolicy.FILES_READ,
                "/api/v1/projects", true, "Project files and shared storage browsing."));
        routes.add(new Route("/admin/website", "Website", "Content", TokenPolicy.FILES_READ,
                "/api/v1/admin/website", true, "Manage the site served at / on this device."));
        routes.add(new Route("/admin/sharing", "Sharing", "Operations", TokenPolicy.SHARING_READ,
                "/api/v1/admin/sharing", true, "Share links, access logs and sharing settings."));
        routes.add(new Route("/admin/api", "API Explorer", "Developer", TokenPolicy.DEVELOPER_READ,
                "/api/v1", true, "Endpoint index and token policy management."));
        routes.add(new Route("/admin/developer", "Developer", "Developer", TokenPolicy.DEVELOPER_READ,
                "/api/v1/developer/extensions", true, "API usage, extensions and debug helpers."));
        routes.add(new Route("/admin/webhooks", "Webhooks", "Developer", TokenPolicy.WEBHOOKS_READ,
                "/api/v1/system/webhooks", true, "Webhook delivery configuration and test events."));
        routes.add(new Route("/admin/extensions", "Extensions", "Developer", TokenPolicy.DEVELOPER_READ,
                "/api/v1/developer/extensions", true, "Installed extensions and approval state."));
        routes.add(new Route("/admin/ads", "Ad Network", "Publishing", TokenPolicy.ADS_READ,
                "/api/v1/admin/ads", true, "Ad network status and campaign data."));
        routes.add(new Route("/admin/mail", "Mail", "Publishing", TokenPolicy.MAIL_READ,
                "/api/v1/mail/accounts", true, "SMTP/IMAP accounts, messages and send state."));
        routes.add(new Route("/admin/security", "Security Center", "Security", TokenPolicy.SYSTEM_READ,
                "/api/v1/admin/security", true, "Auth failures, blocks, alerts and remote settings."));
        routes.add(new Route("/admin/backups", "Backups", "Security", TokenPolicy.BACKUPS_READ,
                "/api/v1/admin/backups", true, "Backup inventory, verification and restore controls."));
        routes.add(new Route("/admin/ai", "AI Assistant", "Intelligence", TokenPolicy.AI_SETTINGS_READ,
                "/api/v1/ai/config", true, "AI provider configuration, conversations and action audit."));
        routes.add(new Route("/admin/automation", "Automation", "Operations", TokenPolicy.TASKS_READ,
                "/api/v1/system/tasks", true, "Scheduled tasks, automation settings and history."));
        routes.add(new Route("/admin/users", "Users & Roles", "Security", RemotePermissions.USERS_READ,
                "/api/v1/admin/users", true, "Admin users, roles, permissions and sessions."));
        routes.add(new Route("/admin/settings", "Settings", "System", RemotePermissions.SETTINGS_READ,
                "/api/v1/admin/settings", true, "Server, security, remote and access settings."));
        routes.add(new Route("/admin/activity", "Activity Log", "System", RemotePermissions.AUDIT_READ,
                "/api/v1/admin/audit", true, "Tamper-visible administrative activity history."));
        ROUTES = Collections.unmodifiableList(routes);
        Map<String, Route> byPath = new LinkedHashMap<>();
        for (Route route : routes) byPath.put(route.path, route);
        BY_PATH = Collections.unmodifiableMap(byPath);
    }

    private AdminCatalog() {
    }

    public static List<Route> all() {
        return ROUTES;
    }

    public static Route forPath(String path) {
        if (path == null) return null;
        String normalized = path.trim();
        if (normalized.isEmpty() || normalized.equals("/admin") || normalized.equals("/admin/")) {
            normalized = "/admin";
        } else {
            while (normalized.endsWith("/")) normalized = normalized.substring(0, normalized.length() - 1);
        }
        return BY_PATH.get(normalized);
    }

    public static JSONArray toJson() {
        JSONArray array = new JSONArray();
        for (Route route : ROUTES) array.put(route.toJson());
        return array;
    }
}
