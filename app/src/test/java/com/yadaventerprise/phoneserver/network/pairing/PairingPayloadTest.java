package com.yadaventerprise.phoneserver.network.pairing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class PairingPayloadTest {

    @Before
    public void setUp() {
        DataTestSupport.assumeRobolectricRuntimeSupported();
    }

    @Test
    public void qrPayloadCarriesOnlyCodeUrlFingerprintAndName() throws Exception {
        String text = PairingPayload.build("https://192.168.1.10:8443", "fp123", "code456", "Tablet");
        JSONObject json = new JSONObject(text);
        assertEquals(2, json.getInt("v"));
        assertEquals("phoneserver", json.getString("type"));
        assertEquals("https://192.168.1.10:8443", json.getString("url"));
        assertEquals("fp123", json.getString("fingerprint"));
        assertEquals("code456", json.getString("pairingCode"));
        assertFalse(json.has("token"));
        assertFalse(json.has("password"));
        assertFalse(json.has("privateKey"));

        PairingPayload parsed = PairingPayload.parse(text);
        assertNotNull(parsed);
        assertTrue(parsed.pairing);
        assertEquals("code456", parsed.code);
        assertEquals("fp123", parsed.fingerprint);
        assertEquals("Tablet", parsed.name);
    }

    @Test
    public void rejectsForeignPayloadsAndInvalidUris() {
        assertNull(PairingPayload.parse("{\"type\":\"other\",\"pairingCode\":\"x\"}"));
        assertNull(PairingPayload.parse("ftp://example.com/pair"));
        assertNull(PairingPayload.parse("not a uri"));

        PairingPayload urlOnly = PairingPayload.parse("https://192.168.1.10:8443");
        assertNotNull(urlOnly);
        assertFalse(urlOnly.pairing);
    }
}
