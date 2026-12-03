package com.yadaventerprise.phoneserver.data.watchdog;

/** Fixed recovery backoff: 5s, 15s, 30s, then 60s. */
public final class WatchdogRetryPolicy {

    public static final long[] RETRY_DELAYS_MS = {
            5_000L, 15_000L, 30_000L, 60_000L
    };

    private WatchdogRetryPolicy() {
    }

    public static int clampMaxRetries(int value) {
        return WatchdogSettings.clampRetries(value);
    }

    public static long delayForAttempt(int attempt) {
        if (attempt <= 1) return RETRY_DELAYS_MS[0];
        if (attempt == 2) return RETRY_DELAYS_MS[1];
        if (attempt == 3) return RETRY_DELAYS_MS[2];
        return RETRY_DELAYS_MS[3];
    }

    public static boolean hasAttemptsLeft(int attempt, int maxRetries) {
        return attempt < clampMaxRetries(maxRetries);
    }

    public static int nextAttempt(int attempt, int maxRetries) {
        return hasAttemptsLeft(attempt, maxRetries) ? attempt + 1 : -1;
    }
}
