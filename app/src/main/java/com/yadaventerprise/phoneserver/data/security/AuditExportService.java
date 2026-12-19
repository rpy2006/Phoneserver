package com.yadaventerprise.phoneserver.data.security;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.remote.RemoteAuditEntry;
import com.yadaventerprise.phoneserver.data.remote.RemoteAuditStore;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Builds redacted audit reports from the existing stores. */
public final class AuditExportService {

    private static final String TAG = "AuditExportService";
    private static final int LIMIT = 200;
    private static final int MAX_REPORTS = 10;

    private AuditExportService() {
    }

    /** Builds a complete report in memory. Every entry passes the redaction profile. */
    public static JSONObject build(Context context) {
        JSONObject report = new JSONObject();
        try {
            report.put("schemaVersion", 1);
            report.put("generatedAt", System.currentTimeMillis());

            AccessLogStore.Query accessQuery = new AccessLogStore.Query();
            accessQuery.limit = LIMIT;
            List<AccessLogEntry> access = AccessLogStore.get(context).read(accessQuery);
            List<JSONObject> accessJson = new ArrayList<>();
            List<JSONObject> fileJson = new ArrayList<>();
            int fileAllowed = 0;
            int fileDenied = 0;
            for (AccessLogEntry entry : access) {
                if (entry.operation != null && !entry.operation.isEmpty()) {
                    if (FileAccessAudit.RESULT_ALLOWED.equals(entry.result)) fileAllowed++;
                    if (FileAccessAudit.RESULT_DENIED.equals(entry.result)) fileDenied++;
                    fileJson.add(entry.toJson());
                }
                accessJson.add(entry.toJson());
            }

            SecurityEventStore.Query eventQuery = new SecurityEventStore.Query();
            eventQuery.limit = LIMIT;
            List<SecurityEvent> events = SecurityEventStore.get(context).read(eventQuery);
            List<JSONObject> eventJson = new ArrayList<>();
            int high = 0;
            int alerts = 0;
            for (SecurityEvent event : events) {
                if (SecurityEvent.SEVERITY_HIGH.equals(event.severity)) high++;
                if (event.alerted) alerts++;
                eventJson.add(event.toJson());
            }

            List<RemoteAuditEntry> remoteEntries = RemoteAuditStore.get(context).all(LIMIT);
            List<JSONObject> remoteJson = new ArrayList<>();
            for (RemoteAuditEntry entry : remoteEntries) remoteJson.add(entry.toJson());

            JSONObject summary = new JSONObject();
            summary.put("accessEntries", access.size());
            summary.put("fileOperations", fileJson.size());
            summary.put("fileOperationsAllowed", fileAllowed);
            summary.put("fileOperationsDenied", fileDenied);
            summary.put("securityEvents", events.size());
            summary.put("highSeverityEvents", high);
            summary.put("alertsSent", alerts);
            summary.put("remoteAuditEntries", remoteEntries.size());
            report.put("summary", summary);

            report.put("fileAccess", AuditRedactionProfile.redactArray(
                    AuditRedactionProfile.SOURCE_ACCESS, fileJson));
            report.put("accessLog", AuditRedactionProfile.redactArray(
                    AuditRedactionProfile.SOURCE_ACCESS, accessJson));
            report.put("securityEvents", AuditRedactionProfile.redactArray(
                    AuditRedactionProfile.SOURCE_EVENT, eventJson));
            report.put("remoteAudit", AuditRedactionProfile.redactArray(
                    AuditRedactionProfile.SOURCE_REMOTE_AUDIT, remoteJson));
        } catch (Exception e) {
            Log.w(TAG, "could not build audit report", e);
        }
        return report;
    }

    /** Writes a redacted report to app-private storage and returns the file. */
    public static File write(Context context) {
        File dir = SecurityPaths.auditExports(context);
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        File file = new File(dir, "audit-" + stamp + ".json");
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(build(context).toString().getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (Exception e) {
            Log.w(TAG, "could not write audit report", e);
            return null;
        }
        SecurityPaths.restrict(file);
        prune(dir);
        return file;
    }

    /** Most recent generated reports, newest first. */
    public static List<File> list(Context context) {
        File dir = SecurityPaths.auditExports(context);
        List<File> files = new ArrayList<>();
        File[] entries = dir.listFiles();
        if (entries != null) {
            for (File file : entries) {
                if (file.isFile() && file.getName().endsWith(".json")) files.add(file);
            }
        }
        Collections.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return files;
    }

    private static void prune(File dir) {
        List<File> files = list(dir);
        for (int i = MAX_REPORTS; i < files.size(); i++) {
            //noinspection ResultOfMethodCallIgnored
            files.get(i).delete();
        }
    }

    private static List<File> list(File dir) {
        List<File> files = new ArrayList<>();
        File[] entries = dir.listFiles();
        if (entries != null) {
            for (File file : entries) {
                if (file.isFile() && file.getName().endsWith(".json")) files.add(file);
            }
        }
        Collections.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return files;
    }
}
