package com.yadaventerprise.phoneserver.data.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class MfaStateTest {

    @Test
    public void roundTripsStateWithoutStoringPlaintext() {
        MfaState state = new MfaState();
        state.enabled = true;
        state.encryptedSecret = "ks2:abcdef";
        state.enrolledAt = 1234L;
        state.recoveryHashes.add(RecoveryCodes.hash("AB3DE-FG7JK"));
        JSONObject json = state.toJson();
        assertFalse(json.toString().contains("AB3DE"));
        assertFalse(json.toString().contains("secret="));
        MfaState loaded = MfaState.fromJson(json);
        assertTrue(loaded.enabled);
        assertEquals("ks2:abcdef", loaded.encryptedSecret);
        assertEquals(1234L, loaded.enrolledAt);
        assertEquals(1, loaded.recoveryRemaining());
    }

    @Test
    public void missingOrInvalidFieldsFallBackToSafeDefaults() throws JSONException {
        MfaState loaded = MfaState.fromJson(new JSONObject());
        assertFalse(loaded.enabled);
        assertEquals(30, loaded.stepSeconds);
        assertEquals(6, loaded.digits);
        assertEquals(1, loaded.window);
        assertEquals("SHA1", loaded.algorithm);
        assertEquals(0, loaded.recoveryRemaining());

        JSONObject bad = new JSONObject();
        bad.put("stepSeconds", 0);
        bad.put("digits", 99);
        bad.put("window", -4);
        bad.put("algorithm", "MD5");
        bad.put("recoveryHashes", new String[] {"short", "nothex"});
        MfaState sanitized = MfaState.fromJson(bad);
        assertEquals(30, sanitized.stepSeconds);
        assertEquals(6, sanitized.digits);
        assertEquals(1, sanitized.window);
        assertEquals("SHA1", sanitized.algorithm);
        assertEquals(0, sanitized.recoveryRemaining());
    }

    @Test
    public void enabledFlagRequiresAnEncryptedSecret() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("enabled", true);
        json.put("encryptedSecret", "plaintext-totp-secret");
        assertFalse(MfaState.fromJson(json).enabled);
    }

    @Test
    public void copyIsIndependent() {
        MfaState state = new MfaState();
        state.recoveryHashes.add(RecoveryCodes.hash("AB3DE-FG7JK"));
        MfaState copy = state.copy();
        copy.recoveryHashes.clear();
        assertEquals(1, state.recoveryRemaining());
    }
}
