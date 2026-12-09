package com.yadaventerprise.phoneserver.data.maintenance;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.system.MaintenanceReport;
import com.yadaventerprise.phoneserver.data.system.SystemEventStore;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.data.system.SystemMaintenance;
import com.yadaventerprise.phoneserver.service.MaintenanceScheduler;
import com.yadaventerprise.phoneserver.service.SystemNotifier;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Runs maintenance tasks off the main thread with duplicate-run protection. */
public final class MaintenanceRunner {
    private static final Set<String> RUNNING = Collections.synchronizedSet(new HashSet<String>());

    private MaintenanceRunner() {}

    public static boolean isRunning(String id) { return id != null && RUNNING.contains(id); }

    public static void runDue(Context context, String requestedId) {
        Context app = context.getApplicationContext();
        long now = System.currentTimeMillis();
        List<MaintenanceTask> tasks = MaintenanceTaskStore.get(app).all();
        for (MaintenanceTask t : tasks) {
            if (t == null || !t.enabled) continue;
            if (t.nextRunAt <= 0) {
                long next = MaintenanceScheduler.computeNextRunAt(t, now);
                if (next > 0) { t.nextRunAt = next; MaintenanceTaskStore.get(app).save(t); }
            }
            boolean due = t.nextRunAt > 0 && t.nextRunAt <= now;
            boolean requested = requestedId != null && requestedId.equals(t.id);
            if (due || requested) {
                execute(app, t);
            }
        }
    }

    public static MaintenanceReport runNow(Context context, String taskId) {
        Context app = context.getApplicationContext();
        MaintenanceTask t = MaintenanceTaskStore.get(app).get(taskId);
        MaintenanceReport report = new MaintenanceReport();
        report.generatedAt = System.currentTimeMillis();
        report.taskName = t == null ? "" : t.name;
        if (t == null) {
            report.success = false;
            report.error = "Task not found";
            return report;
        }
        return execute(app, t);
    }

    private static MaintenanceReport execute(Context context, MaintenanceTask task) {
        MaintenanceReport report = new MaintenanceReport();
        report.generatedAt = System.currentTimeMillis();
        report.taskName = task.name == null ? "" : task.name;
        report.success = false;
        if (task.id == null || task.id.isEmpty()) { report.error = "Invalid task"; return report; }
        if (!RUNNING.add(task.id)) {
            report.error = "Task is already running";
            return report;
        }
        long started = System.currentTimeMillis();
        MaintenanceTaskStore store = MaintenanceTaskStore.get(context);
        store.markRunning(task.id, started);
        SystemEventStore.get(context).info("maintenance", "Maintenance task started: " + safe(task.name));
        SystemNotifier.maintenanceStarted(context, task.name);
        try {
            report = runTask(context, task);
            report.taskName = task.name;
            long duration = System.currentTimeMillis() - started;
            report.generatedAt = started;
            boolean ok = report.success && report.error.isEmpty();
            String details = summarize(task, report);
            long next = task.enabled ? MaintenanceScheduler.computeNextRunAt(task, System.currentTimeMillis()) : 0;
            if (MaintenanceTask.SCHEDULE_CUSTOM.equals(task.scheduleType)) next = 0;
            store.markResult(task.id, started, ok, duration, details, report.error, next);

            MaintenanceHistoryStore.Entry entry = new MaintenanceHistoryStore.Entry();
            entry.time = started;
            entry.taskId = task.id;
            entry.taskType = task.type;
            entry.taskName = task.name;
            entry.success = ok;
            entry.durationMs = duration;
            entry.details = details;
            entry.error = ok ? "" : report.error;
            MaintenanceHistoryStore.get(context).append(entry);

            if (ok) {
                SystemEventStore.get(context).info("maintenance", "Maintenance task completed: " + safe(task.name) + " (" + duration + " ms)");
            } else {
                SystemEventStore.get(context).error("maintenance", "Maintenance task failed: " + safe(task.name) + " - " + safe(report.error));
            }
            SystemNotifier.maintenanceFinished(context, task.name, ok, details, report.error);
            // Special warnings
            maybeNotifyStorage(context, task, report);
            return report;
        } catch (Throwable e) {
            long duration = System.currentTimeMillis() - started;
            String err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            report.success = false;
            report.error = SystemLogSanitizer.sanitize(err);
            long next = task.enabled ? MaintenanceScheduler.computeNextRunAt(task, System.currentTimeMillis()) : 0;
            if (MaintenanceTask.SCHEDULE_CUSTOM.equals(task.scheduleType)) next = 0;
            store.markResult(task.id, started, false, duration, "", report.error, next);
            MaintenanceHistoryStore.Entry entry = new MaintenanceHistoryStore.Entry();
            entry.time = started; entry.taskId = task.id; entry.taskType = task.type; entry.taskName = task.name;
            entry.success = false; entry.durationMs = duration; entry.error = report.error; entry.details = "";
            MaintenanceHistoryStore.get(context).append(entry);
            SystemEventStore.get(context).error("maintenance", "Maintenance task failed: " + safe(task.name) + " - " + safe(report.error));
            SystemNotifier.maintenanceFinished(context, task.name, false, "", report.error);
            return report;
        } finally {
            RUNNING.remove(task.id);
        }
    }

    private static MaintenanceReport runTask(Context context, MaintenanceTask task) throws Exception {
        if (MaintenanceTask.TYPE_CLEAR_TEMP.equals(task.type)) {
            MaintenanceReport r = SystemMaintenance.cleanTempFiles(context, false);
            r.success = true; return r;
        }
        if (MaintenanceTask.TYPE_REMOVE_EXPIRED_SHARES.equals(task.type)) {
            MaintenanceReport r = SystemMaintenance.removeExpiredSharingLinks(context);
            r.success = true; return r;
        }
        if (MaintenanceTask.TYPE_CLEAN_OLD_LOGS.equals(task.type)) {
            MaintenanceReport r = SystemMaintenance.cleanOldLogs(context);
            r.success = true; return r;
        }
        if (MaintenanceTask.TYPE_VERIFY_BACKUPS.equals(task.type)) {
            MaintenanceReport r = SystemMaintenance.verifyBackups(context, false);
            r.success = r.invalidBackups == 0;
            if (!r.success) r.error = r.invalidBackups + " invalid backup(s) found";
            return r;
        }
        if (MaintenanceTask.TYPE_CHECK_STORAGE.equals(task.type)) {
            MaintenanceReport r = SystemMaintenance.checkStorageUsage(context);
            r.success = true; return r;
        }
        if (MaintenanceTask.TYPE_HEALTH_CHECK.equals(task.type)) {
            MaintenanceReport r = SystemMaintenance.runHealthChecks(context);
            r.success = r.issueCount() == 0;
            if (!r.success) r.error = r.issueCount() + " health issue(s) found";
            return r;
        }
        if (MaintenanceTask.TYPE_CHECK_JSON.equals(task.type)) {
            MaintenanceReport r = SystemMaintenance.checkJsonData(context);
            r.success = r.issueCount() == 0;
            if (!r.success) r.error = r.issueCount() + " JSON issue(s) found";
            return r;
        }
        MaintenanceReport r = new MaintenanceReport();
        r.success = false; r.error = "Unknown maintenance task type";
        return r;
    }

    private static void maybeNotifyStorage(Context context, MaintenanceTask task, MaintenanceReport report) {
        if (report == null) return;
        if (MaintenanceTask.TYPE_CHECK_STORAGE.equals(task.type)) {
            if (report.storageUsedPercent >= 90 || (report.storageFreeBytes > 0 && report.storageFreeBytes < 100L * 1024L * 1024L)) {
                SystemNotifier.storageWarning(context, report.storageFreeBytes);
            }
        }
        if (MaintenanceTask.TYPE_VERIFY_BACKUPS.equals(task.type)) {
            SystemNotifier.backupVerificationResult(context, report.invalidBackups == 0, report.validBackups, report.invalidBackups);
        }
    }

    private static String summarize(MaintenanceTask task, MaintenanceReport r) {
        if (r == null) return "";
        if (MaintenanceTask.TYPE_CLEAR_TEMP.equals(task.type)) {
            return "Removed " + r.removedFiles + " temp file(s), freed " + ServerStats.formatBytes(r.removedBytes);
        }
        if (MaintenanceTask.TYPE_REMOVE_EXPIRED_SHARES.equals(task.type)) {
            return "Removed " + r.expiredShareLinksRemoved + " expired/revoked share link(s)";
        }
        if (MaintenanceTask.TYPE_CLEAN_OLD_LOGS.equals(task.type)) {
            return "Pruned logs; current log size " + ServerStats.formatBytes(r.logBytes);
        }
        if (MaintenanceTask.TYPE_VERIFY_BACKUPS.equals(task.type)) {
            return r.validBackups + " valid, " + r.invalidBackups + " invalid backup(s) checked";
        }
        if (MaintenanceTask.TYPE_CHECK_STORAGE.equals(task.type)) {
            return r.storageUsedPercent + "% used, " + ServerStats.formatBytes(r.storageFreeBytes) + " free";
        }
        if (MaintenanceTask.TYPE_HEALTH_CHECK.equals(task.type)) {
            return r.issueCount() == 0 ? "No health issues found" : r.issueCount() + " issue(s) found";
        }
        if (MaintenanceTask.TYPE_CHECK_JSON.equals(task.type)) {
            return r.jsonFilesChecked + " JSON file(s) checked, " + r.issueCount() + " issue(s)";
        }
        return "Completed";
    }

    private static String safe(String v) { return SystemLogSanitizer.sanitize(v == null ? "" : v); }
}
