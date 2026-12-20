package com.yadaventerprise.phoneserver.network.http;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.remote.RemoteAuditEntry;
import com.yadaventerprise.phoneserver.data.remote.RemoteAuditStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteRole;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettings;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettingsStore;
import com.yadaventerprise.phoneserver.data.security.IpBlockStore;
import com.yadaventerprise.phoneserver.data.security.SecurityEvent;
import com.yadaventerprise.phoneserver.data.security.SecurityEventStore;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.storage.ContentStoreBridge;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.security.SqlGuard;
import java.net.URLDecoder;

/**
 * One decision path for the cross-cutting controls that every HTTP surface
 * must satisfy before its own authentication and authorization run.
 *
 * <p>This does not replace the existing credential, token, session, permission
 * or share checks — those stay in their current owners. It adds a single
 * pre-flight gate for exposure controls (IP block, remote-access switches,
 * transport, path safety) and records every denial in the existing security
 * event and remote audit stores. Handler-level authorization still runs, so
 * the pipeline is defence in depth rather than a weaker replacement.
 *
 * <p>No method here persists credential material. Reasons are fixed strings
 * and paths are sanitised before they are recorded.
 */
public final class ZeroTrustPipeline {

    public enum Surface {
        PUBLIC, API_V1, REMOTE_API, LEGACY_API, FILES, UPLOAD, WEBDAV, SHARE, PAIRING, PROXY
    }

    /** Stable reason codes, safe to use in tests and audit entries. */
    public static final String CODE_IP_BLOCKED = "ip_blocked";
    public static final String CODE_PATH_REJECTED = "path_rejected";
    public static final String CODE_REMOTE_ACCESS_DISABLED = "remote_access_disabled";
    public static final String CODE_REMOTE_DISABLED = "remote_disabled";
    public static final String CODE_HTTPS_REQUIRED = "https_required";
    public static final String CODE_PAIRING_DISABLED = "pairing_disabled";

    public static final class Decision {
        public final boolean allowed;
        public final int status;
        public final String code;
        public final String reason;
        public final Surface surface;

        private Decision(boolean allowed, int status, String code, String reason, Surface surface) {
            this.allowed = allowed;
            this.status = status;
            this.code = code;
            this.reason = reason;
            this.surface = surface;
        }

        static Decision allow(Surface surface) {
            return new Decision(true, 200, "allowed", "allowed", surface);
        }

        static Decision deny(Surface surface, int status, String code, String reason) {
            return new Decision(false, status, code, reason, surface);
        }
    }

    private ZeroTrustPipeline() {
    }

    /** Maps a real request path to the surface whose controls apply. */
    public static Surface classify(String path, String method) {
        String value = path == null ? "" : path;
        if (value.startsWith("/api/v1/remote/")) return Surface.REMOTE_API;
        if (value.startsWith("/api/v1")) return Surface.API_V1;
        if ("/api/pair".equals(value)) return Surface.PAIRING;
        if (value.startsWith("/dav/") || "/dav".equals(value)) return Surface.WEBDAV;
        if (value.startsWith("/s/")) return Surface.SHARE;
        if (value.startsWith("/api/upload")) return Surface.UPLOAD;
        if (value.equals("/api/browse") || value.equals("/api/mkdir")
                || value.equals("/api/delete") || value.equals("/api/rename")
                || value.startsWith("/api/versions") || value.equals("/files")
                || value.startsWith("/files/")) return Surface.FILES;
        if (value.startsWith("/api/")) return Surface.LEGACY_API;
        return Surface.PUBLIC;
    }

    /**
     * Applies exposure controls shared by all surfaces. Returns an allow or a
     * denial with a stable code; no credential verification happens here.
     */
    public static Decision preflight(Context context, SimpleHttpServer.Request req) {
        if (context == null || req == null) return Decision.allow(Surface.PUBLIC);
        String path = req.path == null ? "" : req.path;
        Surface surface = classify(path, req.method);
        if (surface == Surface.PUBLIC) return Decision.allow(surface);

        String ip = req.remoteIp == null ? "" : req.remoteIp;
        if (IpBlockStore.get(context).isBlocked(ip)) {
            return Decision.deny(surface, 403, CODE_IP_BLOCKED, "this IP address is blocked");
        }

        String target = req.rawTarget == null || req.rawTarget.isEmpty() ? path : req.rawTarget;
        if (hasTraversal(target)) {
            return Decision.deny(surface, 403, CODE_PATH_REJECTED, "request path is not allowed");
        }

        RemoteSettings settings = RemoteSettingsStore.get(context).get();
        switch (surface) {
            case FILES:
            case UPLOAD:
            case LEGACY_API:
                // The legacy file-management master switch covers file/custom
                // API surfaces. /api/stats was historically gated by auth but
                // not by the remote-file-access switch, so preserve that scope.
                if (!"/api/stats".equals(path)
                        && !ContentStore.getAllowRemoteAccess(context)) {
                    return Decision.deny(surface, 403, CODE_REMOTE_ACCESS_DISABLED,
                            "remote file access is disabled on this device");
                }
                break;
            case WEBDAV:
                if (!ContentStore.getAllowRemoteAccess(context)) {
                    return Decision.deny(surface, 403, CODE_REMOTE_ACCESS_DISABLED,
                            "remote file access is disabled on this device");
                }
                // WebDAV is both a file surface and a remote surface: fall
                // through to the remote enabled/transport checks below.
            case REMOTE_API:
                if (!settings.enabled) {
                    return Decision.deny(surface, 403, CODE_REMOTE_DISABLED,
                            "remote access is disabled on this device");
                }
                if (settings.requireHttps && !req.secure && !isLoopback(ip)) {
                    return Decision.deny(surface, 403, CODE_HTTPS_REQUIRED,
                            "HTTPS is required for remote access");
                }
                break;
            case PAIRING:
                if (!settings.allowPairing) {
                    return Decision.deny(surface, 403, CODE_PAIRING_DISABLED,
                            "device pairing is disabled on this device");
                }
                break;
            default:
                break;
        }
        return Decision.allow(surface);
    }

    /**
     * Runs the pre-flight gate and records any denial. Returns the decision;
     * the caller writes the HTTP error with its own response writer so the
     * status still reaches the access log. Callers continue only when
     * {@link Decision#allowed} is true.
     */
    public static Decision enforce(Context context, SimpleHttpServer.Request req) {
        Decision decision = preflight(context, req);
        if (!decision.allowed) {
            recordDecision(context, req, false, decision.code, decision.reason);
        }
        return decision;
    }

    /** JSON error body for a denial; reason is escaped, code is a fixed token. */
    public static String denialJson(Decision decision) {
        return "{\"error\":\"" + escape(decision.reason) + "\",\"code\":\""
                + decision.code + "\"}";
    }

    /** Records a denial made by a handler, using the same audit path. */
    public static void recordDecision(Context context, SimpleHttpServer.Request req,
                                      boolean allowed, String code, String detail) {
        if (context == null || allowed) return;
        try {
            SecurityEvent event = new SecurityEvent();
            event.time = System.currentTimeMillis();
            event.type = SecurityEvent.TYPE_BLOCKED_REQUEST;
            event.severity = SecurityEvent.SEVERITY_MEDIUM;
            event.ip = clean(req == null ? "" : req.remoteIp);
            event.method = clean(req == null ? "" : req.method);
            event.path = stripQuery(clean(req == null ? "" : req.path));
            event.detail = "zero-trust deny: " + clean(code)
                    + (detail == null ? "" : " " + clean(detail));
            SecurityEventStore.get(context).append(event);
            RemoteAuditStore.get(context).append(
                    RemoteAuditEntry.ACCESS_DENIED, "zero-trust", clean(code), event.ip,
                    "decision denied", false);
        } catch (Exception ignored) {
        }
    }

    // ---- privilege-graph guards shared by the API handlers ----

    /** Only a true admin may create or promote a token to the admin role. */
    public static boolean canCreateAdminToken(DataApi.Auth auth) {
        return auth != null && auth.admin;
    }

    /**
     * A caller may not hand out a remote role above their own. A caller with
     * no recognised role (including a non-interactive device identity) cannot
     * assign any role at all.
     */
    public static boolean canAssignRemoteRole(String callerRole, boolean callerIsAdmin,
                                              String targetRole) {
        if (callerIsAdmin) return true;
        int callerRank = remoteRoleRank(callerRole);
        int targetRank = remoteRoleRank(targetRole);
        return callerRank > 0 && targetRank > 0 && targetRank <= callerRank;
    }

    /** Accounts with no recorded owner are only accessible to a true admin. */
    public static boolean allowsBlankOwner(DataApi.Auth auth) {
        return auth != null && auth.admin;
    }

    /**
     * Maximum size a client may declare when opening a resumable upload.
     * Checking this before session creation stops a declared size from
     * preallocating disk or work-queue state ahead of quota enforcement.
     */
    public static long maxDeclaredUploadBytes(Context context) {
        return ContentStoreBridge.defaultMaxUploadBytes(context);
    }

    /** True when a SQL statement needs databases.write rather than read only. */
    public static boolean sqlRequiresWrite(String sql) {
        SqlGuard.Result result = SqlGuard.inspect(sql, false);
        return result != null && result.verdict == SqlGuard.Verdict.WRITE_DISALLOWED;
    }

    private static int remoteRoleRank(String role) {
        if (role == null) return 0;
        if (RemoteRole.OWNER.equals(role)) return 4;
        if (RemoteRole.ADMINISTRATOR.equals(role) || RemoteRole.SUPER_ADMIN.equals(role)) return 3;
        if (RemoteRole.MANAGER.equals(role) || RemoteRole.SECURITY_MANAGER.equals(role)
                || RemoteRole.DEVELOPER.equals(role) || RemoteRole.PUBLISHER_MANAGER.equals(role)) return 2;
        // A device identity is non-interactive and must not assign user roles.
        if (RemoteRole.VIEWER.equals(role)) return 1;
        return 0;
    }

    private static boolean hasTraversal(String target) {
        if (target == null) return false;
        String value = target;
        for (int i = 0; i < 2; i++) {
            if (containsDotDotSegment(value)) return true;
            try {
                String decoded = URLDecoder.decode(value, "UTF-8");
                if (decoded.equals(value)) break;
                value = decoded;
            } catch (Exception ignored) {
                break;
            }
        }
        return false;
    }

    private static boolean containsDotDotSegment(String value) {
        String[] parts = value.replace('\\', '/').split("/");
        for (String part : parts) if ("..".equals(part)) return true;
        return false;
    }

    private static boolean isLoopback(String ip) {
        if (ip == null) return false;
        return ip.equals("127.0.0.1") || ip.equals("::1") || ip.equals("0:0:0:0:0:0:0:1");
    }

    private static String clean(String value) {
        String sanitized = SystemLogSanitizer.sanitize(value == null ? "" : value);
        return sanitized.length() > 512 ? sanitized.substring(0, 512) : sanitized;
    }

    private static String stripQuery(String value) {
        int index = value.indexOf('?');
        return index >= 0 ? value.substring(0, index) : value;
    }

    private static String escape(String value) {
        return clean(value).replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
