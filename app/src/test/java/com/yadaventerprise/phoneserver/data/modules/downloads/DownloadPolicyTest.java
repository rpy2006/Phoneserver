package com.yadaventerprise.phoneserver.data.modules.downloads;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import org.junit.Test;

public class DownloadPolicyTest {

    @Test
    public void acceptsPlainHttpAndHttps() {
        assertEquals("https://example.com/file.zip",
                DownloadPolicy.validateUrl("https://example.com/file.zip"));
        assertEquals("http://example.org:8080/a.bin",
                DownloadPolicy.validateUrl("http://example.org:8080/a.bin"));
    }

    @Test
    public void rejectsNonHttpSchemesAndCredentials() {
        String[] rejected = new String[]{
                "file:///etc/passwd",
                "ftp://example.com/file",
                "javascript:alert(1)",
                "https://user:pass@example.com/file",
                "",
                "https://"
        };
        for (String url : rejected) {
            try {
                DownloadPolicy.validateUrl(url);
                fail("expected rejection: " + url);
            } catch (IllegalArgumentException expected) {
                // expected
            }
        }
    }

    @Test
    public void rejectsLocalAndMetadataHosts() {
        String[] blocked = new String[]{
                "http://localhost/file",
                "http://127.0.0.1/file",
                "http://[::1]/file",
                "http://169.254.169.254/latest/meta-data/",
                "http://metadata.google.internal/computeMetadata/v1/",
                "http://0.0.0.0/file",
                "http://[::ffff:127.0.0.1]/file"
        };
        for (String url : blocked) {
            assertTrue("expected literal host block: " + url, validateUrlThrows(url));
        }
    }

    @Test
    public void derivesSafeFilenames() {
        assertEquals("photo.jpg", DownloadPolicy.safeName("", "https://example.com/pics/photo.jpg"));
        assertEquals("report.pdf", DownloadPolicy.safeName("../report.pdf", "https://example.com/x"));
        assertFalse(DownloadPolicy.safeName("../../evil", "https://example.com/x").contains("/"));
        assertFalse(DownloadPolicy.safeName(".hidden", "https://example.com/x").startsWith("."));
        assertTrue(DownloadPolicy.safeName("", "https://example.com/").length() <= DownloadPolicy.MAX_NAME_LENGTH);
    }

    @Test
    public void resolvesDestinationInsideRootOnly() {
        File root = new File("/tmp/phoneserver-downloads");
        assertEquals(new File(root, "a/b"), DownloadPolicy.resolveDestination(root, "a/b"));
        assertEquals(root, DownloadPolicy.resolveDestination(root, ""));
        assertNull(DownloadPolicy.resolveDestination(root, "../outside"));
        assertNull(DownloadPolicy.resolveDestination(root, "a/../../outside"));
        assertEquals(new File(root, "etc/passwd"), DownloadPolicy.resolveDestination(root, "/etc/passwd"));
        assertNotNull(DownloadPolicy.resolveDestination(root, "Photos/2026"));
    }

    @Test
    public void rejectsBlockedAddresses() throws Exception {
        assertTrue(DownloadPolicy.isBlockedAddress(java.net.InetAddress.getByName("127.0.0.1")));
        assertTrue(DownloadPolicy.isBlockedAddress(java.net.InetAddress.getByName("169.254.169.254")));
        assertTrue(DownloadPolicy.isBlockedAddress(java.net.InetAddress.getByName("::1")));
        assertFalse(DownloadPolicy.isBlockedAddress(java.net.InetAddress.getByName("93.184.216.34")));
    }

    private static boolean validateUrlThrows(String url) {
        try {
            DownloadPolicy.validateUrl(url);
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }
}
