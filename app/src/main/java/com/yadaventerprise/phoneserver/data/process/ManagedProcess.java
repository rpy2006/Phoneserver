package com.yadaventerprise.phoneserver.data.process;

/** PhoneServer-owned service/worker/process snapshot. */
public class ManagedProcess {
    public static final String TYPE_SERVICE = "service";
    public static final String TYPE_WORKER = "worker";
    public static final String TYPE_ALARM = "alarm";

    public static final String STATUS_RUNNING = "running";
    public static final String STATUS_STOPPED = "stopped";
    public static final String STATUS_SCHEDULED = "scheduled";
    public static final String STATUS_DISABLED = "disabled";
    public static final String STATUS_WARNING = "warning";

    public String id = "";
    public String name = "";
    public String type = TYPE_SERVICE;
    public String status = STATUS_STOPPED;
    public long startedAtMillis;
    public long lastActivityMillis;
    public String detail = "";
    public boolean supportsStart;
    public boolean supportsStop;
    public boolean supportsRestart;
}
