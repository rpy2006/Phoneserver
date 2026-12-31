package com.yadaventerprise.phoneserver.data.monitor;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public final class ResourceHistoryStore {
    public static final int MAX_ENTRIES = 1440; // ~1 sample/minute for 24 hours
    public static final long MAX_RETENTION_MS = 24L * 60L * 60L * 1000L;

    private static volatile ResourceHistoryStore instance;
    private final File file;
    private final Object lock = new Object();

    private ResourceHistoryStore(File file) { this.file = file; }

    public static ResourceHistoryStore get(Context context) {
        if (instance == null) {
            synchronized (ResourceHistoryStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new ResourceHistoryStore(new File(dir, "resource-monitor-history.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() { instance = null; }

    public List<ResourceSample> list(int limit) {
        synchronized (lock) {
            List<ResourceSample> out = new ArrayList<ResourceSample>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(file);
                int start = Math.max(0, arr.length() - Math.max(1, limit));
                for (int i = start; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) out.add(ResourceSample.fromJson(o));
                }
            } catch (Exception e) {
                Log.w("ResourceHistoryStore", "read failed", e);
            }
            return out;
        }
    }

    /** Samples in the given time window, oldest first (no fabricated points). */
    public List<ResourceSample> listSince(long sinceMillis, int limit) {
        List<ResourceSample> all = list(MAX_ENTRIES);
        List<ResourceSample> out = new ArrayList<>();
        for (ResourceSample s : all) {
            if (s.time >= sinceMillis) out.add(s);
        }
        int max = Math.max(0, limit);
        if (max > 0 && out.size() > max) {
            out = new ArrayList<>(out.subList(out.size() - max, out.size()));
        }
        return out;
    }

    public void append(ResourceSample sample, int max) {
        if (sample == null) return;
        synchronized (lock) {
            try {
                JSONArray arr = JsonStorage.readJsonArray(file);
                arr.put(sample.toJson());
                int cap = Math.max(1, Math.min(max <= 0 ? MAX_ENTRIES : max, MAX_ENTRIES));
                long cutoff = sample.time - MAX_RETENTION_MS;
                JSONArray trimmed = new JSONArray();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    if (o.optLong("time", 0) >= cutoff) trimmed.put(o);
                }
                while (trimmed.length() > cap) trimmed.remove(0);
                JsonStorage.writeJsonArrayAtomic(file, trimmed, true);
                SecurityPaths.restrict(file);
            } catch (Exception e) {
                Log.e("ResourceHistoryStore", "append failed", e);
            }
        }
    }

    public void clear() {
        synchronized (lock) {
            try {
                JsonStorage.writeJsonArrayAtomic(file, new JSONArray(), true);
                SecurityPaths.restrict(file);
            } catch (Exception e) {
                Log.e("ResourceHistoryStore", "clear failed", e);
            }
        }
    }
}
