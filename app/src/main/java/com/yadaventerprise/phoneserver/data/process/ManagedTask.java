package com.yadaventerprise.phoneserver.data.process;

/** PhoneServer-owned scheduled/running task snapshot. */
public class ManagedTask {
    public static final String STATUS_RUNNING = "running";
    public static final String STATUS_QUEUED = "queued";
    public static final String STATUS_COMPLETED = "completed";
    public static final String STATUS_FAILED = "failed";
    public static final String STATUS_DISABLED = "disabled";
    public static final String STATUS_CANCELLED = "cancelled";
    public static final String STATUS_RETRY = "retry";

    public String id = "";
    public String name = "";
    public String action = "";
    public String status = STATUS_QUEUED;
    public long startAtMillis;
    public long nextRunAtMillis;
    public long lastRunAtMillis;
    public String lastError = "";
    public boolean supportsRunNow;
    public boolean supportsPause;
    public boolean supportsResume;
    public boolean supportsCancel;
    public boolean enabled;
}
