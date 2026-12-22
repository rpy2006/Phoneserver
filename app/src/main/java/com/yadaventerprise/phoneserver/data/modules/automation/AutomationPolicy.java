package com.yadaventerprise.phoneserver.data.modules.automation;

import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHub;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubConfig;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTask;
import com.yadaventerprise.phoneserver.data.webhooks.WebhookDispatcher;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Validation and trigger/action matrix for event-driven automation rules. */
public final class AutomationPolicy {

    public static final String ACTION_TASK = "task";
    public static final String ACTION_WEBHOOK = "webhook";
    public static final String ACTION_NOTIFY = "notify";

    public static final Set<String> ACTIONS = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(ACTION_TASK, ACTION_WEBHOOK, ACTION_NOTIFY)));

    /** Only existing, sanitised system and notification-hub events may trigger a rule. */
    public static final Set<String> TRIGGERS;
    public static final String[] TRIGGER_LIST;

    static {
        LinkedHashSet<String> events = new LinkedHashSet<>();
        events.addAll(Arrays.asList(WebhookDispatcher.ALL_EVENTS));
        events.add(NotificationHub.EVENT_TEST);
        events.add(NotificationHub.EVENT_PHOTO_BACKUP);
        events.add(NotificationHub.EVENT_DOWNLOAD);
        events.add(NotificationHub.EVENT_STATUS_INCIDENT);
        events.add(NotificationHub.EVENT_AUTOMATION);
        TRIGGERS = Collections.unmodifiableSet(events);
        TRIGGER_LIST = TRIGGERS.toArray(new String[0]);
    }

    private AutomationPolicy() {
    }

    public static boolean isValidTrigger(String event) {
        return event != null && TRIGGERS.contains(event);
    }

    public static boolean isValidAction(String action) {
        return action != null && ACTIONS.contains(action);
    }

    /** Target ids reference existing scheduled tasks, webhooks, or are unused for notifications. */
    public static boolean isValidTarget(String action, String targetId) {
        if (ACTION_NOTIFY.equals(action)) {
            return targetId == null || targetId.isEmpty();
        }
        return targetId != null && targetId.matches("[A-Za-z0-9_-]{1,80}");
    }

    public static String normalizeAction(String action) {
        return isValidAction(action) ? action : "";
    }

    public static String normalizeSeverity(String severity) {
        return NotificationHubConfig.normalizeSeverity(severity);
    }

    public static int clampCooldown(int seconds) {
        return Math.max(0, Math.min(86_400, seconds));
    }

    public static String sanitizeName(String name, int max) {
        String text = SystemLogSanitizer.sanitize(name == null ? "" : name.trim());
        return text.length() > max ? text.substring(0, max) : text;
    }

    /**
     * True when a rule listens to the emitted event. For notification-hub
     * events, rules may target either "notification.hub" or the specific hub
     * event carried in the payload's "event" field.
     */
    public static boolean matches(AutomationRule rule, String event, JSONObject data) {
        if (rule == null || !rule.enabled || event == null) return false;
        if (rule.triggerEvent.equals(event)) return true;
        if (WebhookDispatcher.EVENT_NOTIFICATION_HUB.equals(event) && data != null) {
            return rule.triggerEvent.equals(data.optString("event", ""));
        }
        return false;
    }

    /** Builds the cross-module trigger × action run matrix for API and UI. */
    public static JSONObject buildMatrix(List<AutomationRule> rules, List<ScheduledTask> tasks) {
        JSONObject matrix = new JSONObject();
        try {
            JSONArray triggers = new JSONArray();
            for (String event : TRIGGER_LIST) {
                int total = 0;
                int enabled = 0;
                if (rules != null) {
                    for (AutomationRule rule : rules) {
                        if (rule.triggerEvent.equals(event)) {
                            total++;
                            if (rule.enabled) enabled++;
                        }
                    }
                }
                JSONObject item = new JSONObject();
                item.put("event", event);
                item.put("rules", total);
                item.put("enabled", enabled);
                triggers.put(item);
            }
            matrix.put("triggers", triggers);

            JSONArray actions = new JSONArray();
            for (String action : ACTIONS) {
                int total = 0;
                if (rules != null) {
                    for (AutomationRule rule : rules) {
                        if (rule.action.equals(action)) total++;
                    }
                }
                JSONObject item = new JSONObject();
                item.put("action", action);
                item.put("rules", total);
                actions.put(item);
            }
            matrix.put("actions", actions);

            JSONArray rows = new JSONArray();
            for (String event : TRIGGER_LIST) {
                JSONObject row = new JSONObject();
                row.put("event", event);
                int rowTotal = 0;
                for (String action : ACTIONS) {
                    int count = 0;
                    if (rules != null) {
                        for (AutomationRule rule : rules) {
                            if (rule.triggerEvent.equals(event) && rule.action.equals(action)) count++;
                        }
                    }
                    row.put(action, count);
                    rowTotal += count;
                }
                if (rowTotal > 0) rows.put(row);
            }
            matrix.put("rows", rows);

            JSONArray scheduled = new JSONArray();
            if (tasks != null) {
                for (ScheduledTask task : tasks) {
                    JSONObject item = new JSONObject();
                    item.put("id", sanitizeName(task.id, 80));
                    item.put("name", sanitizeName(task.name, 80));
                    item.put("action", task.action);
                    item.put("enabled", task.enabled);
                    item.put("lastStatus", sanitizeName(task.lastStatus, 40));
                    scheduled.put(item);
                }
            }
            matrix.put("scheduledTasks", scheduled);
        } catch (Exception ignored) {
        }
        return matrix;
    }
}
