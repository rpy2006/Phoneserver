package com.yadaventerprise.phoneserver.service;

import android.content.Context;
import android.os.Environment;
import android.os.StatFs;
import com.yadaventerprise.phoneserver.data.monitor.ResourceMonitor;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.system.StorageDiagnosticsStateStore;
import com.yadaventerprise.phoneserver.data.system.StorageSnapshot;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import java.io.File;

/** Reads real storage capacity via StatFs and bounded folder-size scans. */
public final class StorageDiagnostics {

    public static final int SCAN_DEPTH = 2;
    public static final int MAX_SCAN_FILES = 2500;

    private StorageDiagnostics() {
    }

    public static StorageSnapshot snapshot(Context context) {
        Context app = context.getApplicationContext();
        StorageSnapshot s = new StorageSnapshot();
        s.timestampMillis = System.currentTimeMillis();
        s.fullStorageAccess = ContentStore.hasFullStorageAccess(app);
        s.warningThresholdMb = Math.max(10, AutomationSettingsStore.get(app).get().storageWarningMb);

        File root = ContentStore.getDataRoot(app);
        s.dataRootPath = sanitizePath(root.getAbsolutePath());
        readCapacity(root, s, true);
        s.phoneServerBytes = Math.max(0, ResourceMonitor.safeFolderSize(root, SCAN_DEPTH, MAX_SCAN_FILES));
        s.appPrivateBytes = Math.max(0, ResourceMonitor.safeFolderSize(app.getFilesDir(), 1, 500));

        try {
            if (Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState())) {
                File shared = Environment.getExternalStorageDirectory();
                if (shared != null && shared.exists()) readCapacity(shared, s, false);
            }
        } catch (Throwable ignored) {
            // Shared storage capacity is optional; leave as -1 (Unavailable).
        }
        s.lowStorageWarning = isLowStorage(s);
        return s;
    }

    public static StorageSnapshot captureAndSave(Context context) {
        StorageSnapshot snapshot = snapshot(context);
        StorageDiagnosticsStateStore.get(context).save(snapshot);
        return snapshot;
    }

    private static void readCapacity(File dir, StorageSnapshot s, boolean dataRoot) {
        try {
            StatFs stat = new StatFs(dir.getAbsolutePath());
            long total = stat.getTotalBytes();
            long free = stat.getAvailableBytes();
            long used = Math.max(0, total - free);
            if (dataRoot) {
                s.dataRootTotalBytes = total;
                s.dataRootFreeBytes = free;
                s.dataRootUsedBytes = used;
                s.dataRootUsedPercent = total > 0 ? (int) ((used * 100L) / total) : -1;
            } else {
                s.sharedTotalBytes = total;
                s.sharedFreeBytes = free;
                s.sharedUsedBytes = used;
            }
        } catch (Throwable ignored) {
            // Leave unavailable fields at -1 rather than inventing values.
        }
    }

    private static String sanitizePath(String path) {
        if (path == null) return "";
        String clean = SystemLogSanitizer.sanitize(path);
        return clean.length() > 160 ? clean.substring(0, 160) + "…" : clean;
    }

    public static boolean isLowStorage(StorageSnapshot s) {
        if (s == null || s.dataRootFreeBytes < 0) return false;
        long threshold = Math.max(10, s.warningThresholdMb) * 1024L * 1024L;
        return s.dataRootFreeBytes <= threshold;
    }

    public static String formatBytes(long bytes) {
        return ResourceMonitor.formatBytes(bytes);
    }

    public static String formatPercent(int percent) {
        if (percent < 0) return "Unavailable";
        return percent + "%";
    }
}
