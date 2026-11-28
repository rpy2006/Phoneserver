package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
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
public class AdminPanelRouteTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private SimpleHttpServer server;

    @Before
    public void setUp() {
        DataTestSupport.assumeRobolectricRuntimeSupported();
        Context context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.getRoot());
        server = new SimpleHttpServer(context, 0);
    }

    private String route(String path) {
        SimpleHttpServer.Request req = new SimpleHttpServer.Request();
        req.method = "GET";
        req.path = path;
        req.remoteIp = "10.90.0.7";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            server.route(req, out);
        } catch (Exception e) {
            throw new AssertionError("route threw for " + path, e);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    @Test
    public void unauthenticatedAdminRoutesRedirectToLogin() {
        String dashboard = route("/admin");
        assertTrue(dashboard.startsWith("HTTP/1.1 303"));
        assertTrue(dashboard.contains("Location: /admin/login"));

        String users = route("/admin/users");
        assertTrue(users.startsWith("HTTP/1.1 303"));
        assertTrue(users.contains("Location: /admin/login"));
    }

    @Test
    public void loginRouteAndAssetsAreServed() {
        String login = route("/admin/login");
        assertTrue(login.startsWith("HTTP/1.1 200"));
        assertTrue(login.contains("Content-Security-Policy"));
        assertTrue(login.contains("X-Frame-Options: DENY"));

        String script = route("/admin/assets/app.js");
        assertTrue(script.startsWith("HTTP/1.1 200"));
        assertTrue(script.contains("ps_admin_csrf"));

        String style = route("/admin/assets/styles.css");
        assertTrue(style.startsWith("HTTP/1.1 200"));
        assertTrue(style.contains(".grid.cols-4"));
    }

    @Test
    public void adminAssetTraversalIsRejected() {
        assertTrue(route("/admin/assets/../index.html").startsWith("HTTP/1.1 404"));
    }
}
