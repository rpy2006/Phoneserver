package com.yadaventerprise.phoneserver.data.network;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.io.File;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Bounded on-device history of connection-monitor snapshots. Per-connection
 * details stay in the process-local {@code ConnectionMonitor}; this store keeps
 * only aggregate samples so history never grows with request volume.
 */
public final class ConnectionHistoryStore {

    public static final int MAX_ENTRIES = 120;

    private static volatile ConnectionHistoryStore instance;
    private final File file;
    private final Object lock = new Object();

    private ConnectionHistoryStore(File file) {
        this.file = file;
    }

    public static ConnectionHistoryStore get(Context context) {
        if (instance == null) {
            synchronized (ConnectionHistoryStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "network");
                    StorageLayout.ensure(dir);
                    instance = new ConnectionHistoryStore(new File(dir, "connection-history.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    /** Appends one aggregate snapshot, trimming to {@link #MAX_ENTRIES}. */
    public void appendSnapshot(JSONObject snapshot) {
        if (snapshot == null) return;
        synchronized (lock) {
            try {
                JSONArray entries = readLocked();
                entries.put(snapshot);
                while (entries.length() > MAX_ENTRIES) entries.remove(0);
                JsonStorage.writeJsonArrayAtomic(file, entries, true);
                SecurityPaths.restrict(file);
            } catch (Exception e) {
                Log.w("ConnectionHistoryStore", "could not append connection snapshot", e);
            }
        }
    }

    /** Returns the most recent snapshots first. */
    public JSONArray list(int limit) {
        int count = limit <= 0 ? MAX_ENTRIES : Math.min(limit, MAX_ENTRIES);
        synchronized (lock) {
            JSONArray entries = readLocked();
            JSONArray result = new JSONArray();
            int start = Math.max(0, entries.length() - count);
            for (int i = entries.length() - 1; i >= start; i--) {
                result.put(entries.opt(i));
            }
            return result;
        }
    }

    public void clear() {
        synchronized (lock) {
            try {
                JsonStorage.writeJsonArrayAtomic(file, new JSONArray(), true);
                SecurityPaths.restrict(file);
            } catch (Exception e) {
                Log.w("ConnectionHistoryStore", "could not clear connection history", e);
            }
        }
    }

    private JSONArray readLocked() {
        try {
            return JsonStorage.readJsonArray(file);
        } catch (Exception e) {
            return new JSONArray();
        }
    }
}
