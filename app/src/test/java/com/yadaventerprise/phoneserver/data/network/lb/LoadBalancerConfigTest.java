package com.yadaventerprise.phoneserver.data.network.lb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.json.JSONObject;
import org.junit.Test;

public class LoadBalancerConfigTest {

    @Test
    public void validatesPoliciesAndClampsConfigBounds() throws Exception {
        assertFalse(LoadBalancerConfig.isValidPolicy("random"));
        assertTrue(LoadBalancerConfig.isValidPolicy(LoadBalancerConfig.POLICY_ROUND_ROBIN));
        assertTrue(LoadBalancerConfig.isValidPolicy(LoadBalancerConfig.POLICY_LEAST_CONNECTIONS));
        assertTrue(LoadBalancerConfig.isValidPolicy(LoadBalancerConfig.POLICY_WEIGHTED));
        assertTrue(LoadBalancerConfig.isValidPolicy(LoadBalancerConfig.POLICY_LOAD_AWARE));

        JSONObject raw = new JSONObject();
        raw.put("policy", "unknown");
        raw.put("healthIntervalMs", 1);
        raw.put("failureThreshold", 99);
        raw.put("connectTimeoutMs", 0);
        raw.put("readTimeoutMs", 999999);
        raw.put("maxRetries", 20);
        raw.put("maxActiveConnections", 9999);
        raw.put("allowedHosts", new org.json.JSONArray().put("192.168.1.8:8080").put("bad/host"));
        LoadBalancerConfig config = LoadBalancerConfig.fromJson(raw);
        assertEquals(LoadBalancerConfig.POLICY_ROUND_ROBIN, config.policy);
        assertEquals(LoadBalancerConfig.MIN_HEALTH_INTERVAL_MS, config.healthIntervalMs);
        assertEquals(LoadBalancerConfig.MAX_FAILURE_THRESHOLD, config.failureThreshold);
        assertEquals(LoadBalancerConfig.MIN_TIMEOUT_MS, config.connectTimeoutMs);
        assertEquals(LoadBalancerConfig.MAX_TIMEOUT_MS, config.readTimeoutMs);
        assertEquals(LoadBalancerConfig.MAX_RETRIES, config.maxRetries);
        assertEquals(LoadBalancerConfig.MAX_ACTIVE_CONNECTIONS, config.maxActiveConnections);
        assertEquals(1, config.allowedHosts.size());
        assertEquals("192.168.1.8", config.allowedHosts.get(0));
        assertFalse(config.gatewayEnabled);
    }

    @Test
    public void retriesOnlySafeIdempotentRequests() {
        Map<String, String> none = new HashMap<>();
        assertTrue(LoadBalancerConfig.isSafeRetryable("GET", none));
        assertTrue(LoadBalancerConfig.isSafeRetryable("HEAD", none));
        assertTrue(LoadBalancerConfig.isSafeRetryable("OPTIONS", none));
        assertFalse(LoadBalancerConfig.isSafeRetryable("POST", none));
        assertFalse(LoadBalancerConfig.isSafeRetryable("PATCH", none));
        assertFalse(LoadBalancerConfig.isSafeRetryable("PUT", none));
        assertFalse(LoadBalancerConfig.isSafeRetryable("DELETE", none));

        Map<String, String> keyed = new HashMap<>();
        keyed.put("Idempotency-Key", "abc123");
        assertTrue(LoadBalancerConfig.isSafeRetryable("PUT", keyed));
        assertTrue(LoadBalancerConfig.isSafeRetryable("DELETE", keyed));
        assertFalse(LoadBalancerConfig.isSafeRetryable("POST", keyed));
    }
}
