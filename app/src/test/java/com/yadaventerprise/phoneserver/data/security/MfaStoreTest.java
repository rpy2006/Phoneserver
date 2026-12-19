package com.yadaventerprise.phoneserver.data.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.net.Uri;
import java.io.File;
import java.nio.file.Files;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class MfaStoreTest {

    private MfaStore store;
    private long now;

    @Before
    public void setUp() throws Exception {
        File file = Files.createTempFile("mfa", ".json").toFile();
        //noinspection ResultOfMethodCallIgnored
        file.delete();
        store = new MfaStore(file, new InMemorySecretBox());
        now = 1_700_000_000_000L;
    }

    @Test
    public void enrollmentRequiresValidCodeThenVerifies() {
        MfaStore.Enrollment enrollment = store.beginEnrollment("PhoneServer", "owner", now);
        assertFalse(store.isEnabled());
        String secret = Uri.parse(enrollment.provisioningUri).getQueryParameter("secret");
        assertTrue(secret != null && secret.length() >= 16);
        assertEquals(10, enrollment.recoveryCodes.size());
        assertFalse(store.confirmEnrollment("000000", now));
        assertTrue(store.confirmEnrollment(TotpUtil.code(secret, now, 30, 6, "SHA1"), now));
        assertTrue(store.isEnabled());
        assertEquals(MfaStore.VerifyResult.OK,
                store.verifyCode(TotpUtil.code(secret, now + 30_000, 30, 6, "SHA1"), now + 30_000));
    }

    @Test
    public void expiredAndInvalidCodesAreRejected() {
        MfaStore.Enrollment enrollment = store.beginEnrollment("PhoneServer", "owner", now);
        String secret = Uri.parse(enrollment.provisioningUri).getQueryParameter("secret");
        store.confirmEnrollment(TotpUtil.code(secret, now, 30, 6, "SHA1"), now);
        String stale = TotpUtil.code(secret, now - (10 * 30_000L), 30, 6, "SHA1");
        assertEquals(MfaStore.VerifyResult.INVALID, store.verifyCode(stale, now));
        assertEquals(MfaStore.VerifyResult.INVALID, store.verifyCode("abcdef", now));
        assertEquals(MfaStore.VerifyResult.INVALID, store.verifyCode("12345", now));
    }

    @Test
    public void recoveryCodeIsSingleUse() {
        MfaStore.Enrollment enrollment = store.beginEnrollment("PhoneServer", "owner", now);
        String secret = Uri.parse(enrollment.provisioningUri).getQueryParameter("secret");
        store.confirmEnrollment(TotpUtil.code(secret, now, 30, 6, "SHA1"), now);
        String code = enrollment.recoveryCodes.get(0);
        MfaStore.RecoveryResult first = store.useRecoveryCode(code, now);
        assertTrue(first.ok);
        assertEquals(9, first.remaining);
        assertFalse(store.useRecoveryCode(code, now + 1).ok);
    }

    @Test
    public void repeatedFailuresCauseTemporaryLockout() {
        MfaStore.Enrollment enrollment = store.beginEnrollment("PhoneServer", "owner", now);
        String secret = Uri.parse(enrollment.provisioningUri).getQueryParameter("secret");
        store.confirmEnrollment(TotpUtil.code(secret, now, 30, 6, "SHA1"), now);
        for (int i = 0; i < 5; i++) {
            assertEquals(MfaStore.VerifyResult.INVALID, store.verifyCode("000000", now + i));
        }
        assertTrue(store.isLocked(now + 5));
        assertEquals(MfaStore.VerifyResult.LOCKED,
                store.verifyCode(TotpUtil.code(secret, now + 6, 30, 6, "SHA1"), now + 6));
        assertFalse(store.useRecoveryCode(enrollment.recoveryCodes.get(0), now + 6).ok);
        assertEquals(MfaStore.VerifyResult.OK,
                store.verifyCode(TotpUtil.code(secret, now + 70_000, 30, 6, "SHA1"), now + 70_000));
    }

    @Test
    public void totpCodeCannotBeReplayedWithinItsWindow() {
        MfaStore.Enrollment enrollment = store.beginEnrollment("PhoneServer", "owner", now);
        String secret = Uri.parse(enrollment.provisioningUri).getQueryParameter("secret");
        store.confirmEnrollment(TotpUtil.code(secret, now, 30, 6, "SHA1"), now);
        long nextStep = now + 30_000L;
        String code = TotpUtil.code(secret, nextStep, 30, 6, "SHA1");
        assertEquals(MfaStore.VerifyResult.OK, store.verifyCode(code, nextStep));
        assertEquals(MfaStore.VerifyResult.INVALID, store.verifyCode(code, nextStep + 1_000L));
    }

    @Test
    public void disableInvalidatesAllMfaFactors() {
        MfaStore.Enrollment enrollment = store.beginEnrollment("PhoneServer", "owner", now);
        String secret = Uri.parse(enrollment.provisioningUri).getQueryParameter("secret");
        store.confirmEnrollment(TotpUtil.code(secret, now, 30, 6, "SHA1"), now);
        store.disable();
        assertFalse(store.isEnabled());
        assertEquals(MfaStore.VerifyResult.NOT_ENABLED, store.verifyCode("000000", now));
        assertEquals(MfaStore.RecoveryResult.NOT_ENABLED,
                store.useRecoveryCode(enrollment.recoveryCodes.get(0), now));
    }
}
