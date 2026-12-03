package com.yadaventerprise.phoneserver.data.watchdog;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;

/** Bounded newest-first watchdog event history. */
public final class WatchdogHistoryStore {

    private static final int MAX_ENTRIES = 200;
    private static volatile WatchdogHistoryStore instance;
    private final File file;
    private final Object lock = new Object();
    private List<WatchdogHistoryEntry> cached;

    private WatchdogHistoryStore(File file) {
        this.file = file;
    }

    public static WatchdogHistoryStore get(Context context) {
        if (instance == null) {
            synchronized (WatchdogHistoryStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new WatchdogHistoryStore(new File(dir, "watchdog-history.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public void append(WatchdogHistoryEntry entry) {
        if (entry == null) return;
        synchronized (lock) {
            ensureLoaded();
            cached.add(0, entry);
            while (cached.size() > MAX_ENTRIES) cached.remove(cached.size() - 1);
            persist();
        }
    }

    public List<WatchdogHistoryEntry> list() {
        synchronized (lock) {
            ensureLoaded();
            return new ArrayList<>(cached);
        }
    }

    public List<WatchdogHistoryEntry> list(int limit) {
        List<WatchdogHistoryEntry> all = list();
        if (limit <= 0 || all.size() <= limit) return all;
        return new ArrayList<>(all.subList(0, limit));
    }

    public void clear() {
        synchronized (lock) {
            ensureLoaded();
            cached.clear();
            persist();
        }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        cached = new ArrayList<>();
        try {
            JSONArray array = JsonStorage.readJsonArray(file);
            for (int i = 0; i < array.length(); i++) {
                org.json.JSONObject json = array.optJSONObject(i);
                if (json != null) cached.add(WatchdogHistoryEntry.fromJson(json));
            }
        } catch (Exception e) {
            Log.w("WatchdogHistoryStore", "could not read watchdog history", e);
        }
    }

    private void persist() {
        try {
            JSONArray array = new JSONArray();
            for (WatchdogHistoryEntry entry : cached) array.put(entry.toJson());
            JsonStorage.writeJsonArrayAtomic(file, array, true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e("WatchdogHistoryStore", "could not save watchdog history", e);
        }
    }
}
