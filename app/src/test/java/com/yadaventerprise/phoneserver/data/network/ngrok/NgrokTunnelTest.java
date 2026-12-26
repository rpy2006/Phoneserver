package com.yadaventerprise.phoneserver.data.network.ngrok;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.network.http.NgrokHostGuard;
import com.yadaventerprise.phoneserver.network.http.SimpleHttpServer;
import java.io.File;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

/** Plain-JVM checks for ngrok token hygiene, config pinning and public-host guards. */
public class NgrokTunnelTest {

    @Test
    public void tokenValidationRejectsEmptyShortAndMalformedValues() {
        assertFalse(NgrokTunnelManager.isValidToken(null));
        assertFalse(NgrokTunnelManager.isValidToken(""));
        assertFalse(NgrokTunnelManager.isValidToken("short-token"));
        assertFalse(NgrokTunnelManager.isValidToken("2abc_def-with space"));
        assertFalse(NgrokTunnelManager.isValidToken("2abc_def=with=equals"));
        assertTrue(NgrokTunnelManager.isValidToken("2aBcD3eF4gH5iJ6kL7mN8oP9qR0sT1uV2wX3yZ4_aBcDeFgHiJkLmNoPqRsTuVwXyZ0123456789"));
    }

    @Test
    public void redactionRemovesTokenAndNeverLeaksCredentialMaterial() {
        String token = "2aBcD3eF4gH5iJ6kL7mN8oP9qR0sT1uV2wX3yZ4";
        String line = "err=NGROK_AUTHTOKEN=" + token + " authtoken: " + token
                + " from 192.0.2.44 token=" + token;
        String out = NgrokTunnelManager.redact(line, token);
        assertFalse(out.contains(token));
        assertFalse(out.contains("192.0.2.44"));
        assertTrue(out.contains("[REDACTED]"));
        assertTrue(out.contains("192.0.*.*"));
    }

    @Test
    public void publicUrlMustBeRemoteHttps() {
        assertTrue(NgrokTunnelManager.validPublicUrl("https://my-app.ngrok-free.dev"));
        assertTrue(NgrokTunnelManager.validPublicUrl("https://my-app.ngrok.app/"));
        assertFalse(NgrokTunnelManager.validPublicUrl("http://my-app.ngrok-free.dev"));
        assertFalse(NgrokTunnelManager.validPublicUrl("https://localhost:4040"));
        assertFalse(NgrokTunnelManager.validPublicUrl("https://192.168.1.10:8080"));
        assertFalse(NgrokTunnelManager.validPublicUrl("https://127.0.0.1:8080"));
        assertFalse(NgrokTunnelManager.validPublicUrl(""));
        assertFalse(NgrokTunnelManager.validPublicUrl(null));
    }

    @Test
    public void hostGuardBlocksAdminOnPublicNgrokHostsOnly() {
        assertTrue(NgrokHostGuard.isNgrokHost("my-app.ngrok-free.dev"));
        assertTrue(NgrokHostGuard.isNgrokHost("eu.ngrok.app:443"));
        assertTrue(NgrokHostGuard.isNgrokHost("abc.eu.ngrok.io"));
        assertFalse(NgrokHostGuard.isNgrokHost("192.168.1.10:8080"));
        assertFalse(NgrokHostGuard.isNgrokHost("localhost"));
        assertFalse(NgrokHostGuard.isNgrokHost("example.com"));

        assertTrue(NgrokHostGuard.shouldBlock(req("my-app.ngrok-free.dev", "/admin")));
        assertTrue(NgrokHostGuard.shouldBlock(req("my-app.ngrok-free.dev", "/api/v1/admin/ngrok/start")));
        assertFalse(NgrokHostGuard.shouldBlock(req("my-app.ngrok-free.dev", "/sites/demo/")));
        assertFalse(NgrokHostGuard.shouldBlock(req("my-app.ngrok-free.dev", "/s/secrettoken")));
        assertFalse(NgrokHostGuard.shouldBlock(req("192.168.1.10:8080", "/admin")));
        assertFalse(NgrokHostGuard.shouldBlock(req("localhost:8080", "/api/v1/admin/capabilities")));

        SimpleHttpServer.Request forwarded = req("127.0.0.1:8080", "/admin");
        forwarded.headers.put("x-forwarded-host", "my-app.ngrok.app");
        assertTrue(NgrokHostGuard.shouldBlock(forwarded));
    }

    @Test
    public void agentConfigForwardsLoopbackAndBlocksAdminPaths() throws Exception {
        File file = File.createTempFile("phoneserver-ngrok-agent", ".yml");
        file.deleteOnExit();
        String yaml = NgrokTunnelManager.writeAgentConfig(file, 8080);
        assertTrue(yaml.contains("version: 3"));
        assertTrue(yaml.contains("web_addr: 127.0.0.1:4040"));
        assertTrue(yaml.contains("update_check: false"));
        assertTrue(yaml.contains("remote_management: false"));
        assertTrue(yaml.contains("url: http://127.0.0.1:8080"));
        assertTrue(yaml.contains("req.url.path.startsWith('/admin')"));
        assertTrue(yaml.contains("req.url.path.startsWith('/api/v1/admin')"));
        assertFalse(yaml.contains("authtoken"));
        assertEquals(yaml, new String(java.nio.file.Files.readAllBytes(file.toPath()),
                java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test
    public void bundledAgentMatchesPinnedSha256() {
        File bundled = new File("src/main/jniLibs/arm64-v8a/" + NgrokTunnelManager.BINARY_NAME);
        if (!bundled.isFile()) bundled = new File("app/src/main/jniLibs/arm64-v8a/" + NgrokTunnelManager.BINARY_NAME);
        assertTrue("bundled ngrok agent missing", bundled.isFile());
        assertEquals(NgrokTunnelManager.BINARY_SHA256, NgrokTunnelManager.sha256(bundled));
    }

    private static SimpleHttpServer.Request req(String host, String path) {
        SimpleHttpServer.Request req = new SimpleHttpServer.Request();
        req.path = path;
        req.method = "GET";
        Map<String, String> headers = new HashMap<>();
        headers.put("host", host);
        req.headers = headers;
        return req;
    }
}
