package com.yadaventerprise.phoneserver.data.network.tunnel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Plain-JVM checks for Tailscale link validation and admin-path blocking. */
public class TailscaleLinkTest {

    @Test
    public void tailscaleAddressRange() {
        assertTrue(TailscaleStatus.isTailscaleAddress("100.64.0.1"));
        assertTrue(TailscaleStatus.isTailscaleAddress("100.127.255.254"));
        assertFalse(TailscaleStatus.isTailscaleAddress("100.63.0.1"));
        assertFalse(TailscaleStatus.isTailscaleAddress("100.128.0.1"));
        assertFalse(TailscaleStatus.isTailscaleAddress("192.168.1.10"));
    }

    @Test
    public void normalizeHostAcceptsOnlyTailnetIpsAndDnsNames() {
        assertEquals("100.88.12.34", TailscaleLinkBuilder.normalizeHost(" 100.88.12.34 "));
        assertEquals("phone.tailnet.ts.net", TailscaleLinkBuilder.normalizeHost("Phone.Tailnet.ts.net."));
        assertEquals("", TailscaleLinkBuilder.normalizeHost(""));
        assertEquals("", TailscaleLinkBuilder.normalizeHost("100.88.12.34:8080"));
        assertEquals("", TailscaleLinkBuilder.normalizeHost("http://100.88.12.34"));
        assertEquals("", TailscaleLinkBuilder.normalizeHost("192.168.1.5"));
        assertEquals("", TailscaleLinkBuilder.normalizeHost("localhost"));
        assertEquals("", TailscaleLinkBuilder.normalizeHost("abc.ngrok-free.dev"));
        assertEquals("", TailscaleLinkBuilder.normalizeHost("example.com/../admin"));
    }

    @Test
    public void normalizePathBlocksAdminAndUnsafePaths() {
        assertEquals("/s/TOKEN", TailscaleLinkBuilder.normalizePath("s/TOKEN"));
        assertEquals("/sites/landing/", TailscaleLinkBuilder.normalizePath("/sites/landing/"));
        assertEquals("/s/<token>", TailscaleLinkBuilder.normalizePath("/s/<token>"));
        assertNull(TailscaleLinkBuilder.normalizePath("/admin"));
        assertNull(TailscaleLinkBuilder.normalizePath("admin/settings"));
        assertNull(TailscaleLinkBuilder.normalizePath("/api/v1/admin/ngrok/start"));
        assertNull(TailscaleLinkBuilder.normalizePath("/sites/../secret"));
        assertNull(TailscaleLinkBuilder.normalizePath("/s/TOKEN?raw=1"));
    }

    @Test
    public void linkBuildsHttpUrlOnTailscaleHostAndRejectsAdmin() {
        String base = TailscaleLinkBuilder.baseUrl("100.88.12.34");
        assertEquals("http://100.88.12.34:8080", base);
        assertEquals("http://100.88.12.34:8080/s/TOKEN",
                TailscaleLinkBuilder.link(base, "s/TOKEN"));
        assertEquals("", TailscaleLinkBuilder.link(base, "/admin"));
        assertEquals("", TailscaleLinkBuilder.link("http://192.168.1.5:8080", "/s/TOKEN"));
        assertEquals("", TailscaleLinkBuilder.link("", "/s/TOKEN"));
    }
}
