package com.yadaventerprise.phoneserver.data.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Single-use MFA recovery code generation and hashing.
 *
 * <p>Only SHA-256 hashes are ever persisted. Codes are high entropy (50 bits),
 * so a fixed domain-separated hash is sufficient; no password KDF is needed and
 * no raw code is written to disk or logs.
 */
public final class RecoveryCodes {

    /** Crockford-style alphabet: no I, L, O or U to avoid transcription errors. */
    private static final char[] ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();
    private static final int CODE_LENGTH = 10;
    private static final String HASH_DOMAIN = "phoneserver-recovery-v1:";

    private RecoveryCodes() {
    }

    /** Generates {@code count} distinct codes in XXXXX-XXXXX display form. */
    public static List<String> generate(int count, SecureRandom random) {
        if (count < 1 || count > 20) throw new IllegalArgumentException("count out of range");
        SecureRandom rnd = random != null ? random : new SecureRandom();
        List<String> codes = new ArrayList<>(count);
        while (codes.size() < count) {
            char[] chars = new char[CODE_LENGTH];
            for (int i = 0; i < CODE_LENGTH; i++) {
                chars[i] = ALPHABET[rnd.nextInt(ALPHABET.length)];
            }
            String code = new String(chars);
            if (!codes.contains(code)) codes.add(format(code));
        }
        return codes;
    }

    /** Uppercases, strips separators and maps commonly confused characters. */
    public static String normalize(String input) {
        if (input == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < input.length(); i++) {
            char c = Character.toUpperCase(input.charAt(i));
            if (c == '-' || c == ' ' || c == '\t') continue;
            if (c == 'O') c = '0';
            if (c == 'I' || c == 'L') c = '1';
            out.append(c);
        }
        return out.toString();
    }

    public static String format(String normalized) {
        String value = normalize(normalized);
        if (value.length() != CODE_LENGTH) return value;
        return value.substring(0, 5) + "-" + value.substring(5);
    }

    public static boolean isValidFormat(String input) {
        String value = normalize(input);
        if (value.length() != CODE_LENGTH) return false;
        for (int i = 0; i < value.length(); i++) {
            boolean found = false;
            for (char c : ALPHABET) {
                if (c == value.charAt(i)) {
                    found = true;
                    break;
                }
            }
            if (!found) return false;
        }
        return true;
    }

    /** Domain-separated SHA-256 hash; safe to persist, never reversible. */
    public static String hash(String input) {
        String normalized = normalize(input);
        if (!isValidFormat(normalized)) throw new IllegalArgumentException("invalid recovery code");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((HASH_DOMAIN + normalized).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) hex.append(String.format(Locale.US, "%02x", b & 0xFF));
            return hex.toString();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
