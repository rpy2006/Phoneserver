package com.yadaventerprise.phoneserver.data.security;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * RFC 6238 time-based one-time passwords and otpauth provisioning URIs.
 *
 * <p>This is a pure helper: it never stores a secret, never logs one, and does
 * not perform any authentication by itself. Callers keep encrypted secrets and
 * decide when a verified code is sufficient. Verification accepts a bounded
 * +/- window of time steps to tolerate clock skew, and compares codes in
 * constant time.
 */
public final class TotpUtil {

    public static final int DEFAULT_DIGITS = 6;
    public static final int DEFAULT_STEP_SECONDS = 30;
    public static final int DEFAULT_WINDOW = 1;
    public static final String DEFAULT_ALGORITHM = "SHA1";

    private static final char[] BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();
    private static final int[] POW10 = {1, 10, 100, 1_000, 10_000, 100_000, 1_000_000, 10_000_000, 100_000_000};

    private TotpUtil() {
    }

    /** Generates a new random Base32 secret (no padding). */
    public static String newBase32Secret(int byteCount) {
        if (byteCount < 10 || byteCount > 64) {
            throw new IllegalArgumentException("secret size out of range");
        }
        byte[] raw = new byte[byteCount];
        new SecureRandom().nextBytes(raw);
        return encodeBase32(raw);
    }

    /** Encodes bytes as unpadded Base32 (RFC 4648). */
    public static String encodeBase32(byte[] bytes) {
        if (bytes == null || bytes.length == 0) throw new IllegalArgumentException("empty secret");
        StringBuilder out = new StringBuilder((bytes.length * 8 + 4) / 5);
        int bits = 0;
        int value = 0;
        for (byte b : bytes) {
            value = (value << 8) | (b & 0xFF);
            bits += 8;
            while (bits >= 5) {
                out.append(BASE32_ALPHABET[(value >>> (bits - 5)) & 31]);
                bits -= 5;
            }
        }
        if (bits > 0) out.append(BASE32_ALPHABET[(value << (5 - bits)) & 31]);
        return out.toString();
    }

    /** Decodes Base32, tolerating spaces, hyphens and trailing padding only. */
    public static byte[] decodeBase32(String text) {
        if (text == null) throw new IllegalArgumentException("missing secret");
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = Character.toUpperCase(text.charAt(i));
            if (c == ' ' || c == '-') continue;
            if (c == '=') break;
            clean.append(c);
        }
        if (clean.length() == 0) throw new IllegalArgumentException("empty secret");
        byte[] out = new byte[(clean.length() * 5) / 8];
        int outIndex = 0;
        int bits = 0;
        int value = 0;
        for (int i = 0; i < clean.length(); i++) {
            int index = characterValue(clean.charAt(i));
            if (index < 0) throw new IllegalArgumentException("invalid base32 character");
            value = (value << 5) | index;
            bits += 5;
            if (bits >= 8) {
                out[outIndex++] = (byte) ((value >>> (bits - 8)) & 0xFF);
                bits -= 8;
            }
        }
        if (outIndex != out.length) throw new IllegalArgumentException("invalid base32 length");
        return out;
    }

    private static int characterValue(char c) {
        for (int i = 0; i < BASE32_ALPHABET.length; i++) {
            if (BASE32_ALPHABET[i] == c) return i;
        }
        return -1;
    }

    /** Produces the digits for a counter using the selected HMAC algorithm. */
    public static String codeForCounter(byte[] key, long counter, int digits, String algorithm) {
        validateParameters(digits, 1, algorithm, 0);
        if (key == null || key.length == 0) throw new IllegalArgumentException("missing key");
        try {
            String macName = "Hmac" + algorithm;
            Mac mac = Mac.getInstance(macName);
            mac.init(new SecretKeySpec(key, macName));
            byte[] hash = mac.doFinal(counterBytes(counter));
            int offset = hash[hash.length - 1] & 0x0F;
            int binary = ((hash[offset] & 0x7F) << 24)
                    | ((hash[offset + 1] & 0xFF) << 16)
                    | ((hash[offset + 2] & 0xFF) << 8)
                    | (hash[offset + 3] & 0xFF);
            int otp = binary % POW10[digits];
            return String.format(Locale.US, "%0" + digits + "d", otp);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("TOTP HMAC unavailable", e);
        }
    }

    private static byte[] counterBytes(long counter) {
        byte[] out = new byte[8];
        for (int i = 7; i >= 0; i--) {
            out[i] = (byte) (counter & 0xFF);
            counter >>>= 8;
        }
        return out;
    }

    /** Time-step index for a timestamp; used to reject replay of the same TOTP value. */
    public static long stepFor(long nowMillis, int stepSeconds) {
        if (stepSeconds < 1) throw new IllegalArgumentException("step out of range");
        return Math.floorDiv(nowMillis, stepSeconds * 1000L);
    }

    /** Produces the current code for a Base32 secret. */
    public static String code(String base32Secret, long nowMillis, int stepSeconds, int digits, String algorithm) {
        validateParameters(digits, stepSeconds, algorithm, 0);
        byte[] key = decodeBase32(base32Secret);
        long counter = stepFor(nowMillis, stepSeconds);
        return codeForCounter(key, counter, digits, algorithm);
    }

    /**
     * Verifies a submitted code across a bounded window of time steps.
     *
     * @return true only for a well-formed, matching, non-expired code
     */
    public static boolean verify(String base32Secret, String submitted, long nowMillis,
                                 int stepSeconds, int digits, int window, String algorithm) {
        validateParameters(digits, stepSeconds, algorithm, window);
        byte[] key = decodeBase32(base32Secret);
        if (submitted == null || submitted.length() != digits) return false;
        for (int i = 0; i < submitted.length(); i++) {
            if (submitted.charAt(i) < '0' || submitted.charAt(i) > '9') return false;
        }
        long step = stepFor(nowMillis, stepSeconds);
        boolean match = false;
        for (int delta = -window; delta <= window; delta++) {
            match |= constantTimeEquals(submitted, codeForCounter(key, step + delta, digits, algorithm));
        }
        return match;
    }

    private static void validateParameters(int digits, int stepSeconds, String algorithm, int window) {
        if (digits < 6 || digits > 8) throw new IllegalArgumentException("digits out of range");
        if (stepSeconds < 1 || stepSeconds > 300) throw new IllegalArgumentException("step out of range");
        if (window < 0 || window > 5) throw new IllegalArgumentException("window out of range");
        if (!("SHA1".equals(algorithm) || "SHA256".equals(algorithm) || "SHA512".equals(algorithm))) {
            throw new IllegalArgumentException("unsupported algorithm");
        }
    }

    /** Length-safe constant-time comparison for ASCII codes. */
    public static boolean constantTimeEquals(String left, String right) {
        if (left == null || right == null) return false;
        int diff = left.length() ^ right.length();
        int limit = Math.max(left.length(), right.length());
        for (int i = 0; i < limit; i++) {
            int a = i < left.length() ? left.charAt(i) : 0;
            int b = i < right.length() ? right.charAt(i) : 0;
            diff |= a ^ b;
        }
        return diff == 0;
    }

    /** otpauth:// URI consumed by standard authenticator apps. */
    public static String provisioningUri(String issuer, String account, String base32Secret,
                                         int digits, int stepSeconds, String algorithm) {
        validateParameters(digits, stepSeconds, algorithm, 0);
        byte[] key = decodeBase32(base32Secret);
        String secret = encodeBase32(key);
        try {
            String label = encode(issuer) + ":" + encode(account);
            return "otpauth://totp/" + label
                    + "?secret=" + secret
                    + "&issuer=" + encode(issuer)
                    + "&algorithm=" + algorithm
                    + "&digits=" + digits
                    + "&period=" + stepSeconds;
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 unavailable", e);
        }
    }

    private static String encode(String value) throws UnsupportedEncodingException {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8.name());
    }
}
