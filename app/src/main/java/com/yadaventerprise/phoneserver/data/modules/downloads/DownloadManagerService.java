package com.yadaventerprise.phoneserver.data.modules.downloads;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHub;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubConfig;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.data.transfer.TransferManager;
import com.yadaventerprise.phoneserver.data.transfer.TransferRecord;
import com.yadaventerprise.phoneserver.data.transfer.TransferStore;
import com.yadaventerprise.phoneserver.security.PathGuard;
import java.io.File;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Module facade over the existing {@link TransferManager}: enforces download
 * policy, isolates module downloads under the data root, and publishes
 * completion/failure alerts through the Notification Hub.
 */
public final class DownloadManagerService {

    private static boolean installed;

    private DownloadManagerService() {
    }

    /** Reuses the existing PhoneServer downloads folder (public or app-private). */
    public static File downloadsDir(Context context) {
        return ContentStore.getDownloadsDir(context.getApplicationContext());
    }

    /** Idempotently installs the URL guard and notification listener. */
    public static synchronized void install(Context context) {
        if (installed) return;
        Context app = context.getApplicationContext();
        final TransferManager manager = TransferManager.get(app);
        manager.setDownloadGuard(DownloadPolicy::assertSafeResolve);
        manager.addListener(record -> onTransferChanged(app, record));
        installed = true;
    }

    public static TransferRecord enqueue(Context context, String url, String name, String folderPath)
            throws IllegalArgumentException {
        install(context);
        Context app = context.getApplicationContext();
        String validated = DownloadPolicy.validateUrl(url);
        int active = 0;
        for (TransferRecord existing : TransferStore.get(app).list()) {
            if (!TransferRecord.TYPE_DOWNLOAD.equals(existing.type)) continue;
            if (TransferRecord.STATUS_QUEUED.equals(existing.status)
                    || TransferRecord.STATUS_RUNNING.equals(existing.status)
                    || TransferRecord.STATUS_PAUSED.equals(existing.status)) {
                active++;
            }
        }
        if (active >= DownloadPolicy.MAX_ACTIVE_DOWNLOADS) {
            throw new IllegalStateException("download queue is full");
        }
        String safeName = DownloadPolicy.safeName(name, validated);
        File root = downloadsDir(app);
        File dir = DownloadPolicy.resolveDestination(root, folderPath);
        if (dir == null) throw new IllegalArgumentException("invalid download folder");
        StorageLayout.ensure(dir);
        String relativeFolder = PathGuard.normalizeRelative(folderPath);
        TransferRecord record = TransferManager.get(app).enqueueDownload(validated, safeName, dir);
        record.folderPath = relativeFolder == null ? "" : relativeFolder;
        TransferManager.get(app).update(record);
        return record;
    }

    public static JSONArray list(Context context) throws JSONException {
        Context app = context.getApplicationContext();
        File root = downloadsDir(app);
        JSONArray out = new JSONArray();
        for (TransferRecord record : TransferStore.get(app).list()) {
            if (!isModuleDownload(root, record)) continue;
            out.put(toJson(record));
        }
        return out;
    }

    public static JSONObject control(Context context, String id, String action) throws JSONException {
        Context app = context.getApplicationContext();
        TransferStore store = TransferStore.get(app);
        TransferRecord record = store.get(id);
        if (!isModuleDownload(downloadsDir(app), record)) return null;
        TransferManager manager = TransferManager.get(app);
        String verb = action == null ? "" : action.toLowerCase(Locale.US);
        if ("pause".equals(verb)) manager.pause(id);
        else if ("resume".equals(verb)) manager.resume(id);
        else if ("retry".equals(verb)) manager.retry(id);
        else if ("cancel".equals(verb)) manager.cancel(id);
        else throw new IllegalArgumentException("unknown download action");
        TransferRecord updated = store.get(id);
        return updated == null ? null : toJson(updated);
    }

    public static boolean remove(Context context, String id) {
        Context app = context.getApplicationContext();
        TransferStore store = TransferStore.get(app);
        TransferRecord record = store.get(id);
        if (!isModuleDownload(downloadsDir(app), record)) return false;
        TransferManager.get(app).cancel(id);
        store.remove(id);
        try {
            File file = new File(record.localPath);
            if (PathGuard.isInside(downloadsDir(app), file) && file.exists()) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        } catch (Exception ignored) {
        }
        return true;
    }

    public static JSONObject toJson(TransferRecord record) throws JSONException {
        JSONObject json = new JSONObject();
        json.put("id", record.id);
        json.put("name", record.name);
        json.put("folder", record.folderPath == null ? "" : record.folderPath);
        json.put("status", record.status);
        json.put("totalBytes", record.totalBytes);
        json.put("transferredBytes", record.transferredBytes);
        json.put("checksum", record.checksum == null ? "" : record.checksum);
        json.put("error", SystemLogSanitizer.sanitize(record.error == null ? "" : record.error));
        json.put("createdAt", record.createdAt);
        json.put("updatedAt", record.updatedAt);
        return json;
    }

    private static boolean isModuleDownload(File root, TransferRecord record) {
        if (record == null || !TransferRecord.TYPE_DOWNLOAD.equals(record.type)) return false;
        if (record.localPath == null || record.localPath.isEmpty()) return false;
        try {
            return PathGuard.isInside(root, new File(record.localPath));
        } catch (Exception ignored) {
            return false;
        }
    }

    private static void onTransferChanged(Context app, TransferRecord record) {
        if (record == null || !TransferRecord.TYPE_DOWNLOAD.equals(record.type)) return;
        if (!isModuleDownload(downloadsDir(app), record)) return;
        String status = record.status;
        if (TransferRecord.STATUS_RUNNING.equals(status) || TransferRecord.STATUS_QUEUED.equals(status)) {
            if (record.totalBytes > DownloadPolicy.MAX_DOWNLOAD_BYTES
                    || record.transferredBytes > DownloadPolicy.MAX_DOWNLOAD_BYTES) {
                TransferManager.get(app).cancel(record.id);
            }
            return;
        }
        String severity;
        String text;
        if (TransferRecord.STATUS_COMPLETED.equals(status)) {
            severity = NotificationHubConfig.SEVERITY_INFO;
            text = record.name + " finished (" + record.transferredBytes + " bytes)";
        } else if (TransferRecord.STATUS_FAILED.equals(status)) {
            severity = NotificationHubConfig.SEVERITY_WARNING;
            text = record.name + " failed: " + SystemLogSanitizer.sanitize(record.error);
        } else {
            return;
        }
        NotificationHub.publish(app, NotificationHub.EVENT_DOWNLOAD,
                "Download " + (TransferRecord.STATUS_COMPLETED.equals(status) ? "completed" : "failed"),
                text, severity);
    }
}
