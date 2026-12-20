package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Legacy transports cannot bypass the configured access password. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class CredentialHardeningApiTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        ContentStore.setPassword(context, "secret");
        ContentStore.setUsername(context, "");
        ContentStore.setAllowQueryPassword(context, false);
        ContentStore.setAllowRemoteAccess(context, true);
    }

    private String dataApi(String path, String queryKey, String queryValue) {
        SimpleHttpServer.Request req = new SimpleHttpServer.Request();
        req.method = "GET";
        req.path = path;
        req.remoteIp = "10.0.0.7";
        if (queryKey != null) req.query.put(queryKey, queryValue);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataApi.handle(context, req, out);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    @Test
    public void dataApiRefusesQueryStringPasswordByDefault() {
        assertTrue(dataApi(DataApi.BASE, "pw", "secret").startsWith("HTTP/1.1 401"));
    }

    @Test
    public void dataApiAcceptsQueryStringPasswordOnlyWhenOptedIn() {
        ContentStore.setAllowQueryPassword(context, true);
        assertTrue(dataApi(DataApi.BASE, "pw", "secret").startsWith("HTTP/1.1 200"));
    }

    @Test
    public void resumableUploadRoutesAreNotAnonymousWhenPasswordIsSet() throws Exception {
        SimpleHttpServer server = new SimpleHttpServer(context, 0);
        String[] paths = {"/api/upload/session", "/api/upload/status", "/api/upload/chunk",
                "/api/upload/complete", "/api/upload/abort"};
        String[] methods = {"POST", "GET", "PUT", "POST", "POST"};
        for (int i = 0; i < paths.length; i++) {
            SimpleHttpServer.Request req = new SimpleHttpServer.Request();
            req.method = methods[i];
            req.path = paths[i];
            // Fresh IP per request so earlier 401s don't trip brute-force blocking.
            req.remoteIp = "10.0.0." + (10 + i);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            server.route(req, out);
            String resp = new String(out.toByteArray(), StandardCharsets.UTF_8);
            assertTrue(paths[i] + " was anonymous: " + resp.substring(0, Math.min(120, resp.length())),
                    resp.startsWith("HTTP/1.1 401"));
        }
    }
}
