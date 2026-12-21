package com.yadaventerprise.phoneserver.data.mcp;

import java.net.URI;
import java.util.Locale;

/**
 * DNS-rebinding protection for the Streamable HTTP endpoint. Native MCP clients
 * do not send Origin; browsers do, and must match loopback or an explicit,
 * administrator-configured exact origin. Wildcards are never accepted.
 */
public final class McpOriginGuard {
    private McpOriginGuard() {}

    public static boolean isAllowed(String origin, String allowedOrigins) {
        if (origin == null || origin.trim().isEmpty()) return true;
        String raw = origin.trim();
        if ("null".equalsIgnoreCase(raw)) return false;
        URI parsed;
        try {
            parsed = URI.create(raw);
        } catch (Exception e) {
            return false;
        }
        String scheme = parsed.getScheme() == null ? "" : parsed.getScheme().toLowerCase(Locale.US);
        if (!"http".equals(scheme) && !"https".equals(scheme)) return false;
        if (parsed.getUserInfo() != null) return false;
        String path = parsed.getRawPath();
        if (path != null && !path.isEmpty() && !"/".equals(path)) return false;
        if (parsed.getQuery() != null || parsed.getFragment() != null) return false;
        String host = parsed.getHost();
        if (host == null || host.isEmpty()) return false;
        if (isLoopback(host)) return true;
        if (allowedOrigins == null || allowedOrigins.trim().isEmpty()) return false;
        for (String configured : allowedOrigins.split(",")) {
            String value = configured.trim();
            if (value.isEmpty() || "*".equals(value)) continue;
            try {
                URI allowed = URI.create(value);
                String as = allowed.getScheme() == null ? "" : allowed.getScheme().toLowerCase(Locale.US);
                String ah = allowed.getHost();
                if (ah == null) continue;
                int ap = allowed.getPort();
                int p = parsed.getPort();
                if (as.equals(scheme) && ah.equalsIgnoreCase(host) && ap == p) return true;
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    /**
     * Validates the administrator-configured origin list. Only exact
     * scheme://host[:port] values are accepted; wildcards are never permitted.
     */
    public static boolean isValidConfiguredOrigins(String configured) {
        if (configured == null || configured.trim().isEmpty()) return true;
        if (configured.length() > 1024) return false;
        for (String value : configured.split(",")) {
            String raw = value.trim();
            if (raw.isEmpty() || "*".equals(raw)) return false;
            URI parsed;
            try {
                parsed = URI.create(raw);
            } catch (Exception e) {
                return false;
            }
            String scheme = parsed.getScheme() == null ? "" : parsed.getScheme().toLowerCase(Locale.US);
            if (!"http".equals(scheme) && !"https".equals(scheme)) return false;
            if (parsed.getUserInfo() != null || parsed.getHost() == null || parsed.getHost().isEmpty()) return false;
            if (parsed.getQuery() != null || parsed.getFragment() != null) return false;
            String path = parsed.getRawPath();
            if (path != null && !path.isEmpty() && !"/".equals(path)) return false;
            if (parsed.getPort() < -1) return false;
        }
        return true;
    }

    private static boolean isLoopback(String host) {
        String h = host.toLowerCase(Locale.US);
        if (h.equals("localhost") || h.equals("localhost.localdomain")) return true;
        if (h.equals("127.0.0.1") || h.equals("[::1]") || h.equals("::1")) return true;
        return h.startsWith("127.");
    }
}
