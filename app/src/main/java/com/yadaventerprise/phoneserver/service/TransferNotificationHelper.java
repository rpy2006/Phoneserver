package com.yadaventerprise.phoneserver.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.data.transfer.TransferRecord;
import com.yadaventerprise.phoneserver.ui.files.TransferManagerActivity;

/** Notifications for transfer progress/completion/failure with safe actions. */
public final class TransferNotificationHelper {

    public static final String CHANNEL_ID = "phone_server_transfers";
    public static final String ACTION_PAUSE = "com.yadaventerprise.phoneserver.TRANSFER_PAUSE";
    public static final String ACTION_RESUME = "com.yadaventerprise.phoneserver.TRANSFER_RESUME";
    public static final String ACTION_CANCEL = "com.yadaventerprise.phoneserver.TRANSFER_CANCEL";
    public static final String ACTION_RETRY = "com.yadaventerprise.phoneserver.TRANSFER_RETRY";
    public static final String EXTRA_TRANSFER_ID = "transfer_id";

    private TransferNotificationHelper() { }

    public static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "File transfers",
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Shows upload/download progress and results");
        manager.createNotificationChannel(channel);
    }

    public static void notify(Context context, TransferRecord record) {
        if (context == null || record == null) return;
        AutomationSettings s = AutomationSettingsStore.get(context).get();
        if (!s.notifyTransfers) return;
        boolean terminalSuccess = TransferRecord.STATUS_COMPLETED.equals(record.status);
        boolean terminalFailure = TransferRecord.STATUS_FAILED.equals(record.status) || TransferRecord.STATUS_CANCELED.equals(record.status);
        if (terminalSuccess && !s.notifyTransferCompletion) return;
        if (terminalFailure && !s.notifyTransferFailure) return;
        // For running/paused/queued show only if transfers enabled; system may rate-limit.
        createChannel(context);
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        try {
            manager.notify(notificationId(record.id), build(context, record));
        } catch (RuntimeException ignored) {
            // Permission/runtime restrictions must not break transfers.
        }
    }

    public static void cancel(Context context, String transferId) {
        if (context == null || transferId == null) return;
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        try { manager.cancel(notificationId(transferId)); } catch (RuntimeException ignored) { }
    }

    static Notification build(Context context, TransferRecord r) {
        String title = (TransferRecord.TYPE_UPLOAD.equals(r.type) ? "Upload" : "Download") + ": " + SystemLogSanitizer.sanitize(safe(r.name));
        String text = statusText(r);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        Intent openIntent = new Intent(context, TransferManagerActivity.class);
        PendingIntent open = PendingIntent.getActivity(context, notificationId(r.id), openIntent, flags);

        NotificationCompat.Builder b = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setOnlyAlertOnce(true)
                .setAutoCancel(isTerminal(r.status));

        if (TransferRecord.STATUS_RUNNING.equals(r.status) || TransferRecord.STATUS_QUEUED.equals(r.status)) {
            if (r.totalBytes > 0) {
                int pct = (int) Math.max(0, Math.min(100, (r.transferredBytes * 100L) / r.totalBytes));
                b.setProgress(100, pct, false);
            } else {
                b.setProgress(0, 0, true);
            }
            b.setOngoing(true);
            b.addAction(android.R.drawable.ic_media_pause, "Pause", actionPending(context, ACTION_PAUSE, r.id, 1));
            b.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", actionPending(context, ACTION_CANCEL, r.id, 2));
        } else if (TransferRecord.STATUS_PAUSED.equals(r.status) || TransferRecord.STATUS_FAILED.equals(r.status)) {
            b.setOngoing(false);
            b.addAction(android.R.drawable.ic_media_play, TransferRecord.STATUS_FAILED.equals(r.status) ? "Retry" : "Resume",
                    actionPending(context, TransferRecord.STATUS_FAILED.equals(r.status) ? ACTION_RETRY : ACTION_RESUME, r.id, 3));
            b.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", actionPending(context, ACTION_CANCEL, r.id, 4));
        } else {
            b.setProgress(0, 0, false).setOngoing(false);
        }
        b.addAction(android.R.drawable.ic_menu_view, "Open", open);
        return b.build();
    }

    private static PendingIntent actionPending(Context context, String action, String transferId, int salt) {
        Intent i = new Intent(context, TransferActionReceiver.class);
        i.setAction(action);
        i.putExtra(EXTRA_TRANSFER_ID, transferId);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(context, notificationId(transferId) + salt, i, flags);
    }

    static String statusText(TransferRecord r) {
        String bytes = "";
        if (r.totalBytes > 0) {
            int pct = (int) Math.max(0, Math.min(100, (r.transferredBytes * 100L) / r.totalBytes));
            bytes = pct + "% (" + r.transferredBytes + "/" + r.totalBytes + " bytes)";
        } else if (r.transferredBytes > 0) {
            bytes = r.transferredBytes + " bytes";
        }
        if (TransferRecord.STATUS_COMPLETED.equals(r.status)) return "Completed" + (bytes.isEmpty() ? "" : " · " + bytes);
        if (TransferRecord.STATUS_FAILED.equals(r.status)) return "Failed" + (bytes.isEmpty() ? "" : " · " + bytes) + (r.error == null || r.error.isEmpty() ? "" : ": " + SystemLogSanitizer.sanitize(r.error));
        if (TransferRecord.STATUS_CANCELED.equals(r.status)) return "Canceled";
        if (TransferRecord.STATUS_PAUSED.equals(r.status)) return "Paused" + (bytes.isEmpty() ? "" : " · " + bytes);
        if (TransferRecord.STATUS_RUNNING.equals(r.status)) return "In progress" + (bytes.isEmpty() ? "" : " · " + bytes);
        if (TransferRecord.STATUS_QUEUED.equals(r.status)) return "Queued";
        return safe(r.status);
    }

    static boolean isTerminal(String status) {
        return TransferRecord.STATUS_COMPLETED.equals(status) || TransferRecord.STATUS_CANCELED.equals(status);
    }

    static int notificationId(String transferId) {
        if (transferId == null) return 5000;
        int h = transferId.hashCode();
        return 5000 + (Math.abs(h) % 20000);
    }

    private static String safe(String v) { return v == null ? "" : v; }
}
