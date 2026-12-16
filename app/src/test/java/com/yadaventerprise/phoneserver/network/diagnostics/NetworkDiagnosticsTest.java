package com.yadaventerprise.phoneserver.network.diagnostics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NetworkDiagnosticsTest {

    @Test
    public void onlyLoopbackAndPrivateIpLiteralsAreAllowedForConnectionChecks() {
        assertTrue(NetworkDiagnostics.isAllowedLiteral("127.0.0.1"));
        assertTrue(NetworkDiagnostics.isAllowedLiteral("192.168.1.20"));
        assertTrue(NetworkDiagnostics.isAllowedLiteral("fd00::1"));
        assertFalse(NetworkDiagnostics.isAllowedLiteral("8.8.8.8"));
        assertFalse(NetworkDiagnostics.isAllowedLiteral("169.254.169.254"));
        assertFalse(NetworkDiagnostics.isAllowedLiteral("example.com"));
    }

    @Test
    public void dnsResolvesLoopbackWithoutANetworkConnectionCheck() {
        NetworkDiagnostic result = NetworkDiagnostics.dns("127.0.0.1");
        assertEquals(NetworkDiagnostic.STATUS_PASS, result.status);
        assertTrue(result.detail.contains("127.0.0.1"));
        assertTrue(result.durationMillis >= 0);
    }

    @Test
    public void portAndPingRejectPublicTargetsBeforeOpeningSockets() {
        NetworkDiagnostic port = NetworkDiagnostics.port("8.8.8.8", 8080);
        assertEquals(NetworkDiagnostic.STATUS_ERROR, port.status);
        assertTrue(port.error.contains("not allowed"));

        NetworkDiagnostic ping = NetworkDiagnostics.ping("8.8.8.8");
        assertEquals(NetworkDiagnostic.STATUS_ERROR, ping.status);
        assertTrue(ping.error.contains("not allowed"));
    }

    @Test
    public void httpRejectsCredentialsQueryAndPublicTargets() {
        NetworkDiagnostic credentials = NetworkDiagnostics.http(
                "http://user:pass@127.0.0.1:8080/?token=secret");
        assertEquals(NetworkDiagnostic.STATUS_ERROR, credentials.status);
        assertTrue(credentials.error.contains("credentials"));

        NetworkDiagnostic publicTarget = NetworkDiagnostics.http("http://8.8.8.8/");
        assertEquals(NetworkDiagnostic.STATUS_ERROR, publicTarget.status);
        assertTrue(publicTarget.error.contains("not allowed"));
    }

    @Test
    public void unknownChecksFailExplicitly() {
        NetworkDiagnostic result = NetworkDiagnostics.run(null, "trace", "127.0.0.1", 8080);
        assertEquals(NetworkDiagnostic.STATUS_ERROR, result.status);
        assertEquals("unknown diagnostic type", result.error);
    }
}
