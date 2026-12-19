package com.yadaventerprise.phoneserver.data.security;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import java.io.File;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONObject;

/**
 * Encrypted, migration-safe TOTP state with single-use recovery codes.
 *
 * <p>The TOTP secret is encrypted with an Android Keystore key and never
 * written as plaintext. Recovery codes are shown once and only their hashes are
 * persisted. Repeated wrong codes cause a short lockout; this is local MFA
 * state, not a replacement for server-side authentication or authorization.
 */
public final class MfaStore {

    private static final String TAG = "MfaStore";
    private static final int RECOVERY_CODE_COUNT = 10;
    private static final int MAX_ATTEMPTS = 5;
    private static final long LOCK_MS = 60_000L;

    private static volatile MfaStore instance;

    private final File file;
    private final SecretBox secrets;
    private final Object lock = new Object();
    private volatile MfaState cached;

    public MfaStore(File file) {
        this(file, SecuritySecretStore.BOX);
    }

    /** Test/injection constructor; production uses the Keystore-backed box. */
    public MfaStore(File file, SecretBox secrets) {
        if (file == null || secrets == null) throw new IllegalArgumentException("missing store dependencies");
        this.file = file;
        this.secrets = secrets;
    }

    public static MfaStore get(Context context) {
        if (instance == null) {
            synchronized (MfaStore.class) {
                if (instance == null) instance = new MfaStore(SecurityPaths.mfa(context));
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    /** Test-only injection point; production always resolves through {@link #get(Context)}. */
    public static synchronized void useForTesting(MfaStore store) {
        instance = store;
    }

    /** Returns a copy; secret ciphertext is included but plaintext never is. */
    public MfaState state() {
        MfaState current = cached;
        if (current == null) {
            synchronized (lock) {
                if (cached == null) cached = load();
                current = cached;
            }
        }
        return current.copy();
    }

    public boolean isEnabled() {
        return state().enabled;
    }

    public boolean isLocked(long nowMillis) {
        MfaState state = state();
        return state.lockedUntil > nowMillis;
    }

    /**
     * Creates a pending enrollment. Raw codes and the otpauth URI are returned
     * once; the caller must show them immediately and never persist them.
     */
    public Enrollment beginEnrollment(String issuer, String account, long nowMillis) {
        String secret = TotpUtil.newBase32Secret(20);
        MfaState state = new MfaState();
        state.encryptedSecret = secrets.encrypt(secret);
        state.enrolledAt = nowMillis;
        List<String> codes = RecoveryCodes.generate(RECOVERY_CODE_COUNT, new SecureRandom());
        state.recoveryHashes.addAll(hashCodes(codes));
        String uri = TotpUtil.provisioningUri(issuer, account, secret,
                state.digits, state.stepSeconds, state.algorithm);
        save(state);
        return new Enrollment(uri, Collections.unmodifiableList(new ArrayList<>(codes)));
    }

    public boolean confirmEnrollment(String code, long nowMillis) {
        synchronized (lock) {
            MfaState state = state();
            if (state.enabled || !secrets.isEncrypted(state.encryptedSecret)) return false;
            if (state.lockedUntil > nowMillis) return false;
            String secret = secrets.decrypt(state.encryptedSecret);
            boolean ok = TotpUtil.verify(secret, code, nowMillis,
                    state.stepSeconds, state.digits, state.window, state.algorithm);
            if (ok) {
                state.enabled = true;
                state.failedAttempts = 0;
                state.lockedUntil = 0;
                // The enrollment code must not be reusable as the first login code.
                state.lastUsedStep = TotpUtil.stepFor(nowMillis, state.stepSeconds);
            } else {
                registerFailure(state, nowMillis);
            }
            saveLocked(state);
            return ok;
        }
    }

    /** Verifies a TOTP code for an already enabled enrollment. */
    public VerifyResult verifyCode(String code, long nowMillis) {
        synchronized (lock) {
            MfaState state = state();
            if (!state.enabled) return VerifyResult.NOT_ENABLED;
            if (state.lockedUntil > nowMillis) return VerifyResult.LOCKED;
            String secret = secrets.decrypt(state.encryptedSecret);
            long step = TotpUtil.stepFor(nowMillis, state.stepSeconds);
            boolean ok = step > state.lastUsedStep && TotpUtil.verify(secret, code, nowMillis,
                    state.stepSeconds, state.digits, state.window, state.algorithm);
            if (ok) {
                state.failedAttempts = 0;
                state.lockedUntil = 0;
                state.lastUsedAt = nowMillis;
                state.lastUsedStep = step;
                saveLocked(state);
                return VerifyResult.OK;
            }
            registerFailure(state, nowMillis);
            saveLocked(state);
            return VerifyResult.INVALID;
        }
    }

    /** Consumes a recovery code atomically; a code can never be reused. */
    public RecoveryResult useRecoveryCode(String submitted, long nowMillis) {
        synchronized (lock) {
            MfaState state = state();
            if (!state.enabled) return RecoveryResult.NOT_ENABLED;
            if (state.lockedUntil > nowMillis) return RecoveryResult.LOCKED;
            String hash = RecoveryCodes.isValidFormat(submitted) ? RecoveryCodes.hash(submitted) : "";
            int index = hash.isEmpty() ? -1 : state.recoveryHashes.indexOf(hash);
            if (index < 0) {
                registerFailure(state, nowMillis);
                saveLocked(state);
                return RecoveryResult.INVALID;
            }
            // Remove by hash, not by index: duplicates are impossible but harmless.
            state.recoveryHashes.remove(index);
            state.failedAttempts = 0;
            state.lockedUntil = 0;
            state.lastUsedAt = nowMillis;
            saveLocked(state);
            return new RecoveryResult(true, state.recoveryRemaining());
        }
    }

    /** Wipes the secret and all hashes; old codes stop working immediately. */
    public void disable() {
        synchronized (lock) {
            MfaState state = new MfaState();
            saveLocked(state);
        }
    }

    private static void registerFailure(MfaState state, long nowMillis) {
        state.failedAttempts++;
        if (state.failedAttempts >= MAX_ATTEMPTS) {
            state.lockedUntil = nowMillis + LOCK_MS;
        }
    }

    private static List<String> hashCodes(List<String> codes) {
        List<String> hashes = new ArrayList<>(codes.size());
        for (String code : codes) hashes.add(RecoveryCodes.hash(code));
        return Collections.unmodifiableList(hashes);
    }

    private MfaState load() {
        try {
            return MfaState.fromJson(JsonStorage.readJson(file));
        } catch (Exception e) {
            Log.w(TAG, "could not read MFA state; using defaults", e);
            return new MfaState();
        }
    }

    private void save(MfaState state) {
        synchronized (lock) {
            saveLocked(state);
        }
    }

    private void saveLocked(MfaState state) {
        try {
            JsonStorage.writeJsonAtomic(file, state.toJson(), true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e(TAG, "could not save MFA state", e);
            throw new IllegalStateException("could not persist MFA state", e);
        }
        cached = state.copy();
    }

    public enum VerifyResult { OK, INVALID, LOCKED, NOT_ENABLED }

    public static final class RecoveryResult {
        public static final RecoveryResult NOT_ENABLED = new RecoveryResult(false, -1);
        public static final RecoveryResult LOCKED = new RecoveryResult(false, -1);
        public static final RecoveryResult INVALID = new RecoveryResult(false, -1);

        public final boolean ok;
        public final int remaining;

        private RecoveryResult(boolean ok, int remaining) {
            this.ok = ok;
            this.remaining = remaining;
        }
    }

    public static final class Enrollment {
        public final String provisioningUri;
        public final List<String> recoveryCodes;

        Enrollment(String provisioningUri, List<String> recoveryCodes) {
            this.provisioningUri = provisioningUri;
            this.recoveryCodes = recoveryCodes;
        }
    }
}
