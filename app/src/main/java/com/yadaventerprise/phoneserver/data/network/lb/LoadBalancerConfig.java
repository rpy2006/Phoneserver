package com.yadaventerprise.phoneserver.data.network.lb;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Persisted configuration for the in-process PhoneServer load-balancing gateway
 * and for this device's role as a cluster node. All times are in milliseconds.
 */
public class LoadBalancerConfig {

    public static final String POLICY_ROUND_ROBIN = "round_robin";
    public static final String POLICY_LEAST_CONNECTIONS = "least_connections";
    public static final String POLICY_WEIGHTED = "weighted";
    public static final String POLICY_LOAD_AWARE = "load_aware";

    public static final long MIN_HEALTH_INTERVAL_MS = 2_000L;
    public static final long MAX_HEALTH_INTERVAL_MS = 300_000L;
    public static final long DEFAULT_HEALTH_INTERVAL_MS = 10_000L;
    public static final int MIN_FAILURE_THRESHOLD = 1;
    public static final int MAX_FAILURE_THRESHOLD = 10;
    public static final int DEFAULT_FAILURE_THRESHOLD = 3;

    public static final int MIN_TIMEOUT_MS = 500;
    public static final int MAX_TIMEOUT_MS = 60_000;
    public static final int DEFAULT_CONNECT_TIMEOUT_MS = 3_000;
    public static final int DEFAULT_READ_TIMEOUT_MS = 20_000;
    public static final int MAX_RETRIES = 2;
    public static final int MAX_ACTIVE_CONNECTIONS = 128;

    /** Master switch for the gateway listener hook. Off by default. */
    public boolean gatewayEnabled = false;
    /** One of the POLICY_* constants. */
    public String policy = POLICY_ROUND_ROBIN;
    public long healthIntervalMs = DEFAULT_HEALTH_INTERVAL_MS;
    public int failureThreshold = DEFAULT_FAILURE_THRESHOLD;
    public int successThreshold = 1;
    public int connectTimeoutMs = DEFAULT_CONNECT_TIMEOUT_MS;
    public int readTimeoutMs = DEFAULT_READ_TIMEOUT_MS;
    public int maxRetries = 1;
    public int maxActiveConnections = 32;
    /**
     * Hosts for which the gateway will accept proxied traffic. Empty means
     * no traffic is proxied, so the gateway can never become an open proxy.
     * Entries are literal LAN/Tailscale IPs or validated tailnet hostnames.
     */
    public List<String> allowedHosts = new ArrayList<>();

    /** Whether this PhoneServer instance accepts authenticated cluster probes. */
    public boolean localNodeEnabled = false;
    /** Stable identifier advertised to the gateway in node health reports. */
    public String nodeId = "";

    public static boolean isValidPolicy(String value) {
        return POLICY_ROUND_ROBIN.equals(value) || POLICY_LEAST_CONNECTIONS.equals(value)
                || POLICY_WEIGHTED.equals(value) || POLICY_LOAD_AWARE.equals(value);
    }

    public static String normalizePolicy(String value) {
        return isValidPolicy(value) ? value : POLICY_ROUND_ROBIN;
    }

    public LoadBalancerConfig copy() {
        return fromJson(toJson());
    }

    public JSONObject toJson() {
        JSONObject j = new JSONObject();
        try {
            j.put("gatewayEnabled", gatewayEnabled);
            j.put("policy", normalizePolicy(policy));
            j.put("healthIntervalMs", healthIntervalMs);
            j.put("failureThreshold", failureThreshold);
            j.put("successThreshold", successThreshold);
            j.put("connectTimeoutMs", connectTimeoutMs);
            j.put("readTimeoutMs", readTimeoutMs);
            j.put("maxRetries", maxRetries);
            j.put("maxActiveConnections", maxActiveConnections);
            JSONArray hosts = new JSONArray();
            for (String host : allowedHosts) {
                if (host != null && !host.trim().isEmpty()) hosts.put(host.trim());
            }
            j.put("allowedHosts", hosts);
            j.put("localNodeEnabled", localNodeEnabled);
            j.put("nodeId", nodeId == null ? "" : nodeId);
        } catch (Exception ignored) {
        }
        return j;
    }

    public static LoadBalancerConfig fromJson(JSONObject j) {
        LoadBalancerConfig c = new LoadBalancerConfig();
        if (j == null) return c;
        c.gatewayEnabled = j.optBoolean("gatewayEnabled", false);
        c.policy = normalizePolicy(j.optString("policy", POLICY_ROUND_ROBIN));
        c.healthIntervalMs = clamp(j.optLong("healthIntervalMs", DEFAULT_HEALTH_INTERVAL_MS),
                MIN_HEALTH_INTERVAL_MS, MAX_HEALTH_INTERVAL_MS);
        c.failureThreshold = clamp(j.optInt("failureThreshold", DEFAULT_FAILURE_THRESHOLD),
                MIN_FAILURE_THRESHOLD, MAX_FAILURE_THRESHOLD);
        c.successThreshold = clamp(j.optInt("successThreshold", 1), 1, MAX_FAILURE_THRESHOLD);
        c.connectTimeoutMs = clamp(j.optInt("connectTimeoutMs", DEFAULT_CONNECT_TIMEOUT_MS),
                MIN_TIMEOUT_MS, MAX_TIMEOUT_MS);
        c.readTimeoutMs = clamp(j.optInt("readTimeoutMs", DEFAULT_READ_TIMEOUT_MS),
                MIN_TIMEOUT_MS, MAX_TIMEOUT_MS);
        c.maxRetries = clamp(j.optInt("maxRetries", 1), 0, MAX_RETRIES);
        c.maxActiveConnections = clamp(j.optInt("maxActiveConnections", 32), 1, MAX_ACTIVE_CONNECTIONS);
        c.localNodeEnabled = j.optBoolean("localNodeEnabled", false);
        c.nodeId = sanitizeId(j.optString("nodeId", ""));
        JSONArray hosts = j.optJSONArray("allowedHosts");
        LinkedHashSet<String> clean = new LinkedHashSet<>();
        if (hosts != null) {
            for (int i = 0; i < hosts.length(); i++) {
                String host = normalizeHost(hosts.optString(i, ""));
                if (host != null) clean.add(host);
            }
        }
        c.allowedHosts = new ArrayList<>(clean);
        return c;
    }

    /**
     * Canonicalizes an allowed Host header value (lowercase, no port) and
     * restricts it to private LAN IPv4, Tailscale CGNAT IPv4 or MagicDNS names.
     */
    public static String normalizeHost(String raw) {
        if (raw == null) return null;
        String value = raw.trim().toLowerCase(Locale.US);
        int colon = value.lastIndexOf(':');
        if (colon > 0 && value.indexOf(']') < colon) value = value.substring(0, colon);
        while (value.endsWith(".")) value = value.substring(0, value.length() - 1);
        if (value.isEmpty() || value.length() > 253) return null;
        if (value.contains("/") || value.contains("\\") || value.contains(" ")
                || value.contains("?") || value.contains("#") || value.contains("@")) return null;
        if (com.yadaventerprise.phoneserver.util.NetworkUtils.isIpLiteral(value)) {
            if (value.indexOf(':') >= 0) return null;
            try {
                java.net.InetAddress parsed = java.net.InetAddress.getByName(value);
                if (com.yadaventerprise.phoneserver.util.NetworkUtils.KIND_PRIVATE.equals(
                        com.yadaventerprise.phoneserver.util.NetworkUtils.classify(parsed))
                        || com.yadaventerprise.phoneserver.data.network.tunnel.TailscaleStatus
                                .isTailscaleAddress(value)) {
                    return value;
                }
            } catch (Exception ignored) {
            }
            return null;
        }
        if (!value.endsWith(".ts.net") || !value.matches("[a-z0-9.-]+")
                || value.contains("..")) return null;
        return value;
    }

    public static String sanitizeId(String raw) {
        if (raw == null) return "";
        String value = raw.trim();
        return value.matches("[A-Za-z0-9_-]{1,64}") ? value : "";
    }

    public static boolean isSafeRetryable(String method, java.util.Map<String, String> headers) {
        if (method == null) return false;
        String m = method.toUpperCase(Locale.US);
        if (m.equals("GET") || m.equals("HEAD") || m.equals("OPTIONS")) return true;
        // DELETE/PUT are idempotent by HTTP semantics, but writes are only
        // retried when the caller explicitly supplies an idempotency key.
        if (headers == null) return false;
        for (java.util.Map.Entry<String, String> e : headers.entrySet()) {
            if ("idempotency-key".equalsIgnoreCase(e.getKey())
                    && e.getValue() != null && !e.getValue().trim().isEmpty()) {
                return m.equals("PUT") || m.equals("DELETE");
            }
        }
        return false;
    }

    private static int clamp(int value, int min, int max) {
        return value < min ? min : (value > max ? max : value);
    }

    private static long clamp(long value, long min, long max) {
        return value < min ? min : (value > max ? max : value);
    }
}
