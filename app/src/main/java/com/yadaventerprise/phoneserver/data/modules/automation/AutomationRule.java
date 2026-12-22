package com.yadaventerprise.phoneserver.data.modules.automation;

import com.yadaventerprise.phoneserver.data.modules.notifications.NotificationHubConfig;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import org.json.JSONObject;

/** One trigger → action rule. Actions are always delegated to existing engines. */
public final class AutomationRule {

    public String id = "";
    public String name = "";
    public boolean enabled = true;
    public String triggerEvent = "";
    public String action = AutomationPolicy.ACTION_NOTIFY;
    public String targetId = "";
    public String severity = NotificationHubConfig.SEVERITY_INFO;
    public int cooldownSeconds;
    public long createdAt;
    public long updatedAt;
    public long lastRunAt;
    public int runCount;
    public String lastStatus = "";
    public String lastError = "";

    public static AutomationRule create(String id, long now, String name, String triggerEvent,
                                        String action, String targetId, String severity, int cooldownSeconds) {
        AutomationRule rule = new AutomationRule();
        rule.id = SystemLogSanitizer.sanitize(id == null ? "" : id.trim());
        rule.name = AutomationPolicy.sanitizeName(name, 80);
        rule.triggerEvent = triggerEvent == null ? "" : triggerEvent.trim();
        rule.action = AutomationPolicy.normalizeAction(action);
        rule.targetId = targetId == null ? "" : targetId.trim();
        rule.severity = AutomationPolicy.normalizeSeverity(severity);
        rule.cooldownSeconds = AutomationPolicy.clampCooldown(cooldownSeconds);
        rule.createdAt = now;
        rule.updatedAt = now;
        return rule;
    }

    public boolean allowsRun(long now) {
        return enabled && (lastRunAt <= 0
                || now - lastRunAt >= cooldownSeconds * 1000L);
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("id", id);
            json.put("name", name);
            json.put("enabled", enabled);
            json.put("triggerEvent", triggerEvent);
            json.put("action", action);
            json.put("targetId", targetId);
            json.put("severity", severity);
            json.put("cooldownSeconds", cooldownSeconds);
            json.put("createdAt", createdAt);
            json.put("updatedAt", updatedAt);
            json.put("lastRunAt", lastRunAt);
            json.put("runCount", runCount);
            json.put("lastStatus", lastStatus);
            json.put("lastError", lastError);
        } catch (Exception ignored) {
        }
        return json;
    }

    public static AutomationRule fromJson(JSONObject json) {
        if (json == null) return null;
        AutomationRule rule = new AutomationRule();
        rule.id = AutomationPolicy.sanitizeName(json.optString("id"), 80);
        rule.name = AutomationPolicy.sanitizeName(json.optString("name"), 80);
        rule.enabled = json.optBoolean("enabled", true);
        rule.triggerEvent = json.optString("triggerEvent", "");
        rule.action = AutomationPolicy.normalizeAction(json.optString("action"));
        rule.targetId = AutomationPolicy.sanitizeName(json.optString("targetId"), 80);
        rule.severity = AutomationPolicy.normalizeSeverity(json.optString("severity"));
        rule.cooldownSeconds = AutomationPolicy.clampCooldown(json.optInt("cooldownSeconds"));
        rule.createdAt = json.optLong("createdAt");
        rule.updatedAt = json.optLong("updatedAt");
        rule.lastRunAt = json.optLong("lastRunAt");
        rule.runCount = Math.max(0, json.optInt("runCount"));
        rule.lastStatus = AutomationPolicy.sanitizeName(json.optString("lastStatus"), 40);
        rule.lastError = AutomationPolicy.sanitizeName(json.optString("lastError"), 200);
        return rule.id.isEmpty() ? null : rule;
    }

    public static AutomationRule copy(AutomationRule other) {
        return fromJson(other == null ? null : other.toJson());
    }
}
