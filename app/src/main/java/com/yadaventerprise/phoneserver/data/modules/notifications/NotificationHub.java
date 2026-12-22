package com.yadaventerprise.phoneserver.data.modules.notifications;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.data.system.SystemEvent;
import com.yadaventerprise.phoneserver.data.system.SystemEventStore;
import com.yadaventerprise.phoneserver.data.webhooks.WebhookDispatcher;
import com.yadaventerprise.phoneserver.service.SystemNotifier;
import org.json.JSONObject;

/**
 * Single publish point for user-visible module notifications. Routes one
 * redacted message to device notifications, subscribed webhooks and the system
 * event log according to the persisted policy, and keeps a bounded history.
 */
public final class NotificationHub {

    public static final String EVENT_TEST = "hub.test";
    public static final String EVENT_PHOTO_BACKUP = "photo.backup";
    public static final String EVENT_DOWNLOAD = "download.status";
    public static final String EVENT_STATUS_INCIDENT = "status.incident";
    public static final String EVENT_AUTOMATION = "automation.rule";

    private NotificationHub() {
    }

    /**
     * Publishes a notification. Returns null when the hub is disabled or the
     * severity is below the configured floor. Callers must not pass secrets.
     */
    public static NotificationHubEntry publish(Context context, String event,
                                               String title, String message, String severity) {
        if (context == null) return null;
        Context app = context.getApplicationContext();
        NotificationHubStore store = NotificationHubStore.get(app);
        NotificationHubConfig config = store.getConfig();
        String level = NotificationHubConfig.normalizeSeverity(severity);
        if (!config.allows(level)) return null;

        NotificationHubEntry entry = NotificationHubEntry.create(
                StorageLayout.generateId(), System.currentTimeMillis(), event, title, message, level);
        if (entry.title.isEmpty() && entry.message.isEmpty()) return null;

        if (config.localEnabled) {
            SystemNotifier.hubNotification(app,
                    entry.title.isEmpty() ? "PhoneServer" : entry.title,
                    entry.message, entry.severity);
            entry.deliveredLocal = true;
        }
        if (config.webhookEnabled) {
            JSONObject data = new JSONObject();
            try {
                data.put("event", entry.event);
                data.put("title", entry.title);
                data.put("message", entry.message);
                data.put("severity", entry.severity);
                data.put("time", entry.time);
            } catch (Exception ignored) {
            }
            WebhookDispatcher.emit(app, WebhookDispatcher.EVENT_NOTIFICATION_HUB, data);
            entry.deliveredWebhook = true;
        }
        if (config.systemEventsEnabled) {
            SystemEvent systemEvent = new SystemEvent(levelToSystemLevel(entry.severity),
                    "notification-hub", entry.title + (entry.message.isEmpty() ? "" : ": " + entry.message));
            SystemEventStore.get(app).append(systemEvent);
            entry.loggedEvent = true;
        }
        try {
            store.append(entry, config.maxHistory);
        } catch (Exception ignored) {
            // History is best-effort; delivery above has already happened.
        }
        return entry;
    }

    private static String levelToSystemLevel(String severity) {
        if (NotificationHubConfig.SEVERITY_CRITICAL.equalsIgnoreCase(severity)) return SystemEvent.LEVEL_ERROR;
        if (NotificationHubConfig.SEVERITY_WARNING.equalsIgnoreCase(severity)) return SystemEvent.LEVEL_WARN;
        return SystemEvent.LEVEL_INFO;
    }
}
