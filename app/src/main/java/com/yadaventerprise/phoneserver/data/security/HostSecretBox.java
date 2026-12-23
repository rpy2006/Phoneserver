package com.yadaventerprise.phoneserver.data.security;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import android.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Process-local AES/GCM box used only when running host unit tests, where the
 * Android Keystore provider is unavailable. Real devices always use
 * {@link SecuritySecretStore#BOX}. It has the same versioned ciphertext format
 * so migration and fail-closed behaviour are exercised by the tests.
 */
public final class HostSecretBox implements SecretBox {

    private static final String PREFIX = "ks2:";
    private final SecretKey key;

    public HostSecretBox() {
        try {
            KeyGenerator generator = KeyGenerator.getInstance("AES");
            generator.init(256, new SecureRandom());
            key = generator.generateKey();
        } catch (Exception e) {
            throw new IllegalStateException("host test box unavailable", e);
        }
    }

    @Override
    public String encrypt(String plain) {
        if (plain == null || plain.isEmpty()) return "";
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] enc = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[1 + iv.length + enc.length];
            combined[0] = (byte) iv.length;
            System.arraycopy(iv, 0, combined, 1, iv.length);
            System.arraycopy(enc, 0, combined, 1 + iv.length, enc.length);
            return PREFIX + base64Encode(combined);
        } catch (Exception e) {
            throw new IllegalStateException("host test encrypt failed", e);
        }
    }

    @Override
    public String decrypt(String value) {
        if (!isEncrypted(value)) throw new IllegalArgumentException("bad ciphertext");
        try {
            byte[] combined = base64Decode(value.substring(PREFIX.length()));
            int ivLen = combined[0] & 0xff;
            byte[] iv = new byte[ivLen];
            byte[] enc = new byte[combined.length - 1 - ivLen];
            System.arraycopy(combined, 1, iv, 0, ivLen);
            System.arraycopy(combined, 1 + ivLen, enc, 0, enc.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(enc), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("host test decrypt failed", e);
        }
    }

    @Override
    public boolean isEncrypted(String value) {
        return value != null && value.startsWith(PREFIX);
    }

    private static String base64Encode(byte[] bytes) {
        try {
            String v = Base64.encodeToString(bytes, Base64.NO_WRAP);
            if (v != null && !v.isEmpty()) return v;
        } catch (Throwable ignored) { }
        try {
            Object encoder = Class.forName("java.util.Base64").getMethod("getEncoder").invoke(null);
            Object noPad = encoder.getClass().getMethod("withoutPadding").invoke(encoder);
            return (String) noPad.getClass().getMethod("encodeToString", byte[].class).invoke(noPad, (Object) bytes);
        } catch (Throwable t) {
            throw new IllegalStateException("base64 encode unavailable", t);
        }
    }

    private static byte[] base64Decode(String value) {
        try {
            byte[] v = Base64.decode(value, Base64.NO_WRAP);
            if (v != null && v.length > 0) return v;
        } catch (Throwable ignored) { }
        try {
            Object decoder = Class.forName("java.util.Base64").getMethod("getDecoder").invoke(null);
            return (byte[]) decoder.getClass().getMethod("decode", String.class).invoke(decoder, value);
        } catch (Throwable t) {
            throw new IllegalStateException("base64 decode unavailable", t);
        }
    }
}
