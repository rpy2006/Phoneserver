package com.yadaventerprise.phoneserver.data.security;

/**
 * Minimal encryption seam used by security state stores.
 *
 * <p>Production uses the Android Keystore-backed {@link SecuritySecretStore}.
 * Tests can inject an equivalent box so MFA logic is verified without depending
 * on hardware-backed key availability on the build host. No plaintext secret is
 * ever returned by a store; only this box sees plaintext.
 */
public interface SecretBox {

    /** Returns versioned ciphertext, or {@code ""} for empty input. */
    String encrypt(String plain);

    /** Decrypts supported ciphertext versions. */
    String decrypt(String value);

    boolean isEncrypted(String value);
}
