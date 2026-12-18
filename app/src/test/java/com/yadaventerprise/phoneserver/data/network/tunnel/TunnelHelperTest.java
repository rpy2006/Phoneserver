package com.yadaventerprise.phoneserver.data.network.tunnel;

import static org.junit.Assert.*;

import org.junit.Test;

public class TunnelHelperTest {

    @Test
    public void detectsTailscaleAddresses() {
        assertTrue(TailscaleStatus.isTailscaleAddress("100.64.0.1"));
        assertTrue(TailscaleStatus.isTailscaleAddress("100.127.255.254"));
        assertFalse(TailscaleStatus.isTailscaleAddress("100.128.0.1"));
        assertFalse(TailscaleStatus.isTailscaleAddress("192.168.1.2"));
        assertFalse(TailscaleStatus.isTailscaleAddress("not-an-ip"));
    }

    @Test
    public void detectsTailscaleInterfaceName() {
        assertTrue(TailscaleStatus.isTailscaleInterface("tailscale0"));
        assertTrue(TailscaleStatus.isTailscaleInterface("TAILSCALE1"));
        assertFalse(TailscaleStatus.isTailscaleInterface("wlan0"));
        assertFalse(TailscaleStatus.isTailscaleInterface(null));
    }

    @Test
    public void normalizesMagicDnsSuffix() {
        assertEquals("ts.net", MagicDns.normalizeSuffix(".TS.NET."));
        assertEquals("tail.example.com", MagicDns.normalizeSuffix("tail.example.com"));
        assertEquals(MagicDns.DEFAULT_SUFFIX, MagicDns.normalizeSuffix("bad suffix"));
    }

    @Test
    public void restrictsMagicDnsLookupsToConfiguredSuffix() {
        assertTrue(MagicDns.isAllowedName("phone.ts.net", "ts.net"));
        assertTrue(MagicDns.isAllowedName("PHONE.TS.NET.", "ts.net"));
        assertFalse(MagicDns.isAllowedName("example.com", "ts.net"));
        assertFalse(MagicDns.isAllowedName("phone.ts.net.evil.com", "ts.net"));
        assertFalse(MagicDns.isAllowedName("evilts.net", "ts.net"));
    }

    @Test
    public void clientLabelsAreStable() {
        assertEquals("Tailscale", TunnelClientDetector.label(TunnelClientDetector.TAILSCALE_PACKAGE));
        assertEquals("WireGuard", TunnelClientDetector.label(TunnelClientDetector.WIREGUARD_PACKAGE));
    }
}
