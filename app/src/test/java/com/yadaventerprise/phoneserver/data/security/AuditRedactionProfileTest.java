package com.yadaventerprise.phoneserver.data.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Audit exports are deny-by-default and sanitise every copied value. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AuditRedactionProfileTest {

    @Test
    public void dropsSecretFieldsAndUnknownFields() throws Exception {
        JSONObject raw = new JSONObject();
        raw.put("time", 100L);
        raw.put("ip", "203.0.113.9");
        raw.put("path", "/api/delete");
        raw.put("status", 403);
        raw.put("tokenId", "tok-abc");
        raw.put("secret", "ks1:supersecret");
        raw.put("password", "hunter2");
        raw.put("someNewField", "should-not-leak");

        JSONObject redacted = AuditRedactionProfile.redact(
                AuditRedactionProfile.SOURCE_ACCESS, raw);

        assertEquals(100L, redacted.getLong("time"));
        assertEquals("/api/delete", redacted.getString("path"));
        assertFalse(redacted.has("tokenId"));
        assertFalse(redacted.has("secret"));
        assertFalse(redacted.has("password"));
        assertFalse(redacted.has("someNewField"));
    }

    @Test
    public void stripsQueryStringsFromPaths() {
        assertEquals("/files/report.pdf",
                AuditRedactionProfile.stripQuery("/files/report.pdf?pw=secret&token=abc"));
        assertEquals("/files/report.pdf", AuditRedactionProfile.stripQuery("/files/report.pdf"));
    }

    @Test
    public void sanitisesCredentialLikeValues() throws Exception {
        JSONObject raw = new JSONObject();
        raw.put("time", 1L);
        raw.put("path", "/files/report.pdf?pw=super-secret");
        raw.put("detail", "Authorization: Bearer abc123 refused");

        JSONObject redacted = AuditRedactionProfile.redact(
                AuditRedactionProfile.SOURCE_EVENT, raw);

        assertFalse(redacted.getString("path").contains("super-secret"));
        assertFalse(redacted.getString("detail").contains("abc123"));
        assertTrue(redacted.getString("detail").contains("[redacted]"));
    }

    @Test
    public void dropsCiphertextMarkersEvenInAllowedFields() throws Exception {
        JSONObject raw = new JSONObject();
        raw.put("time", 1L);
        raw.put("detail", "ks1:encryptedmaterial");

        JSONObject redacted = AuditRedactionProfile.redact(
                AuditRedactionProfile.SOURCE_EVENT, raw);

        assertFalse(redacted.has("detail"));
    }
}
