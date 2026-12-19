package com.yadaventerprise.phoneserver.data.security;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import org.junit.Test;

public class TotpUtilTest {

    private static final String RFC_SECRET = TotpUtil.encodeBase32("12345678901234567890".getBytes(StandardCharsets.US_ASCII));

    @Test
    public void matchesRfc6238Sha1Vectors() {
        assertEquals("94287082", TotpUtil.codeForCounter(RfcBytes(20), 1L, 8, "SHA1"));
        assertEquals("07081804", TotpUtil.codeForCounter(RfcBytes(20), 1111111109L / 30, 8, "SHA1"));
        assertEquals("14050471", TotpUtil.codeForCounter(RfcBytes(20), 1111111111L / 30, 8, "SHA1"));
        assertEquals("89005924", TotpUtil.codeForCounter(RfcBytes(20), 1234567890L / 30, 8, "SHA1"));
        assertEquals("69279037", TotpUtil.codeForCounter(RfcBytes(20), 2000000000L / 30, 8, "SHA1"));
        assertEquals("65353130", TotpUtil.codeForCounter(RfcBytes(20), 20000000000L / 30, 8, "SHA1"));
    }

    @Test
    public void matchesRfc6238Sha256AndSha512Vectors() {
        assertEquals("46119246", TotpUtil.codeForCounter(
                "12345678901234567890123456789012".getBytes(StandardCharsets.US_ASCII), 1L, 8, "SHA256"));
        assertEquals("90693936", TotpUtil.codeForCounter(
                "1234567890123456789012345678901234567890123456789012345678901234"
                        .getBytes(StandardCharsets.US_ASCII), 1L, 8, "SHA512"));
    }

    @Test
    public void acceptsCurrentAndOneAdjacentStep() {
        long now = 1111111111L * 1000;
        String code = TotpUtil.code(RFC_SECRET, now, 30, 6, "SHA1");
        assertEquals("050471", code);
        assertTrue(TotpUtil.verify(RFC_SECRET, code, now, 30, 6, 1, "SHA1"));
        assertTrue(TotpUtil.verify(RFC_SECRET, code, now + 30_000, 30, 6, 1, "SHA1"));
        assertFalse(TotpUtil.verify(RFC_SECRET, code, now + 90_000, 30, 6, 1, "SHA1"));
    }

    @Test
    public void rejectsInvalidAndExpiredCodes() {
        long now = 1_700_000_000_000L;
        assertFalse(TotpUtil.verify(RFC_SECRET, "000000", now, 30, 6, 1, "SHA1"));
        assertFalse(TotpUtil.verify(RFC_SECRET, "abcdef", now, 30, 6, 1, "SHA1"));
        assertFalse(TotpUtil.verify(RFC_SECRET, "12345", now, 30, 6, 1, "SHA1"));
        assertFalse(TotpUtil.verify(RFC_SECRET, null, now, 30, 6, 1, "SHA1"));
        String stale = TotpUtil.code(RFC_SECRET, now - (5 * 30_000), 30, 6, "SHA1");
        assertFalse(TotpUtil.verify(RFC_SECRET, stale, now, 30, 6, 1, "SHA1"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsUnsafeVerificationParameters() {
        TotpUtil.verify(RFC_SECRET, "123456", 0, 0, 6, 1, "SHA1");
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsUnsupportedAlgorithm() {
        TotpUtil.verify(RFC_SECRET, "123456", 0, 30, 6, 1, "MD5");
    }

    @Test
    public void base32RoundTripsAndRejectsGarbage() {
        byte[] bytes = new byte[] {0, 1, 2, 3, 127, (byte) 200, (byte) 255, 42};
        assertArrayEquals(bytes, TotpUtil.decodeBase32(TotpUtil.encodeBase32(bytes)));
        assertArrayEquals(bytes, TotpUtil.decodeBase32(TotpUtil.encodeBase32(bytes).toLowerCase() + "=="));
        try {
            TotpUtil.decodeBase32("A!B$CD");
            throw new AssertionError("invalid base32 accepted");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }

    @Test
    public void generatedSecretIsRandomBase32() {
        String a = TotpUtil.newBase32Secret(20);
        String b = TotpUtil.newBase32Secret(20);
        assertEquals(32, a.length());
        assertTrue(a.matches("[A-Z2-7]+"));
        assertFalse(a.equals(b));
    }

    @Test
    public void provisioningUriIsEncodedAndBoundToIssuer() {
        String uri = TotpUtil.provisioningUri("PhoneServer", "Owner User", RFC_SECRET, 6, 30, "SHA1");
        assertTrue(uri.startsWith("otpauth://totp/PhoneServer:Owner+User?"));
        assertTrue(uri.contains("secret=" + RFC_SECRET));
        assertTrue(uri.contains("issuer=PhoneServer"));
        assertTrue(uri.contains("algorithm=SHA1"));
        assertTrue(uri.contains("digits=6"));
        assertTrue(uri.contains("period=30"));
    }

    @Test
    public void constantTimeCompareHandlesDifferentLengths() {
        assertTrue(TotpUtil.constantTimeEquals("123456", "123456"));
        assertFalse(TotpUtil.constantTimeEquals("12345", "123456"));
        assertFalse(TotpUtil.constantTimeEquals("123456", "123457"));
        assertFalse(TotpUtil.constantTimeEquals(null, "123456"));
    }

    private static byte[] RfcBytes(int length) {
        return "12345678901234567890".substring(0, length).getBytes(StandardCharsets.US_ASCII);
    }
}
