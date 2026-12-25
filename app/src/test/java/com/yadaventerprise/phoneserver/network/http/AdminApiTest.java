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
