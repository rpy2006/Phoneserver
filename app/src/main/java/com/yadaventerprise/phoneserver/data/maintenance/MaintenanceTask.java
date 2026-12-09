package com.yadaventerprise.phoneserver.data.maintenance;

import org.json.JSONObject;

/** A configurable scheduled maintenance task. */
public class MaintenanceTask {
    public static final String TYPE_CLEAR_TEMP = "clear_temp";
    public static final String TYPE_REMOVE_EXPIRED_SHARES = "remove_expired_shares";
    public static final String TYPE_CLEAN_OLD_LOGS = "clean_old_logs";
    public static final String TYPE_VERIFY_BACKUPS = "verify_backups";
    public static final String TYPE_CHECK_STORAGE = "check_storage";
    public static final String TYPE_HEALTH_CHECK = "health_check";
    public static final String TYPE_CHECK_JSON = "check_json";

    public static final String SCHEDULE_MANUAL = "manual";
    public static final String SCHEDULE_DAILY = "daily";
    public static final String SCHEDULE_WEEKLY = "weekly";
    public static final String SCHEDULE_MONTHLY = "monthly";
    public static final String SCHEDULE_CUSTOM = "custom";

    public String id = "";
    public String type = TYPE_CLEAR_TEMP;
    public String name = "";
    public boolean enabled = false;
    public String scheduleType = SCHEDULE_DAILY;
    public int hour = 2;
    public int minute = 0;
    public int dayOfWeek = 1; // Calendar.MONDAY..SUNDAY
    public int dayOfMonth = 1; // 1-28
    public long customAtMillis = 0;
    public long nextRunAt = 0;
    public long lastRunAt = 0;
    public long lastDurationMs = 0;
    public String lastStatus = ""; // success/failed/running
    public String lastError = "";
    public String lastDetails = "";

    public static String defaultName(String type) {
        if (TYPE_CLEAR_TEMP.equals(type)) return "Clear temp and cache files";
        if (TYPE_REMOVE_EXPIRED_SHARES.equals(type)) return "Remove expired sharing links";
        if (TYPE_CLEAN_OLD_LOGS.equals(type)) return "Clean old logs";
        if (TYPE_VERIFY_BACKUPS.equals(type)) return "Verify backup integrity";
        if (TYPE_CHECK_STORAGE.equals(type)) return "Check storage usage";
        if (TYPE_HEALTH_CHECK.equals(type)) return "Run server health checks";
        if (TYPE_CHECK_JSON.equals(type)) return "Detect corrupted or inconsistent JSON data";
        return "Maintenance task";
    }

    public boolean isManual() { return SCHEDULE_MANUAL.equals(scheduleType); }

    public JSONObject toJson() throws Exception {
        JSONObject json = new JSONObject();
        json.put("id", id);
        json.put("type", type);
        json.put("name", name);
        json.put("enabled", enabled);
        json.put("scheduleType", scheduleType);
        json.put("hour", hour);
        json.put("minute", minute);
        json.put("dayOfWeek", dayOfWeek);
        json.put("dayOfMonth", dayOfMonth);
        json.put("customAtMillis", customAtMillis);
        json.put("nextRunAt", nextRunAt);
        json.put("lastRunAt", lastRunAt);
        json.put("lastDurationMs", lastDurationMs);
        json.put("lastStatus", lastStatus == null ? "" : lastStatus);
        json.put("lastError", lastError == null ? "" : lastError);
        json.put("lastDetails", lastDetails == null ? "" : lastDetails);
        return json;
    }

    public static MaintenanceTask fromJson(JSONObject json) {
        MaintenanceTask t = new MaintenanceTask();
        if (json == null) return t;
        t.id = json.optString("id", "");
        t.type = json.optString("type", TYPE_CLEAR_TEMP);
        t.name = json.optString("name", defaultName(t.type));
        t.enabled = json.optBoolean("enabled", false);
        t.scheduleType = json.optString("scheduleType", SCHEDULE_DAILY);
        t.hour = Math.max(0, Math.min(23, json.optInt("hour", 2)));
        t.minute = Math.max(0, Math.min(59, json.optInt("minute", 0)));
        t.dayOfWeek = Math.max(1, Math.min(7, json.optInt("dayOfWeek", 1)));
        t.dayOfMonth = Math.max(1, Math.min(28, json.optInt("dayOfMonth", 1)));
        t.customAtMillis = json.optLong("customAtMillis", 0);
        t.nextRunAt = json.optLong("nextRunAt", 0);
        t.lastRunAt = json.optLong("lastRunAt", 0);
        t.lastDurationMs = json.optLong("lastDurationMs", 0);
        t.lastStatus = json.optString("lastStatus", "");
        t.lastError = json.optString("lastError", "");
        t.lastDetails = json.optString("lastDetails", "");
        if (t.name == null || t.name.trim().isEmpty()) t.name = defaultName(t.type);
        return t;
    }

    public static MaintenanceTask copy(MaintenanceTask s) {
        if (s == null) return new MaintenanceTask();
        try { return fromJson(s.toJson()); } catch (Exception e) { return new MaintenanceTask(); }
    }
}
