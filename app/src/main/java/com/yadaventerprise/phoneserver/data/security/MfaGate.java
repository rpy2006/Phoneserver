package com.yadaventerprise.phoneserver.data.security;

import android.content.Context;

/**
 * Shared second-factor gate for interactive HTTP logins.
 *
 * <p>API tokens and remote sessions are already non-interactive credentials and
 * are deliberately not challenged. This gate only adds a step after a correct
 * password when MFA is enabled. It creates short-lived, single-use challenges,
 * verifies TOTP or recovery codes through {@link MfaStore}, and records no
 * plaintext code or password.
 */
public final class MfaGate {

    private MfaGate() {
    }

    public static boolean isEnabled(Context context) {
        return MfaStore.get(context).isEnabled();
    }

    /** Returns a challenge to present to the client, or {@code null} if MFA is off. */
    public static Started begin(Context context, String subject, String remoteIp, long nowMillis) {
        if (!isEnabled(context)) return null;
        String id = MfaChallengeStore.get().create(subject, remoteIp, nowMillis);
        return new Started(id, nowMillis + MfaChallengeStore.TTL_MS);
    }

    /**
     * Completes a challenge. A successful verification consumes the challenge
     * once; a failed one consumes an attempt. A code is never logged or stored.
     */
    public static Outcome complete(Context context, String subject, String remoteIp,
                                   String challengeId, String code, long nowMillis) {
        if (!isEnabled(context)) return Outcome.NOT_ENABLED;
        if (code == null || code.trim().isEmpty()) return Outcome.INVALID;
        MfaChallengeStore store = MfaChallengeStore.get();
        MfaChallengeStore.Status status = store.peek(challengeId, subject, remoteIp, nowMillis);
        if (status != MfaChallengeStore.Status.OK) {
            return mapChallengeStatus(status);
        }
        Outcome outcome;
        MfaStore mfa = MfaStore.get(context);
        if (RecoveryCodes.isValidFormat(code)) {
            outcome = mfa.useRecoveryCode(code, nowMillis).ok ? Outcome.OK : Outcome.INVALID;
        } else {
            MfaStore.VerifyResult result = mfa.verifyCode(code.trim(), nowMillis);
            if (result == MfaStore.VerifyResult.OK) outcome = Outcome.OK;
            else if (result == MfaStore.VerifyResult.LOCKED) outcome = Outcome.LOCKED;
            else if (result == MfaStore.VerifyResult.NOT_ENABLED) outcome = Outcome.NOT_ENABLED;
            else outcome = Outcome.INVALID;
        }
        if (outcome == Outcome.OK) store.consume(challengeId);
        else store.recordFailure(challengeId);
        if (outcome == Outcome.INVALID && mfa.isLocked(nowMillis)) outcome = Outcome.LOCKED;
        return outcome;
    }

    private static Outcome mapChallengeStatus(MfaChallengeStore.Status status) {
        switch (status) {
            case EXPIRED:
                return Outcome.EXPIRED;
            case WRONG_CONTEXT:
                return Outcome.WRONG_CONTEXT;
            case TOO_MANY_ATTEMPTS:
                return Outcome.TOO_MANY_ATTEMPTS;
            case NOT_FOUND:
            default:
                return Outcome.INVALID;
        }
    }

    public static final class Started {
        public final String challengeId;
        public final long expiresAt;

        Started(String challengeId, long expiresAt) {
            this.challengeId = challengeId;
            this.expiresAt = expiresAt;
        }
    }

    public enum Outcome { OK, NOT_ENABLED, INVALID, LOCKED, EXPIRED, TOO_MANY_ATTEMPTS, WRONG_CONTEXT }
}
