package com.yadaventerprise.phoneserver.data.security;

import com.yadaventerprise.phoneserver.security.TokenUtil;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Short-lived, single-use challenges for the second step of interactive login.
 *
 * <p>Only a hash of the opaque challenge id is kept in memory. Challenges are
 * bound to one credential and client IP, expire quickly, and allow a small
 * number of code attempts. No password, TOTP code or recovery code is stored.
 * In-memory state is intentional: a restart invalidates outstanding challenges.
 */
public final class MfaChallengeStore {

    public static final long TTL_MS = 5 * 60_000L;
    private static final int MAX_ATTEMPTS = 3;

    private static volatile MfaChallengeStore instance;

    private final Object lock = new Object();
    private final ConcurrentHashMap<String, Challenge> challenges = new ConcurrentHashMap<>();

    private MfaChallengeStore() {
    }

    public static MfaChallengeStore get() {
        if (instance == null) {
            synchronized (MfaChallengeStore.class) {
                if (instance == null) instance = new MfaChallengeStore();
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    /** Creates a challenge and returns its opaque id; the plaintext id is not stored. */
    public String create(String subject, String remoteIp, long nowMillis) {
        if (subject == null || subject.isEmpty()) throw new IllegalArgumentException("missing subject");
        String id = "mfa_" + UUID.randomUUID().toString().replace("-", "")
                + UUID.randomUUID().toString().replace("-", "");
        Challenge challenge = new Challenge(subject, ipHash(remoteIp), nowMillis + TTL_MS);
        synchronized (lock) {
            challenges.put(TokenUtil.hash(id), challenge);
        }
        return id;
    }

    /** Checks a challenge without consuming it, so a wrong code can be retried. */
    public Status peek(String id, String subject, String remoteIp, long nowMillis) {
        if (id == null || id.isEmpty() || subject == null || subject.isEmpty()) return Status.NOT_FOUND;
        synchronized (lock) {
            Challenge challenge = challenges.get(TokenUtil.hash(id));
            if (challenge == null) return Status.NOT_FOUND;
            if (challenge.expiresAt <= nowMillis) {
                challenges.remove(TokenUtil.hash(id));
                return Status.EXPIRED;
            }
            if (!challenge.subject.equals(subject)
                    || !TokenUtil.constantTimeEquals(challenge.ipHash, ipHash(remoteIp))) {
                // A challenge belongs to exactly one login attempt and one client.
                challenges.remove(TokenUtil.hash(id));
                return Status.WRONG_CONTEXT;
            }
            if (challenge.attempts >= MAX_ATTEMPTS) {
                challenges.remove(TokenUtil.hash(id));
                return Status.TOO_MANY_ATTEMPTS;
            }
            return Status.OK;
        }
    }

    /** Records one rejected code; invalidates the challenge after the attempt cap. */
    public void recordFailure(String id) {
        if (id == null || id.isEmpty()) return;
        synchronized (lock) {
            String hash = TokenUtil.hash(id);
            Challenge challenge = challenges.get(hash);
            if (challenge == null) return;
            // Keep the challenge until the next check so callers receive an
            // explainable TOO_MANY_ATTEMPTS status instead of a generic miss.
            challenge.attempts++;
        }
    }

    /** Consumes a challenge after a successful second factor. */
    public boolean consume(String id) {
        if (id == null || id.isEmpty()) return false;
        synchronized (lock) {
            return challenges.remove(TokenUtil.hash(id)) != null;
        }
    }

    public void clear() {
        synchronized (lock) {
            challenges.clear();
        }
    }

    private static String ipHash(String ip) {
        return TokenUtil.hash(ip == null ? "" : ip);
    }

    private static final class Challenge {
        final String subject;
        final String ipHash;
        final long expiresAt;
        int attempts;

        Challenge(String subject, String ipHash, long expiresAt) {
            this.subject = subject;
            this.ipHash = ipHash;
            this.expiresAt = expiresAt;
        }
    }

    public enum Status { OK, NOT_FOUND, EXPIRED, WRONG_CONTEXT, TOO_MANY_ATTEMPTS }
}
