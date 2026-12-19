package com.yadaventerprise.phoneserver.data.security;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Persistent, bounded failure counters used by abuse controls.
 *
 * <p>Counters hold only timestamps keyed by category and IP — never credentials,
 * tokens or secrets. Persisting them means a restart cannot reset a brute-force
 * or probe streak. Entries are written as encrypted app-private JSON and pruned
 * by both age and count so the file cannot grow without bound.
 */
public final class AbuseCounterStore {

    public static final String CATEGORY_AUTH = "auth";
    public static final String CATEGORY_SUSPICIOUS = "suspicious";
    public static final String CATEGORY_REMOTE_LOGIN = "remote_login";

    private static final String TAG = "AbuseCounterStore";
    private static final int MAX_TIMES_PER_KEY = 64;
    private static final int MAX_KEYS = 512;
    private static final long MAX_KEY_AGE_MS = 24L * 60L * 60L * 1000L;

    private static volatile AbuseCounterStore instance;

    private final File file;
    private final Object lock = new Object();
    private final Map<String, Deque<Long>> counters = new LinkedHashMap<>();
    private boolean loaded;

    public AbuseCounterStore(File file) {
        this.file = file;
    }

    public static AbuseCounterStore get(Context context) {
        if (instance == null) {
            synchronized (AbuseCounterStore.class) {
                if (instance == null) {
                    instance = new AbuseCounterStore(SecurityPaths.abuseCounters(context));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    /** Records a failure and returns the number of failures now in the window. */
    public int record(String category, String ip, long windowMs) {
        String key = key(category, ip);
        if (key == null) return 0;
        long now = System.currentTimeMillis();
        synchronized (lock) {
            ensureLoaded();
            pruneAll(now, Math.max(windowMs, MAX_KEY_AGE_MS));
            Deque<Long> times = counters.get(key);
            if (times == null) {
                times = new ArrayDeque<>();
                counters.put(key, times);
            }
            prune(times, now, windowMs);
            times.addLast(now);
            while (times.size() > MAX_TIMES_PER_KEY) times.removeFirst();
            save();
            return times.size();
        }
    }

    /** True when this key has reached {@code threshold} failures in the window. */
    public boolean isLocked(String category, String ip, int threshold, long windowMs) {
        return count(category, ip, windowMs) >= Math.max(1, threshold);
    }

    public int count(String category, String ip, long windowMs) {
        String key = key(category, ip);
        if (key == null) return 0;
        long now = System.currentTimeMillis();
        synchronized (lock) {
            ensureLoaded();
            Deque<Long> times = counters.get(key);
            if (times == null) return 0;
            prune(times, now, windowMs);
            return times.size();
        }
    }

    /** Clears a streak after a successful login or an enforced block. */
    public void clear(String category, String ip) {
        String key = key(category, ip);
        if (key == null) return;
        synchronized (lock) {
            ensureLoaded();
            if (counters.remove(key) != null) save();
        }
    }

    /** Active streak count grouped by category, for the Threat Monitor UI. */
    public int activeKeys(long windowMs) {
        long now = System.currentTimeMillis();
        synchronized (lock) {
            ensureLoaded();
            int active = 0;
            for (Deque<Long> times : counters.values()) {
                prune(times, now, windowMs);
                if (!times.isEmpty()) active++;
            }
            return active;
        }
    }

    private static String key(String category, String ip) {
        if (category == null || category.trim().isEmpty() || ip == null || ip.trim().isEmpty()) {
            return null;
        }
        return category + "|" + ip.trim();
    }

    private static void prune(Deque<Long> times, long now, long windowMs) {
        while (!times.isEmpty() && now - times.peekFirst() > windowMs) times.removeFirst();
    }

    private void pruneAll(long now, long maxAgeMs) {
        Iterator<Map.Entry<String, Deque<Long>>> it = counters.entrySet().iterator();
        while (it.hasNext()) {
            Deque<Long> times = it.next().getValue();
            prune(times, now, maxAgeMs);
            if (times.isEmpty()) it.remove();
        }
        while (counters.size() > MAX_KEYS) {
            // LinkedHashMap keeps the oldest inserted key first.
            it = counters.entrySet().iterator();
            if (!it.hasNext()) break;
            it.next();
            it.remove();
        }
    }

    private void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            JSONObject json = JsonStorage.readJson(file);
            JSONArray entries = json.optJSONArray("counters");
            if (entries == null) return;
            long now = System.currentTimeMillis();
            for (int i = 0; i < entries.length(); i++) {
                JSONObject entry = entries.optJSONObject(i);
                if (entry == null) continue;
                String key = entry.optString("key", "");
                JSONArray times = entry.optJSONArray("times");
                if (key.isEmpty() || times == null) continue;
                Deque<Long> values = new ArrayDeque<>();
                for (int j = 0; j < times.length(); j++) {
                    long at = times.optLong(j, 0);
                    if (at > 0 && now - at <= MAX_KEY_AGE_MS) values.addLast(at);
                }
                if (!values.isEmpty()) counters.put(key, values);
            }
        } catch (Exception e) {
            Log.w(TAG, "could not read abuse counters; starting fresh", e);
        }
    }

    private void save() {
        try {
            JSONArray entries = new JSONArray();
            for (Map.Entry<String, Deque<Long>> entry : counters.entrySet()) {
                JSONObject item = new JSONObject();
                item.put("key", entry.getKey());
                JSONArray times = new JSONArray();
                for (long at : entry.getValue()) times.put(at);
                item.put("times", times);
                entries.put(item);
            }
            JSONObject root = new JSONObject();
            root.put("counters", entries);
            JsonStorage.writeJsonAtomic(file, root, true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.w(TAG, "could not persist abuse counters", e);
        }
    }

    /** Test helper: removes all persisted counters. */
    public void clearAll() {
        synchronized (lock) {
            counters.clear();
            save();
        }
    }

    /** Test helper: persisted keys, for restart assertions. */
    public List<String> keys() {
        synchronized (lock) {
            ensureLoaded();
            return new ArrayList<>(counters.keySet());
        }
    }
}
