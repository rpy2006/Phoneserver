package com.yadaventerprise.phoneserver.data.maintenance;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Bounded JSON history for maintenance task runs. */
public final class MaintenanceHistoryStore {
    private static final int MAX_ENTRIES = 200;
    private static volatile MaintenanceHistoryStore instance;
    private final File file;
    private final Object lock = new Object();
    private List<Entry> cached;

    public static class Entry {
        public long time;
        public String taskId = "";
        public String taskType = "";
        public String taskName = "";
        public boolean success;
        public long durationMs;
        public String details = "";
        public String error = "";

        public JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("time", time);
            o.put("taskId", taskId);
            o.put("taskType", taskType);
            o.put("taskName", taskName);
            o.put("success", success);
            o.put("durationMs", durationMs);
            o.put("details", details == null ? "" : details);
            o.put("error", error == null ? "" : error);
            return o;
        }
        public static Entry fromJson(JSONObject o) {
            Entry e = new Entry();
            if (o == null) return e;
            e.time = o.optLong("time", 0);
            e.taskId = o.optString("taskId", "");
            e.taskType = o.optString("taskType", "");
            e.taskName = o.optString("taskName", "");
            e.success = o.optBoolean("success", false);
            e.durationMs = o.optLong("durationMs", 0);
            e.details = o.optString("details", "");
            e.error = o.optString("error", "");
            return e;
        }
    }

    private MaintenanceHistoryStore(File file) { this.file = file; }

    public static MaintenanceHistoryStore get(Context context) {
        if (instance == null) {
            synchronized (MaintenanceHistoryStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new MaintenanceHistoryStore(new File(dir, "maintenance-history.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() { instance = null; }

    public void append(Entry entry) {
        if (entry == null) return;
        synchronized (lock) {
            ensureLoaded();
            cached.add(0, entry);
            while (cached.size() > MAX_ENTRIES) cached.remove(cached.size() - 1);
            persist();
        }
    }

    public List<Entry> list(String taskId, int limit) {
        synchronized (lock) {
            ensureLoaded();
            List<Entry> out = new ArrayList<Entry>();
            for (Entry e : cached) {
                if (taskId != null && !taskId.isEmpty() && !taskId.equals(e.taskId)) continue;
                out.add(e);
                if (limit > 0 && out.size() >= limit) break;
            }
            return out;
        }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        cached = new ArrayList<Entry>();
        try {
            JSONArray array = JsonStorage.readJsonArray(file);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o != null) cached.add(Entry.fromJson(o));
            }
        } catch (Exception e) {
            Log.w("MaintenanceHistoryStore", "could not read maintenance history", e);
        }
    }

    private void persist() {
        try {
            JSONArray array = new JSONArray();
            for (Entry e : cached) array.put(e.toJson());
            JsonStorage.writeJsonArrayAtomic(file, array, true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e("MaintenanceHistoryStore", "could not save maintenance history", e);
        }
    }
}
