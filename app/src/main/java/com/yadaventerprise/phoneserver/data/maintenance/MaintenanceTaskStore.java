package com.yadaventerprise.phoneserver.data.maintenance;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/** Encrypted app-private JSON store for maintenance task configuration. */
public final class MaintenanceTaskStore {
    private static volatile MaintenanceTaskStore instance;
    private final File file;
    private final Object lock = new Object();
    private List<MaintenanceTask> cached;

    private MaintenanceTaskStore(File file) { this.file = file; }

    public static MaintenanceTaskStore get(Context context) {
        if (instance == null) {
            synchronized (MaintenanceTaskStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new MaintenanceTaskStore(new File(dir, "maintenance-tasks.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() { instance = null; }

    public List<MaintenanceTask> all() {
        synchronized (lock) {
            ensureLoaded();
            List<MaintenanceTask> out = new ArrayList<MaintenanceTask>();
            for (MaintenanceTask t : cached) out.add(MaintenanceTask.copy(t));
            return out;
        }
    }

    public MaintenanceTask get(String id) {
        synchronized (lock) {
            ensureLoaded();
            for (MaintenanceTask t : cached) if (t.id.equals(id)) return MaintenanceTask.copy(t);
            return null;
        }
    }

    public void save(MaintenanceTask task) {
        if (task == null || task.id == null) return;
        synchronized (lock) {
            ensureLoaded();
            boolean found = false;
            for (int i = 0; i < cached.size(); i++) {
                if (cached.get(i).id.equals(task.id)) {
                    cached.set(i, MaintenanceTask.copy(task));
                    found = true;
                    break;
                }
            }
            if (!found) cached.add(MaintenanceTask.copy(task));
            persist();
        }
    }

    public void markRunning(String id, long startedAt) {
        synchronized (lock) {
            ensureLoaded();
            for (MaintenanceTask t : cached) {
                if (t.id.equals(id)) {
                    t.lastStatus = "running";
                    t.lastError = "";
                    t.lastRunAt = startedAt;
                    persist();
                    return;
                }
            }
        }
    }

    /** Returns true if status update was applied (guards duplicate/stale completion). */
    public boolean markResult(String id, long startedAt, boolean success, long durationMs,
                              String details, String error, long nextRunAt) {
        synchronized (lock) {
            ensureLoaded();
            for (MaintenanceTask t : cached) {
                if (!t.id.equals(id)) continue;
                if (t.lastRunAt != startedAt || !"running".equals(t.lastStatus)) return false;
                t.lastStatus = success ? "success" : "failed";
                t.lastDurationMs = Math.max(0, durationMs);
                t.lastDetails = details == null ? "" : details;
                t.lastError = success ? "" : (error == null ? "" : error);
                t.nextRunAt = nextRunAt;
                if (!success && (t.lastError == null || t.lastError.isEmpty())) {
                    t.lastError = "Task failed";
                }
                persist();
                return true;
            }
            return false;
        }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        cached = new ArrayList<MaintenanceTask>();
        try {
            JSONArray array = JsonStorage.readJsonArray(file);
            for (int i = 0; i < array.length(); i++) {
                JSONObject json = array.optJSONObject(i);
                if (json != null) cached.add(MaintenanceTask.fromJson(json));
            }
        } catch (Exception e) {
            Log.w("MaintenanceTaskStore", "could not read maintenance tasks", e);
        }
        if (cached.isEmpty()) {
            cached = defaults();
            persist();
        } else {
            // Ensure any newly added task types exist after upgrade.
            boolean changed = ensureDefaultsPresent(cached);
            if (changed) persist();
        }
    }

    private boolean ensureDefaultsPresent(List<MaintenanceTask> list) {
        List<String> types = Arrays.asList(
                MaintenanceTask.TYPE_CLEAR_TEMP,
                MaintenanceTask.TYPE_REMOVE_EXPIRED_SHARES,
                MaintenanceTask.TYPE_CLEAN_OLD_LOGS,
                MaintenanceTask.TYPE_VERIFY_BACKUPS,
                MaintenanceTask.TYPE_CHECK_STORAGE,
                MaintenanceTask.TYPE_HEALTH_CHECK,
                MaintenanceTask.TYPE_CHECK_JSON
        );
        boolean changed = false;
        for (String type : types) {
            boolean found = false;
            for (MaintenanceTask t : list) { if (type.equals(t.type)) { found = true; break; } }
            if (!found) { list.add(makeDefault(type)); changed = true; }
        }
        return changed;
    }

    private List<MaintenanceTask> defaults() {
        List<MaintenanceTask> list = new ArrayList<MaintenanceTask>();
        list.add(makeDefault(MaintenanceTask.TYPE_CLEAR_TEMP));
        list.add(makeDefault(MaintenanceTask.TYPE_REMOVE_EXPIRED_SHARES));
        list.add(makeDefault(MaintenanceTask.TYPE_CLEAN_OLD_LOGS));
        list.add(makeDefault(MaintenanceTask.TYPE_VERIFY_BACKUPS));
        list.add(makeDefault(MaintenanceTask.TYPE_CHECK_STORAGE));
        list.add(makeDefault(MaintenanceTask.TYPE_HEALTH_CHECK));
        list.add(makeDefault(MaintenanceTask.TYPE_CHECK_JSON));
        return list;
    }

    private MaintenanceTask makeDefault(String type) {
        MaintenanceTask t = new MaintenanceTask();
        t.id = UUID.randomUUID().toString();
        t.type = type;
        t.name = MaintenanceTask.defaultName(type);
        t.enabled = false;
        t.scheduleType = MaintenanceTask.SCHEDULE_DAILY;
        t.hour = 2;
        t.minute = 30;
        if (MaintenanceTask.TYPE_CLEAR_TEMP.equals(type)) { t.enabled = false; t.scheduleType = MaintenanceTask.SCHEDULE_WEEKLY; t.dayOfWeek = 2; t.hour = 3; t.minute = 0; }
        if (MaintenanceTask.TYPE_REMOVE_EXPIRED_SHARES.equals(type)) { t.scheduleType = MaintenanceTask.SCHEDULE_DAILY; t.hour = 2; t.minute = 15; }
        if (MaintenanceTask.TYPE_CLEAN_OLD_LOGS.equals(type)) { t.scheduleType = MaintenanceTask.SCHEDULE_WEEKLY; t.dayOfWeek = 1; t.hour = 3; t.minute = 15; }
        if (MaintenanceTask.TYPE_VERIFY_BACKUPS.equals(type)) { t.scheduleType = MaintenanceTask.SCHEDULE_WEEKLY; t.dayOfWeek = 1; t.hour = 4; t.minute = 0; }
        if (MaintenanceTask.TYPE_CHECK_STORAGE.equals(type)) { t.scheduleType = MaintenanceTask.SCHEDULE_DAILY; t.hour = 1; t.minute = 0; }
        if (MaintenanceTask.TYPE_HEALTH_CHECK.equals(type)) { t.scheduleType = MaintenanceTask.SCHEDULE_DAILY; t.hour = 1; t.minute = 30; }
        if (MaintenanceTask.TYPE_CHECK_JSON.equals(type)) { t.scheduleType = MaintenanceTask.SCHEDULE_WEEKLY; t.dayOfWeek = 1; t.hour = 4; t.minute = 30; }
        return t;
    }

    private void persist() {
        try {
            JSONArray array = new JSONArray();
            for (MaintenanceTask t : cached) array.put(t.toJson());
            JsonStorage.writeJsonArrayAtomic(file, array, true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e("MaintenanceTaskStore", "could not save maintenance tasks", e);
        }
    }
}
