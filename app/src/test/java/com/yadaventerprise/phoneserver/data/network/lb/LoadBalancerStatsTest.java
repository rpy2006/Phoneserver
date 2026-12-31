package com.yadaventerprise.phoneserver.data.network.lb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;

public class LoadBalancerStatsTest {

    @Before
    public void reset() {
        LoadBalancerStats.get().reset();
    }

    @Test
    public void countsOnlyRealTrafficPerNodeAndAggregatesBytesAndLatency() {
        LoadBalancerStats stats = LoadBalancerStats.get();
        stats.beginRequest("node-a");
        stats.endRequest("node-a", 1000, 2000, 40, false);
        stats.beginRequest("node-a");
        stats.endRequest("node-a", 500, 1000, 20, false);
        stats.beginRequest("node-b");
        stats.endRequest("node-b", 100, 300, 60, true);

        JSONObject snapshot = stats.snapshot(
                java.util.Arrays.asList(node("node-a"), node("node-b")), 10);
        assertEquals(3, snapshot.optLong("requestsTotal"));
        assertEquals(1, snapshot.optLong("failuresTotal"));
        assertEquals(1600, snapshot.optLong("bytesIn"));
        assertEquals(3300, snapshot.optLong("bytesOut"));
        assertEquals(0, snapshot.optInt("activeConnections"));

        JSONArray distribution = snapshot.optJSONArray("distribution");
        assertEquals(2, distribution.length());
        JSONObject a = byId(distribution, "node-a");
        JSONObject b = byId(distribution, "node-b");
        assertEquals(2, a.optLong("requests"));
        assertEquals(30, a.optLong("avgLatencyMs"));
        assertEquals(1500, a.optLong("bytesIn"));
        assertEquals(3000, a.optLong("bytesOut"));
        assertEquals(0, a.optLong("failures"));
        assertEquals(1, b.optLong("requests"));
        assertEquals(1, b.optLong("failures"));
        assertEquals(0, stats.counters("node-a").activeConnections.get());
    }

    @Test
    public void alertsAreBoundedAndRedactSensitiveText() {
        LoadBalancerStats stats = LoadBalancerStats.get();
        for (int i = 0; i < 40; i++) {
            stats.recordHealthFailure("node-a",
                    "probe failed Authorization: Bearer super-secret-token-" + i);
        }
        stats.recordNodeUnhealthy("node-a", 3);
        stats.recordNodeRecovered("node-a");
        List<LoadBalancerStats.Alert> alerts = stats.recentAlerts(100);
        assertEquals(30, alerts.size());
        String combined = stats.snapshot(null, 30).optJSONArray("alerts").toString();
        assertFalse(combined.contains("super-secret-token"));
        assertTrue(alerts.get(0).message.contains("recovered"));
    }

    @Test
    public void activeConnectionsNeverGoNegativeWhenEndIsUnmatched() {
        LoadBalancerStats stats = LoadBalancerStats.get();
        stats.endRequest("node-a", 10, 10, 1, false);
        assertEquals(0, stats.snapshot(null, 5).optInt("activeConnections"));
        assertEquals(0, stats.counters("node-a").activeConnections.get());
    }

    private static JSONObject byId(JSONArray array, String id) {
        for (int i = 0; i < array.length(); i++) {
            JSONObject entry = array.optJSONObject(i);
            if (entry != null && id.equals(entry.optString("id"))) return entry;
        }
        throw new AssertionError("missing distribution entry for " + id);
    }

    private static LoadBalancerNode node(String id) {
        LoadBalancerNode n = new LoadBalancerNode();
        n.id = id;
        n.name = id;
        return n;
    }
}
