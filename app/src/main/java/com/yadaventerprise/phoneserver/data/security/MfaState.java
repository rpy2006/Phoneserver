package com.yadaventerprise.phoneserver.data.security;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Persisted MFA state. The only secret material here is a Keystore-wrapped
 * ciphertext; recovery codes are stored as SHA-256 hashes. Schema versioning
 * allows future fields to be added without breaking existing installs.
 */
public final class MfaState {

    public static final int SCHEMA_VERSION = 1;

    public int schemaVersion = SCHEMA_VERSION;
    public boolean enabled;
    public String encryptedSecret = "";
    public long enrolledAt;
    public long lastUsedAt;
    /** Highest TOTP time step already consumed; prevents replay within the skew window. */
    public long lastUsedStep;
    public int failedAttempts;
    public long lockedUntil;
    public int stepSeconds = TotpUtil.DEFAULT_STEP_SECONDS;
    public int digits = TotpUtil.DEFAULT_DIGITS;
    public int window = TotpUtil.DEFAULT_WINDOW;
    public String algorithm = TotpUtil.DEFAULT_ALGORITHM;
    public final List<String> recoveryHashes = new ArrayList<>();

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("schemaVersion", schemaVersion);
            json.put("enabled", enabled);
            json.put("encryptedSecret", encryptedSecret);
            json.put("enrolledAt", enrolledAt);
            json.put("lastUsedAt", lastUsedAt);
            json.put("lastUsedStep", lastUsedStep);
            json.put("failedAttempts", failedAttempts);
            json.put("lockedUntil", lockedUntil);
            json.put("stepSeconds", stepSeconds);
            json.put("digits", digits);
            json.put("window", window);
            json.put("algorithm", algorithm);
            JSONArray hashes = new JSONArray();
            for (String hash : recoveryHashes) hashes.put(hash);
            json.put("recoveryHashes", hashes);
        } catch (org.json.JSONException e) {
            throw new IllegalStateException("could not serialize MFA state", e);
        }
        return json;
    }

    public static MfaState fromJson(JSONObject json) {
        MfaState state = new MfaState();
        if (json == null) return state;
        state.schemaVersion = json.optInt("schemaVersion", SCHEMA_VERSION);
        state.enabled = json.optBoolean("enabled", false);
        state.encryptedSecret = json.optString("encryptedSecret", "");
        state.enrolledAt = json.optLong("enrolledAt", 0);
        state.lastUsedAt = json.optLong("lastUsedAt", 0);
        state.lastUsedStep = Math.max(0, json.optLong("lastUsedStep", 0));
        state.failedAttempts = json.optInt("failedAttempts", 0);
        state.lockedUntil = json.optLong("lockedUntil", 0);
        state.stepSeconds = clamp(json.optInt("stepSeconds", TotpUtil.DEFAULT_STEP_SECONDS), 15, 60, 30);
        state.digits = clamp(json.optInt("digits", TotpUtil.DEFAULT_DIGITS), 6, 8, 6);
        state.window = clamp(json.optInt("window", TotpUtil.DEFAULT_WINDOW), 0, 2, 1);
        state.algorithm = json.optString("algorithm", TotpUtil.DEFAULT_ALGORITHM);
        if (!"SHA1".equals(state.algorithm) && !"SHA256".equals(state.algorithm)
                && !"SHA512".equals(state.algorithm)) {
            state.algorithm = TotpUtil.DEFAULT_ALGORITHM;
        }
        JSONArray hashes = json.optJSONArray("recoveryHashes");
        if (hashes != null) {
            for (int i = 0; i < hashes.length(); i++) {
                String hash = hashes.optString(i, "");
                if (hash.matches("[0-9a-f]{64}")) state.recoveryHashes.add(hash);
            }
        }
        // An enabled enrollment without a readable secret is not an enrollment.
        if (state.enabled && !SecuritySecretStore.isEncrypted(state.encryptedSecret)) state.enabled = false;
        return state;
    }

    public MfaState copy() {
        return fromJson(toJson());
    }

    public int recoveryRemaining() {
        return recoveryHashes.size();
    }

    private static int clamp(int value, int min, int max, int fallback) {
        if (value < min || value > max) return fallback;
        return value;
    }
}
