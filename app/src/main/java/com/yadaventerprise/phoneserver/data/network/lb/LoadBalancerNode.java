package com.yadaventerprise.phoneserver.data.network.lb;

import com.yadaventerprise.phoneserver.data.network.tunnel.TailscaleLinkBuilder;
import com.yadaventerprise.phoneserver.data.network.tunnel.TailscaleStatus;
import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.Locale;
import org.json.JSONObject;

/**
 * One registered remote PhoneServer instance. Node addresses are strictly
 * restricted to LAN private IPv4 or Tailscale IPv4/MagicDNS destinations so an
 * authenticated client cannot turn the gateway into an open proxy or SSRF pivot.
 * Health metrics are overwritten only by authenticated probe responses.
 */
public class LoadBalancerNode {

    public static final String HEALTHY = "healthy";
    public static final String UNHEALTHY = "unhealthy";
    public static final String CHECKING = "checking";
    public static final String DISABLED = "disabled";

    public static final int MIN_WEIGHT = 1;
    public static final int MAX_WEIGHT = 10;

    public String id = "";
    public String name = "";
    public String host = "";
    public int port = 8080;
    public boolean secure = false;
    public String certFingerprint = "";
    public int weight = 1;
    public boolean enabled = true;

    // Measured health state (transient; never trusted from user input).
    public String healthStatus = CHECKING;
    public int consecutiveFailures = 0;
    public long lastCheckAt = 0;
    public long lastSuccessAt = 0;
    public String lastError = "";
    public boolean serverRunning = false;
    public String serverName = "";
    public String reportedNodeId = "";
    public long uptimeMillis = 0;
    public int cpuPercent = -1;
    public int ramPercent = -1;
    public int activeConnections = -1;
    public long requestCount = -1;
    public long bytesIn = -1;
    public long bytesOut = -1;
    public long responseTimeMs = -1;

    public LoadBalancerNode copy() {
        return fromJson(toJson());
    }

    public String baseUrl() {
        return (secure ? "https://" : "http://") + host + ":" + port;
    }

    public JSONObject toJson() {
        JSONObject j = new JSONObject();
        try {
            j.put("id", id);
            j.put("name", name);
            j.put("host", host);
            j.put("port", port);
            j.put("secure", secure);
            j.put("certFingerprint", certFingerprint);
            j.put("weight", weight);
            j.put("enabled", enabled);
            j.put("healthStatus", healthStatus);
            j.put("consecutiveFailures", consecutiveFailures);
            j.put("lastCheckAt", lastCheckAt);
            j.put("lastSuccessAt", lastSuccessAt);
            j.put("lastError", lastError);
            j.put("serverRunning", serverRunning);
            j.put("serverName", serverName);
            j.put("reportedNodeId", reportedNodeId);
            j.put("uptimeMillis", uptimeMillis);
            j.put("cpuPercent", cpuPercent);
            j.put("ramPercent", ramPercent);
            j.put("activeConnections", activeConnections);
            j.put("requestCount", requestCount);
            j.put("bytesIn", bytesIn);
            j.put("bytesOut", bytesOut);
            j.put("responseTimeMs", responseTimeMs);
        } catch (Exception ignored) {
        }
        return j;
    }

    /** Safe projection for API/UI: never contains the shared node secret. */
    public JSONObject toSafeJson() {
        return toJson();
    }

    public static LoadBalancerNode fromJson(JSONObject j) {
        LoadBalancerNode n = new LoadBalancerNode();
        if (j == null) return n;
        n.id = LoadBalancerConfig.sanitizeId(j.optString("id", ""));
        n.name = cleanName(j.optString("name", ""));
        n.host = normalizeHost(j.optString("host", ""));
        n.port = j.optInt("port", 8080);
        n.secure = j.optBoolean("secure", false);
        n.certFingerprint = cleanFingerprint(j.optString("certFingerprint", ""));
        n.weight = clamp(j.optInt("weight", 1), MIN_WEIGHT, MAX_WEIGHT);
        n.enabled = j.optBoolean("enabled", true);
        n.healthStatus = j.optString("healthStatus", CHECKING);
        n.consecutiveFailures = clamp(j.optInt("consecutiveFailures", 0), 0, 100);
        n.lastCheckAt = Math.max(0, j.optLong("lastCheckAt", 0));
        n.lastSuccessAt = Math.max(0, j.optLong("lastSuccessAt", 0));
        n.lastError = sanitizeShort(j.optString("lastError", ""));
        n.serverRunning = j.optBoolean("serverRunning", false);
        n.serverName = sanitizeShort(j.optString("serverName", ""));
        n.reportedNodeId = sanitizeShort(j.optString("reportedNodeId", ""));
        n.uptimeMillis = Math.max(0, j.optLong("uptimeMillis", 0));
        n.cpuPercent = optionalPercent(j, "cpuPercent");
        n.ramPercent = optionalPercent(j, "ramPercent");
        n.activeConnections = optionalNonNegative(j, "activeConnections");
        n.requestCount = optionalLong(j, "requestCount");
        n.bytesIn = optionalLong(j, "bytesIn");
        n.bytesOut = optionalLong(j, "bytesOut");
        n.responseTimeMs = optionalLong(j, "responseTimeMs");
        return n;
    }

    /** Returns null when valid, otherwise a short UI/API reason. */
    public String validate() {
        return validate(-1, -1);
    }

    /** Rejects invalid destinations and forwarding loops to this device's own listener. */
    public String validate(int localPort, int localTlsPort) {
        if (id.isEmpty()) return "Invalid node id";
        if (name.isEmpty()) return "Node name must be 1-64 characters";
        if (host.isEmpty()) return "Node address must be a LAN or Tailscale address";
        if (port < 1 || port > 65535) return "Node port must be 1-65535";
        if (weight < MIN_WEIGHT || weight > MAX_WEIGHT) return "Weight must be 1-10";
        if (port == localPort || (localTlsPort > 0 && port == localTlsPort)) {
            return "Node cannot point to this device's own listener";
        }
        if (NetworkUtils.isIpLiteral(host)) {
            if (host.indexOf(':') >= 0) return "Node address must be IPv4";
            if (TailscaleStatus.isTailscaleAddress(host)) {
                if (isLocalAddress(host)) return "Node cannot point to this device";
            } else {
                try {
                    InetAddress parsed = InetAddress.getByName(host);
                    if (!NetworkUtils.isReachableLanAddress(host)
                            || !NetworkUtils.KIND_PRIVATE.equals(NetworkUtils.classify(parsed))) {
                        return "Node address must be a private LAN or Tailscale IPv4";
                    }
                } catch (Exception e) {
                    return "Node IP is invalid";
                }
                if (isLocalAddress(host)) return "Node cannot point to this device";
            }
        } else {
            String normalized = TailscaleLinkBuilder.normalizeHost(host);
            // MagicDNS fully-qualified names end in .ts.net. Arbitrary public
            // hostnames are refused so a registered node cannot become an SSRF
            // pivot; Tailscale CGNAT IPv4 literals are accepted above.
            if (normalized == null || !normalized.equals(host)
                    || !host.endsWith(".ts.net")) {
                return "Node hostname must be a Tailscale MagicDNS name (*.ts.net) or LAN/Tailscale IPv4";
            }
        }
        return null;
    }

    /**
     * Resolves a hostname and verifies every returned address is private LAN or
     * Tailscale CGNAT IPv4. Prevents DNS rebinding a node hostname to a public
     * address or loopback service.
     */
    public String validateResolvedAddress() {
        if (NetworkUtils.isIpLiteral(host)) return validate();
        try {
            InetAddress[] resolved = InetAddress.getAllByName(host);
            if (resolved == null || resolved.length == 0) return "Node hostname did not resolve";
            for (InetAddress addr : resolved) {
                if (!(addr instanceof Inet4Address)) return "Node must resolve to IPv4";
                String literal = addr.getHostAddress();
                String kind = NetworkUtils.classify(addr);
                if (!(NetworkUtils.KIND_PRIVATE.equals(kind)
                        || TailscaleStatus.isTailscaleAddress(literal))) {
                    return "Node resolved to a disallowed address range";
                }
                if (isLocalAddress(literal)) return "Node cannot point to this device";
            }
        } catch (Exception e) {
            return "Node hostname could not be resolved";
        }
        return null;
    }

    private static boolean isLocalAddress(String literal) {
        for (NetworkUtils.AddressInfo info : NetworkUtils.getNetworkAddresses()) {
            if (literal.equals(info.address)) return true;
        }
        return false;
    }

    private static String normalizeHost(String raw) {
        if (raw == null) return "";
        String value = raw.trim().toLowerCase(Locale.US);
        if (value.length() > 253) return "";
        return value;
    }

    private static String cleanName(String raw) {
        if (raw == null) return "";
        String value = raw.trim().replaceAll("\\s+", " ");
        if (value.isEmpty() || value.length() > 64) return "";
        return value;
    }

    private static String cleanFingerprint(String raw) {
        if (raw == null) return "";
        String value = raw.trim().toLowerCase(Locale.US);
        return value.matches("[0-9a-f]{64}") ? value : "";
    }

    private static String sanitizeShort(String raw) {
        if (raw == null) return "";
        String value = raw.replace('\n', ' ').replace('\r', ' ').trim();
        return value.length() > 160 ? value.substring(0, 159) + '\u2026' : value;
    }

    private static int optionalPercent(JSONObject j, String key) {
        if (j.isNull(key)) return -1;
        return clamp(j.optInt(key, -1), -1, 100);
    }

    private static int optionalNonNegative(JSONObject j, String key) {
        if (j.isNull(key)) return -1;
        return clamp(j.optInt(key, -1), -1, 100_000);
    }

    private static long optionalLong(JSONObject j, String key) {
        if (j.isNull(key)) return -1;
        return Math.max(-1, j.optLong(key, -1));
    }

    private static int clamp(int value, int min, int max) {
        return value < min ? min : (value > max ? max : value);
    }
}
