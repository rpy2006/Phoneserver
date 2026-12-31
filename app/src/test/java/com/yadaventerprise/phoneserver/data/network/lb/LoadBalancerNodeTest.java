package com.yadaventerprise.phoneserver.data.network.lb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class LoadBalancerNodeTest {

    private static LoadBalancerNode node(String host, int port) {
        LoadBalancerNode n = new LoadBalancerNode();
        n.id = "node-test";
        n.name = "Bedroom Phone";
        n.host = host;
        n.port = port;
        n.weight = 3;
        return n;
    }

    @Test
    public void acceptsLanAndTailscaleDestinations() {
        assertNull(node("192.168.1.8", 8080).validate());
        assertNull(node("10.0.0.4", 8080).validate());
        assertNull(node("172.16.5.6", 8443).validate());
        assertNull(node("100.96.2.15", 8080).validate());
        assertNull(node("phone-b.tailnet.ts.net", 8080).validate());
        assertEquals("http://192.168.1.8:8080", node("192.168.1.8", 8080).baseUrl());
    }

    @Test
    public void rejectsSsrfAndSelfForwardingDestinations() {
        assertNotNull(node("0.0.0.0", 8080).validate());
        assertNotNull(node("127.0.0.1", 8080).validate());
        assertNotNull(node("169.254.1.1", 8080).validate());
        assertNotNull(node("8.8.8.8", 8080).validate());
        assertNotNull(node("224.0.0.1", 8080).validate());
        assertNotNull(node("::1", 8080).validate());
        assertNotNull(node("localhost", 8080).validate());
        assertNotNull(node("evil.example.com", 8080).validate());
        assertNotNull(node("192.168.1.8", 0).validate());
        assertNotNull(node("192.168.1.8", 8080).validate(8080, 8443));
        assertNotNull(node("192.168.1.8", 8443).validate(8080, 8443));
        LoadBalancerNode heavy = node("192.168.1.8", 8080);
        heavy.weight = 99;
        assertNotNull(heavy.validate());
    }

    @Test
    public void safeJsonNeverCarriesCredentials() throws Exception {
        LoadBalancerNode n = node("192.168.1.8", 8080);
        String json = n.toSafeJson().toString();
        assertNull(n.toSafeJson().opt("secret"));
        assertNull(n.toSafeJson().opt("secretEncrypted"));
        assertEquals("healthy", LoadBalancerNode.fromJson(n.toJson().put("healthStatus", "healthy")).healthStatus);
    }
}
