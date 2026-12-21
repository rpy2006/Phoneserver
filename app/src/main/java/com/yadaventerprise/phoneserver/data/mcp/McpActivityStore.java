package com.yadaventerprise.phoneserver.data.mcp;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.developer.DeveloperPaths;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Bounded, encrypted activity history for developer/MCP requests. */
public final class McpActivityStore {
    private static final int MAX_ENTRIES = 500;
    private static volatile McpActivityStore instance;
    private final File file;
    private final Object lock = new Object();
    private List<McpActivityEntry> cached;

    private McpActivityStore(File file) { this.file = file; }

    public static McpActivityStore get(Context context) {
        if (instance == null) {
            synchronized (McpActivityStore.class) {
                if (instance == null) {
                    instance = new McpActivityStore(new File(DeveloperPaths.developerDir(context), "mcp-activity.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() { instance = null; }

    public void append(McpActivityEntry entry) {
        if (entry == null) return;
        synchronized (lock) {
            ensureLoaded();
            cached.add(0, entry);
            while (cached.size() > MAX_ENTRIES) cached.remove(cached.size() - 1);
            persist();
        }
    }

    public List<McpActivityEntry> list(int limit) {
        synchronized (lock) {
            ensureLoaded();
            int n = Math.max(1, Math.min(limit <= 0 ? 100 : limit, MAX_ENTRIES));
            if (cached.size() <= n) return new ArrayList<>(cached);
            return new ArrayList<>(cached.subList(0, n));
        }
    }

    public JSONArray toJson(int limit) throws Exception {
        JSONArray array = new JSONArray();
        for (McpActivityEntry entry : list(limit)) array.put(entry.toJson());
        return array;
    }

    public int clear() {
        synchronized (lock) {
            int count = cached == null ? 0 : cached.size();
            cached = new ArrayList<>();
            persist();
            return count;
        }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        cached = new ArrayList<>();
        try {
            JSONObject stored = JsonStorage.readJson(file);
            JSONArray array = stored.optJSONArray("entries");
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    JSONObject item = array.optJSONObject(i);
                    if (item != null) cached.add(McpActivityEntry.fromJson(item));
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void persist() {
        try {
            JSONObject root = new JSONObject();
            root.put("entries", new JSONArray());
            JSONArray array = root.getJSONArray("entries");
            for (McpActivityEntry entry : cached) array.put(entry.toJson());
            JsonStorage.writeJsonAtomic(file, root, true);
        } catch (Exception ignored) {
        }
    }
}
