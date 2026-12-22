package com.yadaventerprise.phoneserver.data.modules.automation;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHub;
import com.yadaventerprise.phoneserver.data.system.SystemEvent;
import com.yadaventerprise.phoneserver.data.system.SystemEventStore;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTask;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTaskRunner;
import com.yadaventerprise.phoneserver.data.tasks.ScheduledTaskStore;
import com.yadaventerprise.phoneserver.data.webhooks.WebhookConfig;
import com.yadaventerprise.phoneserver.data.webhooks.WebhookDispatcher;
import com.yadaventerprise.phoneserver.data.webhooks.WebhookHistoryEntry;
import com.yadaventerprise.phoneserver.data.webhooks.WebhookStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/**
 * Event-driven cross-module automation. Rules never implement their own
 * execution engine: they delegate to ScheduledTaskRunner, WebhookDispatcher or
 * NotificationHub. All chains are depth-bounded and per-rule deduplicated so a
 * rule can never recursively trigger itself indefinitely.
 */
public final class AutomationEngine {

    private static final int MAX_DEPTH = 2;
    private static final Set<String> EXECUTING =
            Collections.synchronizedSet(new HashSet<String>());
    private static final ThreadLocal<Integer> DEPTH = new ThreadLocal<Integer>() {
        @Override
        protected Integer initialValue() {
            return 0;
        }
    };
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "PhoneServer-Automation");
        thread.setDaemon(true);
        return thread;
    });

    private AutomationEngine() {
    }

    /**
     * Called synchronously from {@link WebhookDispatcher#emit} for every system
     * event. Matching rule executions are queued on a bounded single worker so
     * HTTP handlers are never blocked by webhook or task latency.
     */
    public static void onEvent(Context context, String event, JSONObject data) {
        onEvent(context, event, data, -1);
    }

    private static void onEvent(Context context, String event, JSONObject data, int explicitDepth) {
        if (context == null || event == null || event.isEmpty()) return;
        int depth = explicitDepth >= 0 ? explicitDepth : DEPTH.get();
        if (depth >= MAX_DEPTH) return;
        Context app = context.getApplicationContext();
        AutomationStore store = AutomationStore.get(app);
        if (!store.getConfig().enabled) return;

        List<AutomationRule> matched = new ArrayList<>();
        for (AutomationRule rule : store.rules()) {
            if (!AutomationPolicy.matches(rule, event, data)) continue;
            if (!rule.allowsRun(System.currentTimeMillis())) continue;
            if (!EXECUTING.add(rule.id)) continue;
            matched.add(rule);
        }
        if (matched.isEmpty()) return;
        JSONObject snapshot = data == null ? new JSONObject() : copyJson(data);
        final int nextDepth = depth + 1;
        try {
            EXECUTOR.execute(() -> {
                int previous = DEPTH.get();
                DEPTH.set(nextDepth);
                try {
                    for (AutomationRule rule : matched) {
                        run(app, rule, event, snapshot, nextDepth);
                    }
                } finally {
                    DEPTH.set(previous);
                    for (AutomationRule rule : matched) EXECUTING.remove(rule.id);
                }
            });
        } catch (RuntimeException e) {
            for (AutomationRule rule : matched) EXECUTING.remove(rule.id);
        }
    }

    /** Executes one rule immediately, ignoring cooldown (for manual test runs). */
    public static AutomationRunEntry runRuleNow(Context context, String ruleId) {
        if (context == null || ruleId == null) return null;
        Context app = context.getApplicationContext();
        AutomationStore store = AutomationStore.get(app);
        AutomationRule rule = store.getRule(ruleId);
        if (rule == null) return null;
        if (!EXECUTING.add(rule.id)) {
            return AutomationRunEntry.create(System.currentTimeMillis(), rule, "manual.run",
                    false, 0, "rule is already running");
        }
        int previous = DEPTH.get();
        DEPTH.set(Math.max(previous, 1));
        try {
            return run(app, rule, "manual.run", new JSONObject(), 1);
        } finally {
            DEPTH.set(previous);
            EXECUTING.remove(rule.id);
        }
    }

    private static AutomationRunEntry run(Context app, AutomationRule rule, String event,
                                          JSONObject data, int depth) {
        long started = System.currentTimeMillis();
        boolean success = false;
        String error = "";
        try {
            if (AutomationPolicy.ACTION_TASK.equals(rule.action)) {
                ScheduledTask task = ScheduledTaskStore.get(app).get(rule.targetId);
                if (task == null) throw new IllegalArgumentException("scheduled task not found");
                ScheduledTaskRunner.TaskResult result = ScheduledTaskRunner.runNow(app, task.id);
                success = result.success;
                error = result.error == null ? "" : result.error;
            } else if (AutomationPolicy.ACTION_WEBHOOK.equals(rule.action)) {
                WebhookConfig hook = WebhookStore.get(app).get(rule.targetId);
                if (hook == null) throw new IllegalArgumentException("webhook not found");
                WebhookHistoryEntry entry = WebhookDispatcher.deliverNow(app, hook,
                        "automation.triggered", data);
                success = entry != null && entry.success;
                error = entry == null ? "delivery failed" : entry.error;
            } else if (AutomationPolicy.ACTION_NOTIFY.equals(rule.action)) {
                com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubEntry entry =
                        NotificationHub.publish(app, NotificationHub.EVENT_AUTOMATION,
                                rule.name.isEmpty() ? "Automation rule fired" : rule.name,
                                "Triggered by " + event, rule.severity);
                success = entry != null;
                if (!success) error = "notification suppressed by hub policy";
            } else {
                throw new IllegalArgumentException("unsupported automation action");
            }
        } catch (Exception e) {
            error = SystemLogSanitizer.sanitize(
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
        long now = System.currentTimeMillis();
        AutomationRunEntry entry = AutomationRunEntry.create(now, rule, event, success, now - started, error);
        try {
            AutomationStore store = AutomationStore.get(app);
            AutomationConfig config = store.getConfig();
            AutomationRule latest = store.getRule(rule.id);
            if (latest != null) {
                latest.lastRunAt = now;
                latest.updatedAt = now;
                latest.runCount++;
                latest.lastStatus = success ? "success" : "failed";
                latest.lastError = entry.error;
                store.saveRule(latest);
            }
            store.append(entry, config.maxHistory);
        } catch (Exception ignored) {
            // Execution already happened; persistence is best-effort.
        }
        if (!success) {
            try {
                SystemEventStore.get(app).append(new SystemEvent(SystemEvent.LEVEL_WARN,
                        "automation-hub", "Rule '" + entry.ruleName + "' failed: " + entry.error));
            } catch (Exception ignored) {
            }
        }
        return entry;
    }

    private static JSONObject copyJson(JSONObject source) {
        try {
            return new JSONObject(source.toString());
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }
}
