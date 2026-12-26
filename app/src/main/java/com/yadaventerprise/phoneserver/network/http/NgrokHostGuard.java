package com.yadaventerprise.phoneserver.network.http;

import java.util.Locale;
import java.util.Map;

/**
 * Defense-in-depth guard that keeps the local admin dashboard and admin API off
 * public ngrok hostnames, in addition to the endpoint Traffic Policy.
 */
public final class NgrokHostGuard {

    private static final String NGROK_HOST_PATTERN =
            "^([a-z0-9-]+\\.)*ngrok(-[a-z0-9]+)?\\.[a-z]{2,}$";

    private NgrokHostGuard() {}

    public static boolean isNgrokHost(String host) {
        if (host == null || host.isEmpty()) return false;
        String h = host.trim().toLowerCase(Locale.US);
        int colon = h.indexOf(':');
        if (colon >= 0) h = h.substring(0, colon);
        return h.matches(NGROK_HOST_PATTERN);
    }

    public static boolean isPublicTunnelRequest(SimpleHttpServer.Request req) {
        if (req == null || req.headers == null) return false;
        Map<String, String> h = req.headers;
        String host = h.get("host");
        String forwardedHost = h.get("x-forwarded-host");
        String via = h.get("via");
        String forwarded = h.get("forwarded");
        if (isNgrokHost(host) || isNgrokHost(forwardedHost)) return true;
        String combined = ((via == null ? "" : via) + " " + (forwarded == null ? "" : forwarded))
                .toLowerCase(Locale.US);
        return combined.contains("ngrok");
    }

    public static boolean isAdminPath(String path) {
        if (path == null) return false;
        String p = path.toLowerCase(Locale.US);
        return p.equals("/admin") || p.startsWith("/admin/")
                || p.equals("/api/v1/admin") || p.startsWith("/api/v1/admin/");
    }

    public static boolean shouldBlock(SimpleHttpServer.Request req) {
        return isPublicTunnelRequest(req) && isAdminPath(req.path);
    }
}
