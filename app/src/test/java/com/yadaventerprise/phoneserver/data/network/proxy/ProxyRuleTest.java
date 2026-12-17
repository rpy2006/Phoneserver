package com.yadaventerprise.phoneserver.data.network.proxy;

import static org.junit.Assert.*;

import org.junit.Test;

public class ProxyRuleTest {

    private static ProxyRule rule(String host, String upstream, int port) {
        ProxyRule rule = new ProxyRule();
        rule.publicHost = host;
        rule.upstreamHost = upstream;
        rule.upstreamPort = port;
        return rule;
    }

    @Test
    public void acceptsPrivateAndLoopbackLiterals() {
        assertNull(rule("svc.example.com", "127.0.0.1", 8081).validate());
        assertNull(rule("svc.example.com", "192.168.1.20", 3000).validate());
        assertNull(rule("svc.example.com", "10.0.0.5", 443).validate());
    }

    @Test
    public void rejectsPublicIpUpstream() {
        ProxyRule rule = rule("svc.example.com", "8.8.8.8", 443);
        assertNotNull(rule.validate());
    }

    @Test
    public void rejectsHostnameUpstream() {
        ProxyRule rule = rule("svc.example.com", "internal.example.com", 443);
        assertNotNull(rule.validate());
    }

    @Test
    public void rejectsBadPortsAndPaths() {
        assertNotNull(rule("svc.example.com", "127.0.0.1", 0).validate());
        assertNotNull(rule("svc.example.com", "127.0.0.1", 70000).validate());
        ProxyRule rule = rule("svc.example.com", "127.0.0.1", 8081);
        rule.pathPrefix = "api";
        assertNotNull(rule.validate());
        rule.pathPrefix = "/api/../secret";
        assertNotNull(rule.validate());
        rule.pathPrefix = "/api";
        assertNull(rule.validate());
    }

    @Test
    public void matchesHostIgnoresCasePortAndTrailingDot() {
        ProxyRule rule = rule("Svc.Example.com", "127.0.0.1", 8081);
        assertTrue(rule.matchesHost("svc.example.com"));
        assertTrue(rule.matchesHost("SVC.EXAMPLE.COM:8080"));
        assertTrue(rule.matchesHost("svc.example.com."));
        assertFalse(rule.matchesHost("other.example.com"));
        rule.enabled = false;
        assertFalse(rule.matchesHost("svc.example.com"));
    }

    @Test
    public void matchesPathPrefix() {
        ProxyRule rule = rule("svc.example.com", "127.0.0.1", 8081);
        assertTrue(rule.matchesPath("/anything"));
        rule.pathPrefix = "/api";
        assertTrue(rule.matchesPath("/api"));
        assertTrue(rule.matchesPath("/api/v1"));
        assertFalse(rule.matchesPath("/apix"));
    }
}
