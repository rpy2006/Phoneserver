package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.admin.AdminAccess;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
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

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AdminApiAuthTest {

    private static final String ACCESS_PASSWORD = "phase12-admin-password";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Context context;
    private int ipCounter;

    @Before
    public void setUp() {
        DataTestSupport.assumeRobolectricRuntimeSupported();
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.getRoot());
        ContentStore.setPassword(context, ACCESS_PASSWORD);
        ipCounter = 0;
    }

    private String nextIp() {
        int value = ++ipCounter;
        return "10.91.0." + (value % 250 + 1);
    }

    private String call(String method, String path, String body, Map<String, String> headers) {
        SimpleHttpServer.Request req = new SimpleHttpServer.Request();
        req.method = method;
        req.path = path;
        req.remoteIp = nextIp();
        req.body = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        if (headers != null) req.headers.putAll(headers);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataApi.handle(context, req, out);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String cookie(String response, String name) {
        for (String line : response.split("\r\n")) {
            if (!line.startsWith("Set-Cookie:")) continue;
            String value = line.substring("Set-Cookie:".length()).trim();
            if (!value.startsWith(name + "=")) continue;
            int end = value.indexOf(';');
            return end < 0 ? value.substring(name.length() + 1) : value.substring(name.length() + 1, end);
        }
        return "";
    }

    private static String jsonBody(String response) {
        int split = response.indexOf("\r\n\r\n");
        return split < 0 ? response : response.substring(split + 4);
    }

    @Test
    public void adminApiRequiresAuthentication() {
        String response = call("GET", "/api/v1/admin/overview", null, null);
        assertTrue(response.startsWith("HTTP/1.1 401"));
    }

    @Test
    public void invalidPasswordDoesNotCreateASession() throws Exception {
        String body = new JSONObject()
                .put("username", "admin")
                .put("password", "wrong-password")
                .toString();
        String response = call("POST", "/api/v1/admin/auth/login", body, null);
        assertTrue(response.startsWith("HTTP/1.1 401"));
        assertTrue(cookie(response, AdminAccess.SESSION_COOKIE).isEmpty());
    }

    @Test
    public void loginSessionIsCheckedForCsrfAndRevokedOnLogout() throws Exception {
        String body = new JSONObject()
                .put("username", "admin")
                .put("password", ACCESS_PASSWORD)
                .toString();
        String login = call("POST", "/api/v1/admin/auth/login", body, null);
        assertTrue("login response: " + login, login.startsWith("HTTP/1.1 200"));
        assertFalse("plaintext password leaked", login.contains(ACCESS_PASSWORD));
        String session = cookie(login, AdminAccess.SESSION_COOKIE);
        String csrf = cookie(login, AdminAccess.CSRF_COOKIE);
        assertFalse(session.isEmpty());
        assertFalse(csrf.isEmpty());
        assertTrue(login.contains("HttpOnly"));
        assertTrue("cookies must reach /api/v1/admin", login.contains("Path=/"));
        assertTrue("legacy cookies must be cleared",
                login.contains(AdminAccess.SESSION_COOKIE + "=; Path=/admin; Max-Age=0"));

        Map<String, String> sessionHeaders = new HashMap<>();
        sessionHeaders.put("cookie", AdminAccess.SESSION_COOKIE + "=" + session);
        String sessionResponse = call("GET", "/api/v1/admin/session", null, sessionHeaders);
        assertTrue(sessionResponse.startsWith("HTTP/1.1 200"));
        assertTrue(jsonBody(sessionResponse).contains("\"username\":\"admin\""));

        String csrfDenied = call("POST", "/api/v1/admin/auth/logout", "", sessionHeaders);
        assertTrue(csrfDenied.startsWith("HTTP/1.1 403"));

        Map<String, String> logoutHeaders = new HashMap<>(sessionHeaders);
        logoutHeaders.put(AdminAccess.CSRF_HEADER, csrf);
        String logout = call("POST", "/api/v1/admin/auth/logout", "", logoutHeaders);
        assertTrue(logout.startsWith("HTTP/1.1 200"));
        assertTrue(logout.contains(AdminAccess.SESSION_COOKIE + "=; Path=/; Max-Age=0"));
        assertTrue(logout.contains(AdminAccess.SESSION_COOKIE + "=; Path=/admin; Max-Age=0"));

        String revoked = call("GET", "/api/v1/admin/session", null, sessionHeaders);
        assertTrue(revoked.startsWith("HTTP/1.1 401"));
    }
}
