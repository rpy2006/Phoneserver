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

    public void append(ResourceSample sample, int max) {
        if (sample == null) return;
        synchronized (lock) {
            try {
                JSONArray arr = JsonStorage.readJsonArray(file);
                arr.put(sample.toJson());
                while (arr.length() > max) {
                    JSONArray trimmed = new JSONArray();
                    for (int i = arr.length() - max; i < arr.length(); i++) trimmed.put(arr.opt(i));
                    arr = trimmed;
                    break;
                }
                JsonStorage.writeJsonArrayAtomic(file, arr, true);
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
