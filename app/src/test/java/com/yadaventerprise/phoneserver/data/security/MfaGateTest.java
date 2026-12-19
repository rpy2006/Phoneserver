package com.yadaventerprise.phoneserver.data.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.content.Context;
import java.io.File;
import java.nio.file.Files;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class MfaGateTest {

    private static final long NOW = 1_700_000_000_000L;
    private static final String SUBJECT = "admin:local";
    private static final String IP = "10.4.0.8";

    private Context context;
    private MfaStore store;
    private String secret;
    private String recoveryCode;

    @Before
    public void setUp() throws Exception {
        context = RuntimeEnvironment.getApplication();
        File file = Files.createTempFile("mfa-gate", ".json").toFile();
        //noinspection ResultOfMethodCallIgnored
        file.delete();
        store = new MfaStore(file, new InMemorySecretBox());
        MfaStore.useForTesting(store);
        MfaChallengeStore.get().clear();

        MfaStore.Enrollment enrollment = store.beginEnrollment("PhoneServer", "owner", NOW);
        secret = secretOf(enrollment.provisioningUri);
        recoveryCode = enrollment.recoveryCodes.get(0);
        store.confirmEnrollment(TotpUtil.code(secret, NOW, 30, 6, "SHA1"), NOW);
    }

    @After
    public void tearDown() {
        MfaChallengeStore.reset();
        MfaStore.reset();
    }

    @Test
    public void validChallengeCompletesOnce() {
        MfaGate.Started started = MfaGate.begin(context, SUBJECT, IP, NOW);
        assertNotNull(started);
        long nextStep = NOW + 30_000L;
        String code = TotpUtil.code(secret, nextStep, 30, 6, "SHA1");
        assertEquals(MfaGate.Outcome.OK,
                MfaGate.complete(context, SUBJECT, IP, started.challengeId, code, nextStep));
        assertEquals(MfaGate.Outcome.INVALID,
                MfaGate.complete(context, SUBJECT, IP, started.challengeId, code, nextStep + 1));
    }

    @Test
    public void wrongContextCannotCompleteAnotherLogin() {
        MfaGate.Started started = MfaGate.begin(context, SUBJECT, IP, NOW);
        assertNotNull(started);
        long nextStep = NOW + 30_000L;
        String code = TotpUtil.code(secret, nextStep, 30, 6, "SHA1");
        assertEquals(MfaGate.Outcome.WRONG_CONTEXT,
                MfaGate.complete(context, "remote:other", IP, started.challengeId, code, nextStep));
        assertEquals(MfaGate.Outcome.INVALID,
                MfaGate.complete(context, SUBJECT, IP, started.challengeId, code, nextStep));
    }

    @Test
    public void recoveryCodeCannotBeReusedAcrossChallenges() {
        MfaGate.Started first = MfaGate.begin(context, SUBJECT, IP, NOW + 30_000L);
        assertNotNull(first);
        assertEquals(MfaGate.Outcome.OK, MfaGate.complete(context, SUBJECT, IP,
                first.challengeId, recoveryCode, NOW + 30_000L));

        MfaGate.Started second = MfaGate.begin(context, SUBJECT, IP, NOW + 60_000L);
        assertNotNull(second);
        assertEquals(MfaGate.Outcome.INVALID, MfaGate.complete(context, SUBJECT, IP,
                second.challengeId, recoveryCode, NOW + 60_000L));
    }

    @Test
    public void expiredChallengeIsRejected() {
        MfaGate.Started started = MfaGate.begin(context, SUBJECT, IP, NOW);
        assertNotNull(started);
        long later = NOW + MfaChallengeStore.TTL_MS + 1;
        assertEquals(MfaGate.Outcome.EXPIRED, MfaGate.complete(context, SUBJECT, IP,
                started.challengeId, TotpUtil.code(secret, later, 30, 6, "SHA1"), later));
    }

    private static String secretOf(String uri) {
        int start = uri.indexOf("secret=");
        String rest = uri.substring(start + 7);
        int end = rest.indexOf('&');
        return end < 0 ? rest : rest.substring(0, end);
    }
}
