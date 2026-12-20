package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.remote.RemoteRole;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettings;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettingsStore;
import com.yadaventerprise.phoneserver.data.security.IpBlockStore;
import com.yadaventerprise.phoneserver.data.security.SecurityEvent;
import com.yadaventerprise.phoneserver.data.security.SecurityEventStore;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import com.yadaventerprise.phoneserver.data.security.TokenPolicyStore;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.tokens.TokenStore;
import com.yadaventerprise.phoneserver.mail.MailAccount;
import com.yadaventerprise.phoneserver.mail.MailStore;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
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

/**
 * Phase 9: one centralized zero-trust decision path plus the privilege-graph
 * hardening that closes the escalation/IDOR/quota gaps found during the
 * authorization-surface review.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ZeroTrustPipelineTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Context context;
    private final AtomicInteger ipCounter = new AtomicInteger();

    @Before
    public void setUp() {
        DataTestSupport.assumeRobolectricRuntimeSupported();
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.getRoot());
        IpBlockStore.reset();
        RemoteSettingsStore.reset();
        SecurityEventStore.reset();

        ContentStore.setPassword(context, "admin");
        ContentStore.setAllowRemoteAccess(context, true);
        RemoteSettings settings = RemoteSettingsStore.get(context).get();
        settings.enabled = true;
        settings.requireHttps = true;
        settings.allowPairing = true;
        RemoteSettingsStore.get(context).save(settings);
    }

    private SimpleHttpServer.Request request(String method, String path, String ip) {
        SimpleHttpServer.Request req = new SimpleHttpServer.Request();
        req.method = method;
        req.path = path;
        req.rawTarget = path;
        req.remoteIp = ip;
        req.secure = false;
        return req;
    }

    private SimpleHttpServer.Request request(String method, String path) {
        return request(method, path, "203.0.113." + ipCounter.incrementAndGet());
    }

    // ---- surface classification ----

    @Test
    public void everySensitiveSurfaceIsClassified() {
        assertEquals(ZeroTrustPipeline.Surface.API_V1,
                ZeroTrustPipeline.classify("/api/v1/projects", "GET"));
        assertEquals(ZeroTrustPipeline.Surface.REMOTE_API,
                ZeroTrustPipeline.classify("/api/v1/remote/auth/login", "POST"));
        assertEquals(ZeroTrustPipeline.Surface.PAIRING,
                ZeroTrustPipeline.classify("/api/pair", "POST"));
        assertEquals(ZeroTrustPipeline.Surface.WEBDAV,
                ZeroTrustPipeline.classify("/dav/folder/file.txt", "PUT"));
        assertEquals(ZeroTrustPipeline.Surface.SHARE,
                ZeroTrustPipeline.classify("/s/abc123", "GET"));
        assertEquals(ZeroTrustPipeline.Surface.UPLOAD,
                ZeroTrustPipeline.classify("/api/upload/chunk", "POST"));
        assertEquals(ZeroTrustPipeline.Surface.FILES,
                ZeroTrustPipeline.classify("/files/notes.txt", "GET"));
        assertEquals(ZeroTrustPipeline.Surface.FILES,
                ZeroTrustPipeline.classify("/api/browse", "GET"));
        assertEquals(ZeroTrustPipeline.Surface.LEGACY_API,
                ZeroTrustPipeline.classify("/api/stats", "GET"));
        assertEquals(ZeroTrustPipeline.Surface.PUBLIC,
                ZeroTrustPipeline.classify("/", "GET"));
        assertEquals(ZeroTrustPipeline.Surface.PUBLIC,
                ZeroTrustPipeline.classify("/status", "GET"));
    }

    // ---- zero-trust allowed / denied cases ----

    @Test
    public void ordinaryApiAndPublicRequestsAreAllowed() {
        assertTrue(ZeroTrustPipeline.preflight(context, request("GET", "/api/v1/projects")).allowed);
        assertTrue(ZeroTrustPipeline.preflight(context, request("GET", "/")).allowed);
        assertTrue(ZeroTrustPipeline.preflight(context, request("GET", "/status")).allowed);
        assertTrue(ZeroTrustPipeline.preflight(context, request("GET", "/s/abc123")).allowed);
    }

    @Test
    public void blockedIpIsDeniedOnEverySensitiveSurface() {
        IpBlockStore.get(context).block("198.51.100.44", "test", 0, "test");
        String[] paths = {"/api/v1/projects", "/api/browse", "/files/a", "/api/upload/chunk",
                "/dav/a", "/s/token", "/api/pair", "/api/stats"};
        for (String path : paths) {
            ZeroTrustPipeline.Decision decision =
                    ZeroTrustPipeline.preflight(context, request("GET", path, "198.51.100.44"));
            assertFalse("expected denial for " + path, decision.allowed);
            assertEquals(403, decision.status);
            assertEquals(ZeroTrustPipeline.CODE_IP_BLOCKED, decision.code);
        }
    }

    @Test
    public void loopbackIsNeverIpBlocked() {
        IpBlockStore.get(context).block("127.0.0.2", "test", 0, "test");
        ZeroTrustPipeline.Decision decision =
                ZeroTrustPipeline.preflight(context, request("GET", "/api/v1/projects", "127.0.0.1"));
        assertTrue(decision.allowed);
    }

    @Test
    public void traversalIsDeniedIncludingEncodedForms() {
        String[] targets = {"/files/../secret", "/api/v1/projects/%2e%2e/secret",
                "/dav/%252e%252e/etc/passwd", "/files/a/..\\b"};
        for (String target : targets) {
            SimpleHttpServer.Request req = request("GET", "/files/a", "198.51.100.55");
            req.rawTarget = target;
            ZeroTrustPipeline.Decision decision = ZeroTrustPipeline.preflight(context, req);
            assertFalse("expected traversal denial for " + target, decision.allowed);
            assertEquals(ZeroTrustPipeline.CODE_PATH_REJECTED, decision.code);
        }
    }

    @Test
    public void remoteFileAccessDisabledDeniesFileLikeSurfacesButNotApiV1() {
        ContentStore.setAllowRemoteAccess(context, false);
        String[] paths = {"/api/browse", "/files/a", "/api/upload/chunk", "/dav/a"};
        for (String path : paths) {
            ZeroTrustPipeline.Decision decision =
                    ZeroTrustPipeline.preflight(context, request("GET", path));
            assertFalse("expected denial for " + path, decision.allowed);
            assertEquals(ZeroTrustPipeline.CODE_REMOTE_ACCESS_DISABLED, decision.code);
        }
        // /api/v1 is not a raw file surface and keeps its own auth pipeline.
        assertTrue(ZeroTrustPipeline.preflight(context, request("GET", "/api/v1/projects")).allowed);
    }

    @Test
    public void remoteDisabledDeniesRemoteAndWebDav() {
        RemoteSettings settings = RemoteSettingsStore.get(context).get();
        settings.enabled = false;
        RemoteSettingsStore.get(context).save(settings);

        ZeroTrustPipeline.Decision remote =
                ZeroTrustPipeline.preflight(context, request("GET", "/api/v1/remote/devices"));
        assertFalse(remote.allowed);
        assertEquals(ZeroTrustPipeline.CODE_REMOTE_DISABLED, remote.code);

        ZeroTrustPipeline.Decision dav =
                ZeroTrustPipeline.preflight(context, request("GET", "/dav/a"));
        assertFalse(dav.allowed);
        assertEquals(ZeroTrustPipeline.CODE_REMOTE_DISABLED, dav.code);
    }

    @Test
    public void httpsIsRequiredForNonLoopbackRemoteClients() {
        ZeroTrustPipeline.Decision denied =
                ZeroTrustPipeline.preflight(context, request("GET", "/api/v1/remote/devices"));
        assertFalse(denied.allowed);
        assertEquals(ZeroTrustPipeline.CODE_HTTPS_REQUIRED, denied.code);

        SimpleHttpServer.Request secure = request("GET", "/api/v1/remote/devices");
        secure.secure = true;
        assertTrue(ZeroTrustPipeline.preflight(context, secure).allowed);

        SimpleHttpServer.Request local = request("GET", "/api/v1/remote/devices", "127.0.0.1");
        assertTrue(ZeroTrustPipeline.preflight(context, local).allowed);
    }

    @Test
    public void pairingDisabledDeniesLegacyPairing() {
        RemoteSettings settings = RemoteSettingsStore.get(context).get();
        settings.allowPairing = false;
        RemoteSettingsStore.get(context).save(settings);

        ZeroTrustPipeline.Decision denied =
                ZeroTrustPipeline.preflight(context, request("POST", "/api/pair"));
        assertFalse(denied.allowed);
        assertEquals(ZeroTrustPipeline.CODE_PAIRING_DISABLED, denied.code);
    }

    @Test
    public void denialsAreAuditedWithoutPersistingCredentials() {
        SimpleHttpServer.Request req = request("POST", "/api/v1/projects", "198.51.100.77");
        req.headers.put("x-auth-password", "super-secret-password");
        req.body = "{\"password\":\"another-secret\"}".getBytes(StandardCharsets.UTF_8);
        IpBlockStore.get(context).block("198.51.100.77", "test", 0, "test");

        ZeroTrustPipeline.Decision decision = ZeroTrustPipeline.enforce(context, req);
        assertEquals(ZeroTrustPipeline.CODE_IP_BLOCKED, decision.code);
        String json = ZeroTrustPipeline.denialJson(decision);
        assertTrue(json.contains(ZeroTrustPipeline.CODE_IP_BLOCKED));
        assertFalse(json.contains("super-secret-password"));

        SecurityEventStore.Query query = new SecurityEventStore.Query();
        query.type = SecurityEvent.TYPE_BLOCKED_REQUEST;
        List<SecurityEvent> events = SecurityEventStore.get(context).read(query);
        assertFalse(events.isEmpty());
        SecurityEvent event = events.get(0);
        assertTrue(event.detail.contains(ZeroTrustPipeline.CODE_IP_BLOCKED));
        assertFalse(event.detail.contains("super-secret-password"));
        assertFalse(event.detail.contains("another-secret"));
        assertEquals("198.51.100.77", event.ip);
    }

    // ---- privilege-graph guards (pure decisions) ----

    @Test
    public void onlyAdminMayMintAdminToken() {
        DataApi.Auth admin = new DataApi.Auth();
        admin.admin = true;
        assertTrue(ZeroTrustPipeline.canCreateAdminToken(admin));

        DataApi.Auth viewer = new DataApi.Auth();
        viewer.admin = false;
        assertFalse(ZeroTrustPipeline.canCreateAdminToken(viewer));
        assertFalse(ZeroTrustPipeline.canCreateAdminToken(null));
    }

    @Test
    public void remoteRolesCannotBeAssignedAboveTheCaller() {
        assertTrue(ZeroTrustPipeline.canAssignRemoteRole(RemoteRole.OWNER, false, RemoteRole.ADMINISTRATOR));
        assertTrue(ZeroTrustPipeline.canAssignRemoteRole(RemoteRole.MANAGER, false, RemoteRole.VIEWER));
        assertFalse(ZeroTrustPipeline.canAssignRemoteRole(RemoteRole.VIEWER, false, RemoteRole.MANAGER));
        assertFalse(ZeroTrustPipeline.canAssignRemoteRole(RemoteRole.DEVICE, false, RemoteRole.VIEWER));
        assertFalse(ZeroTrustPipeline.canAssignRemoteRole("", false, RemoteRole.VIEWER));
        assertTrue(ZeroTrustPipeline.canAssignRemoteRole("", true, RemoteRole.OWNER));
    }

    @Test
    public void blankOwnerIsOnlyAccessibleToAdmin() {
        DataApi.Auth admin = new DataApi.Auth();
        admin.admin = true;
        assertTrue(ZeroTrustPipeline.allowsBlankOwner(admin));
        DataApi.Auth viewer = new DataApi.Auth();
        viewer.admin = false;
        assertFalse(ZeroTrustPipeline.allowsBlankOwner(viewer));
        assertFalse(ZeroTrustPipeline.allowsBlankOwner(null));
    }

    @Test
    public void sqlWriteStatementsRequireWritePermission() {
        assertFalse(ZeroTrustPipeline.sqlRequiresWrite("SELECT * FROM notes"));
        assertTrue(ZeroTrustPipeline.sqlRequiresWrite("INSERT INTO notes VALUES (1)"));
        assertTrue(ZeroTrustPipeline.sqlRequiresWrite("UPDATE notes SET title='x'"));
        assertTrue(ZeroTrustPipeline.sqlRequiresWrite("DELETE FROM notes"));
        assertTrue(ZeroTrustPipeline.sqlRequiresWrite("DROP TABLE notes"));
    }

    @Test
    public void declaredUploadLimitComesFromConfiguration() {
        assertEquals(ContentStore.DEFAULT_MAX_UPLOAD_BYTES,
                ZeroTrustPipeline.maxDeclaredUploadBytes(context));
    }

    // ---- end-to-end regressions through DataApi ----

    private static final class Response {
        final int status;
        final String text;
        Response(int status, String text) { this.status = status; this.text = text; }
    }

    private Response call(String method, String path, Map<String, String> headers, String body) {
        SimpleHttpServer.Request req = request(method, path, "192.0.2." + ipCounter.incrementAndGet());
        if (headers != null) req.headers.putAll(headers);
        if (body != null) req.body = body.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataApi.handle(context, req, out);
        String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
        String firstLine = text.split("\r\n")[0];
        return new Response(Integer.parseInt(firstLine.split(" ")[1]), text);
    }

    private static Map<String, String> bearer(String token) {
        Map<String, String> h = new HashMap<>();
        h.put("authorization", "Bearer " + token);
        return h;
    }

    private static Map<String, String> adminPassword() {
        Map<String, String> h = new HashMap<>();
        h.put("x-auth-password", "admin");
        return h;
    }

    private TokenStore.Created tokenWithPolicy(String role, String... extraPermissions) throws Exception {
        TokenStore.Created created = TokenStore.create(context, "zt", null, true);
        TokenPolicy policy = TokenPolicy.preset(role);
        policy.tokenId = created.record.id;
        for (String permission : extraPermissions) policy.permissions.add(permission);
        TokenPolicyStore.get(context).save(policy);
        return created;
    }

    @Test
    public void sqlQueryCannotBeUsedAsAWriteBypass() throws Exception {
        String projectId = com.yadaventerprise.phoneserver.data.storage.ProjectStore
                .create(context, "DB", "", 0, 0).id;
        // DATABASES_READ plus an unrelated write permission used to be enough
        // to let /query mutate the database through SqlGuard's allowWrite flag.
        TokenStore.Created token = tokenWithPolicy(TokenPolicy.ROLE_VIEWER,
                TokenPolicy.DATABASES_READ, TokenPolicy.FILES_WRITE);
        String path = DataApi.BASE + "/projects/" + projectId + "/databases/db/query";
        Response response = call("POST", path, bearer(token.token),
                "{\"sql\":\"INSERT INTO notes VALUES (1)\"}");
        assertEquals(403, response.status);
        assertTrue(response.text.contains("DATABASES_WRITE") || response.text.contains("lacks"));
    }

    @Test
    public void tokensManageCannotMintAnAdminToken() throws Exception {
        TokenStore.Created token = tokenWithPolicy(TokenPolicy.ROLE_VIEWER,
                TokenPolicy.TOKENS_MANAGE);
        Response denied = call("POST", DataApi.BASE + "/tokens", bearer(token.token),
                "{\"name\":\"escalated\",\"role\":\"admin\"}");
        assertEquals(403, denied.status);
        assertTrue(denied.text.contains("administrator access required"));

        // A true admin can still create an admin token: the control is a
        // privilege guard, not a removal of the endpoint.
        Response allowed = call("POST", DataApi.BASE + "/tokens", adminPassword(),
                "{\"name\":\"legit\",\"role\":\"admin\"}");
        assertEquals(201, allowed.status);
    }

    @Test
    public void blankOwnerMailAccountIsNotAnIdorForOrdinaryTokens() throws Exception {
        MailAccount account = new MailAccount();
        account.name = "Legacy";
        account.email = "legacy@example.com";
        account.ownerId = ""; // legacy/unowned account
        new MailStore(context).saveAccount(account);

        TokenStore.Created token = tokenWithPolicy(TokenPolicy.ROLE_VIEWER, TokenPolicy.MAIL_READ);
        Response denied = call("GET", DataApi.BASE + "/mail/accounts/" + account.id,
                bearer(token.token), null);
        assertEquals(403, denied.status);

        Response admin = call("GET", DataApi.BASE + "/mail/accounts/" + account.id,
                adminPassword(), null);
        assertNotNull(admin);
        assertEquals(200, admin.status);
    }

    @Test
    public void oversizedDeclaredUploadIsRejectedBeforePreallocation() throws Exception {
        String projectId = com.yadaventerprise.phoneserver.data.storage.ProjectStore
                .create(context, "Uploads", "", 0, 0).id;
        TokenStore.Created token = tokenWithPolicy(TokenPolicy.ROLE_EDITOR);
        String path = DataApi.BASE + "/projects/" + projectId + "/uploads";
        String body = "{\"name\":\"big.bin\",\"totalBytes\":"
                + (ContentStore.DEFAULT_MAX_UPLOAD_BYTES + 1) + "}";
        Response response = call("POST", path, bearer(token.token), body);
        assertEquals(413, response.status);
        assertTrue(response.text.contains("declared upload size"));
    }
}
