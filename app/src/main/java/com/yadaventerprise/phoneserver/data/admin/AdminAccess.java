package com.yadaventerprise.phoneserver.data.admin;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.remote.RemoteAuditStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteSession;
import com.yadaventerprise.phoneserver.data.remote.RemoteSessionStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteUser;
import com.yadaventerprise.phoneserver.data.remote.RemoteUserStore;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import com.yadaventerprise.phoneserver.network.http.SimpleHttpServer;
import com.yadaventerprise.phoneserver.security.TokenUtil;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.json.JSONObject;

public final class AdminAccess {
    public static final String SESSION_COOKIE = "ps_admin_session";
    public static final String CSRF_COOKIE = "ps_admin_csrf";
    public static final String CSRF_HEADER = "x-csrf-token";

    private AdminAccess() {
    }

    public static Map<String, String> cookies(SimpleHttpServer.Request req) {
        Map<String, String> result = new LinkedHashMap<>();
        String header = req == null ? null : req.headers.get("cookie");
        if (header == null || header.trim().isEmpty()) return result;
        for (String part : header.split(";")) {
            int index = part.indexOf('=');
            if (index <= 0) continue;
            String key = part.substring(0, index).trim();
            String value = part.substring(index + 1).trim();
            if (value.length() >= 2 && value.charAt(0) == '"' && value.charAt(value.length() - 1) == '"') {
                value = value.substring(1, value.length() - 1);
            }
            result.put(key, value);
        }
        return result;
    }

    public static String cookie(SimpleHttpServer.Request req, String name) {
        return cookies(req).get(name);
    }

    public static String csrfToken(String sessionToken) {
        if (sessionToken == null || sessionToken.isEmpty()) return "";
        return TokenUtil.hash("admin-csrf:" + sessionToken);
    }

    public static boolean isCsrfValid(SimpleHttpServer.Request req) {
        String method = req == null ? "" : req.method;
        if (method == null || method.equals("GET") || method.equals("HEAD") || method.equals("OPTIONS")) {
            return true;
        }
        String cookie = cookie(req, CSRF_COOKIE);
        String header = req == null ? null : req.headers.get(CSRF_HEADER);
        return cookie != null && !cookie.isEmpty() && TokenUtil.constantTimeEquals(cookie, header);
    }

    public static RemoteSession sessionFromRequest(Context context, SimpleHttpServer.Request req) {
        if (context == null || req == null) return null;
        String token = cookie(req, SESSION_COOKIE);
        if (token == null || token.isEmpty()) return null;
        RemoteSession session = RemoteSessionStore.get(context).verify(token);
        if (session == null || !RemoteSession.SUBJECT_USER.equals(session.subjectType)) return null;
        if (!session.grantedPermissions.contains(com.yadaventerprise.phoneserver.data.remote.RemotePermissions.ADMIN_SESSION)) {
            return null;
        }
        RemoteUser user = RemoteUserStore.get(context).get(session.subjectId);
        if (user == null || !user.isActive()) return null;
        return session;
    }

    public static RemoteUser userForSession(Context context, RemoteSession session) {
        if (context == null || session == null) return null;
        RemoteUser user = RemoteUserStore.get(context).get(session.subjectId);
        return user == null || !user.isActive() ? null : user;
    }

    public static Set<String> permissionsFor(RemoteUser user) {
        Set<String> result = new LinkedHashSet<>();
        if (user == null) return result;
        result.addAll(AdminRole.permissionsForRole(user.role));
        result.addAll(user.grantedPermissions);
        result.removeAll(user.deniedPermissions);
        return result;
    }

    public static boolean hasPermission(RemoteUser user, String permission) {
        return permission != null && permissionsFor(user).contains(permission);
    }

    public static TokenPolicy policyFor(RemoteUser user) {
        TokenPolicy policy = new TokenPolicy();
        policy.role = TokenPolicy.ROLE_VIEWER;
        policy.permissions.addAll(permissionsFor(user));
        return policy;
    }

    public static void audit(Context context, SimpleHttpServer.Request req, String event,
                             String subject, String details, boolean allowed) {
        String actor = req == null ? "unknown" : req.actor;
        String ip = req == null ? "" : req.remoteIp;
        RemoteAuditStore.get(context).append(event, actor, subject, ip, details, allowed);
    }

    public static JSONObject sessionJson(RemoteSession session, RemoteUser user) {
        JSONObject json = new JSONObject();
        try {
            json.put("sessionId", session == null ? "" : session.id);
            json.put("expiresAt", session == null ? 0 : session.expiresAt);
            JSONObject userJson = new JSONObject();
            if (user != null) {
                userJson.put("id", user.id);
                userJson.put("username", user.username);
                userJson.put("displayName", user.displayName);
                userJson.put("role", AdminRole.normalize(user.role));
                userJson.put("roleLabel", AdminRole.displayName(user.role));
                org.json.JSONArray permissions = new org.json.JSONArray();
                for (String permission : permissionsFor(user)) permissions.put(permission);
                userJson.put("permissions", permissions);
            }
            json.put("user", userJson);
        } catch (org.json.JSONException ignored) {
        }
        return json;
    }

    public static String cookieHeader(Context context, SimpleHttpServer.Request req,
                                      String sessionToken, String csrfToken, int maxAgeSeconds) {
        String secure = req != null && req.secure ? "; Secure" : "";
        String session = SESSION_COOKIE + "=" + sessionToken + "; Path=/admin; Max-Age=" + maxAgeSeconds
                + "; HttpOnly; SameSite=Lax" + secure;
        String csrf = CSRF_COOKIE + "=" + csrfToken + "; Path=/admin; Max-Age=" + maxAgeSeconds
                + "; SameSite=Lax" + secure;
        return session + "\r\nSet-Cookie: " + csrf;
    }

    public static String expiredCookieHeader() {
        return SESSION_COOKIE + "=; Path=/admin; Max-Age=0; HttpOnly; SameSite=Lax\r\nSet-Cookie: "
                + CSRF_COOKIE + "=; Path=/admin; Max-Age=0; SameSite=Lax";
    }

    public static String roleLabel(String role) {
        return AdminRole.displayName(role.toLowerCase(Locale.US));
    }
}
