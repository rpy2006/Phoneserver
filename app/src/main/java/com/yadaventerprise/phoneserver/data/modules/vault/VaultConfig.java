package com.yadaventerprise.phoneserver.data.modules.vault;

import com.yadaventerprise.phoneserver.data.sharing.SharePassword;
import org.json.JSONObject;

/** Vault policy and Keystore-wrapped master key material. */
public final class VaultConfig {

    public static final int MIN_ENTRIES = 10;
    public static final int MAX_ENTRIES = 500;
    public static final int MIN_SECRET_CHARS = 64;
    public static final int MAX_SECRET_CHARS = 4096;
    public static final int MIN_AUDIT = 20;
    public static final int MAX_AUDIT = 300;

    public boolean enabled = true;
    public boolean initialized;
    public int maxEntries = 100;
    public int maxSecretChars = 512;
    public int maxAudit = 100;
    /** PBKDF2-SHA256 verifier, never returned by any API. */
    public String passphraseHash = "";
    /** Keystore-wrapped 256-bit DEK, never returned by any API. */
    public String wrappedDek = "";

    public static VaultConfig fromJson(JSONObject json) {
        VaultConfig config = new VaultConfig();
        if (json == null) return config;
        config.enabled = json.optBoolean("enabled", config.enabled);
        config.maxEntries = clamp(json.optInt("maxEntries", config.maxEntries), MIN_ENTRIES, MAX_ENTRIES);
        config.maxSecretChars = clamp(json.optInt("maxSecretChars", config.maxSecretChars),
                MIN_SECRET_CHARS, MAX_SECRET_CHARS);
        config.maxAudit = clamp(json.optInt("maxAudit", config.maxAudit), MIN_AUDIT, MAX_AUDIT);
        config.passphraseHash = json.optString("passphraseHash", "");
        config.wrappedDek = json.optString("wrappedDek", "");
        config.initialized = json.optBoolean("initialized", false)
                && SharePassword.isHashed(config.passphraseHash)
                && !config.wrappedDek.isEmpty();
        return config;
    }

    public JSONObject toJson() throws org.json.JSONException {
        return new JSONObject()
                .put("enabled", enabled)
                .put("initialized", initialized)
                .put("maxEntries", maxEntries)
                .put("maxSecretChars", maxSecretChars)
                .put("maxAudit", maxAudit)
                .put("passphraseHash", passphraseHash)
                .put("wrappedDek", wrappedDek);
    }

    /** Safe for API responses: exposes state and limits only. */
    public JSONObject publicJson() throws org.json.JSONException {
        return new JSONObject()
                .put("enabled", enabled)
                .put("initialized", initialized)
                .put("maxEntries", maxEntries)
                .put("maxSecretChars", maxSecretChars)
                .put("maxAudit", maxAudit);
    }

    public static VaultConfig copy(VaultConfig source) {
        if (source == null) return new VaultConfig();
        try { return fromJson(source.toJson()); } catch (Exception e) { return fromJson(null); }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
