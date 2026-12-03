package com.yadaventerprise.phoneserver.data.watchdog;

import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import org.json.JSONObject;

/** User-configurable behaviour for the server watchdog. */
public class WatchdogSettings {

    public static final int MIN_INTERVAL_MINUTES = 1;
    public static final int MAX_INTERVAL_MINUTES = 1440;
    public static final int MIN_RETRIES = 1;
    public static final int MAX_RETRIES = 4;

    public boolean monitoringEnabled = true;
    public boolean autoRecoveryEnabled = true;
    public int monitoringIntervalMinutes = 5;
    public int maxRetries = MAX_RETRIES;
    public boolean notifyFailures = true;

    public JSONObject toJson() throws Exception {
        JSONObject json = new JSONObject();
        json.put("monitoringEnabled", monitoringEnabled);
        json.put("autoRecoveryEnabled", autoRecoveryEnabled);
        json.put("monitoringIntervalMinutes", clampInterval(monitoringIntervalMinutes));
        json.put("maxRetries", clampRetries(maxRetries));
        json.put("notifyFailures", notifyFailures);
        return json;
    }

    public static WatchdogSettings fromJson(JSONObject json) {
        WatchdogSettings settings = new WatchdogSettings();
        if (json == null) return settings;
        settings.monitoringEnabled = json.optBoolean("monitoringEnabled", true);
        settings.autoRecoveryEnabled = json.optBoolean("autoRecoveryEnabled", true);
        settings.monitoringIntervalMinutes = clampInterval(
                json.optInt("monitoringIntervalMinutes", 5));
        settings.maxRetries = clampRetries(json.optInt("maxRetries", MAX_RETRIES));
        settings.notifyFailures = json.optBoolean("notifyFailures", true);
        return settings;
    }

    /** Seeds new installs from the long-standing automation settings. */
    public static WatchdogSettings fromAutomation(AutomationSettings automation) {
        WatchdogSettings settings = new WatchdogSettings();
        if (automation == null) return settings;
        settings.monitoringEnabled = automation.autoRestartEnabled;
        settings.autoRecoveryEnabled = automation.autoRestartEnabled;
        settings.monitoringIntervalMinutes = clampInterval(automation.watchdogIntervalMinutes);
        settings.notifyFailures = automation.notifyServerFailures || automation.notifyServerRecovery;
        return settings;
    }

    public static WatchdogSettings copy(WatchdogSettings source) {
        if (source == null) return new WatchdogSettings();
        try {
            return fromJson(source.toJson());
        } catch (Exception e) {
            return new WatchdogSettings();
        }
    }

    public static int clampInterval(int value) {
        if (value < MIN_INTERVAL_MINUTES) return MIN_INTERVAL_MINUTES;
        if (value > MAX_INTERVAL_MINUTES) return MAX_INTERVAL_MINUTES;
        return value;
    }

    public static int clampRetries(int value) {
        if (value < MIN_RETRIES) return MIN_RETRIES;
        if (value > MAX_RETRIES) return MAX_RETRIES;
        return value;
    }
}
