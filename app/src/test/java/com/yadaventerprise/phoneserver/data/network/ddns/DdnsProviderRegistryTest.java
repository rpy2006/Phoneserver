package com.yadaventerprise.phoneserver.data.network.ddns;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

public class DdnsProviderRegistryTest {

    @Test
    public void duckDnsBuildsHttpsUrlWithEncodedValues() throws Exception {
        DdnsConfig config = new DdnsConfig();
        config.hostname = "myhost.duckdns.org";
        config.token = "token with space";

        String url = DdnsProviderRegistry.get(DdnsProviderRegistry.PROVIDER_DUCKDNS)
                .buildUpdateUrl(config, "203.0.113.9");

        assertTrue(url.startsWith("https://www.duckdns.org/update?"));
        assertTrue(url.contains("domains=myhost"));
        assertTrue(url.contains("token=token+with+space"));
        assertTrue(url.contains("ip=203.0.113.9"));
    }

    @Test
    public void customProviderReplacesPlaceholdersAndRequiresHttps() throws Exception {
        DdnsConfig config = new DdnsConfig();
        config.hostname = "home.example.test";
        config.token = "abc";
        config.updateUrl = "https://updates.example.test/set?host={hostname}&ip={ip}&token={token}";

        String url = DdnsProviderRegistry.get(DdnsProviderRegistry.PROVIDER_CUSTOM)
                .buildUpdateUrl(config, "198.51.100.4");
        assertTrue(url.contains("host=home.example.test"));
        assertTrue(url.contains("ip=198.51.100.4"));
        assertTrue(url.contains("token=abc"));

        config.updateUrl = "http://updates.example.test/set";
        try {
            DdnsProviderRegistry.get(DdnsProviderRegistry.PROVIDER_CUSTOM)
                    .buildUpdateUrl(config, "198.51.100.4");
            fail("plain HTTP custom update URL must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("HTTPS"));
        }
    }

    @Test
    public void noIpUsesEncodedCredentialsAndHostname() throws Exception {
        DdnsConfig config = new DdnsConfig();
        config.hostname = "myhost.ddns.net";
        config.username = "user name";
        config.password = "p@ss word";

        String url = DdnsProviderRegistry.get(DdnsProviderRegistry.PROVIDER_NOIP)
                .buildUpdateUrl(config, "203.0.113.10");
        assertTrue(url.startsWith("https://user+name:p%40ss+word@"));
        assertTrue(url.contains("hostname=myhost.ddns.net"));
        assertTrue(url.contains("myip=203.0.113.10"));
    }

    @Test
    public void unknownProviderFallsBackToCustom() {
        assertEquals(DdnsProviderRegistry.PROVIDER_CUSTOM,
                DdnsProviderRegistry.get("missing").id());
    }
}
