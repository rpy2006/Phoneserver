package com.yadaventerprise.phoneserver.data.modules.automation;

import org.json.JSONObject;

/** Global policy for the Automation Hub rule engine. */
public final class AutomationConfig {

    public static final int MIN_HISTORY = 20;
    public static final int MAX_HISTORY = 200;
    public static final int DEFAULT_MAX_HISTORY = 100;
    public static final int MAX_RULES = 50;

    public boolean enabled = true;
    public int maxHistory = DEFAULT_MAX_HISTORY;

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("enabled", enabled);
            json.put("maxHistory", maxHistory);
            json.put("maxRules", MAX_RULES);
        } catch (Exception ignored) {
        }
        return json;
    }

    public static AutomationConfig fromJson(JSONObject json) {
        AutomationConfig config = new AutomationConfig();
        if (json == null) return config;
        config.enabled = json.optBoolean("enabled", true);
        config.maxHistory = Math.max(MIN_HISTORY,
                Math.min(MAX_HISTORY, json.optInt("maxHistory", DEFAULT_MAX_HISTORY)));
        return config;
    }

    public static AutomationConfig copy(AutomationConfig other) {
        return fromJson(other == null ? null : other.toJson());
    }
}
