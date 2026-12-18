package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.network.ConnectionHistoryStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettings;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettingsStore;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import com.yadaventerprise.phoneserver.data.security.TokenPolicyStore;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.tokens.TokenStore;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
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
public class NetworkApiAuthTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private Context context;
    private final AtomicInteger ipCounter = new AtomicInteger();

    @Before
    public void setUp() {
        DataTestSupport.assumeRobolectricRuntimeSupported();
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.getRoot());
        ConnectionHistoryStore.reset();
        ConnectionMonitor.reset();
        RemoteSettingsStore.reset();
        ContentStore.setPassword(context, "admin");
        ContentStore.setApiRateLimitPerMinute(context, 5000);
    }

    private int status(String method, String path, Map<String, String> headers, String body) {
        return status(method, path, headers, body, false);
    }

    private int status(String method, String path, Map<String, String> headers, String body,
                       boolean secure) {
        SimpleHttpServer.Request req = new SimpleHttpServer.Request();
        req.method = method;
        req.path = path;
        req.remoteIp = "10.42.0." + ipCounter.incrementAndGet();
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
        return Integer.parseInt(text.split("\r\n")[0].split(" ")[1]);
    }

    private static Map<String, String> bearer(String token) {
        Map<String, String> headers = new HashMap<>();
        headers.put("authorization", "Bearer " + token);
        return headers;
    }

    @Test
    public void readRoutesNeedSystemReadAndDiagnosticsNeedAdmin() throws Exception {
        TokenStore.Created viewer = TokenStore.create(context, "network-viewer", null, false);
        TokenPolicy policy = TokenPolicy.preset(TokenPolicy.ROLE_VIEWER);
        policy.tokenId = viewer.record.id;
        policy.permissions.add(TokenPolicy.SYSTEM_READ);
        TokenPolicyStore.get(context).save(policy);
        Map<String, String> auth = bearer(viewer.token);

        assertEquals(200, status("GET", DataApi.BASE + "/network/overview", auth, null));
        assertEquals(200, status("GET", DataApi.BASE + "/network/connections", auth, null));
        assertEquals(200, status("GET", DataApi.BASE + "/network/history", auth, null));
        assertEquals(200, status("GET", DataApi.BASE + "/network/ddns", auth, null));
        assertEquals(200, status("GET", DataApi.BASE + "/network/proxy", auth, null));
        assertEquals(403, status("POST", DataApi.BASE + "/network/diagnostics", auth,
                "{\"type\":\"dns\",\"target\":\"127.0.0.1\"}"));
    }

    @Test
    public void networkRoutesRejectAnonymousCallers() {
        assertEquals(401, status("GET", DataApi.BASE + "/network/overview", null, null));
        assertEquals(401, status("GET", DataApi.BASE + "/network/connections", null, null));
        assertEquals(401, status("GET", DataApi.BASE + "/network/history", null, null));
        assertEquals(401, status("GET", DataApi.BASE + "/network/ddns", null, null));
        assertEquals(401, status("GET", DataApi.BASE + "/network/proxy", null, null));
        assertEquals(401, status("POST", DataApi.BASE + "/network/diagnostics", null, "{}"));
    }

    @Test
    public void remoteNetworkManagementRequiresHttpsForNonLoopbackCallers() throws Exception {
        TokenStore.Created viewer = TokenStore.create(context, "network-viewer", null, false);
        TokenPolicy policy = TokenPolicy.preset(TokenPolicy.ROLE_VIEWER);
        policy.tokenId = viewer.record.id;
        policy.permissions.add(TokenPolicy.SYSTEM_READ);
        TokenPolicyStore.get(context).save(policy);
        RemoteSettings settings = RemoteSettingsStore.get(context).get();
        settings.enabled = true;
        settings.requireHttps = true;
        RemoteSettingsStore.get(context).save(settings);
        Map<String, String> auth = bearer(viewer.token);

        assertEquals(403, status("GET", DataApi.BASE + "/network/overview", auth, null, false));
        assertEquals(200, status("GET", DataApi.BASE + "/network/overview", auth, null, true));
    }

    @Test
    public void singleHttpCheckUsesTheProvidedHttpUrl() throws Exception {
        JSONObject body = new JSONObject()
                .put("type", "http")
                .put("target", "127.0.0.1")
                .put("httpUrl", "http://8.8.8.8/");
        JSONArray results = NetworkApi.runDiagnostics(context, body);
        JSONObject result = results.getJSONObject(0);
        assertEquals("http", result.getString("type"));
        assertEquals("http://8.8.8.8/", result.getString("target"));
        assertEquals("error", result.getString("status"));
        assertTrue(result.getString("error").contains("not allowed"));
    }
}
