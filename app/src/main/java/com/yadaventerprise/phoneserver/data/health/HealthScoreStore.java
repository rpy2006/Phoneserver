package com.yadaventerprise.phoneserver.data.health;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Stores latest health score and bounded history. */
public final class HealthScoreStore {
    private static final int MAX_HISTORY = 120;
    private static volatile HealthScoreStore instance;
    private final File file;
    private final Object lock = new Object();

    private HealthScoreStore(File file) { this.file = file; }

    public static HealthScoreStore get(Context context) {
        if (instance == null) {
            synchronized (HealthScoreStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new HealthScoreStore(new File(dir, "health-score-history.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() { instance = null; }

    public List<HealthScore> list(int limit) {
        synchronized (lock) {
            List<HealthScore> out = new ArrayList<HealthScore>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(file);
                int start = Math.max(0, arr.length() - Math.max(1, limit));
                for (int i = start; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) out.add(HealthScore.fromJson(o));
                }
            } catch (Exception e) {
                Log.w("HealthScoreStore", "read failed", e);
            }
            return out;
        }
    }

    public HealthScore latest() {
        List<HealthScore> all = list(1);
        return all.isEmpty() ? null : all.get(all.size() - 1);
    }

    public void append(HealthScore score) {
        if (score == null) return;
        synchronized (lock) {
            try {
                JSONArray arr = JsonStorage.readJsonArray(file);
                arr.put(score.toJson());
                if (arr.length() > MAX_HISTORY) {
                    JSONArray trimmed = new JSONArray();
                    for (int i = arr.length() - MAX_HISTORY; i < arr.length(); i++) trimmed.put(arr.opt(i));
                    arr = trimmed;
                }
                JsonStorage.writeJsonArrayAtomic(file, arr, true);
                SecurityPaths.restrict(file);
            } catch (Exception e) {
                Log.e("HealthScoreStore", "append failed", e);
            }
        }
    }

    public void clear() {
        synchronized (lock) {
            try {
                JsonStorage.writeJsonArrayAtomic(file, new JSONArray(), true);
                SecurityPaths.restrict(file);
            } catch (Exception e) {
                Log.e("HealthScoreStore", "clear failed", e);
            }
        }
    }
}
