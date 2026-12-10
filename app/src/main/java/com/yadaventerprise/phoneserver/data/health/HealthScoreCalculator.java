package com.yadaventerprise.phoneserver.data.health;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.maintenance.MaintenanceHistoryStore;
import com.yadaventerprise.phoneserver.data.maintenance.MaintenanceTask;
import com.yadaventerprise.phoneserver.data.monitor.ResourceHistoryStore;
import com.yadaventerprise.phoneserver.data.monitor.ResourceMonitor;
import com.yadaventerprise.phoneserver.data.monitor.ResourceSample;
import com.yadaventerprise.phoneserver.data.security.SecurityEvent;
import com.yadaventerprise.phoneserver.data.security.SecurityEventStore;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.storage.BackupSchedule;
import com.yadaventerprise.phoneserver.data.storage.BackupScheduleStore;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import com.yadaventerprise.phoneserver.data.system.SystemEventStore;
import com.yadaventerprise.phoneserver.data.system.SystemEvent;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogHistoryEntry;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogHistoryStore;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogState;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogStateStore;
import com.yadaventerprise.phoneserver.service.ServerService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Calculates a 0-100 server health score from real PhoneServer metrics. */
public final class HealthScoreCalculator {

    public static final String ID_AVAILABILITY = "availability";
    public static final String ID_STORAGE = "storage";
    public static final String ID_MEMORY = "memory";
    public static final String ID_API_ERRORS = "api_errors";
    public static final String ID_BACKUPS = "backups";
    public static final String ID_SECURITY = "security";
    public static final String ID_SERVICE_FAILURES = "service_failures";

    public static final String TARGET_WATCHDOG = "watchdog";
    public static final String TARGET_RESOURCE = "resource";
    public static final String TARGET_BACKUP = "backup";
    public static final String TARGET_SECURITY = "security";
    public static final String TARGET_MAINTENANCE = "maintenance";
    public static final String TARGET_PROCESS = "process";
    public static final String TARGET_SYSTEM = "system";

    private HealthScoreCalculator() {}

    public static HealthScore calculate(Context context) {
        Context app = context == null ? null : context.getApplicationContext();
        HealthScore score = new HealthScore();
        score.time = System.currentTimeMillis();
        score.maxWeight = 100;

        score.metrics.add(availability(app));
        score.metrics.add(storage(app));
        score.metrics.add(memory(app));
        score.metrics.add(apiErrors(app));
        score.metrics.add(backups(app));
        score.metrics.add(security(app));
        score.metrics.add(serviceFailures(app));

        int total = 0;
        int availableWeight = 0;
        boolean complete = true;
        for (HealthMetric m : score.metrics) {
            total += m.weightedPoints();
            if (m.available) availableWeight += m.weight;
            else complete = false;
        }
        score.availableWeight = availableWeight;
        score.complete = complete;
        // Missing data is not healthy: denominator is always full max weight.
        score.overallScore = Math.max(0, Math.min(100, total));
        score.status = HealthScore.statusFor(score.overallScore);
        score.summary = buildSummary(score);
        buildReasons(score);
        buildRecommendations(score);
        return score;
    }

    private static HealthMetric availability(Context app) {
        HealthMetric m = base(ID_AVAILABILITY, "Availability", 20, TARGET_WATCHDOG, "Open Watchdog");
        if (app == null) return unavailable(m, "App context unavailable", "Watchdog state could not be read.");
        try {
            WatchdogState state = WatchdogStateStore.get(app).get();
            boolean running = ServerService.isServerRunning();
            boolean desired = false;
            try { desired = ContentStore.getServerDesiredRunning(app); } catch (Exception ignored) {}
            String status = state.status == null ? "" : state.status;

            boolean hasSignal = state.lastCheckMillis > 0 || running || desired || !status.isEmpty();
            if (!hasSignal) {
                return unavailable(m, "No availability signal",
                        "No watchdog check or server state has been recorded yet. Run a health check to collect real availability data.");
            }

            m.available = true;
            int score = 100;
            if (!running && desired) score = 10;
            else if (!running && !desired) score = 70; // intentionally stopped; not failed but not serving
            else if (WatchdogState.STATUS_HEALTHY.equals(status)) score = 100;
            else if (WatchdogState.STATUS_RECOVERING.equals(status) || WatchdogState.STATUS_WAITING_RETRY.equals(status)) score = 45;
            else if (WatchdogState.STATUS_UNHEALTHY.equals(status)) score = 25;
            else if (WatchdogState.STATUS_RECOVERY_FAILED.equals(status)) score = 10;
            else if (WatchdogState.STATUS_STOPPED.equals(status)) score = desired ? 20 : 70;
            else if (WatchdogState.STATUS_DISABLED.equals(status)) score = running ? 75 : 40;
            else if (WatchdogState.STATUS_IDLE.equals(status)) score = running ? 80 : 50;

            if (state.consecutiveFailures > 0) score = Math.min(score, 35);
            m.score = clamp(score);
            m.value = (running ? "Running" : "Stopped") + " · " + humanStatus(status);
            m.detail = "Last check: " + fmtTime(state.lastCheckMillis)
                    + ". Consecutive failures: " + state.consecutiveFailures
                    + ". Last latency: " + (state.lastLatencyMillis > 0 ? state.lastLatencyMillis + " ms" : "n/a") + ".";
            if (m.score < 70) {
                m.recommendation = !running && desired
                        ? "Server is expected to be running but is stopped. Check Watchdog and restart the server."
                        : "Availability is degraded. Review watchdog status and recent recovery events.";
            }
            return m;
        } catch (Exception e) {
            return unavailable(m, "Availability unavailable", "Could not read watchdog/server state: " + safe(e));
        }
    }

    private static HealthMetric storage(Context app) {
        HealthMetric m = base(ID_STORAGE, "Storage capacity", 15, TARGET_RESOURCE, "Open Resource Monitor");
        if (app == null) return unavailable(m, "Storage unavailable", "App context unavailable.");
        try {
            ResourceSample sample = latestSample(app);
            if (sample == null) sample = ResourceMonitor.sample(app);
            if (sample == null || sample.storageTotalBytes <= 0) {
                return unavailable(m, "Storage unavailable", "Storage metrics could not be read from the device.");
            }
            m.available = true;
            int used = clamp(sample.storagePercent);
            int freePct = 100 - used;
            int score;
            if (freePct >= 30) score = 100;
            else if (freePct >= 20) score = 85;
            else if (freePct >= 15) score = 70;
            else if (freePct >= 10) score = 50;
            else if (freePct >= 5) score = 25;
            else score = 5;
            // also consider absolute free bytes
            if (sample.storageAvailableBytes > 0 && sample.storageAvailableBytes < 100L * 1024L * 1024L) {
                score = Math.min(score, 10);
            }
            m.score = clamp(score);
            m.value = used + "% used";
            m.detail = ServerStats.formatBytes(sample.storageAvailableBytes) + " free of "
                    + ServerStats.formatBytes(sample.storageTotalBytes)
                    + ". PhoneServer data: " + ServerStats.formatBytes(sample.phoneServerBytes) + ".";
            if (m.score < 70) {
                m.recommendation = "Storage is running low. Clean temp files, review backups/logs, or free device storage.";
                m.actionTarget = TARGET_MAINTENANCE;
                m.actionLabel = "Open Maintenance";
            }
            return m;
        } catch (Exception e) {
            return unavailable(m, "Storage unavailable", "Could not read storage metrics: " + safe(e));
        }
    }

    private static HealthMetric memory(Context app) {
        HealthMetric m = base(ID_MEMORY, "Memory pressure", 15, TARGET_RESOURCE, "Open Resource Monitor");
        if (app == null) return unavailable(m, "Memory unavailable", "App context unavailable.");
        try {
            ResourceSample sample = latestSample(app);
            if (sample == null) sample = ResourceMonitor.sample(app);
            if (sample == null || sample.ramTotalBytes <= 0) {
                return unavailable(m, "Memory unavailable", "RAM metrics could not be read from the device.");
            }
            m.available = true;
            int used = clamp(sample.ramPercent);
            int score;
            if (used < 70) score = 100;
            else if (used < 80) score = 80;
            else if (used < 90) score = 55;
            else if (used < 95) score = 30;
            else score = 10;
            m.score = clamp(score);
            m.value = used + "% used";
            m.detail = ServerStats.formatBytes(sample.ramUsedBytes) + " used of "
                    + ServerStats.formatBytes(sample.ramTotalBytes)
                    + ". Available: " + ServerStats.formatBytes(sample.ramAvailableBytes) + ".";
            if (m.score < 70) {
                m.recommendation = "Memory pressure is elevated. Review active processes/tasks and consider restarting PhoneServer if safe.";
                m.actionTarget = TARGET_PROCESS;
                m.actionLabel = "Open Process Manager";
            }
            return m;
        } catch (Exception e) {
            return unavailable(m, "Memory unavailable", "Could not read memory metrics: " + safe(e));
        }
    }

    private static HealthMetric apiErrors(Context app) {
        HealthMetric m = base(ID_API_ERRORS, "API error rate", 15, TARGET_SYSTEM, "Open System Management");
        try {
            ServerStats stats = ServerStats.get();
            long requests = stats.getRequestCount();
            long errors = stats.getErrorCount();
            long serverErrors = stats.getServerErrorCount();
            long blocked = stats.getBlockedCount();
            if (requests <= 0) {
                m.available = true; // we know there is no traffic
                m.score = 100;
                m.value = "No requests yet";
                m.detail = "No API requests have been recorded since the current server process started. Error rate will be measured after traffic.";
                m.recommendation = "";
                return m;
            }
            m.available = true;
            double errorRate = (double) errors / (double) requests;
            double serverErrorRate = (double) serverErrors / (double) requests;
            int score;
            if (serverErrorRate <= 0.005 && errorRate <= 0.01) score = 100;
            else if (serverErrorRate <= 0.01 && errorRate <= 0.03) score = 85;
            else if (serverErrorRate <= 0.03 && errorRate <= 0.08) score = 65;
            else if (serverErrorRate <= 0.08 && errorRate <= 0.15) score = 40;
            else score = 15;
            m.score = clamp(score);
            m.value = String.format(Locale.US, "%.1f%% errors", errorRate * 100.0);
            m.detail = errors + " errors / " + requests + " requests ("
                    + serverErrors + " server errors, " + blocked + " blocked). Avg latency: "
                    + stats.getAverageLatencyMillis() + " ms.";
            if (m.score < 70) {
                m.recommendation = "API error rate is elevated. Check system logs, recent maintenance/health checks, and failing endpoints.";
                m.actionTarget = TARGET_MAINTENANCE;
                m.actionLabel = "Open Maintenance";
            }
            return m;
        } catch (Exception e) {
            return unavailable(m, "API errors unavailable", "Could not read request metrics: " + safe(e));
        }
    }

    private static HealthMetric backups(Context app) {
        HealthMetric m = base(ID_BACKUPS, "Backup status", 15, TARGET_BACKUP, "Open Backup Schedule");
        if (app == null) return unavailable(m, "Backup status unavailable", "App context unavailable.");
        try {
            BackupSchedule schedule = null;
            try { schedule = BackupScheduleStore.get(app).get(); } catch (Exception ignored) {}
            int projectCount = 0;
            try { projectCount = ProjectStore.list(app).size(); } catch (Exception ignored) { projectCount = -1; }

            // Also look at maintenance backup verification history.
            MaintenanceHistoryStore.Entry lastBackupVerify = lastMaintenanceOfType(app, MaintenanceTask.TYPE_VERIFY_BACKUPS);
            MaintenanceHistoryStore.Entry lastStorageCheck = lastMaintenanceOfType(app, MaintenanceTask.TYPE_CHECK_STORAGE);

            boolean hasSignal = (schedule != null && (schedule.lastRunAt > 0 || schedule.enabled || schedule.nextRunAt > 0))
                    || lastBackupVerify != null || projectCount == 0;
            if (!hasSignal) {
                return unavailable(m, "Backup status unknown",
                        "No backup schedule, run, or verification history is available. Configure automatic backups or run a backup verification.");
            }

            m.available = true;
            int score = 100;
            StringBuilder detail = new StringBuilder();
            long now = System.currentTimeMillis();
            if (projectCount == 0) {
                score = 100;
                m.value = "No projects";
                detail.append("No projects exist, so no project backups are required yet.");
                m.score = score;
                m.detail = detail.toString();
                return m;
            }

            if (schedule == null) {
                score = 35;
                m.value = "No schedule data";
                detail.append("Backup schedule could not be loaded.");
            } else {
                detail.append("Schedule: ").append(schedule.enabled ? "enabled" : "disabled")
                        .append(", interval ").append(schedule.intervalHours).append("h")
                        .append(", keep ").append(schedule.retainPerProject).append(".");
                if (schedule.lastRunAt > 0) {
                    detail.append(" Last run: ").append(fmtTime(schedule.lastRunAt)).append(".");
                    long ageHours = (now - schedule.lastRunAt) / (60L * 60L * 1000L);
                    long expected = Math.max(1, schedule.intervalHours);
                    if (schedule.lastFailureCount > 0) score = Math.min(score, 25);
                    if (ageHours <= expected * 2) score = Math.min(score, 100);
                    else if (ageHours <= expected * 7) score = Math.min(score, 70);
                    else score = Math.min(score, 35);
                    m.value = (schedule.lastFailureCount > 0 ? "Failures" : "Last run " + ageHours + "h ago");
                } else {
                    score = 30;
                    m.value = "No backup run";
                    detail.append(" No backup run has been recorded.");
                }
                if (!schedule.enabled) {
                    score = Math.min(score, 45);
                    m.value = "Auto backup disabled";
                    detail.append(" Automatic backups are disabled.");
                }
                if (schedule.lastError != null && !schedule.lastError.trim().isEmpty()) {
                    detail.append(" Last error: ").append(schedule.lastError.trim()).append(".");
                }
            }

            if (lastBackupVerify != null) {
                detail.append(" Last backup verification: ").append(fmtTime(lastBackupVerify.time))
                        .append(" (").append(lastBackupVerify.success ? "ok" : "failed").append(").");
                if (!lastBackupVerify.success) score = Math.min(score, 35);
            } else {
                score = Math.min(score, schedule != null && schedule.lastRunAt > 0 ? 80 : score);
                detail.append(" No backup integrity verification has been recorded.");
            }
            if (lastStorageCheck != null && !lastStorageCheck.success) {
                // storage issues also affect backup safety but don't mark backup metric as unavailable
                detail.append(" Storage check reported issues.");
            }

            m.score = clamp(score);
            m.detail = detail.toString();
            if (m.score < 70) {
                m.recommendation = "Backups need attention. Enable automatic backups, run a backup now, and verify backup integrity.";
            }
            return m;
        } catch (Exception e) {
            return unavailable(m, "Backup status unavailable", "Could not read backup status: " + safe(e));
        }
    }

    private static HealthMetric security(Context app) {
        HealthMetric m = base(ID_SECURITY, "Security warnings", 10, TARGET_SECURITY, "Open Security Center");
        if (app == null) return unavailable(m, "Security unavailable", "App context unavailable.");
        try {
            SecurityEventStore store = SecurityEventStore.get(app);
            List<SecurityEvent> events = store.read(new SecurityEventStore.Query());
            // count recent window (24h)
            long now = System.currentTimeMillis();
            long since = now - 24L * 60L * 60L * 1000L;
            int total = 0;
            int high = 0;
            int medium = 0;
            int blocked = 0;
            int authFailures = 0;
            for (SecurityEvent e : events) {
                if (e == null || e.time < since) continue;
                total++;
                if (SecurityEvent.SEVERITY_HIGH.equals(e.severity)) high++;
                else if (SecurityEvent.SEVERITY_MEDIUM.equals(e.severity)) medium++;
                if (SecurityEvent.TYPE_AUTH_FAILURE.equals(e.type)) authFailures++;
                if (e.autoBlocked || SecurityEvent.TYPE_BLOCKED_REQUEST.equals(e.type) || SecurityEvent.TYPE_RATE_LIMIT.equals(e.type)) blocked++;
            }
            m.available = true; // store is readable even if empty
            int score = 100;
            score -= Math.min(60, high * 20);
            score -= Math.min(30, medium * 8);
            score -= Math.min(20, authFailures * 2);
            score -= Math.min(20, Math.max(0, total - high - medium) * 1);
            if (total == 0) score = 100;
            m.score = clamp(score);
            m.value = total == 0 ? "No recent warnings" : total + " warning(s) / 24h";
            m.detail = "Last 24h: " + total + " events, " + high + " high, " + medium + " medium, "
                    + authFailures + " auth failures, " + blocked + " blocked/rate-limited.";
            if (m.score < 70) {
                m.recommendation = "Security warnings were detected recently. Review security events, blocked IPs, and access logs.";
            }
            return m;
        } catch (Exception e) {
            return unavailable(m, "Security unavailable", "Could not read security events: " + safe(e));
        }
    }

    private static HealthMetric serviceFailures(Context app) {
        HealthMetric m = base(ID_SERVICE_FAILURES, "Service failures", 10, TARGET_WATCHDOG, "Open Watchdog");
        if (app == null) return unavailable(m, "Service failures unavailable", "App context unavailable.");
        try {
            WatchdogState state = WatchdogStateStore.get(app).get();
            List<WatchdogHistoryEntry> history = new ArrayList<WatchdogHistoryEntry>();
            try { history = WatchdogHistoryStore.get(app).list(200); } catch (Exception ignored) {}
            List<SystemEvent> sys = readSystemEvents(app, 200);

            boolean hasSignal = state.lastCheckMillis > 0 || !history.isEmpty() || !sys.isEmpty();
            if (!hasSignal) {
                return unavailable(m, "No service-failure signal",
                        "No watchdog/system failure history is available yet. Run a health check to collect real service status.");
            }

            long now = System.currentTimeMillis();
            long since = now - 24L * 60L * 60L * 1000L;
            int failedRecoveries = 0;
            int failures = 0;
            for (WatchdogHistoryEntry e : history) {
                if (e == null || e.time < since) continue;
                if (WatchdogHistoryEntry.EVENT_FAILURE.equals(e.event)) failures++;
                if (WatchdogHistoryEntry.EVENT_RECOVERY_FAILED.equals(e.event)) failedRecoveries++;
                if (!e.success && WatchdogHistoryEntry.EVENT_RECOVERY_STARTED.equals(e.event)) { /* not counted */ }
            }
            int systemErrors = 0;
            for (SystemEvent e : sys) {
                if (e == null || e.time < since) continue;
                if ("error".equalsIgnoreCase(e.level)) {
                    String src = e.source == null ? "" : e.source.toLowerCase(Locale.US);
                    String msg = e.message == null ? "" : e.message.toLowerCase(Locale.US);
                    if (src.contains("watchdog") || src.contains("restart") || src.contains("server") || src.contains("maintenance")
                            || msg.contains("restart") || msg.contains("watchdog") || msg.contains("failed")) {
                        systemErrors++;
                    }
                }
            }
            // include current counters as floor
            failedRecoveries = Math.max(failedRecoveries, state.failedRecoveries > 0 && state.lastFailureMillis >= since ? 1 : 0);

            int score = 100;
            score -= Math.min(60, failures * 10);
            score -= Math.min(60, failedRecoveries * 25);
            score -= Math.min(20, systemErrors * 5);
            if (WatchdogState.STATUS_RECOVERY_FAILED.equals(state.status)) score = Math.min(score, 10);
            else if (WatchdogState.STATUS_UNHEALTHY.equals(state.status)) score = Math.min(score, 35);
            else if (WatchdogState.STATUS_RECOVERING.equals(state.status)) score = Math.min(score, 60);
            m.available = true;
            m.score = clamp(score);
            m.value = (failures + failedRecoveries + systemErrors) == 0 ? "No recent failures" : (failures + failedRecoveries) + " watchdog issue(s)";
            m.detail = "Last 24h: " + failures + " health failures, " + failedRecoveries + " failed recoveries, "
                    + systemErrors + " related system errors. Lifetime recovered/failed: "
                    + state.successfulRecoveries + "/" + state.failedRecoveries + ".";
            if (m.score < 70) {
                m.recommendation = "Service failures were detected. Inspect Watchdog history and system events, then restart only if needed.";
            }
            return m;
        } catch (Exception e) {
            return unavailable(m, "Service failures unavailable", "Could not read service failure history: " + safe(e));
        }
    }

    private static List<SystemEvent> readSystemEvents(Context app, int limit) {
        List<SystemEvent> out = new ArrayList<SystemEvent>();
        if (app == null) return out;
        try {
            SystemEventStore.Query q = new SystemEventStore.Query();
            q.limit = limit;
            out = SystemEventStore.get(app).read(q);
        } catch (Exception ignored) {
        }
        return out;
    }

    private static ResourceSample latestSample(Context app) {
        if (app == null) return null;
        try {
            List<ResourceSample> list = ResourceHistoryStore.get(app).list(1);
            if (list != null && !list.isEmpty()) return list.get(list.size() - 1);
        } catch (Exception ignored) {
        }
        return null;
    }

    private static MaintenanceHistoryStore.Entry lastMaintenanceOfType(Context app, String type) {
        if (app == null || type == null) return null;
        try {
            List<MaintenanceHistoryStore.Entry> list = MaintenanceHistoryStore.get(app).list(null, 100);
            for (MaintenanceHistoryStore.Entry e : list) {
                if (e != null && type.equals(e.taskType)) return e;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static void buildReasons(HealthScore score) {
        // reasons for changes/problems
        for (HealthMetric m : score.metrics) {
            if (!m.available) {
                score.reasons.add(m.name + ": data unavailable (" + trim(m.detail) + ")");
            } else if (m.score < 70) {
                score.reasons.add(m.name + ": " + m.value + " (score " + m.score + "/100)");
            }
        }
        if (score.reasons.isEmpty()) {
            score.reasons.add("All monitored categories are within healthy ranges.");
        }
    }

    private static void buildRecommendations(HealthScore score) {
        List<HealthRecommendation> recs = new ArrayList<HealthRecommendation>();
        for (HealthMetric m : score.metrics) {
            if (!m.available) {
                HealthRecommendation r = new HealthRecommendation();
                r.id = m.id + ".missing";
                r.severity = "warning";
                r.title = "Collect " + m.name.toLowerCase(Locale.US) + " data";
                r.detail = m.detail;
                r.actionLabel = m.actionLabel;
                r.actionTarget = m.actionTarget;
                recs.add(r);
                continue;
            }
            if (m.recommendation == null || m.recommendation.trim().isEmpty()) continue;
            HealthRecommendation r = new HealthRecommendation();
            r.id = m.id;
            r.severity = m.score < 35 ? "critical" : (m.score < 70 ? "warning" : "info");
            r.title = m.name + " needs attention";
            r.detail = m.recommendation;
            r.actionLabel = m.actionLabel;
            r.actionTarget = m.actionTarget;
            recs.add(r);
        }
        // sort critical first
        Collections.sort(recs, new Comparator<HealthRecommendation>() {
            @Override
            public int compare(HealthRecommendation a, HealthRecommendation b) {
                return severityRank(a.severity) - severityRank(b.severity);
            }
        });
        score.recommendations.addAll(recs);
    }

    private static int severityRank(String s) {
        if ("critical".equals(s)) return 0;
        if ("warning".equals(s)) return 1;
        return 2;
    }

    private static String buildSummary(HealthScore score) {
        int issues = 0;
        int missing = 0;
        for (HealthMetric m : score.metrics) {
            if (!m.available) missing++;
            else if (m.score < 70) issues++;
        }
        if (missing == 0 && issues == 0) return "Server health looks good. No action needed.";
        StringBuilder b = new StringBuilder();
        if (issues > 0) b.append(issues).append(" categor").append(issues == 1 ? "y needs" : "ies need").append(" attention.");
        if (missing > 0) {
            if (b.length() > 0) b.append(' ');
            b.append(missing).append(" categor").append(missing == 1 ? "y has" : "ies have").append(" missing data.");
        }
        return b.toString();
    }

    static HealthMetric base(String id, String name, int weight, String target, String actionLabel) {
        HealthMetric m = new HealthMetric();
        m.id = id;
        m.name = name;
        m.weight = weight;
        m.actionTarget = target;
        m.actionLabel = actionLabel;
        m.score = 0;
        m.available = false;
        return m;
    }

    static HealthMetric unavailable(HealthMetric m, String value, String detail) {
        m.available = false;
        m.score = 0;
        m.value = value;
        m.detail = detail;
        m.recommendation = "Collect this metric so the health score reflects real server state.";
        return m;
    }

    static int clamp(int v) { return Math.max(0, Math.min(100, v)); }

    private static String fmtTime(long millis) {
        if (millis <= 0) return "never";
        return java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                .format(new java.util.Date(millis));
    }

    private static String humanStatus(String status) {
        if (status == null || status.trim().isEmpty()) return "unknown";
        return status.replace('_', ' ');
    }

    private static String safe(Exception e) {
        if (e == null || e.getMessage() == null) return "unknown error";
        String msg = e.getMessage();
        return msg.length() > 120 ? msg.substring(0, 120) : msg;
    }

    private static String trim(String s) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > 90 ? s.substring(0, 90) + "..." : s;
    }

    /** Apply a previously calculated score to a mutable score object (for tests). */
    public static void applyTotals(HealthScore score) {
        int total = 0;
        int availableWeight = 0;
        boolean complete = true;
        for (HealthMetric m : score.metrics) {
            total += m.weightedPoints();
            if (m.available) availableWeight += m.weight;
            else complete = false;
        }
        score.availableWeight = availableWeight;
        score.complete = complete;
        score.overallScore = clamp(total);
        score.status = HealthScore.statusFor(score.overallScore);
        score.summary = buildSummary(score);
        score.reasons.clear();
        buildReasons(score);
        score.recommendations.clear();
        buildRecommendations(score);
    }
}
