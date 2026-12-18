package com.yadaventerprise.phoneserver.network.http;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.network.ConnectionHistoryStore;
import com.yadaventerprise.phoneserver.data.network.ddns.DdnsStore;
import com.yadaventerprise.phoneserver.data.network.proxy.ProxyRule;
import com.yadaventerprise.phoneserver.data.network.proxy.ProxyRuleStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettings;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettingsStore;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.network.diagnostics.NetworkDiagnostic;
import com.yadaventerprise.phoneserver.network.diagnostics.NetworkDiagnostics;
import com.yadaventerprise.phoneserver.service.ServerService;
import java.io.OutputStream;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Dispatcher for the authenticated {@code /api/v1/network/*} surface. */
public final class NetworkApi {

    private NetworkApi() {
    }

    static void handle(Context context, SimpleHttpServer.Request req, OutputStream out,
                       DataApi.Auth auth, List<String> parts) throws Exception {
        if (parts.size() != 2) throw DataException.notFound("network endpoint");
        enforceTransport(context, req);
        String section = parts.get(1);
        String method = req.method == null ? "GET" : req.method.toUpperCase(Locale.US);

        if ("overview".equals(section)) {
            DataApi.requireSystemRead(auth);
            DataApi.requireMethod(method, "GET");
            DataApi.sendJson(context, req, out, 200, NetworkOverviewApi.overviewJson(context));
            return;
        }
        if ("connections".equals(section)) {
            DataApi.requireSystemRead(auth);
            DataApi.requireMethod(method, "GET");
            DataApi.sendJson(context, req, out, 200, connectionsJson(context));
            return;
        }
        if ("history".equals(section)) {
            DataApi.requireSystemRead(auth);
            DataApi.requireMethod(method, "GET");
            int limit = boundedInt(req.query.get("limit"), 1, ConnectionHistoryStore.MAX_ENTRIES, 60);
            JSONObject json = new JSONObject();
            json.put("generatedAt", System.currentTimeMillis());
            json.put("entries", ConnectionHistoryStore.get(context).list(limit));
            json.put("limit", limit);
            DataApi.sendJson(context, req, out, 200, json);
            return;
        }
        if ("ddns".equals(section)) {
            DataApi.requireSystemRead(auth);
            DataApi.requireMethod(method, "GET");
            DataApi.sendJson(context, req, out, 200, DdnsStore.get(context).get().toSafeJson());
            return;
        }
        if ("proxy".equals(section)) {
            DataApi.requireSystemRead(auth);
            DataApi.requireMethod(method, "GET");
            JSONObject json = new JSONObject();
            json.put("enabled", ProxyRuleStore.get(context).isEnabled());
            JSONArray rules = new JSONArray();
            for (ProxyRule rule : ProxyRuleStore.get(context).list()) rules.put(rule.toJson());
            json.put("rules", rules);
            DataApi.sendJson(context, req, out, 200, json);
            return;
        }
        if ("diagnostics".equals(section)) {
            // Probes can touch the local network. They require the interactive
            // administrator credential, not a read-only system token.
            if (auth == null || !auth.admin) {
                throw DataException.forbidden("administrator access required for diagnostics");
            }
            DataApi.requireMethod(method, "POST");
            JSONObject body = req.body == null || req.body.length == 0
                    ? new JSONObject() : DataApi.readJson(req);
            JSONArray results = runDiagnostics(context, body);
            JSONObject json = new JSONObject();
            json.put("generatedAt", System.currentTimeMillis());
            json.put("count", results.length());
            json.put("results", results);
            DataApi.sendJson(context, req, out, 200, json);
            return;
        }
        throw DataException.notFound("network endpoint");
    }

    /** Public helper for the in-app UI; it reads the same state as the API. */
    public static JSONObject connectionsJson(Context context) throws Exception {
        ServerStats stats = ServerStats.get();
        JSONObject root = ConnectionMonitor.snapshot(100);
        JSONObject summary = new JSONObject();
        summary.put("serverRunning", ServerService.isServerRunning());
        summary.put("activeHandlerCount", ServerService.getActiveHandlerCount());
        summary.put("recentClientIps", stats.getActiveClientCount());
        summary.put("requestCount", stats.getRequestCount());
        summary.put("errorCount", stats.getErrorCount());
        summary.put("blockedCount", stats.getBlockedCount());
        summary.put("averageLatencyMillis", stats.getAverageLatencyMillis());
        summary.put("maxLatencyMillis", stats.getMaxLatencyMillis());
        summary.put("bytesUp", stats.getBytesUp());
        summary.put("bytesDown", stats.getBytesDown());
        summary.put("uptimeMillis", ServerService.getUptimeMillis());
        root.put("summary", summary);

        JSONObject snapshot = new JSONObject();
        snapshot.put("generatedAt", root.opt("generatedAt"));
        snapshot.put("activeCount", root.opt("activeCount"));
        snapshot.put("recentCount", root.optJSONArray("recent") == null
                ? 0 : root.optJSONArray("recent").length());
        snapshot.put("requestCount", summary.get("requestCount"));
        snapshot.put("errorCount", summary.get("errorCount"));
        snapshot.put("averageLatencyMillis", summary.get("averageLatencyMillis"));
        snapshot.put("bytesUp", summary.get("bytesUp"));
        snapshot.put("bytesDown", summary.get("bytesDown"));
        ConnectionHistoryStore.get(context).appendSnapshot(snapshot);
        return root;
    }

    /** Runs the requested checks with bounded targets and hard per-check timeouts. */
    public static JSONArray runDiagnostics(Context context, JSONObject body) {
        JSONArray results = new JSONArray();
        if (body == null) body = new JSONObject();
        String type = body.optString("type", "all").trim().toLowerCase(Locale.US);
        String target = body.optString("target", body.optString("host", "127.0.0.1")).trim();
        String httpUrl = body.optString("httpUrl", "http://127.0.0.1:" + ServerService.PORT + "/status").trim();
        int port = boundedInt(body.optString("port", String.valueOf(ServerService.PORT)), 1, 65535,
                ServerService.PORT);
        List<NetworkDiagnostic> checks;
        if ("all".equals(type)) {
            checks = NetworkDiagnostics.runAll(context, target, port, httpUrl);
        } else {
            // HTTP checks take a URL, while the other checks take a host/IP.
            String checkTarget = "http".equals(type) ? httpUrl : target;
            checks = java.util.Collections.singletonList(
                    NetworkDiagnostics.run(context, type, checkTarget, port));
        }
        for (NetworkDiagnostic check : checks) results.put(check.toJson());
        return results;
    }

    /**
     * When remote management is enabled and requires HTTPS, non-loopback callers
     * cannot read network state or run diagnostics over plain HTTP. Local UI and
     * loopback callers are unaffected.
     */
    private static void enforceTransport(Context context, SimpleHttpServer.Request req)
            throws DataException {
        RemoteSettings settings = RemoteSettingsStore.get(context).get();
        if (!settings.enabled || !settings.requireHttps) return;
        if (!req.secure && !isLoopback(req.remoteIp)) {
            throw DataException.forbidden("HTTPS is required for network management");
        }
    }

    private static boolean isLoopback(String ip) {
        return "127.0.0.1".equals(ip) || "::1".equals(ip)
                || "0:0:0:0:0:0:0:1".equals(ip);
    }

    private static int boundedInt(String value, int min, int max, int fallback) {
        if (value == null || value.trim().isEmpty()) return fallback;
        try {
            int parsed = Integer.parseInt(value.trim());
            return parsed < min || parsed > max ? fallback : parsed;
        } catch (Exception e) {
            return fallback;
        }
    }
}
