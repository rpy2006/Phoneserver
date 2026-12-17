package com.yadaventerprise.phoneserver.data.network.ddns;

import static org.junit.Assert.*;

import org.junit.Test;

public class DdnsConfigTest {

    @Test
    public void disabledConfigNeedsNothing() {
        DdnsConfig config = new DdnsConfig();
        assertNull(config.validate());
    }

    @Test
    public void customProviderRequiresHttpsUrl() {
        DdnsConfig config = new DdnsConfig();
        config.enabled = true;
        config.hostname = "home.example.com";
        config.providerId = DdnsProviderRegistry.PROVIDER_CUSTOM;
        assertNotNull(config.validate());

        config.updateUrl = "http://example.com/update";
        assertNotNull(config.validate());

        config.updateUrl = "https://example.com/update?ip={ip}";
        assertNull(config.validate());
    }

    @Test
    public void validatesProviderCredentials() {
        DdnsConfig config = new DdnsConfig();
        config.enabled = true;
        config.hostname = "home.example.com";

        config.providerId = DdnsProviderRegistry.PROVIDER_DUCKDNS;
        assertNotNull(config.validate());
        config.token = "secret";
        assertNull(config.validate());

        config.providerId = DdnsProviderRegistry.PROVIDER_NOIP;
        assertNotNull(config.validate());
        config.username = "user";
        config.password = "pass";
        assertNull(config.validate());
    }

    @Test
    public void rejectsInvalidHostnames() {
        assertFalse(DdnsConfig.isSafeHostname("localhost"));
        assertFalse(DdnsConfig.isSafeHostname("bad host.example.com"));
        assertTrue(DdnsConfig.isSafeHostname("home.example.com"));
    }

    @Test
    public void intervalsAreBounded() {
        assertEquals(5, DdnsConfig.clampInterval(1));
        assertEquals(30, DdnsConfig.clampInterval(30));
        assertEquals(1440, DdnsConfig.clampInterval(99999));
    }

    @Test
    public void safeJsonDoesNotMutateStoredCredentials() {
        DdnsConfig config = new DdnsConfig();
        config.password = "hunter2";
        config.token = "token123";
        assertNotNull(config.toSafeJson());
        assertEquals("hunter2", config.password);
        assertEquals("token123", config.token);
    }

    @Test
    public void duckdnsUrlIsHttpsAndEncoded() throws Exception {
        DdnsConfig config = new DdnsConfig();
        config.hostname = "home.duckdns.org";
        config.token = "tok en";
        String url = DdnsProviderRegistry.get(DdnsProviderRegistry.PROVIDER_DUCKDNS)
                .buildUpdateUrl(config, "203.0.113.5");
        assertTrue(url.startsWith("https://www.duckdns.org/update?"));
        assertTrue(url.contains("domains=home"));
        assertTrue(url.contains("tok+en"));
        assertTrue(url.contains("ip=203.0.113.5"));
    }
}
