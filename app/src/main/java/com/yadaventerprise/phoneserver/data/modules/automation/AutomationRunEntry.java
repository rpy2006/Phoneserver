package com.yadaventerprise.phoneserver.data.modules.automation;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import org.json.JSONObject;

/** Bounded, redacted execution record for one automation rule run. */
public final class AutomationRunEntry {

    public long time;
    public String ruleId = "";
    public String ruleName = "";
    public String triggerEvent = "";
    public String action = "";
    public boolean success;
    public long durationMs;
    public String error = "";

    public static AutomationRunEntry create(long time, AutomationRule rule, String triggerEvent,
                                            boolean success, long durationMs, String error) {
        AutomationRunEntry entry = new AutomationRunEntry();
        entry.time = time;
        entry.ruleId = AutomationPolicy.sanitizeName(rule.id, 80);
        entry.ruleName = AutomationPolicy.sanitizeName(rule.name, 80);
        entry.triggerEvent = AutomationPolicy.sanitizeName(triggerEvent, 80);
        entry.action = AutomationPolicy.sanitizeName(rule.action, 40);
        entry.success = success;
        entry.durationMs = Math.max(0, durationMs);
        entry.error = AutomationPolicy.sanitizeName(error, 200);
        return entry;
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("time", time);
            json.put("ruleId", ruleId);
            json.put("ruleName", ruleName);
            json.put("triggerEvent", triggerEvent);
            json.put("action", action);
            json.put("success", success);
            json.put("durationMs", durationMs);
            json.put("error", error);
        } catch (Exception ignored) {
        }
        return json;
    }

    public static AutomationRunEntry fromJson(JSONObject json) {
        if (json == null) return null;
        AutomationRunEntry entry = new AutomationRunEntry();
        entry.time = json.optLong("time");
        entry.ruleId = SystemLogSanitizer.sanitize(json.optString("ruleId"));
        entry.ruleName = SystemLogSanitizer.sanitize(json.optString("ruleName"));
        entry.triggerEvent = SystemLogSanitizer.sanitize(json.optString("triggerEvent"));
        entry.action = SystemLogSanitizer.sanitize(json.optString("action"));
        entry.success = json.optBoolean("success");
        entry.durationMs = Math.max(0, json.optLong("durationMs"));
        entry.error = SystemLogSanitizer.sanitize(json.optString("error"));
        return entry;
    }
}
