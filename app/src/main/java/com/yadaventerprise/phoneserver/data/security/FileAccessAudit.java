package com.yadaventerprise.phoneserver.data.security;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.network.http.SimpleHttpServer;
import java.net.URLDecoder;
import java.util.Locale;

/**
 * Records file-access audit tuples through the existing access log.
 *
 * <p>A tuple answers who acted, on which file, with which operation, what the
 * result was and why. Values are sanitised before they are written: query
 * strings, credentials and tokens are never persisted. No new store or
 * authorization system is introduced — this is an additional view of real
 * requests already handled by the HTTP server.
 */
public final class FileAccessAudit {

    public static final String OP_LIST = "list";
    public static final String OP_DOWNLOAD = "download";
    public static final String OP_UPLOAD = "upload";
    public static final String OP_DELETE = "delete";
    public static final String OP_RENAME = "rename";
    public static final String OP_MKDIR = "mkdir";
    public static final String OP_SHARE = "share";
    public static final String OP_REQUEST = "request";

    public static final String RESULT_ALLOWED = "allowed";
    public static final String RESULT_DENIED = "denied";

    private static final int MAX_FIELD = 512;

    private FileAccessAudit() {
    }

    /**
     * Fills the audit tuple fields on an access-log entry from a real request's
     * outcome. Used by the centralized access-log writer so a file request
     * produces one enriched entry rather than two separate records.
     */
    public static void decorate(AccessLogEntry entry, SimpleHttpServer.Request req,
                                int status, boolean blocked) {
        if (entry == null || req == null) return;
        String result = status >= 200 && status < 400 ? RESULT_ALLOWED : RESULT_DENIED;
        String reason = blocked ? "request was blocked"
                : (status == 401 || status == 403 ? "authorization denied" : "");
        String target = req.rawTarget == null || req.rawTarget.isEmpty()
                ? req.path : req.rawTarget;
        entry.operation = clean(operationFor(req.path, req.method));
        entry.filePath = clean(fileFrom(target));
        entry.result = clean(result);
        entry.reason = clean(reason);
        entry.blocked = blocked || status == 403;
    }

    /** Appends a tuple for a real request. Safe to call from any route. */
    public static void record(Context context, SimpleHttpServer.Request req, int status,
                              String actor, String operation, String file,
                              String result, String reason) {
        if (context == null || req == null) return;
        AccessLogEntry entry = new AccessLogEntry();
        entry.time = System.currentTimeMillis();
        entry.ip = clean(req.remoteIp);
        entry.method = clean(req.method);
        entry.path = clean(req.path);
        entry.status = status;
        entry.actor = actor == null || actor.trim().isEmpty() ? "anonymous" : clean(actor);
        entry.operation = clean(operation);
        entry.filePath = clean(file);
        entry.result = clean(result);
        entry.reason = clean(reason);
        entry.blocked = status == 403;
        AccessLogStore.get(context).append(entry);
    }

    /** True for legacy file routes that need an audit tuple. */
    public static boolean isFileRoute(String path) {
        if (path == null) return false;
        String value = path.toLowerCase(Locale.US);
        if (value.indexOf('?') >= 0) value = value.substring(0, value.indexOf('?'));
        if (value.startsWith("/api/v1/remote/files")) return true;
        return value.equals("/files") || value.startsWith("/files/")
                || value.equals("/api/browse") || value.equals("/api/mkdir")
                || value.equals("/api/delete") || value.equals("/api/rename")
                || value.equals("/api/upload") || value.startsWith("/api/upload/")
                || value.startsWith("/api/versions") || value.startsWith("/dav/")
                || value.startsWith("/s/");
    }

    /** Maps a real route and method to a stable operation name. */
    public static String operationFor(String path, String method) {
        String value = path == null ? "" : path.toLowerCase(Locale.US);
        int query = value.indexOf('?');
        if (query >= 0) value = value.substring(0, query);
        String verb = method == null ? "GET" : method.toUpperCase(Locale.US);
        if (value.startsWith("/api/v1/remote/files")) {
            if (value.endsWith("/list")) return OP_LIST;
            if (value.endsWith("/download")) return OP_DOWNLOAD;
            if (value.endsWith("/upload")) return OP_UPLOAD;
            if (value.endsWith("/delete")) return OP_DELETE;
            if (value.endsWith("/rename") || value.endsWith("/mkdir")) return OP_RENAME;
            return OP_REQUEST;
        }
        if (value.equals("/api/browse")) return OP_LIST;
        if (value.equals("/api/mkdir")) return OP_MKDIR;
        if (value.equals("/api/delete")) return OP_DELETE;
        if (value.equals("/api/rename")) return OP_RENAME;
        if (value.startsWith("/api/upload")) return OP_UPLOAD;
        if (value.startsWith("/api/versions")) {
            if ("POST".equals(verb) || "DELETE".equals(verb)) return OP_DELETE;
            return OP_DOWNLOAD;
        }
        if (value.startsWith("/dav/")) {
            switch (verb) {
                case "PUT": return OP_UPLOAD;
                case "DELETE": return OP_DELETE;
                case "MOVE": return OP_RENAME;
                case "MKCOL": return OP_MKDIR;
                case "PROPFIND": return OP_LIST;
                default: return OP_DOWNLOAD;
            }
        }
        if (value.startsWith("/s/")) return OP_SHARE;
        if ("POST".equals(verb) || "PUT".equals(verb) || "PATCH".equals(verb)) return OP_UPLOAD;
        return OP_DOWNLOAD;
    }

    /** Extracts the audited file name from a target, ignoring credential keys. */
    public static String fileFrom(String target) {
        if (target == null) return "";
        String value = target;
        int fragment = value.indexOf('#');
        if (fragment >= 0) value = value.substring(0, fragment);
        int query = value.indexOf('?');
        String queryPart = query >= 0 ? value.substring(query + 1) : "";
        if (query >= 0) value = value.substring(0, query);

        String candidate = "";
        if (!queryPart.isEmpty()) {
            String[] pairs = queryPart.split("&");
            for (String pair : pairs) {
                int eq = pair.indexOf('=');
                if (eq < 0) continue;
                String key = decode(pair.substring(0, eq));
                // Only file-identifying keys are ever persisted. Credential
                // keys (pw, token, secret, ...) are deliberately ignored.
                if ("name".equals(key) || "file".equals(key) || "path".equals(key)) {
                    candidate = decode(pair.substring(eq + 1));
                }
            }
        }
        if (candidate.isEmpty()) candidate = value;
        candidate = decode(candidate);
        int slash = candidate.lastIndexOf('/');
        if (slash >= 0 && slash < candidate.length() - 1) candidate = candidate.substring(slash + 1);
        if (candidate.isEmpty()) return "/";
        return clean(candidate);
    }

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value, "UTF-8");
        } catch (Exception ignored) {
            return value;
        }
    }

    private static String clean(String value) {
        String sanitized = SystemLogSanitizer.sanitize(value == null ? "" : value);
        return sanitized.length() > MAX_FIELD ? sanitized.substring(0, MAX_FIELD) : sanitized;
    }
}
