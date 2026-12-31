package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerConfig;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerNode;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerStats;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Before;
import org.junit.Test;

public class LoadBalancerGatewayRoutingTest {

    private static LoadBalancerNode node(String id, int weight, int cpu, int ram,
                                         int connections, long latencyMs) {
        LoadBalancerNode n = new LoadBalancerNode();
        n.id = id;
        n.name = id;
        n.host = "192.168.1.20";
        n.port = 8080;
        n.weight = weight;
        n.healthStatus = LoadBalancerNode.HEALTHY;
        n.cpuPercent = cpu;
        n.ramPercent = ram;
        n.activeConnections = connections;
        n.responseTimeMs = latencyMs;
        return n;
    }

    @Before
    public void resetStats() {
        LoadBalancerStats.get().reset();
    }

    @Test
    public void selectsOnlyEnabledHealthyNonOverloadedNodes() {
        LoadBalancerNode a = node("a", 1, 10, 20, 0, 5);
        LoadBalancerNode b = node("b", 1, 10, 20, 0, 5);
        b.enabled = false;
        LoadBalancerNode c = node("c", 1, 10, 20, 0, 5);
        c.healthStatus = LoadBalancerNode.UNHEALTHY;
        LoadBalancerNode d = node("d", 1, 10, 20, 0, 5);
        LoadBalancerConfig config = new LoadBalancerConfig();
        config.maxActiveConnections = 32;
        List<LoadBalancerNode> nodes = Arrays.asList(a, b, c, d);
        assertEquals("a", LoadBalancerGateway.selectNode(nodes, config,
                Collections.emptySet(), new AtomicLong(0)).id);
        assertEquals("d", LoadBalancerGateway.selectNode(nodes, config,
                new HashSet<>(Collections.singletonList("a")), new AtomicLong(0)).id);
        assertNull(LoadBalancerGateway.selectNode(nodes, config,
                new HashSet<>(Arrays.asList("a", "d")), new AtomicLong(0)));
    }

    @Test
    public void roundRobinAndWeightedDistributeDeterministically() {
        LoadBalancerNode a = node("a", 1, 10, 10, 0, 5);
        LoadBalancerNode b = node("b", 3, 10, 10, 0, 5);
        LoadBalancerConfig config = new LoadBalancerConfig();
        config.maxActiveConnections = 32;

        config.policy = LoadBalancerConfig.POLICY_ROUND_ROBIN;
        AtomicLong rrCounter = new AtomicLong();
        assertEquals("a", LoadBalancerGateway.selectNode(Arrays.asList(a, b), config,
                Collections.emptySet(), rrCounter).id);
        assertEquals("b", LoadBalancerGateway.selectNode(Arrays.asList(a, b), config,
                Collections.emptySet(), rrCounter).id);
        assertEquals("a", LoadBalancerGateway.selectNode(Arrays.asList(a, b), config,
                Collections.emptySet(), rrCounter).id);

        config.policy = LoadBalancerConfig.POLICY_WEIGHTED;
        AtomicLong weightedCounter = new AtomicLong();
        int aCount = 0;
        for (int i = 0; i < 16; i++) {
            if ("a".equals(LoadBalancerGateway.selectNode(Arrays.asList(a, b), config,
                    Collections.emptySet(), weightedCounter).id)) aCount++;
        }
        assertEquals(4, aCount);
    }

    @Test
    public void leastConnectionsAndLoadAwareAvoidBusyNodes() {
        LoadBalancerNode idle = node("idle", 1, 15, 20, 0, 10);
        LoadBalancerNode busy = node("busy", 10, 10, 10, 12, 5);
        LoadBalancerConfig config = new LoadBalancerConfig();
        config.maxActiveConnections = 32;

        config.policy = LoadBalancerConfig.POLICY_LEAST_CONNECTIONS;
        assertEquals("idle", LoadBalancerGateway.selectNode(Arrays.asList(busy, idle), config,
                Collections.emptySet(), new AtomicLong()).id);

        // Weight expresses node capacity: a lightly loaded 10-weight node may
        // still beat an idle 1-weight node under weighted load-aware routing.
        config.policy = LoadBalancerConfig.POLICY_LOAD_AWARE;
        assertEquals("busy", LoadBalancerGateway.selectNode(Arrays.asList(busy, idle), config,
                Collections.emptySet(), new AtomicLong()).id);
        busy.weight = 1;
        assertEquals("idle", LoadBalancerGateway.selectNode(Arrays.asList(busy, idle), config,
                Collections.emptySet(), new AtomicLong()).id);

        LoadBalancerNode overloaded = node("overloaded", 10, 96, 40, 0, 5);
        LoadBalancerNode normal = node("normal", 1, 12, 30, 0, 80);
        assertEquals("normal", LoadBalancerGateway.selectNode(Arrays.asList(overloaded, normal),
                config, Collections.emptySet(), new AtomicLong()).id);
        assertTrue(LoadBalancerGateway.loadScore(overloaded, 32, LoadBalancerStats.get())
                > LoadBalancerGateway.loadScore(idle, 32, LoadBalancerStats.get()));
    }

    @Test
    public void gateAllowsOnlyConfiguredHostsAndNeverProxiesManagementRoutes() {
        LoadBalancerConfig config = new LoadBalancerConfig();
        assertFalse(LoadBalancerGateway.isAllowedHost("192.168.1.8:8080", config));
        config.allowedHosts.add("192.168.1.8");
        assertTrue(LoadBalancerGateway.isAllowedHost("192.168.1.8:8080", config));
        assertFalse(LoadBalancerGateway.isAllowedHost("evil.example.com", config));
        assertFalse(LoadBalancerGateway.isAllowedHost(null, config));

        assertTrue(LoadBalancerGateway.isManagementPath("/api/v1/cluster/gateway/status"));
        assertTrue(LoadBalancerGateway.isManagementPath("/api/v1/admin/overview"));
        assertTrue(LoadBalancerGateway.isManagementPath("/api/pair"));
        assertFalse(LoadBalancerGateway.isManagementPath("/files/report.pdf"));
        assertFalse(LoadBalancerGateway.isManagementPath("/api/v1/cluster/node/health"));
    }

    @Test
    public void forwarderRejectsUnsafeTargetsAndDetectsWebSocketUpgrade() {
        assertNull(LoadBalancerForwarder.validateTarget("/files/report.pdf?token=x"));
        assertNotNull(LoadBalancerForwarder.validateTarget("http://evil.example.com/"));
        assertNotNull(LoadBalancerForwarder.validateTarget("/bad\\path"));
        assertNotNull(LoadBalancerForwarder.validateTarget("/bad\r\nHeader: x"));

        Map<String, String> headers = new HashMap<>();
        headers.put("Upgrade", "websocket");
        headers.put("Connection", "Upgrade");
        assertTrue(LoadBalancerForwarder.isWebSocketUpgrade(headers));
        headers.put("Connection", "keep-alive");
        assertFalse(LoadBalancerForwarder.isWebSocketUpgrade(headers));
    }
}
