package com.yadaventerprise.phoneserver.data.network.lb;

import com.yadaventerprise.phoneserver.data.reliability.DiagnosticRedactor;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Process-local measurements of real proxied traffic and node health events.
 * Counters reset when the app restarts, exactly like {@code ServerStats} and
 * {@code ConnectionMonitor}; no simulated data is ever inserted.
 */
public final class LoadBalancerStats {

    private static final int MAX_ALERTS = 30;
    private static final LoadBalancerStats INSTANCE = new LoadBalancerStats();

    public static LoadBalancerStats get() {
        return INSTANCE;
    }

    public static final class NodeCounters {
        public final AtomicLong requests = new AtomicLong();
        public final AtomicLong failures = new AtomicLong();
        public final AtomicLong bytesIn = new AtomicLong();
        public final AtomicLong bytesOut = new AtomicLong();
        public final AtomicLong latencyTotalMs = new AtomicLong();
        public final AtomicLong lastLatencyMs = new AtomicLong(-1);
        public final AtomicInteger activeConnections = new AtomicInteger();
    }

    public static final class Alert {
        public final long time;
        public final String nodeId;
        public final String level;
        public final String message;

        Alert(long time, String nodeId, String level, String message) {
            this.time = time;
            this.nodeId = nodeId == null ? "" : nodeId;
            this.level = level;
            this.message = message;
        }

        public JSONObject toJson() {
            JSONObject j = new JSONObject();
            try {
                j.put("time", time);
                j.put("nodeId", nodeId);
                j.put("level", level);
                j.put("message", message);
            } catch (Exception ignored) {
            }
            return j;
        }
    }

    private final AtomicLong requests = new AtomicLong();
    private final AtomicLong failures = new AtomicLong();
    private final AtomicLong bytesIn = new AtomicLong();
    private final AtomicLong bytesOut = new AtomicLong();
    private final AtomicInteger activeConnections = new AtomicInteger();
    private final Map<String, NodeCounters> perNode = new ConcurrentHashMap<>();
    private final Deque<Alert> alerts = new ArrayDeque<>();

    public NodeCounters counters(String nodeId) {
        NodeCounters c = perNode.get(nodeId);
        if (c == null) {
            NodeCounters created = new NodeCounters();
            NodeCounters existing = perNode.putIfAbsent(nodeId, created);
            c = existing == null ? created : existing;
        }
        return c;
    }

    public void beginRequest(String nodeId) {
        requests.incrementAndGet();
        activeConnections.incrementAndGet();
        NodeCounters c = counters(nodeId);
        c.requests.incrementAndGet();
        c.activeConnections.incrementAndGet();
    }

    public void endRequest(String nodeId, long requestBytes, long responseBytes,
                           long latencyMs, boolean failed) {
        // Clamp at zero: a stats reset or an aborted attempt must never leave
        // a negative active-connection count in the dashboard.
        activeConnections.updateAndGet(v -> Math.max(0, v - 1));
        NodeCounters c = counters(nodeId);
        c.activeConnections.updateAndGet(v -> Math.max(0, v - 1));
        if (requestBytes > 0) bytesIn.addAndGet(requestBytes);
        if (responseBytes > 0) bytesOut.addAndGet(responseBytes);
        if (requestBytes > 0) c.bytesIn.addAndGet(requestBytes);
        if (responseBytes > 0) c.bytesOut.addAndGet(responseBytes);
        if (latencyMs >= 0) {
            c.lastLatencyMs.set(latencyMs);
            c.latencyTotalMs.addAndGet(latencyMs);
        }
        if (failed) {
            failures.incrementAndGet();
            c.failures.incrementAndGet();
        }
    }

    /** Records a failed upstream probe without counting it as distributed traffic. */
    public void recordHealthFailure(String nodeId, String reason) {
        addAlert(nodeId, "warning", "Health check failed: " + reason);
    }

    public void recordNodeUnhealthy(String nodeId, int consecutiveFailures) {
        addAlert(nodeId, "error", "Node marked unhealthy after " + consecutiveFailures
                + " consecutive failed checks");
    }

    public void recordNodeRecovered(String nodeId) {
        addAlert(nodeId, "info", "Node recovered and returned to rotation");
    }

    private synchronized void addAlert(String nodeId, String level, String message) {
        String clean = DiagnosticRedactor.sanitize(message);
        if (clean.length() > 240) clean = clean.substring(0, 239) + '\u2026';
        alerts.addFirst(new Alert(System.currentTimeMillis(),
                LoadBalancerConfig.sanitizeId(nodeId), level, clean));
        while (alerts.size() > MAX_ALERTS) alerts.removeLast();
    }

    public synchronized List<Alert> recentAlerts(int limit) {
        List<Alert> out = new ArrayList<>();
        int n = Math.max(0, Math.min(limit, alerts.size()));
        int i = 0;
        for (Alert alert : alerts) {
            if (i++ >= n) break;
            out.add(alert);
        }
        return out;
    }

    public JSONObject snapshot(List<LoadBalancerNode> nodes, int alertLimit) {
        JSONObject j = new JSONObject();
        try {
            j.put("requestsTotal", requests.get());
            j.put("failuresTotal", failures.get());
            j.put("bytesIn", bytesIn.get());
            j.put("bytesOut", bytesOut.get());
            j.put("activeConnections", activeConnections.get());
            JSONArray distribution = new JSONArray();
            if (nodes != null) {
                for (LoadBalancerNode node : nodes) {
                    NodeCounters c = counters(node.id);
                    JSONObject entry = new JSONObject();
                    entry.put("id", node.id);
                    entry.put("name", node.name);
                    entry.put("requests", c.requests.get());
                    entry.put("failures", c.failures.get());
                    entry.put("bytesIn", c.bytesIn.get());
                    entry.put("bytesOut", c.bytesOut.get());
                    entry.put("activeConnections", c.activeConnections.get());
                    long count = c.requests.get();
                    entry.put("avgLatencyMs", count == 0 ? -1 : c.latencyTotalMs.get() / count);
                    entry.put("lastLatencyMs", c.lastLatencyMs.get());
                    distribution.put(entry);
                }
            }
            j.put("distribution", distribution);
            JSONArray alertArray = new JSONArray();
            for (Alert alert : recentAlerts(alertLimit)) alertArray.put(alert.toJson());
            j.put("alerts", alertArray);
        } catch (Exception ignored) {
        }
        return j;
    }

    public void reset() {
        requests.set(0);
        failures.set(0);
        bytesIn.set(0);
        bytesOut.set(0);
        activeConnections.set(0);
        perNode.clear();
        synchronized (this) {
            alerts.clear();
        }
    }
}
