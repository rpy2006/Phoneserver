package com.yadaventerprise.phoneserver.data.network.proxy;

import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.net.InetAddress;
import java.util.Locale;
import org.json.JSONObject;

/**
 * One reverse-proxy mapping: a public hostname (matched against the HTTP Host
 * header) to a fixed internal destination. The destination must be a literal
 * loopback/private IP, never a hostname, so DNS rebinding cannot turn a proxy
 * rule into an open proxy.
 */
public class ProxyRule {

    public String id = "";
    public boolean enabled = true;
    public String publicHost = "";
    public String upstreamHost = "";
    public int upstreamPort = 0;
    public boolean requireTls = true;
    public boolean requireAuth = true;
    public String pathPrefix = "";

    public ProxyRule copy() {
        return fromJson(toJson());
    }

    public JSONObject toJson() {
        JSONObject j = new JSONObject();
        try {
            j.put("id", id == null ? "" : id);
            j.put("enabled", enabled);
            j.put("publicHost", publicHost == null ? "" : publicHost);
            j.put("upstreamHost", upstreamHost == null ? "" : upstreamHost);
            j.put("upstreamPort", upstreamPort);
            j.put("requireTls", requireTls);
            j.put("requireAuth", requireAuth);
            j.put("pathPrefix", pathPrefix == null ? "" : pathPrefix);
        } catch (Exception ignored) {
        }
        return j;
    }

    public static ProxyRule fromJson(JSONObject j) {
        ProxyRule rule = new ProxyRule();
        if (j == null) return rule;
        rule.id = j.optString("id", "");
        rule.enabled = j.optBoolean("enabled", true);
        rule.publicHost = j.optString("publicHost", "").trim().toLowerCase(Locale.US);
        rule.upstreamHost = j.optString("upstreamHost", "").trim();
        rule.upstreamPort = j.optInt("upstreamPort", 0);
        rule.requireTls = j.optBoolean("requireTls", true);
        rule.requireAuth = j.optBoolean("requireAuth", true);
        rule.pathPrefix = j.optString("pathPrefix", "").trim();
        return rule;
    }

    /** Returns null when valid, otherwise a short reason suitable for the UI. */
    public String validate() {
        if (!isValidHostname(publicHost)) return "Public hostname is invalid";
        if (!NetworkUtils.isIpLiteral(upstreamHost)) return "Upstream must be a literal IP address";
        String kind;
        try {
            kind = NetworkUtils.classify(InetAddress.getByName(upstreamHost));
        } catch (Exception e) {
            return "Upstream IP is invalid";
        }
        if (!NetworkUtils.KIND_LOOPBACK.equals(kind) && !NetworkUtils.KIND_PRIVATE.equals(kind)) {
            return "Upstream must be a loopback or private IP";
        }
        if (upstreamPort < 1 || upstreamPort > 65535) return "Upstream port must be 1-65535";
        if (!pathPrefix.isEmpty()) {
            if (!pathPrefix.startsWith("/")) return "Path prefix must start with /";
            if (pathPrefix.contains("..") || pathPrefix.contains("\\")
                    || pathPrefix.contains("\r") || pathPrefix.contains("\n")) {
                return "Path prefix contains unsafe characters";
            }
        }
        return null;
    }

    /** True when the supplied Host header targets this rule (port and trailing dot ignored). */
    public boolean matchesHost(String hostHeader) {
        if (!enabled || hostHeader == null || publicHost == null) return false;
        String expected = publicHost.trim().toLowerCase(Locale.US);
        String host = hostHeader.trim().toLowerCase(Locale.US);
        int colon = host.lastIndexOf(':');
        if (colon > 0 && host.indexOf(']') < colon) host = host.substring(0, colon);
        while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        return host.equals(expected);
    }

    public boolean matchesPath(String path) {
        if (pathPrefix.isEmpty()) return true;
        String value = path == null ? "" : path;
        return value.equals(pathPrefix) || value.startsWith(pathPrefix.endsWith("/")
                ? pathPrefix : pathPrefix + "/");
    }

    private static boolean isValidHostname(String value) {
        if (value == null || value.trim().isEmpty() || value.length() > 253) return false;
        String v = value.trim().toLowerCase(Locale.US);
        return v.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+");
    }
}
