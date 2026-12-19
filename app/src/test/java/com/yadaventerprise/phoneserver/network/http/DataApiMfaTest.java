package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.security.InMemorySecretBox;
import com.yadaventerprise.phoneserver.data.security.MfaChallengeStore;
import com.yadaventerprise.phoneserver.data.security.MfaStore;
import com.yadaventerprise.phoneserver.data.security.TotpUtil;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.tokens.TokenStore;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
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

/** MFA challenge enforcement on the interactive /api/v1 password credential. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class DataApiMfaTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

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

        MfaChallengeStore.reset();
        MfaChallengeStore.get().clear();
        File file = Files.createTempFile("data-api-mfa", ".json").toFile();
        //noinspection ResultOfMethodCallIgnored
        file.delete();
        MfaStore store = new MfaStore(file, new InMemorySecretBox());
        long enrolledAt = System.currentTimeMillis();
        MfaStore.Enrollment enrollment = store.beginEnrollment("PhoneServer", "owner", enrolledAt);
        secret = secretOf(enrollment.provisioningUri);
        recoveryCode = enrollment.recoveryCodes.get(0);
        assertTrue(store.confirmEnrollment(TotpUtil.code(secret, enrolledAt, 30, 6, "SHA1"), enrolledAt));
        MfaStore.useForTesting(store);
    }

    @After
    public void tearDown() {
        MfaChallengeStore.reset();
        MfaStore.reset();
    }

    @Test
    public void passwordAloneIsRejectedAndChallengeCompletesWithTotp() throws Exception {
        Response challenge = get(DataApi.BASE + "/projects", header("x-auth-password", "admin-secret"));
        assertEquals(401, challenge.status);
        assertTrue(challenge.text.contains("mfaRequired"));
        String challengeId = challengeId(challenge);
        assertNotNull(challengeId);

        String code = TotpUtil.code(secret, System.currentTimeMillis() + 30_000L, 30, 6, "SHA1");
        Map<String, String> headers = header("x-auth-password", "admin-secret");
        headers.put("x-mfa-challenge-id", challengeId);
        headers.put("x-mfa-code", code);
        Response ok = get(DataApi.BASE + "/projects", headers);
        assertEquals(200, ok.status);
    }

    @Test
    public void invalidTotpDoesNotGrantAccessButNewChallengeCanSucceed() throws Exception {
        Response challenge = get(DataApi.BASE + "/projects", header("x-auth-password", "admin-secret"));
        assertEquals(401, challenge.status);
        Map<String, String> bad = header("x-auth-password", "admin-secret");
        bad.put("x-mfa-challenge-id", challengeId(challenge));
        bad.put("x-mfa-code", "000000");
        assertEquals(401, get(DataApi.BASE + "/projects", bad).status);

        Response second = get(DataApi.BASE + "/projects", header("x-auth-password", "admin-secret"));
        Map<String, String> good = header("x-auth-password", "admin-secret");
        good.put("x-mfa-challenge-id", challengeId(second));
        good.put("x-mfa-code", TotpUtil.code(secret, System.currentTimeMillis() + 30_000L, 30, 6, "SHA1"));
        assertEquals(200, get(DataApi.BASE + "/projects", good).status);
    }

    @Test
    public void recoveryCodeIsSingleUseAcrossHttpChallenges() throws Exception {
        Response first = get(DataApi.BASE + "/projects", header("x-auth-password", "admin-secret"));
        Map<String, String> good = header("x-auth-password", "admin-secret");
        good.put("x-mfa-challenge-id", challengeId(first));
        good.put("x-mfa-code", recoveryCode);
        assertEquals(200, get(DataApi.BASE + "/projects", good).status);

        Response second = get(DataApi.BASE + "/projects", header("x-auth-password", "admin-secret"));
        Map<String, String> replay = header("x-auth-password", "admin-secret");
        replay.put("x-mfa-challenge-id", challengeId(second));
        replay.put("x-mfa-code", recoveryCode);
        assertEquals(401, get(DataApi.BASE + "/projects", replay).status);
    }

    @Test
    public void apiTokensRemainNonInteractiveAndMfaIsNotRequired() throws Exception {
        TokenStore.Created token = TokenStore.create(context, "automation", null, true);
        Map<String, String> headers = header("authorization", "Bearer " + token.token);
        assertEquals(200, get(DataApi.BASE + "/projects", headers).status);
    }

    private static final class Response {
        final int status;
        final String text;

        Response(int status, String text) {
            this.status = status;
            this.text = text;
        }
    }

    private Response get(String path, Map<String, String> headers) {
        SimpleHttpServer.Request req = new SimpleHttpServer.Request();
        req.method = "GET";
        req.path = path;
        req.remoteIp = "10.9.0.7";
        req.headers.putAll(headers);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            DataApi.handle(context, req, out);
        } catch (Exception e) {
            throw new AssertionError("DataApi.handle threw", e);
        }
        String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
        String[] parts = text.split("\r\n")[0].split(" ");
        return new Response(Integer.parseInt(parts[1]), text);
    }

    private static Map<String, String> header(String key, String value) {
        Map<String, String> map = new HashMap<>();
        map.put(key, value);
        return map;
    }

    private static String challengeId(Response response) throws Exception {
        String body = response.text.substring(response.text.indexOf("\r\n\r\n") + 4);
        return new JSONObject(body).getString("challengeId");
    }

    private static String secretOf(String uri) {
        int start = uri.indexOf("secret=");
        String rest = uri.substring(start + 7);
        int end = rest.indexOf('&');
        return end < 0 ? rest : rest.substring(0, end);
    }
}
