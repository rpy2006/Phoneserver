package com.yadaventerprise.phoneserver.mcp;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.mcp.McpOriginGuard;
import org.junit.Test;

/** Pure JVM DNS-rebinding/origin validation tests. */
public class McpOriginGuardTest {

    @Test
    public void nativeClientsWithoutOriginAreAllowed() {
        assertTrue(McpOriginGuard.isAllowed(null, ""));
        assertTrue(McpOriginGuard.isAllowed("   ", ""));
    }

    @Test
    public void loopbackOriginsAreAllowedWithoutConfiguration() {
        assertTrue(McpOriginGuard.isAllowed("http://localhost:8080", ""));
        assertTrue(McpOriginGuard.isAllowed("http://127.0.0.1:8080", ""));
        assertTrue(McpOriginGuard.isAllowed("http://[::1]:8443", ""));
    }

    @Test
    public void remoteBrowserOriginRequiresExactConfiguration() {
        assertFalse(McpOriginGuard.isAllowed("https://example.com", ""));
        assertFalse(McpOriginGuard.isAllowed("https://example.com:8443", ""));
        assertTrue(McpOriginGuard.isAllowed("https://example.com:8443",
                "https://localhost:8080,https://example.com:8443"));
        assertFalse(McpOriginGuard.isAllowed("https://example.com",
                "https://example.com:8443"));
        assertFalse(McpOriginGuard.isAllowed("https://evil.example.com",
                "https://example.com"));
    }

    @Test
    public void malformedOrOpaqueOriginsAreRejected() {
        assertFalse(McpOriginGuard.isAllowed("null", "*"));
        assertFalse(McpOriginGuard.isAllowed("file://example.com", "*"));
        assertFalse(McpOriginGuard.isAllowed("https://user@example.com", "*"));
        assertFalse(McpOriginGuard.isAllowed("https://example.com/path", "*"));
        assertFalse(McpOriginGuard.isAllowed("https://example.com?x=1", "*"));
        assertFalse(McpOriginGuard.isAllowed("not a uri", "*"));
    }

    @Test
    public void configuredOriginsNeverAcceptWildcards() {
        assertTrue(McpOriginGuard.isValidConfiguredOrigins(""));
        assertTrue(McpOriginGuard.isValidConfiguredOrigins(null));
        assertTrue(McpOriginGuard.isValidConfiguredOrigins(
                "http://localhost:8080, https://example.com:8443"));
        assertFalse(McpOriginGuard.isValidConfiguredOrigins("*"));
        assertFalse(McpOriginGuard.isValidConfiguredOrigins("http://localhost:8080,*"));
        assertFalse(McpOriginGuard.isValidConfiguredOrigins("https://example.com/path"));
        assertFalse(McpOriginGuard.isValidConfiguredOrigins("https://example.com?x=1"));
        assertFalse(McpOriginGuard.isValidConfiguredOrigins("ftp://example.com"));
        assertFalse(McpOriginGuard.isValidConfiguredOrigins("https://user@example.com"));
    }
}
