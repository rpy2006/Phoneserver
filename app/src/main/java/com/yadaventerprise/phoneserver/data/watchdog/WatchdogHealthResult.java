package com.yadaventerprise.phoneserver.data.watchdog;

/** Result of a single loopback heartbeat probe. */
public final class WatchdogHealthResult {

    public final boolean healthy;
    public final boolean processRunning;
    public final int responseCode;
    public final long latencyMillis;
    public final String message;

    public WatchdogHealthResult(boolean healthy, boolean processRunning, int responseCode,
                                long latencyMillis, String message) {
        this.healthy = healthy;
        this.processRunning = processRunning;
        this.responseCode = responseCode;
        this.latencyMillis = Math.max(0, latencyMillis);
        this.message = message == null ? "" : message;
    }

    public static WatchdogHealthResult unhealthy(boolean processRunning, String message) {
        return new WatchdogHealthResult(false, processRunning, 0, 0, message);
    }
}
