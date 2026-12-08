package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
import com.yadaventerprise.phoneserver.data.system.ServerRestartState;
import com.yadaventerprise.phoneserver.data.system.ServerRestartStore;
import com.yadaventerprise.phoneserver.service.ServerRestartManager;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
public class RemoteRestartSecurityTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private Context context;

    @Before
    public void setUp() {
        DataTestSupport.assumeRobolectricRuntimeSupported();
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.getRoot());
        ServerRestartStore.reset();
        RemoteAuditStore.reset();
        RemoteUserStore.reset();
        RemoteSessionStore.reset();
        RemoteSettingsStore.reset();
        ServerRestartManager.resetForTesting(0);

        ContentStore.setPassword(context, "admin");
        ContentStore.setApiRateLimitPerMinute(context, 5000);
        RemoteSettings s = RemoteSettingsStore.get(context).get();
        s.enabled = true;
        s.allowServerControl = true;
        s.requireHttps = true;
        RemoteSettingsStore.get(context).save(s);
    }

    @After
    public void tearDown() {
        ServerRestartManager.resetForTesting(0);
    }

    private static final class Resp {
        final int status;
        final String body;
        Resp(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    private Resp call(String method, String path, Map<String, String> headers,
                      String body, String ip, boolean secure) {
        SimpleHttpServer.Request req = new SimpleHttpServer.Request();
        req.method = method;
        req.path = path;
        req.remoteIp = ip;
        req.secure = secure;
        if (headers != null) req.headers.putAll(headers);
        if (body != null) req.body = body.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            DataApi.handle(context, req, out);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
        int status = Integer.parseInt(text.split("\r\n")[0].split(" ")[1]);
        int idx = text.indexOf("\r\n\r\n");
        return new Resp(status, idx >= 0 ? text.substring(idx + 4) : "");
    }

    private static Map<String, String> adminHeaders() {
        Map<String, String> h = new HashMap<>();
        h.put("x-auth-password", "admin");
        return h;
    }

    private static Map<String, String> bearer(String token) {
        Map<String, String> h = new HashMap<>();
        h.put("authorization", "Bearer " + token);
        return h;
    }

    @Test
    public void nonAdminRemoteUserIsRejectedAndAudited() throws Exception {
        RemoteUser viewer = new RemoteUser();
        viewer.username = "viewer1";
        viewer.displayName = "Viewer";
        viewer.role = RemoteRole.VIEWER;
        viewer.status = RemoteUser.STATUS_ACTIVE;
        RemoteUserStore.get(context).create(viewer, "secret12345");
        RemoteSessionStore.Created created = RemoteSessionStore.get(context).create(
                RemoteSession.SUBJECT_USER, viewer.id, 3600_000L, "192.168.1.20", null, null);

        Resp resp = call("POST", DataApi.BASE + "/remote/server/restart",
                bearer(created.token), "{\"confirm\":true}", "192.168.1.20", true);
        assertEquals(403, resp.status);

        List<RemoteAuditEntry> entries = RemoteAuditStore.get(context).all(10);
        assertFalse(entries.isEmpty());
        assertEquals(RemoteAuditEntry.ACCESS_DENIED, entries.get(0).event);
        assertFalse(entries.get(0).allowed);
    }

    @Test
    public void nonHttpsRemoteRestartIsRejectedEvenIfRequireHttpsDisabled() throws Exception {
        RemoteSettings s = RemoteSettingsStore.get(context).get();
        s.requireHttps = false;
        RemoteSettingsStore.get(context).save(s);

        Resp resp = call("POST", DataApi.BASE + "/remote/server/restart",
                adminHeaders(), "{\"confirm\":true}", "192.168.1.50", false);
        assertEquals(403, resp.status);
        assertTrue(resp.body.contains("HTTPS"));
    }

    @Test
    public void unconfirmedOrMalformedBodyRejected() {
        Resp badJson = call("POST", DataApi.BASE + "/remote/server/restart",
                adminHeaders(), "{not-json", "192.168.1.50", true);
        assertEquals(400, badJson.status);

        Resp unconfirmed = call("POST", DataApi.BASE + "/remote/server/restart",
                adminHeaders(), "{\"confirm\":false}", "192.168.1.50", true);
        assertEquals(400, unconfirmed.status);
    }

    @Test
    public void duplicateAndCooldownRestartsAreBlockedAndAudited() throws Exception {
        ServerRestartManager.resetForTesting(30_000L);

        Resp first = call("POST", DataApi.BASE + "/remote/server/restart",
                adminHeaders(), "{\"confirm\":true}", "192.168.1.50", true);
        assertEquals(200, first.status);
        JSONObject firstJson = new JSONObject(first.body);
        assertTrue(firstJson.getBoolean("ok"));
        assertTrue(firstJson.getJSONObject("restart").getBoolean("inProgress"));

        // Duplicate while first restart is still in progress -> 409 Conflict
        Resp duplicate = call("POST", DataApi.BASE + "/remote/server/restart",
                adminHeaders(), "{\"confirm\":true}", "192.168.1.50", true);
        assertEquals(409, duplicate.status);

        // Complete the restart, then immediately send another -> 429 Too Many Requests (cooldown)
        ServerRestartManager.executeSafeRestart(context, () -> {}, () -> {},
                () -> new com.yadaventerprise.phoneserver.data.watchdog.WatchdogHealthResult(
                        true, true, 200, 5, "ok"));
        Resp repeated = call("POST", DataApi.BASE + "/remote/server/restart",
                adminHeaders(), "{\"confirm\":true}", "192.168.1.50", true);
        assertEquals(429, repeated.status);

        List<RemoteAuditEntry> entries = RemoteAuditStore.get(context).all(10);
        assertTrue(entries.size() >= 3);
        assertEquals(RemoteAuditEntry.SERVER_CONTROL, entries.get(0).event);
        assertFalse(entries.get(0).allowed);
    }

    @Test
    public void statusEndpointReturnsRestartState() throws Exception {
        ServerRestartState state = new ServerRestartState();
        state.status = ServerRestartState.STATUS_COMPLETED;
        state.lastRestartCompletedMillis = 123456789L;
        state.lastRestartSuccess = true;
        ServerRestartStore.get(context).save(state);

        Resp resp = call("GET", DataApi.BASE + "/remote/server/status",
                adminHeaders(), null, "192.168.1.50", true);
        assertEquals(200, resp.status);
        JSONObject json = new JSONObject(resp.body);
        assertEquals(ServerRestartState.STATUS_COMPLETED, json.getString("status"));
        assertEquals(123456789L, json.getLong("lastRestartCompletedMillis"));
        assertTrue(json.getBoolean("lastRestartSuccess"));
    }
}
