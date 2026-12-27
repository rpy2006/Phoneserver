package com.yadaventerprise.phoneserver.data.network.tunnel;

import android.content.Context;
import com.yadaventerprise.phoneserver.service.ServerService;
import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Builds working PhoneServer HTTP links over an active Tailscale tailnet.
 *
 * <p>Tailscale's Android app owns the VPN connection; PhoneServer never starts, stops,
 * or reads Tailscale keys or peer lists. It observes locally visible 100.64/10 interface
 * addresses and an optional MagicDNS hostname, then verifies that its own HTTP listener
 * answers on that address before reporting a link as working.
 */
public final class TailscaleLinkBuilder {

    private static final String HOSTNAME_RE =
            "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+";

    private TailscaleLinkBuilder() {
    }

    /** Accepts only a 100.64/10 IPv4 literal or a DNS hostname (no scheme, path or port). */
    public static String normalizeHost(String raw) {
        if (raw == null) return "";
        String value = raw.trim().toLowerCase(Locale.US);
        while (value.endsWith(".")) value = value.substring(0, value.length() - 1);
        if (value.isEmpty() || value.length() > 200) return "";
        if (value.contains("/") || value.contains(":") || value.contains(" ") || value.contains("..")) {
            return "";
        }
        if (TailscaleStatus.isTailscaleAddress(value)) return value;
        if (!value.matches(HOSTNAME_RE)) return "";
        if (value.equals("localhost") || value.endsWith(".ngrok.app") || value.endsWith(".ngrok-free.dev")) {
            return "";
        }
        if (NetworkUtils.isIpLiteral(value)) return "";
        return value;
    }

    /** Detected Tailscale IPv4 addresses plus the user's configured MagicDNS host. */
    public static List<String> candidateHosts(Context context) {
        Set<String> hosts = new LinkedHashSet<>();
        List<TailscaleStatus.Address> addresses = TailscaleStatus.localAddresses();
        for (TailscaleStatus.Address a : addresses) {
            String host = normalizeHost(a.address);
            if (host != null && !host.isEmpty() && TailscaleStatus.isTailscaleAddress(host)) {
                hosts.add(host);
            }
        }
        String saved = normalizeHost(TunnelSettingsStore.get(context).getTailscaleHost());
        if (!saved.isEmpty()) hosts.add(saved);
        return new ArrayList<>(hosts);
    }

    public static String baseUrl(String host) {
        String clean = normalizeHost(host);
        return clean.isEmpty() ? "" : "http://" + clean + ":" + ServerService.PORT;
    }

    /** Builds a PhoneServer route URL on a verified Tailscale host; never exposes admin paths. */
    public static String link(String baseUrl, String path) {
        String base = baseUrl == null ? "" : baseUrl.trim();
        if (!base.startsWith("http://") || base.length() > 240) return "";
        try {
            URL parsed = new URL(base);
            if (normalizeHost(parsed.getHost()).isEmpty()) return "";
        } catch (Exception e) {
            return "";
        }
        String normalized = normalizePath(path);
        if (normalized == null) return "";
        return base + normalized;
    }

    /** Returns null for unsafe or admin paths. */
    public static String normalizePath(String path) {
        if (path == null || path.length() > 300) return null;
        String p = path.trim();
        if (p.contains("..") || p.contains("\\") || p.contains("?") || p.contains("#")) return null;
        if (!p.startsWith("/")) p = "/" + p;
        if (p.equals("/admin") || p.startsWith("/admin/")
                || p.equals("/api/v1/admin") || p.startsWith("/api/v1/admin/")) return null;
        try {
            new URL("http://tailscale.local"
                    + p.replace("<token>", "TOKEN").replace("<secret>", "SECRET")).toURI();
        } catch (Exception e) {
            return null;
        }
        return p;
    }

    /** Verifies that PhoneServer's HTTP listener actually answers on this Tailscale URL. */
    public static String probeError(String baseUrl) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(baseUrl + "/api/v1/health").openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(2500);
            conn.setReadTimeout(2500);
            conn.setInstanceFollowRedirects(false);
            int code = conn.getResponseCode();
            if (code == 200) return "";
            return "HTTP " + code + " from " + baseUrl + "/api/v1/health";
        } catch (Exception e) {
            String message = e.getMessage();
            return message == null || message.length() > 160
                    ? e.getClass().getSimpleName() : message;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Background call: picks the first responsive Tailscale host, or reports why none worked. */
    public static JSONObject resolve(Context context, boolean testReachability) {
        JSONObject out = new JSONObject();
        try {
            List<String> hosts = candidateHosts(context);
            out.put("candidateCount", hosts.size());
            JSONArray arr = new JSONArray();
            for (String h : hosts) arr.put(h);
            out.put("candidates", arr);
            out.put("installed", TunnelClientDetector.detect(context,
                    TunnelClientDetector.TAILSCALE_PACKAGE).installed);
            out.put("configuredHost", TunnelSettingsStore.get(context).getTailscaleHost());
            out.put("port", ServerService.PORT);
            if (hosts.isEmpty()) {
                out.put("ok", false);
                out.put("baseUrl", "");
                out.put("reachable", false);
                out.put("error", "No Tailscale 100.x address or MagicDNS hostname detected. "
                        + "Install and connect Tailscale first.");
                return out;
            }
            String fallback = baseUrl(hosts.get(0));
            if (!testReachability) {
                out.put("ok", true);
                out.put("baseUrl", fallback);
                out.put("reachable", false);
                out.put("error", "Reachability not tested; run Test connection to verify.");
                return out;
            }
            String firstError = "";
            for (String host : hosts) {
                String base = baseUrl(host);
                String err = probeError(base);
                if (err.isEmpty()) {
                    out.put("ok", true);
                    out.put("reachable", true);
                    out.put("baseUrl", base);
                    out.put("error", "");
                    return out;
                }
                if (firstError.isEmpty()) firstError = err;
            }
            out.put("ok", false);
            out.put("reachable", false);
            out.put("baseUrl", fallback);
            out.put("error", "Tailscale address detected but PhoneServer did not answer on it: "
                    + firstError + ". Confirm Tailscale is connected on this device and allow "
                    + "local network access for PhoneServer.");
        } catch (Exception e) {
            try {
                out.put("ok", false);
                out.put("reachable", false);
                out.put("baseUrl", "");
                out.put("error", "Could not resolve Tailscale link: " + e.getClass().getSimpleName());
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    /** Resolves a verified Tailscale host and returns a link for the requested non-admin path. */
    public static JSONObject createLink(Context context, String path) {
        JSONObject result = resolve(context, true);
        try {
            String route = normalizePath(path);
            if (route == null) {
                result.put("ok", false);
                result.put("url", "");
                result.put("error", "Invalid or admin-only path");
                return result;
            }
            String url = result.optBoolean("reachable", false)
                    ? link(result.optString("baseUrl", ""), route) : "";
            result.put("url", url);
            result.put("ok", !url.isEmpty());
            if (url.isEmpty() && result.optString("error", "").isEmpty()) {
                result.put("error", "Tailscale address is not reachable. Connect Tailscale and start PhoneServer.");
            }
        } catch (Exception e) {
            try {
                result.put("ok", false);
                result.put("url", "");
                result.put("error", "Could not create Tailscale link");
            } catch (Exception ignored) {
            }
        }
        return result;
    }

    /** Status projection for UI and admin API; never includes VPN secrets or peer lists. */
    public static JSONObject statusJson(Context context) {
        JSONObject out = new JSONObject();
        try {
            TunnelClientDetector.ClientStatus client = TunnelClientDetector.detect(context,
                    TunnelClientDetector.TAILSCALE_PACKAGE);
            out.put("installed", client.installed);
            out.put("launchable", client.launchable);
            out.put("clientDescription", client.describe());
            List<TailscaleStatus.Address> addresses = TailscaleStatus.localAddresses();
            JSONArray addrArr = new JSONArray();
            for (TailscaleStatus.Address a : addresses) addrArr.put(a.address);
            out.put("addresses", addrArr);
            out.put("tailnetConnected", !candidateHosts(context).isEmpty());
            out.put("configuredHost", TunnelSettingsStore.get(context).getTailscaleHost());
            out.put("magicDnsSuffix", TunnelSettingsStore.get(context).getMagicDnsSuffix());
            out.put("port", ServerService.PORT);
            String localIp = NetworkUtils.getLocalIpAddress();
            out.put("localUrl", "http://" + (localIp == null || localIp.isEmpty() ? "localhost" : localIp)
                    + ":" + ServerService.PORT);
            out.put("serverRunning", ServerService.isServerRunning());
            out.put("updatedAt", System.currentTimeMillis());
        } catch (Exception ignored) {
        }
        return out;
    }
}
