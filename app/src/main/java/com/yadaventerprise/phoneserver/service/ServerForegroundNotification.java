package com.yadaventerprise.phoneserver.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceState;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceStateStore;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfig;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfigStore;
import com.yadaventerprise.phoneserver.ui.main.MainActivity;
import com.yadaventerprise.phoneserver.util.NetworkUtils;

/**
 * Owns the persistent foreground-service notification for {@link ServerService}.
 *
 * Shows real connection state (address, HTTPS, active client slots or the last
 * start failure) and exposes Start, Stop and Open actions.
 */
public final class ServerForegroundNotification {

    public static final String CHANNEL_ID = "phone_server_channel";
    public static final int NOTIFICATION_ID = 1001;

    private static final int REQUEST_OPEN = 9101;
    private static final int REQUEST_START = 9102;
    private static final int REQUEST_STOP = 9103;

    public enum Status {
        STARTING,
        RUNNING,
        FAILED,
        STOPPING
    }

    private ServerForegroundNotification() {
    }

    public static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "Server Status", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Shows when your phone server is running and lets you control it");
        manager.createNotificationChannel(channel);
    }

    /** Calls startForeground with the declared dataSync type on Android 14+. Never throws. */
    public static boolean startForeground(Service service, Status status, String detail) {
        createChannel(service);
        Notification notification = build(service, status, detail);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                service.startForeground(NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                service.startForeground(NOTIFICATION_ID, notification);
            }
            return true;
        } catch (SecurityException | IllegalStateException e) {
            android.util.Log.e("ServerForegroundNotification", "startForeground failed", e);
            ForegroundServiceStateStore store = ForegroundServiceStateStore.get(service);
            ForegroundServiceState state = store.get();
            state.lastForegroundBlockedMillis = System.currentTimeMillis();
            state.lastStartError = SystemLogSanitizer.sanitize(
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            state.lastStartErrorMillis = state.lastForegroundBlockedMillis;
            store.save(state);
            return false;
        }
    }

    public static void update(Service service, Status status, String detail) {
        try {
            NotificationManager manager = (NotificationManager) service.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) manager.notify(NOTIFICATION_ID, build(service, status, detail));
        } catch (RuntimeException e) {
            // A revoked notification permission must never crash the running server.
            android.util.Log.w("ServerForegroundNotification", "could not refresh status notification", e);
        }
    }

    /** Best-effort refresh for contexts that are not the foreground service instance. */
    public static void updateRunningIfPossible(Context context) {
        if (context == null || !ServerService.isServerRunning()) return;
        try {
            NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) manager.notify(NOTIFICATION_ID, build(context, Status.RUNNING, ""));
        } catch (RuntimeException e) {
            android.util.Log.w("ServerForegroundNotification", "could not refresh status notification", e);
        }
    }

    public static void stopForeground(Service service) {
        try {
            ServiceCompat.stopForeground(service, ServiceCompat.STOP_FOREGROUND_REMOVE);
        } catch (RuntimeException e) {
            android.util.Log.w("ServerForegroundNotification", "could not remove status notification", e);
        }
    }

    public static Notification build(Context context, Status status, String detail) {
        Status effective = status == null ? Status.STARTING : status;
        String title;
        String text;
        String bigText;
        switch (effective) {
            case RUNNING:
                title = "PhoneServer is online";
                text = connectionSummary(context);
                bigText = text + "\nActive client slots: " + ServerService.getActiveHandlerCount()
                        + "\nUptime: " + formatUptime(ServerService.getUptimeMillis());
                break;
            case FAILED:
                title = "PhoneServer needs attention";
                String safeDetail = SystemLogSanitizer.sanitize(detail == null ? "" : detail);
                text = safeDetail.isEmpty() ? "The server could not bind to its port." : safeDetail;
                bigText = text + "\nTap Start to try again, or Open to review settings.";
                break;
            case STOPPING:
                title = "PhoneServer is stopping";
                text = "Releasing the listener and stopping background work";
                bigText = text;
                break;
            case STARTING:
            default:
                title = "PhoneServer is starting";
                text = "Preparing listener on port " + ServerService.PORT;
                bigText = text;
                break;
        }

        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;

        Intent openIntent = new Intent(context, MainActivity.class);
        PendingIntent openPending = PendingIntent.getActivity(context, REQUEST_OPEN, openIntent, flags);

        Intent startIntent = new Intent(context, ServerService.class);
        startIntent.setAction(ServerService.ACTION_START);
        startIntent.putExtra(ForegroundStartHelper.EXTRA_USER_INITIATED, true);
        PendingIntent startPending = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? PendingIntent.getForegroundService(context, REQUEST_START, startIntent, flags)
                : PendingIntent.getService(context, REQUEST_START, startIntent, flags);

        Intent stopIntent = new Intent(context, ServerService.class);
        stopIntent.setAction(ServerService.ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(context, REQUEST_STOP, stopIntent, flags);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(bigText))
                .setSmallIcon(effective == Status.FAILED
                        ? android.R.drawable.presence_away : android.R.drawable.presence_online)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openPending)
                .addAction(android.R.drawable.ic_media_play, "Start", startPending)
                .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
                .addAction(android.R.drawable.ic_menu_view, "Open", openPending);
        return builder.build();
    }

    private static String connectionSummary(Context context) {
        String ip = NetworkUtils.getLocalIpAddress();
        String summary = ip != null ? "Running at " + ip + ":" + ServerService.PORT
                : "Running on port " + ServerService.PORT;
        HttpsConfig https = HttpsConfigStore.get(context).get();
        if (https.enabled) {
            summary += ServerService.isHttpsRunning()
                    ? " · HTTPS " + https.port
                    : " · HTTPS starting on " + https.port;
        }
        int clients = ServerService.getActiveHandlerCount();
        if (clients > 0) summary += " · " + clients + " client" + (clients == 1 ? "" : "s");
        return summary;
    }

    private static String formatUptime(long millis) {
        if (millis <= 0) return "0m";
        long seconds = millis / 1000L;
        long hours = seconds / 3600L;
        long minutes = (seconds % 3600L) / 60L;
        if (hours > 0) return hours + "h " + minutes + "m";
        return Math.max(1L, minutes) + "m";
    }
}
