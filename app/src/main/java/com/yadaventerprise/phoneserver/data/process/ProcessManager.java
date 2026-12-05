package com.yadaventerprise.phoneserver.data.process;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import com.yadaventerprise.phoneserver.data.stats.DeviceStats;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.storage.BackupSchedule;
import com.yadaventerprise.phoneserver.data.storage.BackupScheduleStore;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.system.SystemEventStore;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTask;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTaskRunner;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTaskStore;
import com.yadaventerprise.phoneserver.data.tasks.TaskHistoryEntry;
import com.yadaventerprise.phoneserver.data.tasks.TaskHistoryStore;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogSettings;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogSettingsStore;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogState;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogStateStore;
import com.yadaventerprise.phoneserver.service.BackupScheduler;
import com.yadaventerprise.phoneserver.service.ScheduledTaskScheduler;
import com.yadaventerprise.phoneserver.service.ServerService;
import com.yadaventerprise.phoneserver.service.ServerWatchdog;
import com.yadaventerprise.phoneserver.service.WatchdogRecovery;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Collects and controls PhoneServer-owned processes/tasks only. */
public final class ProcessManager {

    private static final Object RUN_LOCK = new Object();
    private static final Set<String> RUNNING_TASKS = Collections.synchronizedSet(new HashSet<String>());

    private ProcessManager() {
    }

    public static boolean isTaskRunning(String taskId) {
        return com.yadaventerprise.phoneserver.data.tasks.ScheduledTaskRunner.isRunning(taskId)
                || (taskId != null && RUNNING_TASKS.contains(taskId));
    }

    public static ProcessSnapshot snapshot(Context context) {
        Context app = context.getApplicationContext();
        ProcessSnapshot snapshot = new ProcessSnapshot();
        snapshot.generatedAtMillis = System.currentTimeMillis();
        snapshot.appCpuPercent = DeviceStats.getAppCpuPercent();
        snapshot.ramUsedPercent = DeviceStats.getRamUsedPercent(app);
        readRam(app, snapshot);

        addServerProcess(app, snapshot);
        addWatchdogProcess(app, snapshot);
        addBackupProcess(app, snapshot);
        addTaskSchedulerProcess(app, snapshot);

        for (ManagedProcess process : snapshot.processes) {
            if (ManagedProcess.STATUS_RUNNING.equals(process.status)) snapshot.activeCount++;
        }
        collectTasks(app, snapshot);
        return snapshot;
    }

    private static void readRam(Context app, ProcessSnapshot snapshot) {
        try {
            ActivityManager am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(info);
            snapshot.ramTotalBytes = info.totalMem;
            snapshot.ramUsedBytes = Math.max(0, info.totalMem - info.availMem);
        } catch (Exception ignored) {
        }
    }

    private static void addServerProcess(Context app, ProcessSnapshot snapshot) {
        ManagedProcess process = new ManagedProcess();
        process.id = "server";
        process.name = "HTTP/HTTPS Server";
        process.type = ManagedProcess.TYPE_SERVICE;
        boolean running = ServerService.isServerRunning();
        process.status = running ? ManagedProcess.STATUS_RUNNING : ManagedProcess.STATUS_STOPPED;
        process.startedAtMillis = running ? (System.currentTimeMillis() - ServerService.getUptimeMillis()) : 0;
        process.lastActivityMillis = running ? System.currentTimeMillis() : 0;
        process.detail = running
                ? "Port " + ServerService.PORT + (ServerService.isHttpsRunning() ? " + HTTPS" : "") + " · "
                + ServerStats.get().getRequestCount() + " requests"
                : "Foreground server is not running";
        process.supportsStart = true;
        process.supportsStop = true;
        process.supportsRestart = true;
        snapshot.processes.add(process);
    }

    private static void addWatchdogProcess(Context app, ProcessSnapshot snapshot) {
        WatchdogSettings settings = WatchdogSettingsStore.get(app).get();
        WatchdogState state = WatchdogStateStore.get(app).get();
        ManagedProcess process = new ManagedProcess();
        process.id = "watchdog";
        process.name = "Server Watchdog";
        process.type = ManagedProcess.TYPE_ALARM;
        if (!settings.monitoringEnabled) {
            process.status = ManagedProcess.STATUS_DISABLED;
            process.detail = "Monitoring disabled";
        } else {
            process.status = ManagedProcess.STATUS_SCHEDULED;
            process.detail = "Every " + settings.monitoringIntervalMinutes + " min · " + safe(state.status);
        }
        process.lastActivityMillis = Math.max(state.lastCheckMillis, state.lastHealthyMillis);
        process.supportsStart = true;
        process.supportsStop = true;
        process.supportsRestart = true;
        snapshot.processes.add(process);
    }

    private static void addBackupProcess(Context app, ProcessSnapshot snapshot) {
        BackupSchedule schedule = BackupScheduleStore.get(app).get();
        ManagedProcess process = new ManagedProcess();
        process.id = "backup_scheduler";
        process.name = "Backup Scheduler";
        process.type = ManagedProcess.TYPE_ALARM;
        process.status = schedule.enabled ? ManagedProcess.STATUS_SCHEDULED : ManagedProcess.STATUS_DISABLED;
        process.lastActivityMillis = schedule.lastRunAt;
        process.detail = schedule.enabled
                ? "Every " + schedule.intervalHours + "h · next " + formatWhen(schedule.nextRunAt)
                : "Automatic backups disabled";
        process.supportsStart = true;
        process.supportsStop = true;
        process.supportsRestart = true;
        snapshot.processes.add(process);
    }

    private static void addTaskSchedulerProcess(Context app, ProcessSnapshot snapshot) {
        List<ScheduledTask> tasks = ScheduledTaskStore.get(app).all();
        int enabled = 0;
        long next = 0;
        long last = 0;
        for (ScheduledTask task : tasks) {
            if (task.enabled) enabled++;
            if (task.nextRunAt > 0 && (next == 0 || task.nextRunAt < next)) next = task.nextRunAt;
            if (task.lastRunAt > last) last = task.lastRunAt;
        }
        ManagedProcess process = new ManagedProcess();
        process.id = "task_scheduler";
        process.name = "Task Scheduler";
        process.type = ManagedProcess.TYPE_ALARM;
        process.status = enabled > 0 ? ManagedProcess.STATUS_SCHEDULED : ManagedProcess.STATUS_DISABLED;
        process.lastActivityMillis = last;
        process.detail = enabled + " enabled task(s)" + (next > 0 ? " · next " + formatWhen(next) : "");
        process.supportsStart = true;
        process.supportsStop = true;
        process.supportsRestart = true;
        snapshot.processes.add(process);
    }

    private static void collectTasks(Context app, ProcessSnapshot snapshot) {
        List<ScheduledTask> tasks = ScheduledTaskStore.get(app).all();
        for (ScheduledTask task : tasks) {
            ManagedTask row = new ManagedTask();
            row.id = task.id;
            row.name = task.name;
            row.action = task.isBackup() ? "backup" : "webhook";
            row.enabled = task.enabled;
            row.startAtMillis = task.createdAt;
            row.nextRunAtMillis = task.nextRunAt;
            row.lastRunAtMillis = task.lastRunAt;
            row.lastError = task.lastError == null ? "" : task.lastError;
            boolean running = isTaskRunning(task.id);
            if (running) row.status = ManagedTask.STATUS_RUNNING;
            else if (!task.enabled && "cancelled".equals(task.lastStatus)) row.status = ManagedTask.STATUS_CANCELLED;
            else if (!task.enabled && task.isOneTime() && "success".equals(task.lastStatus)) row.status = ManagedTask.STATUS_COMPLETED;
            else if (!task.enabled) row.status = ManagedTask.STATUS_DISABLED;
            else if ("failed".equals(task.lastStatus)) row.status = ManagedTask.STATUS_FAILED;
            else if ("retry".equals(task.lastStatus)) row.status = ManagedTask.STATUS_RETRY;
            else if ("success".equals(task.lastStatus) && !task.isOneTime()) row.status = ManagedTask.STATUS_QUEUED;
            else if ("success".equals(task.lastStatus)) row.status = ManagedTask.STATUS_COMPLETED;
            else row.status = ManagedTask.STATUS_QUEUED;
            row.supportsRunNow = !running;
            row.supportsPause = task.enabled && !running;
            row.supportsResume = !task.enabled;
            row.supportsCancel = task.enabled || running;
            snapshot.tasks.add(row);

            if (running) snapshot.runningTaskCount++;
            else if (task.enabled) snapshot.queuedTaskCount++;
        }
    }

    public static List<TaskHistoryEntry> history(Context context, int limit) {
        return TaskHistoryStore.get(context).list(null, limit);
    }

    public static void startProcess(Context context, String id) {
        Context app = context.getApplicationContext();
        if ("server".equals(id)) {
            startServer(app);
        } else if ("watchdog".equals(id)) {
            WatchdogSettings settings = WatchdogSettingsStore.get(app).get();
            settings.monitoringEnabled = true;
            WatchdogSettingsStore.get(app).save(settings);
            syncAutomation(app, settings);
            ServerWatchdog.scheduleNext(app);
            SystemEventStore.get(app).info("process", "Watchdog enabled from Process Manager");
        } else if ("backup_scheduler".equals(id)) {
            BackupSchedule schedule = BackupScheduleStore.get(app).get();
            schedule.enabled = true;
            schedule.nextRunAt = 0;
            BackupScheduleStore.get(app).save(schedule);
            BackupScheduler.scheduleNext(app);
            SystemEventStore.get(app).info("process", "Backup scheduler enabled");
        } else if ("task_scheduler".equals(id)) {
            for (ScheduledTask task : ScheduledTaskStore.get(app).all()) {
                if (!task.enabled) {
                    task.enabled = true;
                    task.nextRunAt = task.computeNextRunAt(System.currentTimeMillis());
                    ScheduledTaskStore.get(app).save(task);
                }
            }
            ScheduledTaskScheduler.scheduleNext(app);
            SystemEventStore.get(app).info("process", "Task scheduler enabled");
        }
    }

    public static void stopProcess(Context context, String id) {
        Context app = context.getApplicationContext();
        if ("server".equals(id)) {
            Intent intent = new Intent(app, ServerService.class);
            intent.setAction(ServerService.ACTION_STOP);
            app.startService(intent);
        } else if ("watchdog".equals(id)) {
            WatchdogSettings settings = WatchdogSettingsStore.get(app).get();
            settings.monitoringEnabled = false;
            WatchdogSettingsStore.get(app).save(settings);
            syncAutomation(app, settings);
            ServerWatchdog.cancel(app);
            WatchdogRecovery.cancel(app);
            WatchdogState state = WatchdogStateStore.get(app).get();
            state.status = WatchdogState.STATUS_DISABLED;
            state.lastMessage = "Monitoring disabled from Process Manager";
            WatchdogStateStore.get(app).save(state);
            SystemEventStore.get(app).info("process", "Watchdog disabled from Process Manager");
        } else if ("backup_scheduler".equals(id)) {
            BackupSchedule schedule = BackupScheduleStore.get(app).get();
            schedule.enabled = false;
            schedule.nextRunAt = 0;
            BackupScheduleStore.get(app).save(schedule);
            BackupScheduler.cancel(app);
            SystemEventStore.get(app).info("process", "Backup scheduler disabled");
        } else if ("task_scheduler".equals(id)) {
            for (ScheduledTask task : ScheduledTaskStore.get(app).all()) {
                if (task.enabled) {
                    task.enabled = false;
                    task.nextRunAt = 0;
                    task.lastStatus = "paused";
                    ScheduledTaskStore.get(app).save(task);
                }
            }
            ScheduledTaskScheduler.cancel(app);
            SystemEventStore.get(app).info("process", "Task scheduler paused");
        }
    }

    public static void restartProcess(Context context, String id) {
        Context app = context.getApplicationContext();
        if ("server".equals(id)) {
            Intent intent = new Intent(app, ServerService.class);
            intent.setAction(ServerService.ACTION_RESTART);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) app.startForegroundService(intent);
            else app.startService(intent);
            return;
        }
        if ("watchdog".equals(id)) {
            stopProcess(app, id);
            startProcess(app, id);
            WatchdogSettings settings = WatchdogSettingsStore.get(app).get();
            if (settings.monitoringEnabled) {
                // kick an immediate check in background
                new Thread(() -> {
                    try { com.yadaventerprise.phoneserver.service.WatchdogController.runCheck(app); } catch (Exception ignored) {}
                }, "PhoneServer-WatchdogKick").start();
            }
            return;
        }
        if ("backup_scheduler".equals(id)) {
            BackupScheduler.scheduleNext(app);
            SystemEventStore.get(app).info("process", "Backup scheduler rescheduled");
            return;
        }
        if ("task_scheduler".equals(id)) {
            ScheduledTaskScheduler.scheduleNext(app);
            SystemEventStore.get(app).info("process", "Task scheduler rescheduled");
        }
    }

    public static void pauseTask(Context context, String taskId) {
        ScheduledTask task = ScheduledTaskStore.get(context.getApplicationContext()).get(taskId);
        if (task == null || !task.enabled || isTaskRunning(taskId)) return;
        task.enabled = false;
        task.nextRunAt = 0;
        task.lastStatus = "paused";
        ScheduledTaskStore.get(context.getApplicationContext()).save(task);
        ScheduledTaskScheduler.scheduleNext(context.getApplicationContext());
        SystemEventStore.get(context.getApplicationContext()).info("process", "Paused task '" + task.name + "'");
    }

    public static void resumeTask(Context context, String taskId) {
        ScheduledTask task = ScheduledTaskStore.get(context.getApplicationContext()).get(taskId);
        if (task == null || task.enabled) return;
        task.enabled = true;
        task.currentAttempt = 0;
        task.nextRunAt = task.computeNextRunAt(System.currentTimeMillis());
        if ("cancelled".equals(task.lastStatus) || "paused".equals(task.lastStatus)) task.lastStatus = "queued";
        ScheduledTaskStore.get(context.getApplicationContext()).save(task);
        ScheduledTaskScheduler.scheduleNext(context.getApplicationContext());
        SystemEventStore.get(context.getApplicationContext()).info("process", "Resumed task '" + task.name + "'");
    }

    public static void cancelTask(Context context, String taskId) {
        ScheduledTask task = ScheduledTaskStore.get(context.getApplicationContext()).get(taskId);
        if (task == null) return;
        task.enabled = false;
        task.nextRunAt = 0;
        task.lastStatus = "cancelled";
        task.lastError = "Cancelled by user";
        ScheduledTaskStore.get(context.getApplicationContext()).save(task);
        ScheduledTaskScheduler.scheduleNext(context.getApplicationContext());
        SystemEventStore.get(context.getApplicationContext()).info("process", "Cancelled task '" + task.name + "'");
    }

    public static void runTaskNow(Context context, String taskId) {
        Context app = context.getApplicationContext();
        if (taskId == null || isTaskRunning(taskId) || !RUNNING_TASKS.add(taskId)) return;
        new Thread(() -> {
            synchronized (RUN_LOCK) {
                try {
                    ScheduledTaskRunner.runNow(app, taskId);
                } finally {
                    RUNNING_TASKS.remove(taskId);
                }
            }
        }, "PhoneServer-TaskRunNow").start();
    }

    private static void startServer(Context app) {
        if (ServerService.isServerRunning()) return;
        Intent intent = new Intent(app, ServerService.class);
        intent.setAction(ServerService.ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) app.startForegroundService(intent);
        else app.startService(intent);
    }

    private static void syncAutomation(Context app, WatchdogSettings watchdog) {
        AutomationSettings automation = AutomationSettingsStore.get(app).get();
        automation.autoRestartEnabled = watchdog.monitoringEnabled && watchdog.autoRecoveryEnabled;
        automation.watchdogIntervalMinutes = watchdog.monitoringIntervalMinutes;
        automation.notifyServerFailures = watchdog.notifyFailures;
        automation.notifyServerRecovery = watchdog.notifyFailures;
        AutomationSettingsStore.get(app).save(automation);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String formatWhen(long millis) {
        if (millis <= 0) return "not scheduled";
        java.text.DateFormat fmt = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT);
        return fmt.format(new java.util.Date(millis));
    }

    public static List<ManagedTask> filterTasks(List<ManagedTask> tasks, String query, String status) {
        List<ManagedTask> out = new ArrayList<ManagedTask>();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
        String s = status == null ? "" : status.trim().toLowerCase(Locale.US);
        for (ManagedTask task : tasks) {
            if (!s.isEmpty() && !"all".equals(s) && !s.equals(task.status)) continue;
            if (!q.isEmpty()) {
                String hay = (safe(task.name) + " " + safe(task.action) + " " + safe(task.status) + " " + safe(task.lastError)).toLowerCase(Locale.US);
                if (!hay.contains(q)) continue;
            }
            out.add(task);
        }
        return out;
    }
}
