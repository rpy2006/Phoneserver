package com.yadaventerprise.phoneserver.data.watchdog;

/** Pure health decision used by the probe and its unit tests. */
public final class WatchdogHealthEvaluator {

    private WatchdogHealthEvaluator() {
    }

    public static boolean isHealthy(boolean processRunning, int responseCode, String body) {
        if (!processRunning || responseCode != 200 || body == null) return false;
        String normalized = body.toLowerCase(java.util.Locale.US);
        return normalized.contains("online") && normalized.contains("phoneserver");
    }

    public static String describe(int responseCode, long latencyMillis) {
        if (responseCode <= 0) return "Heartbeat did not return a response";
        if (responseCode != 200) return "Heartbeat returned HTTP " + responseCode;
        return "Heartbeat too slow (" + latencyMillis + " ms)";
    }
}
