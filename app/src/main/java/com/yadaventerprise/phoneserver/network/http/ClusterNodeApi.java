package com.yadaventerprise.phoneserver.network.http;

import android.content.Context;
import android.os.Build;
import com.yadaventerprise.phoneserver.data.monitor.ResourceMonitor;
import com.yadaventerprise.phoneserver.data.monitor.ResourceSample;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerConfig;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerNode;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerStore;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfigStore;
import com.yadaventerprise.phoneserver.security.RateLimiter;
import com.yadaventerprise.phoneserver.service.ServerService;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Private cluster management API and the authenticated node telemetry endpoint.
 * <ul>
 * <li>{@code /api/v1/cluster/gateway/*} requires an existing administrator
 *     credential ({@link DataApi.Auth} admin) and is never routed through the
 *     load balancer.</li>
 * <li>{@code /api/v1/cluster/node/health} requires the shared node secret in
 *     {@code X-PhoneServer-Cluster-Key} plus the local node switch; it returns
 *     only real measurements taken on this device.</li>
 * </ul>
 */
public final class ClusterNodeApi {

    static final String CLUSTER_KEY_HEADER = "x-phoneserver-cluster-key";
    private static final RateLimiter PROBE_LIMITER = new RateLimiter(120, 60_000L);

    private ClusterNodeApi() {
    }

    public static boolean isClusterPath(String path) {
        return path != null && path.toLowerCase(Locale.US).startsWith("/api/v1/cluster/");
    }

    /** Authenticated by shared node key, handled before general API auth. */
    public static void handleNodeHealth(Context context, SimpleHttpServer.Request req,
                                        OutputStream out, List<String> parts) throws Exception {
        DataApi.requireMethod(req.method, "GET");
        LoadBalancerStore store = LoadBalancerStore.get(context);
        LoadBalancerConfig config = store.config();
        String supplied = req.headers.get(CLUSTER_KEY_HEADER);
        if (!config.localNodeEnabled || !store.verifyLocalNodeSecret(supplied)) {
            DataApi.sendError(context, req, out, 403, "cluster node key rejected");
            return;
        }
        if (!PROBE_LIMITER.tryAcquire(req.remoteIp)) {
            DataApi.sendError(context, req, out, 429, "too many cluster probes");
            return;
        }
        long started = System.currentTimeMillis();
        ResourceSample sample = ResourceMonitor.sample(context);
        ServerStats stats = ServerStats.get();
        JSONObject json = new JSONObject();
        try {
            json.put("nodeId", config.nodeId);
            json.put("serverName", deviceName());
            json.put("serverRunning", ServerService.isServerRunning());
            json.put("port", ServerService.PORT);
            json.put("httpsEnabled", HttpsConfigStore.get(context).get().enabled);
            json.put("httpsPort", HttpsConfigStore.get(context).get().port);
            json.put("cpuPercent", Math.max(0, sample.cpuPercent));
            json.put("ramPercent", Math.max(0, sample.ramPercent));
            json.put("activeConnections", ConnectionMonitor.getActiveCount());
            json.put("requestCount", stats.getRequestCount());
            json.put("bytesIn", stats.getBytesDown());
            json.put("bytesOut", stats.getBytesUp());
            json.put("uptimeMillis", Math.max(0, ServerService.getUptimeMillis()));
            json.put("responseTimeMs", Math.max(0, System.currentTimeMillis() - started));
            json.put("time", System.currentTimeMillis());
        } catch (Exception ignored) {
        }
        DataApi.sendJson(context, req, out, 200, json);
    }

    /** Admin-only gateway management under {@code /api/v1/cluster/gateway/*}. */
    public static void handleGateway(Context context, SimpleHttpServer.Request req,
                                     OutputStream out, DataApi.Auth auth,
                                     List<String> parts) throws Exception {
        DataApi.requireAdmin(auth);
        LoadBalancerStore store = LoadBalancerStore.get(context);
        LoadBalancerGateway gateway = LoadBalancerGateway.get();
        String method = req.method == null ? "GET" : req.method.toUpperCase(Locale.US);
        String action = parts.size() > 2 ? parts.get(2) : "status";

        if (action.equals("status") || action.equals("stats")) {
            DataApi.requireMethod(method, "GET");
            DataApi.sendJson(context, req, out, 200, gateway.snapshot(store));
            return;
        }
        if (action.equals("secret")) {
            DataApi.requireMethod(method, "POST");
            JSONObject json = new JSONObject();
            json.put("secret", LoadBalancerStore.generateSecret());
            json.put("warning", "Shown once. Store it on the remote node before leaving this screen.");
            DataApi.sendJson(context, req, out, 200, json);
            return;
        }
        if (action.equals("config")) {
            DataApi.requireMethod(method, "POST", "PUT");
            applyConfig(context, store, gateway, DataApi.readJson(req));
            DataApi.sendJson(context, req, out, 200, gateway.snapshot(store));
            return;
        }
        if (action.equals("node")) {
            DataApi.requireMethod(method, "POST", "PUT");
            JSONObject body = DataApi.readJson(req);
            String id = body.optString("id", "");
            String op = body.optString("action", "save");
            if (op.equals("remove")) {
                store.removeNode(id);
                gateway.syncConfig(store);
                DataApi.sendJson(context, req, out, 200, gateway.snapshot(store));
                return;
            }
            if (op.equals("reconnect")) {
                gateway.reconnect(id);
                DataApi.sendJson(context, req, out, 200, gateway.snapshot(store));
                return;
            }
            if (op.equals("rotate_secret")) {
                String error = store.setNodeSecret(id, LoadBalancerStore.generateSecret());
                if (error != null) {
                    DataApi.sendError(context, req, out, 400, error);
                    return;
                }
                JSONObject json = new JSONObject();
                json.put("id", id);
                json.put("secret", store.nodeSecret(id));
                json.put("warning", "Shown once. Update the remote node before leaving this screen.");
                DataApi.sendJson(context, req, out, 200, json);
                return;
            }
            if (op.equals("enable") || op.equals("disable")) {
                LoadBalancerNode node = store.findNode(id);
                if (node == null) {
                    DataApi.sendError(context, req, out, 404, "node not found");
                    return;
                }
                node.enabled = op.equals("enable");
                if (!node.enabled) node.healthStatus = LoadBalancerNode.DISABLED;
                String error = store.updateNode(node);
                if (error != null) {
                    DataApi.sendError(context, req, out, 400, error);
                    return;
                }
                gateway.syncConfig(store);
                DataApi.sendJson(context, req, out, 200, gateway.snapshot(store));
                return;
            }
            LoadBalancerNode node;
            if (id.isEmpty()) {
                node = new LoadBalancerNode();
                node.id = "node-" + StorageLayout.generateId();
            } else {
                node = store.findNode(id);
                if (node == null) {
                    DataApi.sendError(context, req, out, 404, "node not found");
                    return;
                }
            }
            node.name = body.optString("name", node.name);
            node.host = body.optString("host", node.host);
            node.port = body.optInt("port", node.port);
            node.secure = body.optBoolean("secure", node.secure);
            node.certFingerprint = body.optString("certFingerprint", node.certFingerprint);
            node.weight = body.optInt("weight", node.weight);
            node.enabled = body.optBoolean("enabled", node.enabled);
            String error = node.validate(ServerService.PORT, HttpsConfigStore.get(context).get().port);
            if (error != null) {
                DataApi.sendError(context, req, out, 400, error);
                return;
            }
            String secret = body.optString("secret", "");
            if (node.id.equals(id)) {
                error = store.updateNode(node);
            } else {
                error = store.addNode(node, secret);
            }
            if (error != null) {
                DataApi.sendError(context, req, out, 400, error);
                return;
            }
            gateway.syncConfig(store);
            gateway.reconnect(node.id);
            DataApi.sendJson(context, req, out, 200, gateway.snapshot(store));
            return;
        }
        if (action.equals("local")) {
            DataApi.requireMethod(method, "POST", "PUT");
            JSONObject body = DataApi.readJson(req);
            LoadBalancerConfig config = store.config();
            config.localNodeEnabled = body.optBoolean("enabled", config.localNodeEnabled);
            if (config.nodeId.isEmpty()) config.nodeId = "phone-" + StorageLayout.generateId();
            store.saveConfig(config);
            if (body.has("secret")) {
                String error = store.setLocalNodeSecret(body.optString("secret", ""));
                if (error != null) {
                    DataApi.sendError(context, req, out, 400, error);
                    return;
                }
            }
            JSONObject json = gateway.snapshot(store);
            json.remove("localNodeSecretConfigured");
            json.put("localNodeSecretConfigured", store.hasLocalNodeSecret());
            DataApi.sendJson(context, req, out, 200, json);
            return;
        }
        DataApi.sendError(context, req, out, 404, "unknown cluster endpoint");
    }

    private static void applyConfig(Context context, LoadBalancerStore store,
                                    LoadBalancerGateway gateway, JSONObject body) throws Exception {
        LoadBalancerConfig config = store.config();
        if (body.has("gatewayEnabled")) config.gatewayEnabled = body.optBoolean("gatewayEnabled");
        if (body.has("policy")) config.policy = LoadBalancerConfig.normalizePolicy(body.optString("policy"));
        if (body.has("healthIntervalMs")) config.healthIntervalMs = body.optLong("healthIntervalMs");
        if (body.has("failureThreshold")) config.failureThreshold = body.optInt("failureThreshold");
        if (body.has("successThreshold")) config.successThreshold = body.optInt("successThreshold");
        if (body.has("connectTimeoutMs")) config.connectTimeoutMs = body.optInt("connectTimeoutMs");
        if (body.has("readTimeoutMs")) config.readTimeoutMs = body.optInt("readTimeoutMs");
        if (body.has("maxRetries")) config.maxRetries = body.optInt("maxRetries");
        if (body.has("maxActiveConnections")) config.maxActiveConnections = body.optInt("maxActiveConnections");
        if (body.has("allowedHosts")) {
            JSONArray array = body.optJSONArray("allowedHosts");
            List<String> hosts = new ArrayList<>();
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    String host = LoadBalancerConfig.normalizeHost(array.optString(i, ""));
                    if (host != null && !hosts.contains(host)) hosts.add(host);
                }
            }
            config.allowedHosts = hosts;
        }
        config = LoadBalancerConfig.fromJson(config.toJson());
        store.saveConfig(config);
        gateway.syncConfig(store);
    }

    private static String deviceName() {
        try {
            String model = Build.MODEL;
            String maker = Build.MANUFACTURER;
            if (model == null || model.isEmpty()) return "PhoneServer";
            if (maker != null && !maker.isEmpty()
                    && !model.toLowerCase(Locale.US).startsWith(maker.toLowerCase(Locale.US))) {
                return maker + " " + model;
            }
            return model;
        } catch (Exception e) {
            return "PhoneServer";
        }
    }
}
