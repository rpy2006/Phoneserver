package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.security.AdminSessionStore;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AdminApiTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Context context;

    @Before
    public void setUp() throws Exception {
        DataTestSupport.assumeRobolectricRuntimeSupported();
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.getRoot());
        ContentStore.setPassword(context, "secret-pass");
        AdminSessionStore.reset();
    }

    @Test
    public void sessionReportsUnauthenticatedWithoutCookie() throws Exception {
        SimpleHttpServer.Request req = req("GET", "/api/v1/admin/auth/session", new HashMap<String, String>(), null);
        Response res = handle(req);
        assertEquals(200, res.status);
        JSONObject json = new JSONObject(res.body);
        assertFalse(json.optBoolean("authenticated", true));
    }

    @Test
    public void loginRejectsWrongPassword() throws Exception {
        SimpleHttpServer.Request req = req("POST", "/api/v1/admin/auth/login", jsonHeaders(), "{\"password\":\"wrong\"}".getBytes(StandardCharsets.UTF_8));
        Response res = handle(req);
        assertEquals(401, res.status);
        JSONObject json = new JSONObject(res.body);
        assertEquals("invalid password", json.optString("error"));
    }

    @Test
    public void loginSetsSessionCookieAndOverviewRequiresSession() throws Exception {
        SimpleHttpServer.Request loginReq = req("POST", "/api/v1/admin/auth/login", jsonHeaders(), "{\"password\":\"secret-pass\"}".getBytes(StandardCharsets.UTF_8));
        Response login = handle(loginReq);
        assertEquals(200, login.status);
        JSONObject loginJson = new JSONObject(login.body);
        assertTrue(loginJson.optBoolean("authenticated"));
        assertNotNull(loginJson.optString("csrfToken", null));
        String cookie = extractCookie(login.headers, AdminApi.SESSION_COOKIE);
        assertNotNull(cookie);

        // overview without session
        Response denied = handle(req("GET", "/api/v1/admin/overview", new HashMap<String, String>(), null));
        assertEquals(401, denied.status);

        // overview with session
        Map<String, String> authHeaders = new HashMap<String, String>();
        authHeaders.put("cookie", AdminApi.SESSION_COOKIE + "=" + cookie);
        Response ok = handle(req("GET", "/api/v1/admin/overview", authHeaders, null));
        assertEquals(200, ok.status);
        JSONObject overview = new JSONObject(ok.body);
        assertTrue(overview.has("server"));
        assertTrue(overview.has("requests"));
        assertTrue(overview.has("resources"));
        assertTrue(overview.has("security"));
    }

    @Test
    public void unsafeAdminApiRequestRequiresCsrfWhenUsingSessionCookie() throws Exception {
        SimpleHttpServer.Request loginReq = req("POST", "/api/v1/admin/auth/login", jsonHeaders(), "{\"password\":\"secret-pass\"}".getBytes(StandardCharsets.UTF_8));
        Response login = handle(loginReq);
        String cookie = extractCookie(login.headers, AdminApi.SESSION_COOKIE);
        JSONObject loginJson = new JSONObject(login.body);
        String csrf = loginJson.optString("csrfToken");

        Map<String, String> headers = jsonHeaders();
        headers.put("cookie", AdminApi.SESSION_COOKIE + "=" + cookie);
        // No CSRF header: should be rejected by the generic API auth gate.
        Response denied = handle(req("POST", "/api/v1/system/stop", headers, "{}".getBytes(StandardCharsets.UTF_8)));
        assertEquals(403, denied.status);

        headers.put("x-admin-csrf", csrf);
        headers.put("origin", "http://localhost");
        headers.put("host", "localhost");
        Response allowed = handle(req("POST", "/api/v1/system/stop", headers, "{}".getBytes(StandardCharsets.UTF_8)));
        // It may fail due to server not running/business logic, but must not fail with CSRF/auth error.
        assertTrue("expected non-auth failure but got " + allowed.status + " body=" + allowed.body,
                allowed.status != 401 && allowed.status != 403);
    }

    @Test
    public void allAdminSectionsReturnRealDataWithoutSecrets() throws Exception {
        Map<String, String> auth = loginAndHeaders();
        String[] sections = {"infrastructure", "storage", "network", "security", "developer",
                "automation", "ai", "backups", "applications", "analytics", "activity"};
        for (String section : sections) {
            Response res = handle(req("GET", "/api/v1/admin/sections/" + section, auth, null));
            assertEquals("section " + section + " status=" + res.status + " body=" + res.body, 200, res.status);
            JSONObject json = new JSONObject(res.body);
            assertEquals(section, json.optString("section"));
            assertTrue("cards missing for " + section, json.has("cards"));
            assertTrue("blocks missing for " + section, json.has("blocks"));
            assertFalse("must not expose tokenHash: " + section, res.body.contains("tokenHash"));
            assertFalse("must not expose csrfToken: " + section, res.body.contains("csrfToken"));
            assertFalse("must not expose passwordHash: " + section, res.body.contains("passwordHash"));
            assertFalse("must not expose secretEncrypted: " + section, res.body.contains("secretEncrypted"));
        }
        assertEquals(404, handle(req("GET", "/api/v1/admin/sections/does-not-exist", auth, null)).status);
    }

    @Test
    public void capabilitiesExposeImplementedSectionsAndCommandsOnly() throws Exception {
        Map<String, String> auth = loginAndHeaders();
        Response res = handle(req("GET", "/api/v1/admin/capabilities", auth, null));
        assertEquals(200, res.status);
        JSONObject json = new JSONObject(res.body);
        assertEquals(11, json.getJSONArray("sections").length());
        for (int i = 0; i < json.getJSONArray("commands").length(); i++) {
            JSONObject c = json.getJSONArray("commands").getJSONObject(i);
            assertTrue("command must be implemented: " + c, c.optBoolean("implemented"));
            assertNotNull("command must have a category: " + c, c.optString("category", null));
        }
    }

    @Test
    public void adminSecurityActionsEnforceCsrfAndValidateIpRules() throws Exception {
        Map<String, String> auth = loginAndHeaders();
        String body = "{\"value\":\"192.0.2.10\",\"minutes\":30,\"reason\":\"test\"}";

        Map<String, String> noCsrf = new HashMap<String, String>(auth);
        noCsrf.put("content-type", "application/json");
        assertEquals(403, handle(req("POST", "/api/v1/admin/security/block-ip", noCsrf,
                body.getBytes(StandardCharsets.UTF_8))).status);

        assertEquals(400, handle(req("POST", "/api/v1/admin/security/block-ip", auth,
                "{\"value\":\"not-an-ip\"}".getBytes(StandardCharsets.UTF_8))).status);

        Response blocked = handle(req("POST", "/api/v1/admin/security/block-ip", auth,
                body.getBytes(StandardCharsets.UTF_8)));
        assertEquals(200, blocked.status);
        assertEquals("192.0.*.*", new JSONObject(blocked.body).optString("value"));

        Response scan = handle(req("POST", "/api/v1/admin/security/scan", auth, "{}".getBytes(StandardCharsets.UTF_8)));
        assertEquals(200, scan.status);
        assertTrue(new JSONObject(scan.body).has("score"));
    }

    @Test
    public void revokeOtherAdminSessionsKeepsCurrentSessionUsable() throws Exception {
        Map<String, String> first = loginAndHeaders();
        Map<String, String> second = loginAndHeaders();
        Response revoked = handle(req("POST", "/api/v1/admin/security/revoke-sessions", second,
                "{}".getBytes(StandardCharsets.UTF_8)));
        assertEquals(200, revoked.status);
        assertEquals(1, new JSONObject(revoked.body).optInt("revoked"));
        assertEquals(401, handle(req("GET", "/api/v1/admin/overview", first, null)).status);
        assertEquals(200, handle(req("GET", "/api/v1/admin/overview", second, null)).status);
    }

    @Test
    public void unauthenticatedAdminEndpointsAreRejected() throws Exception {
        assertEquals(401, handle(req("GET", "/api/v1/admin/overview", new HashMap<String, String>(), null)).status);
        assertEquals(401, handle(req("GET", "/api/v1/admin/capabilities", new HashMap<String, String>(), null)).status);
        assertEquals(401, handle(req("GET", "/api/v1/admin/sections/security", new HashMap<String, String>(), null)).status);
        Map<String, String> headers = jsonHeaders();
        assertEquals(401, handle(req("POST", "/api/v1/admin/security/scan", headers,
                "{}".getBytes(StandardCharsets.UTF_8))).status);
    }

    @Test
    public void logoutRequiresCsrfWhenSignedIn() throws Exception {
        Map<String, String> auth = loginAndHeaders();
        Map<String, String> noCsrf = new HashMap<String, String>(auth);
        noCsrf.remove("x-admin-csrf");
        assertEquals(403, handle(req("POST", "/api/v1/admin/auth/logout", noCsrf,
                "{}".getBytes(StandardCharsets.UTF_8))).status);
        assertEquals(200, handle(req("GET", "/api/v1/admin/overview", auth, null)).status);
        assertEquals(200, handle(req("POST", "/api/v1/admin/auth/logout", auth,
                "{}".getBytes(StandardCharsets.UTF_8))).status);
        assertEquals(401, handle(req("GET", "/api/v1/admin/overview", auth, null)).status);
    }

    @Test
    public void overviewRedactsNetworkAddressesAndConnectionDetails() throws Exception {
        Map<String, String> auth = loginAndHeaders();
        Response res = handle(req("GET", "/api/v1/admin/overview", auth, null));
        assertEquals(200, res.status);
        JSONObject overview = new JSONObject(res.body);
        JSONObject network = overview.getJSONObject("network");
        Object local = network.opt("localAddress");
        if (local != JSONObject.NULL) {
            assertFalse("local address must be masked: " + local, String.valueOf(local).matches(".*\\b\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\b.*"));
        }
        for (int i = 0; i < network.getJSONArray("addresses").length(); i++) {
            String addr = network.getJSONArray("addresses").getJSONObject(i).optString("address", "");
            assertFalse("address must be masked: " + addr, addr.matches(".*\\b\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\b.*"));
        }
        JSONObject connections = overview.getJSONObject("connections");
        for (String key : new String[] {"active", "recent"}) {
            for (int i = 0; i < connections.getJSONArray(key).length(); i++) {
                JSONObject c = connections.getJSONArray(key).getJSONObject(i);
                String ip = c.optString("ip", "");
                assertFalse("connection IP must be masked: " + ip,
                        ip.matches(".*\\b\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\b.*"));
                assertFalse("connection path must not carry query secrets: " + c.optString("path", ""),
                        c.optString("path", "").contains("token="));
            }
        }
    }

    @Test
    public void securitySectionExposesImplementedActionsAndInputs() throws Exception {
        Map<String, String> auth = loginAndHeaders();
        Response res = handle(req("GET", "/api/v1/admin/sections/security", auth, null));
        assertEquals(200, res.status);
        JSONObject actions = null;
        org.json.JSONArray blocks = new JSONObject(res.body).getJSONArray("blocks");
        for (int i = 0; i < blocks.length(); i++) {
            JSONObject b = blocks.getJSONObject(i);
            if ("actions".equals(b.optString("type"))) actions = b;
        }
        assertNotNull("actions block missing", actions);
        Map<String, JSONObject> byId = new HashMap<String, JSONObject>();
        for (int i = 0; i < actions.getJSONArray("actions").length(); i++) {
            JSONObject a = actions.getJSONArray("actions").getJSONObject(i);
            assertTrue(a.optBoolean("implemented"));
            byId.put(a.optString("id"), a);
        }
        assertTrue(byId.containsKey("security-scan"));
        assertTrue(byId.containsKey("security-block-ip"));
        assertTrue(byId.containsKey("security-unblock-ip"));
        assertEquals(3, byId.get("security-block-ip").getJSONArray("inputs").length());
        assertEquals(1, byId.get("security-unblock-ip").getJSONArray("inputs").length());
    }

    @Test
    public void unblockIpValidatesRuleAndRemovesStoredRule() throws Exception {
        Map<String, String> auth = loginAndHeaders();
        assertEquals(200, handle(req("POST", "/api/v1/admin/security/block-ip", auth,
                "{\"value\":\"192.0.2.10\",\"minutes\":30}".getBytes(StandardCharsets.UTF_8))).status);
        assertEquals(400, handle(req("POST", "/api/v1/admin/security/unblock-ip", auth,
                "{\"value\":\"not-an-ip\"}".getBytes(StandardCharsets.UTF_8))).status);
        assertEquals(200, handle(req("POST", "/api/v1/admin/security/unblock-ip", auth,
                "{\"value\":\"192.0.2.10\"}".getBytes(StandardCharsets.UTF_8))).status);
        Response section = handle(req("GET", "/api/v1/admin/sections/security", auth, null));
        assertEquals(200, section.status);
        assertFalse(section.body.contains("192.0.*.*"));
    }

    @Test
    public void capabilitiesFilterUnavailableStateCommands() throws Exception {
        Map<String, String> auth = loginAndHeaders();
        JSONObject caps = new JSONObject(handle(req("GET", "/api/v1/admin/capabilities", auth, null)).body);
        Map<String, JSONObject> byId = new HashMap<String, JSONObject>();
        for (int i = 0; i < caps.getJSONArray("commands").length(); i++) {
            JSONObject c = caps.getJSONArray("commands").getJSONObject(i);
            assertTrue(c.optBoolean("implemented"));
            byId.put(c.optString("id"), c);
        }
        assertFalse("server-stop must be unavailable while server is stopped", byId.get("server-stop").optBoolean("available"));
        assertTrue("server-start must be available while server is stopped", byId.get("server-start").optBoolean("available"));
        assertFalse("session revocation must be unavailable with one session",
                byId.get("security-revoke-sessions").optBoolean("available"));
    }

    private Map<String, String> loginAndHeaders() throws Exception {
        Response login = handle(req("POST", "/api/v1/admin/auth/login", jsonHeaders(),
                "{\"password\":\"secret-pass\"}".getBytes(StandardCharsets.UTF_8)));
        assertEquals(200, login.status);
        JSONObject json = new JSONObject(login.body);
        String cookie = extractCookie(login.headers, AdminApi.SESSION_COOKIE);
        assertNotNull(cookie);
        Map<String, String> h = jsonHeaders();
        h.put("cookie", AdminApi.SESSION_COOKIE + "=" + cookie);
        h.put("x-admin-csrf", json.optString("csrfToken"));
        h.put("origin", "http://localhost");
        h.put("host", "localhost");
        return h;
    }

    private static Map<String, String> jsonHeaders() {
        Map<String, String> h = new HashMap<String, String>();
        h.put("content-type", "application/json");
        return h;
    }

    private static SimpleHttpServer.Request req(String method, String path, Map<String, String> headers, byte[] body) {
        SimpleHttpServer.Request r = new SimpleHttpServer.Request();
        r.method = method;
        r.path = path;
        r.headers = headers;
        r.body = body == null ? new byte[0] : body;
        r.remoteIp = "127.0.0.1";
        r.secure = false;
        return r;
    }

    private static Response handle(SimpleHttpServer.Request req) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataApi.handle(RuntimeEnvironment.getApplication(), req, out);
        return Response.parse(out.toByteArray());
    }

    private static String extractCookie(String headers, String name) {
        if (headers == null) return null;
        for (String line : headers.split("\\r?\\n")) {
            if (line.toLowerCase().startsWith("set-cookie:")) {
                String value = line.substring("set-cookie:".length()).trim();
                String prefix = name + "=";
                if (value.startsWith(prefix)) {
                    int semi = value.indexOf(';');
                    String cookie = semi >= 0 ? value.substring(prefix.length(), semi) : value.substring(prefix.length());
                    return cookie;
                }
            }
        }
        return null;
    }

    private static final class Response {
        final int status;
        final String headers;
        final String body;
        Response(int status, String headers, String body) { this.status = status; this.headers = headers; this.body = body; }
        static Response parse(byte[] bytes) {
            String raw = new String(bytes, StandardCharsets.UTF_8);
            int sep = raw.indexOf("\r\n\r\n");
            String head = sep >= 0 ? raw.substring(0, sep) : raw;
            String body = sep >= 0 ? raw.substring(sep + 4) : "";
            int status = 0;
            String[] lines = head.split("\\r?\\n");
            if (lines.length > 0) {
                String[] parts = lines[0].split(" ");
                if (parts.length >= 2) {
                    try { status = Integer.parseInt(parts[1]); } catch (NumberFormatException ignored) {}
                }
            }
            return new Response(status, head, body);
        }
    }
}
