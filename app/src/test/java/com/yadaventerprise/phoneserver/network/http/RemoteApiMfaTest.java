package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.remote.RemoteRole;
import com.yadaventerprise.phoneserver.data.remote.RemoteSessionStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettings;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettingsStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteUser;
import com.yadaventerprise.phoneserver.data.remote.RemoteUserStore;
import com.yadaventerprise.phoneserver.data.security.InMemorySecretBox;
import com.yadaventerprise.phoneserver.data.security.MfaChallengeStore;
import com.yadaventerprise.phoneserver.data.security.MfaStore;
import com.yadaventerprise.phoneserver.data.security.TotpUtil;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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

/** MFA challenge enforcement on remote password login. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class RemoteApiMfaTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String IP = "10.7.0.9";
    private static final String USERNAME = "mfauser";
    private static final String PASSWORD = "mfa-pass-123";

    private Context context;
    private String secret;
    private String recoveryCode;

    @Before
    public void setUp() throws Exception {
        DataTestSupport.assumeRobolectricRuntimeSupported();
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.getRoot());
        ContentStore.setPassword(context, "admin-secret");
        ContentStore.setApiRateLimitPerMinute(context, 5000);

        RemoteUserStore.reset();
        RemoteSessionStore.reset();
        RemoteSettingsStore.reset();
        RemoteUserStore.get(context).clear();
        RemoteSessionStore.get(context).clear();
        RemoteSettings settings = RemoteSettingsStore.get(context).get();
        settings.enabled = true;
        settings.requireHttps = true;
        RemoteSettingsStore.get(context).save(settings);

        RemoteUser draft = new RemoteUser();
        draft.username = USERNAME;
        draft.role = RemoteRole.VIEWER;
        assertNotNull(RemoteUserStore.get(context).create(draft, PASSWORD));

        MfaChallengeStore.reset();
        MfaChallengeStore.get().clear();
        File file = Files.createTempFile("remote-api-mfa", ".json").toFile();
        //noinspection ResultOfMethodCallIgnored
        file.delete();
        MfaStore store = new MfaStore(file, new InMemorySecretBox());
        long enrolledAt = System.currentTimeMillis();
        MfaStore.Enrollment enrollment = store.beginEnrollment("PhoneServer", USERNAME, enrolledAt);
        secret = secretOf(enrollment.provisioningUri);
        recoveryCode = enrollment.recoveryCodes.get(0);
        store.confirmEnrollment(TotpUtil.code(secret, enrolledAt, 30, 6, "SHA1"), enrolledAt);
        MfaStore.useForTesting(store);
    }

    @After
    public void tearDown() {
        MfaChallengeStore.reset();
        MfaStore.reset();
        RemoteUserStore.reset();
        RemoteSessionStore.reset();
        RemoteSettingsStore.reset();
    }

    @Test
    public void remotePasswordLoginRequiresSecondFactorBeforeSessionCreation() throws Exception {
        Response challenge = login(PASSWORD);
        assertEquals(401, challenge.status);
        JSONObject body = body(challenge);
        assertEquals(true, body.optBoolean("mfaRequired"));
        String challengeId = body.getString("challengeId");

        Response denied = login(PASSWORD, challengeId, "000000");
        assertEquals(401, denied.status);

        Response ok = login(PASSWORD, challengeId,
                TotpUtil.code(secret, System.currentTimeMillis() + 30_000L, 30, 6, "SHA1"));
        assertEquals(200, ok.status);
        assertFalse(body(ok).optString("token", "").isEmpty());
    }

    @Test
    public void recoveryCodeCannotBeReusedForRemoteLogin() throws Exception {
        Response first = login(PASSWORD);
        Response ok = login(PASSWORD, body(first).getString("challengeId"), recoveryCode);
        assertEquals(200, ok.status);

        Response second = login(PASSWORD);
        Response replay = login(PASSWORD, body(second).getString("challengeId"), recoveryCode);
        assertEquals(401, replay.status);
    }

    private Response login(String password) throws Exception {
        return login(password, "", "");
    }

    private Response login(String password, String challengeId, String code) throws Exception {
        SimpleHttpServer.Request req = new SimpleHttpServer.Request();
        req.method = "POST";
        req.path = DataApi.BASE + "/remote/auth/login";
        req.remoteIp = IP;
        req.secure = true;
        JSONObject json = new JSONObject();
        json.put("username", USERNAME);
        json.put("password", password);
        if (!challengeId.isEmpty()) json.put("mfaChallengeId", challengeId);
        if (!code.isEmpty()) json.put("mfaCode", code);
        req.body = json.toString().getBytes(StandardCharsets.UTF_8);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataApi.handle(context, req, out);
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

    private static String secretOf(String uri) {
        int start = uri.indexOf("secret=");
        String rest = uri.substring(start + 7);
        int end = rest.indexOf('&');
        return end < 0 ? rest : rest.substring(0, end);
    }
}
