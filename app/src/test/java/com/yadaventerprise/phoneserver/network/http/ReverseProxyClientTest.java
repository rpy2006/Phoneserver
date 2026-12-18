package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.*;

import com.yadaventerprise.phoneserver.data.network.proxy.ProxyRule;
import java.util.HashMap;
import org.junit.Test;

public class ReverseProxyClientTest {

    private static ProxyRule loopback(int port) {
        ProxyRule rule = new ProxyRule();
        rule.publicHost = "svc.example.com";
        rule.upstreamHost = "127.0.0.1";
        rule.upstreamPort = port;
        return rule;
    }

    @Test
    public void refusesToProxyBackToThisServer() {
        ReverseProxyClient.Result result = ReverseProxyClient.forward(
                loopback(8080), "GET", "/api/v1/network/overview", new byte[0],
                new HashMap<>(), 8080, 0);
        assertEquals(403, result.status);
        assertTrue(result.error.contains("this server"));
    }

    @Test
    public void refusesProxyBackToThisServersHttpsPort() {
        ReverseProxyClient.Result result = ReverseProxyClient.forward(
                loopback(8443), "GET", "/api/v1/network/overview", new byte[0],
                new HashMap<>(), 8080, 8443);
        assertEquals(403, result.status);
        assertTrue(result.error.contains("this server"));
    }

    @Test
    public void refusesAbsoluteFormTarget() {
        ReverseProxyClient.Result result = ReverseProxyClient.forward(
                loopback(9090), "GET", "//evil.example/x", new byte[0],
                new HashMap<>(), 8080, 0);
        assertEquals(400, result.status);
    }

    @Test
    public void refusesDisallowedMethod() {
        ReverseProxyClient.Result result = ReverseProxyClient.forward(
                loopback(9090), "TRACE", "/x", new byte[0], new HashMap<>(), 8080, 0);
        assertEquals(405, result.status);
    }

    @Test
    public void refusesPublicUpstream() {
        ProxyRule rule = loopback(443);
        rule.upstreamHost = "8.8.8.8";
        ReverseProxyClient.Result result = ReverseProxyClient.forward(
                rule, "GET", "/x", new byte[0], new HashMap<>(), 8080, 0);
        assertEquals(403, result.status);
    }
}
