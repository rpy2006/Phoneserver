package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Password transport and Basic-auth username binding. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class CredentialVerifierTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        com.yadaventerprise.phoneserver.data.storage.ContentStore.setPassword(context, "secret");
        com.yadaventerprise.phoneserver.data.storage.ContentStore.setUsername(context, "");
        com.yadaventerprise.phoneserver.data.storage.ContentStore.setAllowQueryPassword(context, false);
    }

    private static SimpleHttpServer.Request request() {
        SimpleHttpServer.Request req = new SimpleHttpServer.Request();
        req.remoteIp = "10.0.0.7";
        req.method = "GET";
        req.path = "/api/v1/projects";
        return req;
    }

    private static void basic(SimpleHttpServer.Request req, String user, String password) {
        String raw = user + ":" + password;
        req.headers.put("authorization", "Basic "
                + Base64.encodeToString(raw.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP));
    }

    @Test
    public void headerPasswordIsAccepted() {
        SimpleHttpServer.Request req = request();
        req.headers.put("x-auth-password", "secret");
        assertTrue(CredentialVerifier.verify(context, req));
    }

    @Test
    public void queryPasswordIsRejectedByDefault() {
        SimpleHttpServer.Request req = request();
        req.query.put("pw", "secret");
        assertFalse(CredentialVerifier.verify(context, req));
        assertTrue(CredentialVerifier.rejectedQueryPassword(context, req));
    }

    @Test
    public void queryPasswordWorksOnlyWhenExplicitlyEnabled() {
        com.yadaventerprise.phoneserver.data.storage.ContentStore.setAllowQueryPassword(context, true);
        SimpleHttpServer.Request req = request();
        req.query.put("pw", "secret");
        assertTrue(CredentialVerifier.verify(context, req));
        assertFalse(CredentialVerifier.rejectedQueryPassword(context, req));
    }

    @Test
    public void basicPasswordIsBoundToConfiguredUsername() {
        com.yadaventerprise.phoneserver.data.storage.ContentStore.setUsername(context, "alice");
        SimpleHttpServer.Request req = request();
        basic(req, "alice", "secret");
        assertTrue(CredentialVerifier.verify(context, req));

        SimpleHttpServer.Request wrong = request();
        basic(wrong, "bob", "secret");
        assertFalse(CredentialVerifier.verify(context, wrong));
    }

    @Test
    public void headerUsernameIsBoundWhenConfigured() {
        com.yadaventerprise.phoneserver.data.storage.ContentStore.setUsername(context, "alice");
        SimpleHttpServer.Request req = request();
        req.headers.put("x-auth-password", "secret");
        req.headers.put("x-auth-username", "bob");
        assertFalse(CredentialVerifier.verify(context, req));
        req.headers.put("x-auth-username", "alice");
        assertTrue(CredentialVerifier.verify(context, req));
    }
}
