package com.yadaventerprise.phoneserver.data.process;

import java.util.ArrayList;
import java.util.List;

public class ProcessSnapshot {
    public long generatedAtMillis;
    public int activeCount;
    public int runningTaskCount;
    public int queuedTaskCount;
    public int appCpuPercent;
    public int ramUsedPercent;
    public long ramUsedBytes;
    public long ramTotalBytes;
    public final List<ManagedProcess> processes = new ArrayList<>();
    public final List<ManagedTask> tasks = new ArrayList<>();
}
