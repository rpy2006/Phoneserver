package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.remote.RemoteAuditEntry;
import com.yadaventerprise.phoneserver.data.remote.RemoteAuditStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteRole;
import com.yadaventerprise.phoneserver.data.remote.RemoteSession;
import com.yadaventerprise.phoneserver.data.remote.RemoteSessionStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettings;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettingsStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteUser;
import com.yadaventerprise.phoneserver.data.remote.RemoteUserStore;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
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
public class RemoteSessionApiTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String IP = "10.8.0.5";
    private static final String ADMIN_PASSWORD = "admin-secret-123";

    private Context context;

    @Before
    public void setUp() {
        DataTestSupport.assumeRobolectricRuntimeSupported();
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.getRoot());
        ContentStore.setPassword(context, ADMIN_PASSWORD);
        ContentStore.setApiRateLimitPerMinute(context, 5000);

        RemoteUserStore.reset();
        RemoteSessionStore.reset();
        RemoteSettingsStore.reset();
        RemoteAuditStore.reset();
        RemoteUserStore.get(context).clear();
        RemoteSessionStore.get(context).clear();
        RemoteSettingsStore.get(context).clear();
        RemoteAuditStore.get(context).clear();

        RemoteSettings settings = RemoteSettingsStore.get(context).get();
        settings.enabled = true;
        settings.requireHttps = true;
        settings.sessionTtlMinutes = 120;
        settings.sessionIdleMinutes = 30;
        RemoteSettingsStore.get(context).save(settings);
    }

    @After
    public void tearDown() {
        RemoteUserStore.reset();
        RemoteSessionStore.reset();
        RemoteSettingsStore.reset();
        RemoteAuditStore.reset();
    }

    @Test
    public void loginListsRevokesAndLogoutAllOwnSessions() throws Exception {
        createUser("alice", "alice-pass-123");
        String tokenA = login("alice", "alice-pass-123");
        String tokenB = login("alice", "alice-pass-123");

        Response list = call("GET", path("auth/sessions"), bearer(tokenA), null, null);
        assertEquals(200, list.status);
        JSONArray sessions = body(list).getJSONArray("sessions");
        assertEquals(2, sessions.length());

        String revokeId = null;
        for (int i = 0; i < sessions.length(); i++) {
            JSONObject s = sessions.getJSONObject(i);
            if (!s.optBoolean("current")) revokeId = s.getString("id");
        }
        assertNotNull(revokeId);

        Response revoke = call("POST", path("auth/sessions/revoke"), bearer(tokenA), null,
                new JSONObject().put("sessionId", revokeId).toString());
        assertEquals(200, revoke.status);
        assertEquals(401, call("GET", path("dashboard"), bearer(tokenB), null, null).status);
        assertEquals(200, call("GET", path("dashboard"), bearer(tokenA), null, null).status);

        Response logoutAll = call("POST", path("auth/sessions/logout-all"), bearer(tokenA), null, "{}");
        assertEquals(200, logoutAll.status);
        assertTrue(body(logoutAll).optInt("revoked", 0) >= 1);
        assertEquals(401, call("GET", path("dashboard"), bearer(tokenA), null, null).status);
    }

    @Test
    public void rotateInvalidatesOldTokenAndKeepsNewOneWorking() throws Exception {
        createUser("bob", "bob-pass-12345");
        String token = login("bob", "bob-pass-12345");
        Response rotated = call("POST", path("auth/rotate"), bearer(token), null, "{}");
        assertEquals(200, rotated.status);
        String newToken = body(rotated).getString("token");
        assertFalse(newToken.isEmpty());
        assertFalse(newToken.equals(token));

        assertEquals(401, call("GET", path("dashboard"), bearer(token), null, null).status);
        assertEquals(200, call("GET", path("dashboard"), bearer(newToken), null, null).status);

        boolean sawRotateAudit = false;
        for (RemoteAuditEntry entry : RemoteAuditStore.get(context).all(50)) {
            if (RemoteAuditEntry.AUTH_TOKEN_ROTATED.equals(entry.event)) sawRotateAudit = true;
        }
        assertTrue(sawRotateAudit);
    }

    @Test
    public void idleExpiredSessionIsRejected() throws Exception {
        createUser("carol", "carol-pass-123");
        String token = login("carol", "carol-pass-123");
        // Expire idle window by making the session old.
        RemoteSession session = onlySessionForToken(token);
        session.lastSeenAt = System.currentTimeMillis() - 31 * 60_000L;
        // Persist the mutated copy through direct store access.
        // The store only exposes copy/get; easiest is to revoke+recreate not possible.
        // Instead use the store's internal state by saving through a helper: clear and reinsert.
        forceLastSeen(session.id, session.lastSeenAt);

        Response response = call("GET", path("dashboard"), bearer(token), null, null);
        assertEquals(401, response.status);
    }

    private void createUser(String username, String password) {
        RemoteUser draft = new RemoteUser();
        draft.username = username;
        draft.displayName = username;
        draft.role = RemoteRole.VIEWER;
        assertNotNull(RemoteUserStore.get(context).create(draft, password));
    }

    private String login(String username, String password) throws Exception {
        JSONObject body = new JSONObject();
        body.put("username", username);
        body.put("password", password);
        Response response = call("POST", path("auth/login"), new HashMap<String, String>(), null, body.toString());
        assertEquals(response.text, 200, response.status);
        return body(response).getString("token");
    }

    private RemoteSession onlySessionForToken(String token) {
        // verify() returns the session copy and also touches it; we need id only.
        // Use guard path indirectly by calling store.verify then reading list.
        RemoteSession verified = RemoteSessionStore.get(context).verify(token, 30 * 60_000L);
        assertNotNull(verified);
        return verified;
    }

    private void forceLastSeen(String sessionId, long lastSeenAt) throws Exception {
        // Test-only persistence: read store file, mutate, write back via store API boundary.
        // Simpler: use reflection-free approach by accessing package-private fields is not possible.
        // Use JSON store directly.
        java.io.File file = new java.io.File(context.getFilesDir(), "remote/sessions.json");
        JSONObject root = com.yadaventerprise.phoneserver.data.database.JsonStorage.readJson(file);
        JSONArray arr = root.optJSONArray("sessions");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject s = arr.getJSONObject(i);
            if (sessionId.equals(s.optString("id"))) s.put("lastSeenAt", lastSeenAt);
        }
        com.yadaventerprise.phoneserver.data.database.JsonStorage.writeJsonAtomic(file, root, true);
        RemoteSessionStore.reset();
    }

    private static Map<String, String> bearer(String token) {
        Map<String, String> map = new HashMap<>();
        map.put("authorization", "Bearer " + token);
        return map;
    }

    private static String path(String suffix) {
        return DataApi.BASE + "/remote/" + suffix;
    }

    private Response call(String method, String path, Map<String, String> headers,
                          Map<String, String> query, String body) {
        SimpleHttpServer.Request req = new SimpleHttpServer.Request();
        req.method = method;
        req.path = path;
        req.remoteIp = IP;
        req.secure = true;
        if (headers != null) req.headers.putAll(headers);
        if (query != null) req.query.putAll(query);
        if (body != null) req.body = body.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            DataApi.handle(context, req, out);
        } catch (Exception e) {
            throw new AssertionError("DataApi.handle threw for " + method + " " + path, e);
        }
        String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
        String[] parts = text.split("\r\n")[0].split(" ");
        return new Response(Integer.parseInt(parts[1]), text);
    }

    private static JSONObject body(Response response) throws Exception {
        return new JSONObject(response.text.substring(response.text.indexOf("\r\n\r\n") + 4));
    }

    private static final class Response {
        final int status;
        final String text;

        Response(int status, String text) {
            this.status = status;
            this.text = text;
        }
    }
}
