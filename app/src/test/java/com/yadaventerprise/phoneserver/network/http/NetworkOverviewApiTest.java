package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class NetworkOverviewApiTest {

    @Test
    public void publicAddressKindUsesConfiguredOriginWithoutDnsLookup() {
        assertEquals("none", NetworkOverviewApi.publicAddressKind(""));
        assertEquals("none", NetworkOverviewApi.publicAddressKind(null));
        assertEquals("hostname", NetworkOverviewApi.publicAddressKind("https://example.com:8443"));
        assertEquals("private", NetworkOverviewApi.publicAddressKind("https://192.168.1.20:8443"));
        assertEquals("public", NetworkOverviewApi.publicAddressKind("https://8.8.8.8"));
    }
}
