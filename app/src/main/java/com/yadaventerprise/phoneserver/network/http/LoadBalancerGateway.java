package com.yadaventerprise.phoneserver.network.http;

import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerConfig;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerNode;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerStats;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerStore;
import com.yadaventerprise.phoneserver.service.ServerService;
import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import javax.net.ssl.SSLSocket;
import org.json.JSONObject;

/**
 * Central in-process load-balancing gateway. It runs as the first routing hook
 * of the single existing {@link SimpleHttpServer}, never starts a second HTTP
 * listener, and forwards real requests only to registered, authenticated
 * PhoneServer nodes over LAN or Tailscale.
 *
 * <p>Gateway management endpoints live only under {@code /api/v1/cluster/gateway}
 * and are protected by the existing admin authentication. They are never
 * proxied. Node health probes carry a shared secret and read real measurements
 * from {@code /api/v1/cluster/node/health} on each node.
 */
public final class LoadBalancerGateway {

    private static final String NODE_HEALTH_PATH = "/api/v1/cluster/node/health";
    private static final int MAX_HEALTH_BODY = 64 * 1024;
    private static final LoadBalancerGateway INSTANCE = new LoadBalancerGateway();

    public static LoadBalancerGateway get() {
        return INSTANCE;
    }

    private final AtomicLong roundRobin = new AtomicLong();
    private final Object schedulerLock = new Object();
    private ScheduledExecutorService healthExecutor;
    private ScheduledFuture<?> healthTask;
    private long scheduledIntervalMs = -1;
    private boolean lastKnownEnabled = false;

    private LoadBalancerGateway() {
    }

    /** Called from SimpleHttpServer.route; returns true when the request was handled. */
    public boolean handle(android.content.Context appContext, SimpleHttpServer.Request req,
                          Socket clientSocket, InputStream clientIn, OutputStream clientOut)
            throws IOException {
        LoadBalancerStore store = LoadBalancerStore.get(appContext);
        LoadBalancerConfig config = store.config();
        if (!config.gatewayEnabled || !isAllowedHost(req.headers.get("host"), config)
                || isManagementPath(req.path) || !isServerRunning()) {
            return false;
        }

        String targetError = LoadBalancerForwarder.validateTarget(req.rawTarget);
        if (targetError != null) {
            SimpleHttpServer.noteStatus(400);
            writeJson(clientOut, 400, "{\"error\":\"invalid request target\"}");
            return true;
        }
        if (config.allowedHosts.isEmpty()) {
            SimpleHttpServer.noteStatus(503);
            writeJson(clientOut, 503, "{\"error\":\"gateway has no allowed hosts\"}");
            return true;
        }

        boolean webSocket = LoadBalancerForwarder.isWebSocketUpgrade(req.headers);
        Set<String> tried = new HashSet<>();
        List<LoadBalancerNode> nodes = store.nodes();
        int maxAttempts = 1 + config.maxRetries;
        // A streamed request body cannot be replayed after the first attempt.
        boolean retrySafe = req.bodyStream == null
                && LoadBalancerConfig.isSafeRetryable(req.method, req.headers);
        LoadBalancerStats stats = LoadBalancerStats.get();
        int lastStatus = 503;

        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            LoadBalancerNode node = selectNode(nodes, config, tried);
            if (node == null) break;
            tried.add(node.id);
            String secret = store.nodeSecret(node.id);
            if (secret.isEmpty()) {
                markFailure(store, node, "missing shared secret");
                continue;
            }
            long attemptStarted = System.currentTimeMillis();
            stats.beginRequest(node.id);
            LoadBalancerForwarder.Result result = LoadBalancerForwarder.forward(
                    req, clientIn, clientOut, clientSocket, node, secret, config, webSocket);
            boolean transportFailed = result.failed && !result.responseStarted;
            boolean upstreamError = result.status == 502 || result.status == 503
                    || result.status == 504;
            stats.endRequest(node.id, result.bytesIn, result.bytesOut,
                    System.currentTimeMillis() - attemptStarted,
                    transportFailed || (!result.responseStarted && upstreamError));
            lastStatus = result.status;
            if (transportFailed) markFailure(store, node, result.error);
            if ((transportFailed || (!result.responseStarted && upstreamError))
                    && retrySafe && attempt + 1 < maxAttempts) {
                continue;
            }
            if (result.status > 0) return true;
        }

        SimpleHttpServer.noteStatus(lastStatus);
        if (lastStatus == 504) {
            writeJson(clientOut, 504, "{\"error\":\"upstream gateway timeout\"}");
        } else {
            writeJson(clientOut, lastStatus >= 500 ? 502 : lastStatus,
                    "{\"error\":\"no healthy upstream node available\"}");
        }
        return true;
    }

    private static void markFailure(LoadBalancerStore store, LoadBalancerNode node, String reason) {
        LoadBalancerNode latest = store.findNode(node.id);
        if (latest == null) return;
        latest.consecutiveFailures++;
        LoadBalancerConfig config = store.config();
        if (latest.consecutiveFailures >= config.failureThreshold) {
            if (!LoadBalancerNode.UNHEALTHY.equals(latest.healthStatus)) {
                LoadBalancerStats.get().recordNodeUnhealthy(latest.id, latest.consecutiveFailures);
            }
            latest.healthStatus = LoadBalancerNode.UNHEALTHY;
        } else {
            latest.healthStatus = LoadBalancerNode.CHECKING;
        }
        latest.lastCheckAt = System.currentTimeMillis();
        latest.lastError = reason;
        store.updateNodeHealth(latest);
        LoadBalancerStats.get().recordHealthFailure(latest.id, reason);
    }

    /** Reconciles the background health scheduler with the persisted config. */
    public synchronized void syncConfig(LoadBalancerStore store) {
        LoadBalancerConfig config = store.config();
        if (!config.gatewayEnabled) {
            stopScheduler();
            lastKnownEnabled = false;
            return;
        }
        if (lastKnownEnabled && scheduledIntervalMs == config.healthIntervalMs) return;
        stopScheduler();
        scheduledIntervalMs = config.healthIntervalMs;
        lastKnownEnabled = true;
        healthExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "PhoneServer-LB-Health");
            t.setDaemon(true);
            return t;
        });
        healthTask = healthExecutor.scheduleWithFixedDelay(
                () -> checkAllNodes(), 0, config.healthIntervalMs, TimeUnit.MILLISECONDS);
    }

    /** Stops health checks; called when the server or fragment stops. */
    public synchronized void stop() {
        stopScheduler();
        lastKnownEnabled = false;
    }

    private void stopScheduler() {
        synchronized (schedulerLock) {
            if (healthTask != null) {
                healthTask.cancel(false);
                healthTask = null;
            }
            if (healthExecutor != null) {
                healthExecutor.shutdownNow();
                healthExecutor = null;
            }
            scheduledIntervalMs = -1;
        }
    }

    /** Probes every enabled registered node and persists real measured health. */
    public void checkAllNodes() {
        LoadBalancerStore store = LoadBalancerStore.getCurrent();
        if (store == null) return;
        LoadBalancerConfig config = store.config();
        if (!config.gatewayEnabled) return;
        for (LoadBalancerNode node : store.nodes()) {
            if (!node.enabled) continue;
            probeNode(store, node, config);
        }
    }

    /** Immediate probe used by the "Reconnect" control. */
    public LoadBalancerNode reconnect(String nodeId) {
        LoadBalancerStore store = LoadBalancerStore.getCurrent();
        if (store == null) return null;
        LoadBalancerNode node = store.findNode(nodeId);
        if (node == null) return null;
        probeNode(store, node, store.config());
        return store.findNode(nodeId);
    }

    private static void probeNode(LoadBalancerStore store, LoadBalancerNode node,
                                  LoadBalancerConfig config) {
        String secret = store.nodeSecret(node.id);
        long started = System.currentTimeMillis();
        String error = "";
        JSONObject health = null;
        int status = 0;
        Socket socket = null;
        try {
            String addressError = node.validateResolvedAddress();
            if (addressError != null) throw new IOException(addressError);
            if (secret.isEmpty()) throw new IOException("node secret unavailable");
            java.net.InetAddress address = java.net.InetAddress.getByName(node.host);
            if (node.secure) {
                SSLSocket tls = (SSLSocket) LoadBalancerForwarder.sslFactory(node.certFingerprint)
                        .createSocket();
                socket = tls;
                socket.connect(new InetSocketAddress(address, node.port), config.connectTimeoutMs);
                tls.startHandshake();
            } else {
                socket = new Socket();
                socket.connect(new InetSocketAddress(address, node.port), config.connectTimeoutMs);
            }
            socket.setSoTimeout(config.readTimeoutMs);
            OutputStream out = socket.getOutputStream();
            String request = "GET " + NODE_HEALTH_PATH + " HTTP/1.1\r\n"
                    + "Host: " + node.host + ":" + node.port + "\r\n"
                    + "X-PhoneServer-Cluster-Key: " + secret + "\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(request.getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            InputStream in = socket.getInputStream();
            String statusLine = readLine(in);
            String[] parts = statusLine == null ? new String[0] : statusLine.split(" ");
            if (parts.length < 2) throw new IOException("invalid probe response");
            status = Integer.parseInt(parts[1]);
            int contentLength = -1;
            for (int i = 0; i < 60; i++) {
                String line = readLine(in);
                if (line == null || line.isEmpty()) break;
                int colon = line.indexOf(':');
                if (colon > 0 && "content-length".equalsIgnoreCase(line.substring(0, colon))) {
                    try {
                        contentLength = Integer.parseInt(line.substring(colon + 1).trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            if (status != HttpURLConnection.HTTP_OK) {
                throw new IOException("probe rejected with HTTP " + status);
            }
            if (contentLength > MAX_HEALTH_BODY || contentLength < 0) {
                throw new IOException("invalid probe body length");
            }
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            int remaining = contentLength;
            while (remaining > 0) {
                int read = in.read(buf, 0, Math.min(buf.length, remaining));
                if (read < 0) throw new IOException("probe body truncated");
                body.write(buf, 0, read);
                remaining -= read;
            }
            health = new JSONObject(new String(body.toByteArray(), StandardCharsets.UTF_8));
        } catch (SocketTimeoutException e) {
            error = "health check timed out";
        } catch (Exception e) {
            // Never echo exception messages, URLs or secrets into stored alerts.
            error = "health check failed (" + e.getClass().getSimpleName() + ")";
        } finally {
            if (socket != null) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                }
            }
        }

        LoadBalancerNode latest = store.findNode(node.id);
        if (latest == null) return;
        long elapsed = System.currentTimeMillis() - started;
        latest.lastCheckAt = System.currentTimeMillis();
        latest.responseTimeMs = elapsed;
        LoadBalancerConfig cfg = store.config();
        if (health != null && status == HttpURLConnection.HTTP_OK && error.isEmpty()) {
            String reportedId = health.optString("nodeId", "");
            if (!reportedId.isEmpty() && !reportedId.equals(latest.id)) {
                error = "node identity mismatch";
            } else if (!health.optBoolean("serverRunning", false)) {
                error = "remote server is not running";
            } else {
                boolean wasUnhealthy = LoadBalancerNode.UNHEALTHY.equals(latest.healthStatus);
                latest.consecutiveFailures = 0;
                latest.healthStatus = LoadBalancerNode.HEALTHY;
                latest.lastSuccessAt = latest.lastCheckAt;
                latest.lastError = "";
                latest.reportedNodeId = reportedId;
                latest.serverName = health.optString("serverName", "");
                latest.uptimeMillis = Math.max(0, health.optLong("uptimeMillis", 0));
                latest.cpuPercent = percent(health, "cpuPercent");
                latest.ramPercent = percent(health, "ramPercent");
                latest.activeConnections = optionalInt(health, "activeConnections");
                latest.requestCount = optionalLong(health, "requestCount");
                latest.bytesIn = optionalLong(health, "bytesIn");
                latest.bytesOut = optionalLong(health, "bytesOut");
                latest.serverRunning = true;
                if (wasUnhealthy) LoadBalancerStats.get().recordNodeRecovered(latest.id);
                store.updateNodeHealth(latest);
                return;
            }
        }
        if (error.isEmpty()) error = "probe rejected with HTTP " + status;
        latest.consecutiveFailures++;
        latest.lastError = error;
        if (latest.consecutiveFailures >= cfg.failureThreshold) {
            if (!LoadBalancerNode.UNHEALTHY.equals(latest.healthStatus)) {
                LoadBalancerStats.get().recordNodeUnhealthy(latest.id, latest.consecutiveFailures);
            }
            latest.healthStatus = LoadBalancerNode.UNHEALTHY;
        } else {
            latest.healthStatus = LoadBalancerNode.CHECKING;
        }
        store.updateNodeHealth(latest);
        LoadBalancerStats.get().recordHealthFailure(latest.id, error);
    }

    /** Returns the currently active LoadBalancerStore, or null before app init. */
    public static LoadBalancerStore currentStore() {
        return LoadBalancerStore.getCurrent();
    }

    public JSONObject snapshot(LoadBalancerStore store) {
        LoadBalancerConfig config = store.config();
        List<LoadBalancerNode> nodes = store.nodes();
        JSONObject j = new JSONObject();
        try {
            j.put("gatewayEnabled", config.gatewayEnabled);
            j.put("gatewayRunning", config.gatewayEnabled && isServerRunning());
            j.put("policy", config.policy);
            j.put("healthIntervalMs", config.healthIntervalMs);
            j.put("failureThreshold", config.failureThreshold);
            j.put("successThreshold", config.successThreshold);
            j.put("connectTimeoutMs", config.connectTimeoutMs);
            j.put("readTimeoutMs", config.readTimeoutMs);
            j.put("maxRetries", config.maxRetries);
            j.put("maxActiveConnections", config.maxActiveConnections);
            j.put("allowedHosts", config.toJson().optJSONArray("allowedHosts"));
            j.put("localNodeEnabled", config.localNodeEnabled);
            j.put("localNodeId", config.nodeId);
            j.put("localNodeSecretConfigured", store.hasLocalNodeSecret());
            int healthy = 0, unhealthy = 0, total = 0;
            org.json.JSONArray nodeArray = new org.json.JSONArray();
            for (LoadBalancerNode node : nodes) {
                total++;
                if (LoadBalancerNode.HEALTHY.equals(node.healthStatus)) healthy++;
                if (LoadBalancerNode.UNHEALTHY.equals(node.healthStatus)) unhealthy++;
                nodeArray.put(node.toSafeJson());
            }
            j.put("totalNodes", total);
            j.put("healthyNodes", healthy);
            j.put("unhealthyNodes", unhealthy);
            j.put("nodes", nodeArray);
            j.put("stats", LoadBalancerStats.get().snapshot(nodes, 20));
        } catch (Exception ignored) {
        }
        return j;
    }

    /** Host must be an explicitly allowed LAN/Tailscale host, never arbitrary. */
    static boolean isAllowedHost(String hostHeader, LoadBalancerConfig config) {
        String host = LoadBalancerConfig.normalizeHost(hostHeader);
        if (host == null || config.allowedHosts.isEmpty()) return false;
        for (String allowed : config.allowedHosts) {
            if (host.equals(allowed)) return true;
        }
        return false;
    }

    /** Management routes are always handled locally with admin auth. */
    static boolean isManagementPath(String path) {
        if (path == null) return false;
        String lower = path.toLowerCase(Locale.US);
        return lower.startsWith("/api/v1/cluster/gateway")
                || lower.startsWith("/api/v1/admin")
                || lower.startsWith("/api/pair");
    }

    private static boolean isServerRunning() {
        return ServerService.isServerRunning();
    }

    /** Pure selection logic used by the gateway and unit tests. */
    public static LoadBalancerNode selectNode(List<LoadBalancerNode> nodes,
                                              LoadBalancerConfig config,
                                              Set<String> excluded) {
        return selectNode(nodes, config, excluded, new AtomicLong());
    }

    public static LoadBalancerNode selectNode(List<LoadBalancerNode> nodes,
                                              LoadBalancerConfig config,
                                              Set<String> excluded,
                                              AtomicLong roundRobin) {
        if (nodes == null || config == null) return null;
        List<LoadBalancerNode> eligible = new ArrayList<>();
        LoadBalancerStats stats = LoadBalancerStats.get();
        int limit = config.maxActiveConnections;
        for (LoadBalancerNode node : nodes) {
            if (node == null || !node.enabled || !LoadBalancerNode.HEALTHY.equals(node.healthStatus)) {
                continue;
            }
            if (excluded != null && excluded.contains(node.id)) continue;
            int inFlight = stats.counters(node.id).activeConnections.get();
            int reported = Math.max(0, node.activeConnections);
            if ((reported + inFlight) >= limit) continue;
            eligible.add(node);
        }
        if (eligible.isEmpty()) return null;

        String policy = LoadBalancerConfig.normalizePolicy(config.policy);
        if (LoadBalancerConfig.POLICY_LEAST_CONNECTIONS.equals(policy)) {
            LoadBalancerNode best = null;
            int bestLoad = Integer.MAX_VALUE;
            long bestRequests = Long.MAX_VALUE;
            for (LoadBalancerNode node : eligible) {
                int load = Math.max(0, node.activeConnections)
                        + stats.counters(node.id).activeConnections.get();
                long requests = stats.counters(node.id).requests.get();
                if (best == null || load < bestLoad
                        || (load == bestLoad && requests < bestRequests)) {
                    best = node;
                    bestLoad = load;
                    bestRequests = requests;
                }
            }
            return best;
        }
        if (LoadBalancerConfig.POLICY_WEIGHTED.equals(policy)) {
            int totalWeight = 0;
            for (LoadBalancerNode node : eligible) totalWeight += node.weight;
            int slot = (int) Math.floorMod(roundRobin.getAndIncrement(), totalWeight);
            int cursor = 0;
            for (LoadBalancerNode node : eligible) {
                cursor += node.weight;
                if (slot < cursor) return node;
            }
            return eligible.get(0);
        }
        if (LoadBalancerConfig.POLICY_LOAD_AWARE.equals(policy)) {
            List<LoadBalancerNode> notOverloaded = new ArrayList<>();
            for (LoadBalancerNode node : eligible) {
                if (!isOverloaded(node, limit, stats)) notOverloaded.add(node);
            }
            List<LoadBalancerNode> candidates = notOverloaded.isEmpty() ? eligible : notOverloaded;
            LoadBalancerNode best = null;
            double bestScore = Double.MAX_VALUE;
            for (LoadBalancerNode node : candidates) {
                double score = loadScore(node, limit, stats) / Math.max(1, node.weight);
                if (best == null || score < bestScore) {
                    best = node;
                    bestScore = score;
                }
            }
            return best;
        }
        int index = (int) Math.floorMod(roundRobin.getAndIncrement(), eligible.size());
        return eligible.get(index);
    }

    private static boolean isOverloaded(LoadBalancerNode node, int limit, LoadBalancerStats stats) {
        return Math.max(0, node.cpuPercent) >= 90 || Math.max(0, node.ramPercent) >= 95
                || (Math.max(0, node.activeConnections)
                        + stats.counters(node.id).activeConnections.get()) >= limit * 0.85;
    }

    /** Lower is better; based only on measured CPU, RAM, connections and latency. */
    public static double loadScore(LoadBalancerNode node, int limit, LoadBalancerStats stats) {
        int cpu = Math.max(0, Math.min(100, node.cpuPercent));
        int ram = Math.max(0, Math.min(100, node.ramPercent));
        int connections = Math.max(0, node.activeConnections)
                + stats.counters(node.id).activeConnections.get();
        double connectionLoad = Math.min(100d, connections * 100d / Math.max(1, limit));
        double latencyPenalty = Math.min(100d, Math.max(0, node.responseTimeMs) / 5d);
        return cpu * 0.40 + ram * 0.30 + connectionLoad * 0.20 + latencyPenalty * 0.10;
    }

    private static int percent(JSONObject j, String key) {
        if (j.isNull(key)) return -1;
        return Math.max(-1, Math.min(100, j.optInt(key, -1)));
    }

    private static int optionalInt(JSONObject j, String key) {
        if (j.isNull(key)) return -1;
        return Math.max(-1, Math.min(100_000, j.optInt(key, -1)));
    }

    private static long optionalLong(JSONObject j, String key) {
        if (j.isNull(key)) return -1;
        return Math.max(-1, j.optLong(key, -1));
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int prev = -1;
        int c;
        while ((c = in.read()) != -1) {
            if (prev == '\r' && c == '\n') {
                byte[] bytes = buf.toByteArray();
                return new String(bytes, 0, Math.max(0, bytes.length - 1), StandardCharsets.ISO_8859_1);
            }
            buf.write(c);
            if (buf.size() > 8192) throw new IOException("probe header too long");
            prev = c;
        }
        if (buf.size() == 0) return null;
        return buf.toString("ISO-8859-1");
    }

    private static void writeJson(OutputStream out, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + status + " " + statusText(status)
                + "\r\nContent-Type: application/json; charset=utf-8"
                + "\r\nContent-Length: " + bytes.length
                + "\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(bytes);
        out.flush();
    }

    private static String statusText(int status) {
        switch (status) {
            case 400: return "Bad Request";
            case 403: return "Forbidden";
            case 502: return "Bad Gateway";
            case 503: return "Service Unavailable";
            case 504: return "Gateway Timeout";
            default: return "Error";
        }
    }

    /** Exposed for tests that verify allowed-host gating without Android context. */
    public static String normalizeHost(String raw) {
        return LoadBalancerConfig.normalizeHost(raw);
    }
}
