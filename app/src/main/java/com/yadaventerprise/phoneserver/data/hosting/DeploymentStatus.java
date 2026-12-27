package com.yadaventerprise.phoneserver.data.hosting;

import java.util.Locale;

/** Deployment lifecycle states; every transition is persisted by {@link DeploymentStorage}. */
public enum DeploymentStatus {
    QUEUED,
    DOWNLOADING,
    VALIDATING,
    DETECTING,
    INSTALLING_DEPENDENCIES,
    BUILDING,
    STARTING,
    RUNNING,
    FAILED,
    STOPPED,
    CANCELLED,
    ROLLING_BACK;

    public static DeploymentStatus parse(String value, DeploymentStatus fallback) {
        if (value == null || value.trim().isEmpty()) return fallback;
        try {
            return valueOf(value.trim().toUpperCase(Locale.US));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    public boolean isTerminal() {
        return this == RUNNING || this == FAILED || this == STOPPED || this == CANCELLED;
    }

    public boolean isInFlight() {
        return this == QUEUED || this == DOWNLOADING || this == VALIDATING || this == DETECTING
                || this == INSTALLING_DEPENDENCIES || this == BUILDING || this == STARTING
                || this == ROLLING_BACK;
    }
}
