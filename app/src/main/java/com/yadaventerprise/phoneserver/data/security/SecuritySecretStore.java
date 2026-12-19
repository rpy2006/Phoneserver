package com.yadaventerprise.phoneserver.data.security;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Keystore-backed, versioned secret encryption for the Security Center.
 *
 * <p>Keys live in Android Keystore and never in app files. Ciphertext carries a
 * version prefix so new writes use the current key while older values can still
 * be read and migrated. Callers store only the returned ciphertext, never the
 * plaintext. Failures are thrown so a broken Keystore cannot silently produce
 * an empty secret or an apparently successful enrollment.
 */
public final class SecuritySecretStore {

    private static final String ANDROID_KEYSTORE = "AndroidKeyStore";
    private static final String PREFIX_V1 = "ks1:";
    private static final String PREFIX_V2 = "ks2:";
    private static final String ALIAS_V1 = "phoneserver_security_v1";
    private static final String ALIAS_V2 = "phoneserver_security_v2";
    private static final String TRANSFORM = "AES/GCM/NoPadding";
    private static final int TAG_BITS = 128;

    /** Injectable facade; production callers should use this instance. */
    public static final SecretBox BOX = new SecretBox() {
        @Override
        public String encrypt(String plain) {
            return SecuritySecretStore.encrypt(plain);
        }

        @Override
        public String decrypt(String value) {
            return SecuritySecretStore.decrypt(value);
        }

        @Override
        public boolean isEncrypted(String value) {
            return SecuritySecretStore.isEncrypted(value);
        }
    };

    private SecuritySecretStore() {
    }

    /** Encrypts with the current key; returns {@code ks2:...} ciphertext. */
    public static synchronized String encrypt(String plain) {
        if (plain == null || plain.isEmpty()) return "";
        return seal(plain, ALIAS_V2, PREFIX_V2);
    }

    /** Decrypts either currently supported version. */
    public static synchronized String decrypt(String value) {
        if (value == null || value.isEmpty()) return "";
        if (value.startsWith(PREFIX_V2)) return open(value.substring(PREFIX_V2.length()), ALIAS_V2);
        if (value.startsWith(PREFIX_V1)) return open(value.substring(PREFIX_V1.length()), ALIAS_V1);
        throw new SecretStorageException("unrecognised secret format");
    }

    /** Re-encrypts a legacy value under the current key; safe to call repeatedly. */
    public static synchronized String migrate(String value) {
        if (!needsMigration(value)) return value;
        String plain = decrypt(value);
        return encrypt(plain);
    }

    public static boolean isEncrypted(String value) {
        return value != null && (value.startsWith(PREFIX_V1) || value.startsWith(PREFIX_V2));
    }

    public static boolean needsMigration(String value) {
        return value != null && value.startsWith(PREFIX_V1);
    }

    private static String seal(String plain, String alias, String prefix) {
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORM);
            cipher.init(Cipher.ENCRYPT_MODE, key(alias));
            byte[] iv = cipher.getIV();
            byte[] enc = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[1 + iv.length + enc.length];
            combined[0] = (byte) iv.length;
            System.arraycopy(iv, 0, combined, 1, iv.length);
            System.arraycopy(enc, 0, combined, 1 + iv.length, enc.length);
            return prefix + Base64.encodeToString(combined, Base64.NO_WRAP);
        } catch (Exception e) {
            throw new SecretStorageException("could not encrypt secret", e);
        }
    }

    private static String open(String encoded, String alias) {
        try {
            byte[] combined = Base64.decode(encoded, Base64.NO_WRAP);
            if (combined.length < 2) throw new IllegalArgumentException("short ciphertext");
            int ivLen = combined[0] & 0xFF;
            if (ivLen <= 0 || 1 + ivLen >= combined.length) throw new IllegalArgumentException("bad iv");
            byte[] iv = new byte[ivLen];
            byte[] enc = new byte[combined.length - 1 - ivLen];
            System.arraycopy(combined, 1, iv, 0, ivLen);
            System.arraycopy(combined, 1 + ivLen, enc, 0, enc.length);
            Cipher cipher = Cipher.getInstance(TRANSFORM);
            cipher.init(Cipher.DECRYPT_MODE, key(alias), new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(enc), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new SecretStorageException("could not decrypt secret", e);
        }
    }

    private static SecretKey key(String alias) throws Exception {
        KeyStore ks = KeyStore.getInstance(ANDROID_KEYSTORE);
        ks.load(null);
        KeyStore.Entry existing = ks.getEntry(alias, null);
        if (existing instanceof KeyStore.SecretKeyEntry) {
            return ((KeyStore.SecretKeyEntry) existing).getSecretKey();
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE);
        generator.init(new KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build());
        return generator.generateKey();
    }

    /** Indicates a Keystore/format failure without leaking secret material. */
    public static final class SecretStorageException extends RuntimeException {
        public SecretStorageException(String message) {
            super(message);
        }

        public SecretStorageException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
