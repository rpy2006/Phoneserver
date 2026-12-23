package com.yadaventerprise.phoneserver.data.modules.vault;

import android.util.Base64;
import com.yadaventerprise.phoneserver.data.modules.ModuleSecretBox;
import com.yadaventerprise.phoneserver.data.sharing.SharePassword;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encryption primitives for the Password Vault.
 *
 * <p>A random 256-bit data encryption key (DEK) is wrapped by the
 * Keystore-backed {@link ModuleSecretBox}; individual secrets and notes are
 * encrypted under that DEK with AES-256-GCM. Unlocking is gated by a salted
 * PBKDF2-SHA256 passphrase verifier (120,000 iterations, constant-time compare).
 * Neither the passphrase nor the DEK is ever written to disk or logged.
 */
public final class VaultCrypto {

    private static final String PREFIX = "v1:";
    private static final String ALGO = "AES/GCM/NoPadding";
    private static final int TAG_BITS = 128;
    private static final int IV_BYTES = 12;
    private static final int DEK_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    private VaultCrypto() {
    }

    public static byte[] generateDek() {
        byte[] dek = new byte[DEK_BYTES];
        RANDOM.nextBytes(dek);
        return dek;
    }

    public static String wrapDek(byte[] dek) {
        if (dek == null || dek.length != DEK_BYTES) {
            throw new IllegalArgumentException("invalid vault key");
        }
        return ModuleSecretBox.encrypt(Base64.encodeToString(dek, Base64.NO_WRAP));
    }

    public static byte[] unwrapDek(String wrapped) {
        if (wrapped == null || wrapped.isEmpty()) {
            throw new IllegalStateException("vault key is missing");
        }
        byte[] dek = Base64.decode(ModuleSecretBox.decrypt(wrapped), Base64.NO_WRAP);
        if (dek.length != DEK_BYTES) {
            throw new IllegalStateException("vault key is invalid");
        }
        return dek;
    }

    public static String encrypt(byte[] dek, String plain) {
        if (plain == null || plain.isEmpty()) return "";
        try {
            Cipher cipher = Cipher.getInstance(ALGO);
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            cipher.init(Cipher.ENCRYPT_MODE, key(dek), new GCMParameterSpec(TAG_BITS, iv));
            byte[] enc = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + enc.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(enc, 0, combined, iv.length, enc.length);
            return PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP);
        } catch (Exception e) {
            throw new IllegalStateException("vault encryption failed", e);
        }
    }

    /** Fails closed on tampered or unreadable ciphertext. */
    public static String decrypt(byte[] dek, String value) {
        if (value == null || value.isEmpty()) return "";
        if (!isEncrypted(value)) {
            throw new IllegalStateException("unrecognised vault secret format");
        }
        try {
            byte[] combined = Base64.decode(value.substring(PREFIX.length()), Base64.NO_WRAP);
            if (combined.length <= IV_BYTES) throw new IllegalArgumentException("short ciphertext");
            byte[] iv = new byte[IV_BYTES];
            byte[] enc = new byte[combined.length - IV_BYTES];
            System.arraycopy(combined, 0, iv, 0, IV_BYTES);
            System.arraycopy(combined, IV_BYTES, enc, 0, enc.length);
            Cipher cipher = Cipher.getInstance(ALGO);
            cipher.init(Cipher.DECRYPT_MODE, key(dek), new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(enc), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("vault secret unreadable", e);
        }
    }

    public static boolean isEncrypted(String value) {
        return value != null && value.startsWith(PREFIX);
    }

    public static String hashPassphrase(String passphrase) {
        return SharePassword.hash(passphrase);
    }

    public static boolean verifyPassphrase(String passphrase, String hash) {
        return SharePassword.isHashed(hash) && SharePassword.verify(passphrase, hash);
    }

    private static SecretKeySpec key(byte[] dek) {
        return new SecretKeySpec(dek, "AES");
    }
}
