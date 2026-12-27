package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.*;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentLogger;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentRecoveryManager;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentStatus;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentStorage;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentManager;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingConfig;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingStore;
import com.yadaventerprise.phoneserver.data.security.InMemorySecretBox;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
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

/** Permission matrix and secret redaction tests for the /api/v1/hosting surface. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class HostingApiTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private Context context;
    private DeploymentStorage storage;

    @Before
    public void setUp() throws Exception {
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.newFolder("data"));
        ContentStore.setPassword(context, "admin-pass");
        DeploymentRecoveryManager.reset();
        WebsiteHostingStore.reset();
        WebsiteHostingConfig hostingConfig = WebsiteHostingStore.get(context).getConfig();
        hostingConfig.enabled = true;
        WebsiteHostingStore.get(context).saveConfig(hostingConfig);
        DeploymentStorage.reset();
        storage = new DeploymentStorage(new File(context.getFilesDir(), "hosting"),
                new InMemorySecretBox());
        DeploymentStorage.setInstanceForTests(storage);
    }

    @Test
    public void adminOverviewExposesRuntimesAndNeverLeaksSecrets() throws Exception {
        DeploymentConfig config = sample();
        assertTrue(storage.save(config, true));
        storage.setGitHubToken("ghp_" + "abcdefghijklmnopqrstuvwxyz123456");

        String body = call("GET", HostingApi.BASE, null, admin(), null).text;
        assertTrue(body.contains("runtimes"));
        assertTrue(body.contains("dpl_secret"));
        assertFalse(body.contains("SUPER_SECRET_ENV_VALUE"));
        assertFalse(body.contains("ghp_"));
        assertTrue(body.contains("hasGitHubToken"));
    }

    @Test
    public void credentialsAreWriteOnlyAndEncrypted() throws Exception {
        String token = "ghp_" + "abcdefghijklmnopqrstuvwxyz123456";
        Response saved = call("POST", HostingApi.BASE + "/credentials", null,
                admin(), "{\"token\":\"" + token + "\"}");
        assertEquals(200, saved.status);
        assertTrue(storage.hasGitHubToken());
        assertFalse(saved.text.contains(token));
        String status = call("GET", HostingApi.BASE + "/credentials", null, admin(), null).text;
        assertTrue(status.contains("hasGitHubToken"));
        assertFalse(status.contains(token));

        Response removed = call("DELETE", HostingApi.BASE + "/credentials", null, admin(), null);
        assertEquals(200, removed.status);
        assertFalse(storage.hasGitHubToken());
    }

    @Test
    public void nonAdminTokensAreBlockedFromHostingMutations() throws Exception {
        DeploymentConfig config = sample();
        assertTrue(storage.save(config, true));
        DataApi.Auth reader = auth(false, TokenPolicy.SYSTEM_READ);
        DataApi.Auth none = auth(false, "");

        assertEquals(200, call("GET", HostingApi.BASE, null, reader, null).status);
        String detail = call("GET", HostingApi.BASE + "/deployments/" + config.id,
                null, reader, null).text;
        assertTrue("read-only token sees redacted deployment details",
                detail.startsWith("HTTP/1.1 200"));
        assertFalse(detail.contains("SUPER_SECRET_ENV_VALUE"));
        assertEquals(403, call("POST", HostingApi.BASE + "/credentials", null, reader,
                "{\"token\":\"ghp_abcdefghijklmnopqrstuvwxyz123456\"}").status);
        assertEquals(403, call("POST", HostingApi.BASE + "/deployments/" + config.id
                + "/cancel", null, reader, null).status);
        assertEquals(403, call("POST", HostingApi.BASE + "/recover", null, none, null).status);
        assertEquals(403, call("GET", HostingApi.BASE, null, none, null).status);
    }

    @Test
    public void deploymentPatchKeepsExistingEnvValuesHiddenAndRedactsLogs() throws Exception {
        DeploymentConfig config = sample();
        assertTrue(storage.save(config, true));
        com.yadaventerprise.phoneserver.data.hosting.DeploymentLogger logger =
                DeploymentLogger.forContext(context);
        logger.info(config.id, "value=SUPER_SECRET_ENV_VALUE",
                Arrays.asList("SUPER_SECRET_ENV_VALUE"));

        Response patched = call("PATCH", HostingApi.BASE + "/deployments/" + config.id,
                null, admin(), "{\"env\":{\"API_KEY\":\"SUPER_SECRET_ENV_VALUE\","
                        + "\"NEW_KEY\":\"ANOTHER_SECRET_123\"}}");
        assertEquals(200, patched.status);
        assertFalse(patched.text.contains("SUPER_SECRET_ENV_VALUE"));
        assertFalse(patched.text.contains("ANOTHER_SECRET_123"));
        assertTrue(patched.text.contains("API_KEY"));

        String detail = call("GET", HostingApi.BASE + "/deployments/" + config.id,
                null, admin(), null).text;
        assertFalse(detail.contains("SUPER_SECRET_ENV_VALUE"));
        assertFalse(detail.contains("ANOTHER_SECRET_123"));
        assertTrue(detail.contains("events"));

        String logs = call("GET", HostingApi.BASE + "/deployments/" + config.id + "/logs",
                null, admin(), null).text;
        assertFalse(logs.contains("SUPER_SECRET_ENV_VALUE"));
    }

    @Test
    public void publicRouteRequiresPasswordAuthentication() throws Exception {
        SimpleHttpServer server = new SimpleHttpServer(context, 0);
        assertTrue(route(server, "GET", HostingApi.BASE, null).startsWith("HTTP/1.1 401"));
        String ok = route(server, "GET", HostingApi.BASE, "admin-pass");
        assertTrue(ok.startsWith("HTTP/1.1 200"));
        assertFalse(ok.contains("SUPER_SECRET_ENV_VALUE"));
    }

    @Test
    public void publishedStaticSiteIsServedByExistingHttpServer() throws Exception {
        DeploymentConfig config = sample();
        config.visibility = "public";
        assertTrue(storage.save(config, true));

        File source = tmp.newFolder("published-src");
        write(source, "index.html", "<h1>Hosted from GitHub</h1>");
        write(source, "style.css", "body{color:green}");
        write(source, ".env", "SECRET=DO_NOT_SERVE");
        java.lang.reflect.Method method = DeploymentManager.class
                .getDeclaredMethod("publishStatic", DeploymentConfig.class, File.class, List.class);
        method.setAccessible(true);
        method.invoke(DeploymentRecoveryManager.get(context).manager(), config, source,
                Collections.singletonList("SUPER_SECRET_ENV_VALUE"));

        SimpleHttpServer server = new SimpleHttpServer(context, 0);
        String slug = config.hostedSiteSlug;
        String page = route(server, "GET", "/sites/" + slug + "/", null);
        assertTrue("expected 200 but got: " + page.substring(0, Math.min(300, page.length())),
                page.startsWith("HTTP/1.1 200"));
        assertTrue(page.contains("<h1>Hosted from GitHub</h1>"));
        assertTrue(route(server, "GET", "/sites/" + slug + "/style.css", null)
                .startsWith("HTTP/1.1 200"));
        assertFalse("hidden files must never be served",
                route(server, "GET", "/sites/" + slug + "/.env", null).startsWith("HTTP/1.1 200"));
    }

    private static void write(File dir, String name, String content) throws Exception {
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(new File(dir, name))) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }

    private DeploymentConfig sample() {
        DeploymentConfig c = new DeploymentConfig();
        c.id = "dpl_secret";
        c.projectName = "secret-site";
        c.repoUrl = "https://github.com/octocat/Hello-World";
        c.branch = "main";
        c.commitHash = "0123456789abcdef0123456789abcdef01234567";
        c.hostedSiteSlug = "gh-secret123";
        c.internalPort = 19500;
        c.status = DeploymentStatus.QUEUED;
        c.env.put("API_KEY", "SUPER_SECRET_ENV_VALUE");
        return c;
    }

    private static DataApi.Auth admin() {
        return auth(true, "");
    }

    private static DataApi.Auth auth(boolean isAdmin, String permissions) {
        DataApi.Auth a = new DataApi.Auth();
        a.admin = isAdmin;
        a.canWrite = true;
        TokenPolicy policy = new TokenPolicy();
        if (!permissions.isEmpty()) {
            Collections.addAll(policy.permissions, permissions.split(","));
        }
        a.policy = policy;
        return a;
    }

    private Response call(String method, String path, java.util.Map<String, String> query,
                          DataApi.Auth auth, String body) throws Exception {
        SimpleHttpServer.Request req = new SimpleHttpServer.Request();
        req.method = method;
        req.path = path;
        req.remoteIp = "10.15.0.4";
        if (query != null) req.query.putAll(query);
        if (body != null) req.body = body.getBytes(StandardCharsets.UTF_8);
        List<String> parts = Arrays.asList(path.replaceFirst("^/api/v1/", "").split("/"));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            HostingApi.handle(context, req, out, auth, new java.util.ArrayList<>(parts));
            return parse(out);
        } catch (DataException e) {
            return new Response(e.httpStatus(), "{\"error\":\"" + e.getMessage() + "\"}");
        }
    }

    private String route(SimpleHttpServer server, String method, String path, String password) {
        SimpleHttpServer.Request req = new SimpleHttpServer.Request();
        req.method = method;
        req.path = path;
        req.remoteIp = "10.15.0.5";
        if (password != null) req.headers.put("x-auth-password", password);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            server.route(req, out);
        } catch (Exception e) {
            throw new AssertionError("route failed", e);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static Response parse(ByteArrayOutputStream out) {
        String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
        String[] parts = text.split("\r\n")[0].split(" ");
        return new Response(Integer.parseInt(parts[1]), text);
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
