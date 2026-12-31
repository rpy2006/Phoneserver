package com.yadaventerprise.phoneserver.data.monitor;

import android.content.Context;
import android.os.Environment;
import android.os.StatFs;
import com.yadaventerprise.phoneserver.data.reliability.DiagnosticRedactor;
import com.yadaventerprise.phoneserver.data.reliability.ReliabilityStatus;
import com.yadaventerprise.phoneserver.data.security.AccessLogEntry;
import com.yadaventerprise.phoneserver.data.security.AccessLogStore;
import com.yadaventerprise.phoneserver.data.security.SecurityEvent;
import com.yadaventerprise.phoneserver.data.security.SecurityEventStore;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.system.SystemEvent;
import com.yadaventerprise.phoneserver.data.system.SystemEventStore;
import com.yadaventerprise.phoneserver.network.http.ConnectionMonitor;
import com.yadaventerprise.phoneserver.network.http.ConnectionRecord;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure read-only aggregation of real, on-device monitoring sources for the
 * advanced Dashboard. Never fabricates samples, identities, or traffic values.
 * All file-backed reads are expected to run off the UI thread.
 */
public final class DashboardAnalytics {

    private DashboardAnalytics() {
    }

    public static final class ActivityRow {
        public long time;
        public String type = "";
        public String title = "";
        public String detail = "";
    }

    public static final class Snapshot {
        public ResourceSample latest;
        public List<ResourceSample> window = new ArrayList<>();
        public List<ActivityRow> activity = new ArrayList<>();
        public List<ConnectionRecord> activeConnections = new ArrayList<>();
        public List<ServerStats.ClientInfo> recentClients = new ArrayList<>();
        public ReliabilityStatus reliability;
        public String error = "";
        public long generatedAt = System.currentTimeMillis();
    }

    /** Collects one real sample and the bounded window of stored samples. */
    public static Snapshot collect(Context context, long windowMillis) {
        Context app = context.getApplicationContext();
        Snapshot snap = new Snapshot();
        try {
            ResourceHistoryStore store = ResourceHistoryStore.get(app);
            ResourceSample sample = ResourceMonitor.sample(app);
            store.append(sample, ResourceHistoryStore.MAX_ENTRIES);
            snap.latest = sample;
            snap.window = store.listSince(System.currentTimeMillis() - windowMillis,
                    ResourceHistoryStore.MAX_ENTRIES);
        } catch (Exception e) {
            snap.error = describe(e);
        }

        snap.activeConnections = ConnectionMonitor.active();
        snap.recentClients = ServerStats.get().getClients();

        try {
            snap.activity = collectActivity(app, System.currentTimeMillis() - windowMillis);
        } catch (Exception e) {
            if (snap.error.isEmpty()) snap.error = describe(e);
        }
        return snap;
    }

    /** Re-reads only the activity feed and active connections (cheap refresh). */
    public static void refreshLive(Context context, long windowMillis, Snapshot snap) {
        if (snap == null) return;
        snap.activeConnections = ConnectionMonitor.active();
        snap.recentClients = ServerStats.get().getClients();
        try {
            snap.activity = collectActivity(context.getApplicationContext(),
                    System.currentTimeMillis() - windowMillis);
        } catch (Exception e) {
            snap.error = describe(e);
        }
        snap.generatedAt = System.currentTimeMillis();
    }

    private static List<ActivityRow> collectActivity(Context app, long sinceMillis) {
        List<ActivityRow> rows = new ArrayList<>();
        ServerStats stats = ServerStats.get();
        for (ServerStats.ActivityEvent event : stats.getRecentActivity()) {
            if (event.timeMillis < sinceMillis) continue;
            ActivityRow row = new ActivityRow();
            row.time = event.timeMillis;
            row.type = safe(event.type);
            row.title = titleForServerEvent(row.type);
            row.detail = DiagnosticRedactor.sanitize(safe(event.message));
            rows.add(row);
        }

        SystemEventStore.Query systemQuery = new SystemEventStore.Query();
        systemQuery.limit = 80;
        for (SystemEvent event : SystemEventStore.get(app).read(systemQuery)) {
            if (event.time < sinceMillis) continue;
            ActivityRow row = new ActivityRow();
            row.time = event.time;
            row.type = "system:" + safe(event.source);
            row.title = titleForSystemEvent(event.source, event.level);
            row.detail = DiagnosticRedactor.sanitize(safe(event.message));
            rows.add(row);
        }

        SecurityEventStore.Query securityQuery = new SecurityEventStore.Query();
        securityQuery.limit = 40;
        for (SecurityEvent event : SecurityEventStore.get(app).read(securityQuery)) {
            if (event.time < sinceMillis) continue;
            ActivityRow row = new ActivityRow();
            row.time = event.time;
            row.type = "security";
            row.title = titleForSecurityEvent(event.type);
            row.detail = DiagnosticRedactor.sanitize(
                    safe(event.method) + " " + safe(event.path) + " · " + safe(event.detail));
            rows.add(row);
        }

        AccessLogStore.Query accessQuery = new AccessLogStore.Query();
        accessQuery.limit = 120;
        for (AccessLogEntry entry : AccessLogStore.get(app).read(accessQuery)) {
            if (entry.time < sinceMillis || entry.status < 400) continue;
            ActivityRow row = new ActivityRow();
            row.time = entry.time;
            row.type = "api_error";
            row.title = "API request failed (" + entry.status + ")";
            row.detail = DiagnosticRedactor.sanitize(
                    safe(entry.method) + " " + safe(entry.path) + " · HTTP " + entry.status);
            rows.add(row);
        }

        int disconnectCount = 0;
        for (ConnectionRecord record : ConnectionMonitor.recent(20)) {
            if (ConnectionRecord.STATE_CLOSED.equals(record.state)
                    && record.endedAtMillis >= sinceMillis
                    && record.closeReason != null && !record.closeReason.isEmpty()
                    && !"blocked".equals(record.closeReason)) {
                ActivityRow row = new ActivityRow();
                row.time = record.endedAtMillis;
                row.type = "disconnect";
                row.title = "Client disconnected";
                row.detail = maskIp(record.ip) + " · " + DiagnosticRedactor.sanitize(record.closeReason);
                rows.add(row);
                if (++disconnectCount >= 3) break;
            }
        }

        rows.sort((a, b) -> Long.compare(b.time, a.time));
        List<ActivityRow> deduped = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ActivityRow row : rows) {
            String key = row.title + "|" + row.detail + "|" + (row.time / 500L);
            if (seen.add(key)) deduped.add(row);
            if (deduped.size() >= 20) break;
        }
        return deduped;
    }

    private static String titleForServerEvent(String type) {
        if ("start".equals(type)) return "Server started";
        if ("client".equals(type)) return "New client connected";
        if ("upload".equals(type)) return "File uploaded";
        if ("api".equals(type)) return "API call";
        if ("delete".equals(type)) return "File deleted";
        return "Server event";
    }

    private static String titleForSystemEvent(String source, String level) {
        String prefix = SystemEvent.LEVEL_ERROR.equals(level) ? "Error"
                : SystemEvent.LEVEL_WARN.equals(level) ? "Warning" : "System";
        String area = safe(source);
        if (area.isEmpty()) return prefix;
        return prefix + " · " + area.substring(0, 1).toUpperCase(Locale.US) + area.substring(1);
    }

    private static String titleForSecurityEvent(String type) {
        if (SecurityEvent.TYPE_AUTH_FAILURE.equals(type)) return "Authentication failed";
        if (SecurityEvent.TYPE_BLOCKED_REQUEST.equals(type)) return "Request blocked";
        if (SecurityEvent.TYPE_RATE_LIMIT.equals(type)) return "Rate limit triggered";
        if (SecurityEvent.TYPE_TOKEN_ROTATED.equals(type)) return "Token rotated";
        if (SecurityEvent.TYPE_MFA_ENABLED.equals(type)) return "MFA enabled";
        if (SecurityEvent.TYPE_MFA_DISABLED.equals(type)) return "MFA disabled";
        if (SecurityEvent.TYPE_SESSION_REVOKED.equals(type)) return "Session revoked";
        return "Security event";
    }

    private static String safe(String value) {
        return value == null ? "" : value.replace('\r', ' ').replace('\n', ' ').trim();
    }

    private static String describe(Exception e) {
        String message = e.getMessage();
        return message == null || message.isEmpty() ? e.getClass().getSimpleName() : message;
    }

    public static String maskIp(String ip) {
        if (ip == null || ip.isEmpty()) return "unknown";
        String[] parts = ip.split("\\.");
        if (parts.length == 4) return parts[0] + "." + parts[1] + ".*.*";
        return DiagnosticRedactor.maskIp(ip);
    }

    public static String formatDuration(long millis) {
        long seconds = Math.max(0, millis) / 1000L;
        if (seconds < 60) return seconds + "s";
        if (seconds < 3600) return (seconds / 60) + "m " + (seconds % 60) + "s";
        return (seconds / 3600) + "h " + ((seconds % 3600) / 60) + "m";
    }

    /** External/SD card storage only when Android reports a distinct mounted path. */
    public static String externalStorageDetail(Context context) {
        try {
            File[] dirs = externalDirs(context);
            for (File dir : dirs) {
                if (dir == null || !dir.exists() || !dir.canWrite()) continue;
                String root = dir.getAbsolutePath();
                if (root.startsWith(context.getFilesDir().getAbsolutePath())) continue;
                StatFs stat = new StatFs(dir.getAbsolutePath());
                long total = stat.getTotalBytes();
                long free = stat.getAvailableBytes();
                if (total <= 0) continue;
                boolean removable = Environment.isExternalStorageRemovable(dir);
                return (removable ? "Removable SD card: " : "Shared external storage: ")
                        + ResourceMonitor.formatBytes(total - free) + " used / "
                        + ResourceMonitor.formatBytes(free) + " free";
            }
        } catch (Exception ignored) {
        }
        return "not available";
    }

    private static File[] externalDirs(Context context) {
        List<File> files = new ArrayList<>();
        try {
            File[] external = context.getExternalFilesDirs(null);
            if (external != null) Collections.addAll(files, external);
        } catch (Exception ignored) {
        }
        try {
            if (Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState())) {
                File external = Environment.getExternalStorageDirectory();
                if (external != null) files.add(external);
            }
        } catch (Exception ignored) {
        }
        return files.toArray(new File[0]);
    }
}
