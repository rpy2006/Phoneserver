package com.yadaventerprise.phoneserver.data.watchdog;

/** Result of a watchdog check, used by alarms and the manual dashboard control. */
public final class WatchdogCheckOutcome {

    public final WatchdogState state;
    public final WatchdogHealthResult health;
    public final boolean skipped;
    public final String detail;

    public WatchdogCheckOutcome(WatchdogState state, WatchdogHealthResult health,
                                boolean skipped, String detail) {
        this.state = state;
        this.health = health;
        this.skipped = skipped;
        this.detail = detail == null ? "" : detail;
    }
}
