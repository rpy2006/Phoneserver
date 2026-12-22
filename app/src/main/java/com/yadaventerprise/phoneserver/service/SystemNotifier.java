package com.yadaventerprise.phoneserver.service;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import com.yadaventerprise.phoneserver.data.security.SecurityEvent;
import com.yadaventerprise.phoneserver.data.security.SecuritySettings;
import com.yadaventerprise.phoneserver.data.security.SecuritySettingsStore;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTask;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogSettings;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogSettingsStore;
import com.yadaventerprise.phoneserver.ui.security.AdvancedSecurityCenterActivity;
import com.yadaventerprise.phoneserver.ui.system.SystemManagementActivity;

public final class SystemNotifier {

    private static final String CHANNEL_ALERTS = "phone_server_alerts";
    private static final String CHANNEL_ROUTINE = "phone_server_routine";
    private static final int ID_SERVER = 3001;
    private static final int ID_TASK = 3002;
    private static final int ID_STORAGE = 3003;
    private static final int ID_MAINTENANCE = 3004;
    private static final int ID_WATCHDOG = 3005;
    private static final int ID_RESOURCE = 3006;
    private static final int ID_SECURITY = 3007;
    private static final int ID_HUB = 3008;
    private static volatile long lastResourceWarnAt = 0;

    private SystemNotifier() {
    }

    /** Posts a Notification Hub message on the existing alert/routine channels. */
    public static void hubNotification(Context context, String title, String message, String severity) {
        Context app = context == null ? null : context.getApplicationContext();
        if (app == null || !canPostNotifications(app)) return;
        boolean critical = com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubConfig
                .SEVERITY_CRITICAL.equalsIgnoreCase(severity);
        boolean warning = com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubConfig
                .SEVERITY_WARNING.equalsIgnoreCase(severity);
        String channel = (critical || warning) ? CHANNEL_ALERTS : CHANNEL_ROUTINE;
        int icon = critical ? android.R.drawable.stat_notify_error
                : (warning ? android.R.drawable.stat_sys_warning : android.R.drawable.ic_dialog_info);
        notifyRaw(app, ID_HUB, channel, title, message, icon);
    }

    public static void serverFailure(Context context, String detail) {
        if (context == null) return;
        AutomationSettings settings = AutomationSettingsStore.get(context).get();
        if (!settings.notifyServerFailures) return;
        notify(context, CHANNEL_ALERTS, ID_SERVER, "Server needs attention",
                detail == null || detail.trim().isEmpty() ? "The server could not start." : detail,
                android.R.drawable.stat_notify_error);
    }

    public static void serverRecovered(Context context) {
        if (context == null) return;
        AutomationSettings settings = AutomationSettingsStore.get(context).get();
        if (!settings.notifyServerRecovery) return;
        notify(context, CHANNEL_ALERTS, ID_SERVER, "Server recovered",
                "PhoneServer is running again.", android.R.drawable.presence_online);
    }

    public static void serverRestarted(Context context, boolean success, String detail) {
        if (context == null) return;
        AutomationSettings settings = AutomationSettingsStore.get(context).get();
        if (success && !settings.notifyServerRecovery) return;
        if (!success && !settings.notifyServerFailures) return;
        String title = success ? "Server restarted" : "Server restart failed";
        String body = success
                ? "PhoneServer restarted safely and passed health verification."
                : (detail == null || detail.trim().isEmpty()
                        ? "PhoneServer failed health verification after restart." : detail);
        notify(context, success ? CHANNEL_ROUTINE : CHANNEL_ALERTS, ID_SERVER, title, body,
                success ? android.R.drawable.presence_online : android.R.drawable.stat_notify_error);
    }

    public static void watchdogFailure(Context context, String detail) {
        Context app = context == null ? null : context.getApplicationContext();
        if (app == null || !notificationEnabled(app)) return;
        notifyWatchdog(app, CHANNEL_ALERTS, "Server failure detected",
                detail == null || detail.trim().isEmpty()
                        ? "The watchdog found the server unhealthy." : detail,
                android.R.drawable.stat_notify_error);
    }

    public static void watchdogRecoveryStarted(Context context, int attempt, int maxRetries) {
        Context app = context == null ? null : context.getApplicationContext();
        if (app == null || !notificationEnabled(app)) return;
        notifyWatchdog(app, CHANNEL_ALERTS, "Recovery started",
                "Watchdog is attempting recovery (" + attempt + "/" + Math.max(1, maxRetries) + ").",
                android.R.drawable.stat_notify_sync);
    }

    public static void watchdogRecovered(Context context) {
        Context app = context == null ? null : context.getApplicationContext();
        if (app == null || !notificationEnabled(app)) return;
        notifyWatchdog(app, CHANNEL_ROUTINE, "Server recovered",
                "PhoneServer is healthy again.", android.R.drawable.presence_online);
    }

    public static void watchdogRecoveryFailed(Context context, String detail) {
        Context app = context == null ? null : context.getApplicationContext();
        if (app == null || !notificationEnabled(app)) return;
        notifyWatchdog(app, CHANNEL_ALERTS, "Recovery failed",
                detail == null || detail.trim().isEmpty()
                        ? "The watchdog could not recover the server." : detail,
                android.R.drawable.stat_notify_error);
    }

    private static boolean notificationEnabled(Context app) {
        WatchdogSettings settings = WatchdogSettingsStore.get(app).get();
        return settings.notifyFailures && canPostNotifications(app);
    }

    private static boolean canPostNotifications(Context app) {
        if (app == null) return false;
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        try {
            return NotificationManagerCompat.from(app).areNotificationsEnabled();
        } catch (Exception ignored) {
            return false;
        }
    }

    private static void post(Context app, int id, Notification notification) {
        if (!canPostNotifications(app) || notification == null) return;
        try {
            NotificationManagerCompat.from(app).notify(id, notification);
        } catch (SecurityException ignored) {
            // Permission can be revoked between check and post.
        } catch (RuntimeException ignored) {
            // Never crash callers for a best-effort local notification.
        }
    }

    private static void notifyWatchdog(Context app, String channel, String title,
                                       String message, int smallIcon) {
        createChannels(app);
        Intent open = new Intent(app, SystemManagementActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent contentIntent = PendingIntent.getActivity(app, ID_WATCHDOG, open, flags);
        Notification notification = new NotificationCompat.Builder(app, channel)
                .setContentTitle(title)
                .setContentText(message)
                .setSmallIcon(smallIcon)
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .build();
        post(app, ID_WATCHDOG, notification);
    }

    public static void taskResult(Context context, ScheduledTask task, boolean success, String error) {
        if (context == null || task == null) return;
        AutomationSettings settings = AutomationSettingsStore.get(context).get();
        if (!settings.notifyTaskResults) return;
        String message = success
                ? task.name + " completed successfully."
                : task.name + " failed" + (error == null || error.trim().isEmpty() ? "." : ": " + error);
        notify(context, CHANNEL_ROUTINE, ID_TASK, success ? "Task completed" : "Task failed",
                message, success ? android.R.drawable.presence_online : android.R.drawable.stat_notify_error);
    }

    public static void storageWarning(Context context, long freeBytes) {
        if (context == null) return;
        AutomationSettings settings = AutomationSettingsStore.get(context).get();
        if (!settings.notifyStorageWarnings) return;
        notify(context, CHANNEL_ALERTS, ID_STORAGE, "Low storage",
                "Only " + com.yadaventerprise.phoneserver.data.stats.ServerStats.formatBytes(freeBytes)
                        + " is available on the data volume.",
                android.R.drawable.stat_sys_warning);
    }

    public static void resourceThreshold(Context context, String title, String detail) {
        if (context == null) return;
        long now = System.currentTimeMillis();
        if (now - lastResourceWarnAt < 5 * 60 * 1000L) return; // avoid noisy repeats
        lastResourceWarnAt = now;
        notify(context, CHANNEL_ALERTS, ID_RESOURCE, title, detail,
                android.R.drawable.stat_sys_warning);
    }

    public static void maintenanceStarted(Context context, String taskName) {
        if (context == null) return;
        String name = (taskName == null || taskName.trim().isEmpty()) ? "Maintenance task" : taskName.trim();
        notify(context, CHANNEL_ROUTINE, ID_MAINTENANCE, "Maintenance started",
                name + " is running.", android.R.drawable.ic_popup_sync);
    }

    public static void maintenanceFinished(Context context, int issueCount) {
        if (context == null) return;
        notify(context, CHANNEL_ROUTINE, ID_MAINTENANCE, "Maintenance finished",
                issueCount == 0 ? "No issues were found." : issueCount + " issue(s) were found.",
                android.R.drawable.ic_dialog_info);
    }

    public static void maintenanceFinished(Context context, String taskName, boolean success,
                                           String details, String error) {
        if (context == null) return;
        String name = (taskName == null || taskName.trim().isEmpty()) ? "Maintenance task" : taskName.trim();
        String title = success ? "Maintenance completed" : "Maintenance failed";
        String body;
        if (success) {
            body = name + " completed" + ((details == null || details.trim().isEmpty()) ? "." : ": " + details);
        } else {
            body = name + " failed" + ((error == null || error.trim().isEmpty()) ? "." : ": " + error);
        }
        notify(context, success ? CHANNEL_ROUTINE : CHANNEL_ALERTS, ID_MAINTENANCE, title, body,
                success ? android.R.drawable.ic_dialog_info : android.R.drawable.stat_notify_error);
    }

    public static void backupVerificationResult(Context context, boolean ok, int valid, int invalid) {
        if (context == null) return;
        String title = ok ? "Backup verification passed" : "Backup verification found issues";
        String body = ok
                ? valid + " backup(s) verified successfully."
                : invalid + " invalid backup(s) found (" + valid + " valid).";
        notify(context, ok ? CHANNEL_ROUTINE : CHANNEL_ALERTS, ID_MAINTENANCE, title, body,
                ok ? android.R.drawable.ic_dialog_info : android.R.drawable.stat_notify_error);
    }

    /**
     * Surfaces an already-classified security event as a notification. The
     * caller supplies the alert decision ({@link SecurityEvent#alerted}) so a
     * single policy (severity, per-type toggles and hourly cap) governs both
     * webhooks and device notifications. Nothing here weakens server checks:
     * this is a local, user-configurable heads-up.
     */
    public static void securityEvent(Context context, SecurityEvent event, SecuritySettings settings) {
        Context app = context == null ? null : context.getApplicationContext();
        if (app == null || event == null || !event.alerted) return;
        SecuritySettings config = settings == null ? SecuritySettingsStore.get(app).get() : settings;
        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return;
        if (SecurityEvent.TYPE_AUTH_FAILURE.equals(event.type) && !config.authFailureAlerts) return;
        if (SecurityEvent.TYPE_SUSPICIOUS_PATH.equals(event.type)
                && !config.suspiciousActivityAlerts) return;
        if (!event.severity.isEmpty() && rank(event.severity) < rank(config.alertMinimumSeverity)) return;

        String title = "Security alert: " + label(event.type);
        StringBuilder body = new StringBuilder(event.detail.isEmpty() ? label(event.type) : event.detail);
        if (event.ip != null && !event.ip.isEmpty()) body.append(" · from ").append(event.ip);
        if (event.autoBlocked) body.append(" · IP auto-blocked");
        notifySecurity(app, title, body.toString());
    }

    private static int rank(String severity) {
        if (SecurityEvent.SEVERITY_HIGH.equalsIgnoreCase(severity)) return 3;
        if (SecurityEvent.SEVERITY_MEDIUM.equalsIgnoreCase(severity)) return 2;
        if (SecurityEvent.SEVERITY_LOW.equalsIgnoreCase(severity)) return 1;
        return 0;
    }

    private static String label(String type) {
        if (type == null) return "event";
        switch (type) {
            case SecurityEvent.TYPE_AUTH_FAILURE: return "authentication failure";
            case SecurityEvent.TYPE_SUSPICIOUS_PATH: return "suspicious request";
            case SecurityEvent.TYPE_RATE_LIMIT: return "rate limit";
            case SecurityEvent.TYPE_BLOCKED_REQUEST: return "blocked request";
            case SecurityEvent.TYPE_MFA_FAILURE: return "second-factor failure";
            case SecurityEvent.TYPE_DEVICE_REVOKED: return "device revoked";
            default: return type.replace('_', ' ');
        }
    }

    private static void notifySecurity(Context app, String title, String message) {
        createChannels(app);
        Intent open = new Intent(app, AdvancedSecurityCenterActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent contentIntent = PendingIntent.getActivity(app, ID_SECURITY, open, flags);
        Notification notification = new NotificationCompat.Builder(app, CHANNEL_ALERTS)
                .setContentTitle(title)
                .setContentText(message)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .build();
        post(app, ID_SECURITY, notification);
    }

    private static void notifyRaw(Context app, int id, String channel, String title,
                                  String message, int smallIcon) {
        if (!canPostNotifications(app)) return;
        createChannels(app);
        Notification notification = new NotificationCompat.Builder(app, channel)
                .setContentTitle(title)
                .setContentText(message)
                .setSmallIcon(smallIcon)
                .setAutoCancel(true)
                .build();
        post(app, id, notification);
    }

    private static void notify(Context context, String channel, int id, String title,
                               String message, int smallIcon) {
        Context app = context.getApplicationContext();
        if (!canPostNotifications(app)) return;
        createChannels(app);
        Intent open = new Intent(app, SystemManagementActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent contentIntent = PendingIntent.getActivity(app, id, open, flags);
        Notification notification = new NotificationCompat.Builder(app, channel)
                .setContentTitle(title)
                .setContentText(message)
                .setSmallIcon(smallIcon)
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .build();
        post(app, id, notification);
    }

    private static void createChannels(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        NotificationChannel alerts = new NotificationChannel(CHANNEL_ALERTS, "System alerts",
                NotificationManager.IMPORTANCE_HIGH);
        alerts.setDescription("Server failures, recovery and storage warnings");
        manager.createNotificationChannel(alerts);
        NotificationChannel routine = new NotificationChannel(CHANNEL_ROUTINE, "Automation results",
                NotificationManager.IMPORTANCE_LOW);
        routine.setDescription("Scheduled task and maintenance results");
        manager.createNotificationChannel(routine);
    }
}
