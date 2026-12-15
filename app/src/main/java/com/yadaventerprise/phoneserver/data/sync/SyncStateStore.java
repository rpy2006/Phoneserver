package com.yadaventerprise.phoneserver.data.sync;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.security.PathGuard;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import org.json.JSONObject;

/** Encrypted, app-private baseline of the last successfully synced file signatures. */
public final class SyncStateStore {
    private static final int MAX_PER_CONFIG = 2000;
    private static final int MAX_TOTAL = 10000;

    private static volatile SyncStateStore instance;
    private final File file;
    private final Object lock = new Object();

    private SyncStateStore(File file) {
        this.file = file;
        StorageLayout.ensure(file.getParentFile());
        SecurityPaths.restrict(file.getParentFile());
    }

    public static SyncStateStore get(Context context) {
        if (instance == null) {
            synchronized (SyncStateStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "file-management");
                    StorageLayout.ensure(dir);
                    SecurityPaths.restrict(dir);
                    instance = new SyncStateStore(new File(dir, "sync-state.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public SyncState get(String configId, String path) {
        if (configId == null || configId.trim().isEmpty()) return null;
        String normalized = PathGuard.normalizeRelative(path);
        if (normalized == null || normalized.isEmpty()) return null;
        synchronized (lock) {
            JSONObject configs = readRoot().optJSONObject("configs");
            if (configs == null) return null;
            JSONObject bucket = configs.optJSONObject(configId);
            if (bucket == null) return null;
            JSONObject json = bucket.optJSONObject(normalized);
            return json == null ? null : SyncState.fromJson(json);
        }
    }

    public void put(String configId, SyncState state) {
        if (configId == null || configId.trim().isEmpty() || state == null) return;
        String normalized = PathGuard.normalizeRelative(state.path);
        if (normalized == null || normalized.isEmpty()) return;
        state.path = normalized;
        if (state.lastSyncAt <= 0) state.lastSyncAt = System.currentTimeMillis();
        synchronized (lock) {
            try {
                JSONObject root = readRoot();
                JSONObject configs = root.optJSONObject("configs");
                if (configs == null) {
                    configs = new JSONObject();
                    root.put("configs", configs);
                }
                JSONObject bucket = configs.optJSONObject(configId);
                if (bucket == null) {
                    bucket = new JSONObject();
                    configs.put(configId, bucket);
                }
                bucket.put(normalized, state.toJson());
                prune(configs);
                writeRoot(root);
            } catch (Exception e) {
                throw new RuntimeException("Could not update sync state", e);
            }
        }
    }

    public void removeConfig(String configId) {
        if (configId == null || configId.trim().isEmpty()) return;
        synchronized (lock) {
            JSONObject root = readRoot();
            JSONObject configs = root.optJSONObject("configs");
            if (configs != null && configs.has(configId)) {
                configs.remove(configId);
                writeRoot(root);
            }
        }
    }

    private void prune(JSONObject configs) {
        for (String configId : keys(configs)) {
            JSONObject bucket = configs.optJSONObject(configId);
            if (bucket == null) continue;
            List<Entry> entries = new ArrayList<Entry>();
            for (String path : keys(bucket)) {
                SyncState state = SyncState.fromJson(bucket.optJSONObject(path));
                entries.add(new Entry(configId, path, state.lastSyncAt));
            }
            if (entries.size() > MAX_PER_CONFIG) {
                Collections.sort(entries, new Comparator<Entry>() {
                    @Override public int compare(Entry a, Entry b) {
                        return Long.compare(a.at, b.at);
                    }
                });
                for (int i = 0; i < entries.size() - MAX_PER_CONFIG; i++) {
                    bucket.remove(entries.get(i).path);
                }
            }
        }
        List<Entry> all = new ArrayList<Entry>();
        for (String configId : keys(configs)) {
            JSONObject bucket = configs.optJSONObject(configId);
            if (bucket == null) continue;
            for (String path : keys(bucket)) {
                SyncState state = SyncState.fromJson(bucket.optJSONObject(path));
                all.add(new Entry(configId, path, state.lastSyncAt));
            }
        }
        if (all.size() <= MAX_TOTAL) return;
        Collections.sort(all, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) {
                return Long.compare(a.at, b.at);
            }
        });
        for (int i = 0; i < all.size() - MAX_TOTAL; i++) {
            Entry entry = all.get(i);
            JSONObject bucket = configs.optJSONObject(entry.configId);
            if (bucket != null) bucket.remove(entry.path);
        }
    }

    private static List<String> keys(JSONObject object) {
        List<String> out = new ArrayList<String>();
        if (object == null) return out;
        Iterator<String> iterator = object.keys();
        while (iterator.hasNext()) out.add(iterator.next());
        return out;
    }

    private JSONObject readRoot() {
        try {
            return JsonStorage.readJson(file);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private void writeRoot(JSONObject root) {
        try {
            JsonStorage.writeJsonAtomic(file, root, true);
            SecurityPaths.restrict(file);
        } catch (IOException e) {
            throw new RuntimeException("Could not save sync state", e);
        }
    }

    private static final class Entry {
        final String configId;
        final String path;
        final long at;

        Entry(String configId, String path, long at) {
            this.configId = configId;
            this.path = path;
            this.at = at;
        }
    }
}
