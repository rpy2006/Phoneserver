package com.yadaventerprise.phoneserver.data.modules;

import com.yadaventerprise.phoneserver.data.security.HostSecretBox;
import com.yadaventerprise.phoneserver.data.security.SecretBox;
import com.yadaventerprise.phoneserver.data.security.SecuritySecretStore;

/**
 * Shared Keystore-backed encryption seam for sensitive Phase 3 module values.
 *
 * <p>Production always wraps keys and secrets with {@link SecuritySecretStore#BOX}
 * (Android Keystore AES-GCM). Host Robolectric tests have no Keystore provider,
 * so they use the equivalent process-local {@link HostSecretBox}; tests may also
 * inject an explicit box. No plaintext secret is ever logged or written directly.
 */
public final class ModuleSecretBox {

    private static final SecretBox DEFAULT_BOX = SecuritySecretStore.BOX;
    private static final SecretBox HOST_BOX = new HostSecretBox();
    private static volatile SecretBox override;

    private ModuleSecretBox() {
    }

    public static void setSecretBox(SecretBox box) {
        override = box;
    }

    public static synchronized void reset() {
        override = null;
    }

    private static SecretBox active() {
        SecretBox injected = override;
        if (injected != null) return injected;
        if (isHostTest()) return HOST_BOX;
        return DEFAULT_BOX;
    }

    private static boolean isHostTest() {
        try {
            if ("robolectric".equalsIgnoreCase(android.os.Build.FINGERPRINT)) return true;
        } catch (Throwable ignored) {
            // No Android runtime classes available: use host-safe box.
            return true;
        }
        // Plain JVM unit tests (non-Robolectric) have android.jar stubs but no Keystore.
        String vmVendor = System.getProperty("java.vm.vendor", "");
        return !"The Android Project".equals(vmVendor);
    }

    /** Encrypts a secret; returns {@code ""} for empty input. */
    public static String encrypt(String plain) {
        if (plain == null || plain.isEmpty()) return "";
        return active().encrypt(plain);
    }

    /**
     * Decrypts a wrapped secret. Fails closed with
     * {@link SecuritySecretStore.SecretStorageException} when ciphertext is
     * missing, tampered or unreadable; never returns a placeholder secret.
     */
    public static String decrypt(String value) {
        if (value == null || value.isEmpty()) return "";
        if (!active().isEncrypted(value)) {
            throw new SecuritySecretStore.SecretStorageException("unrecognised secret format");
        }
        String plain = active().decrypt(value);
        if (plain == null) {
            throw new SecuritySecretStore.SecretStorageException("unreadable secret");
        }
        return plain;
    }

    public static boolean isEncrypted(String value) {
        return active().isEncrypted(value);
    }
}
