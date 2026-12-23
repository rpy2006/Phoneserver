package com.yadaventerprise.phoneserver.data.modules.clipboard;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Encrypted, app-private clipboard config and TTL-bounded history. */
public final class ClipboardStore {

    private static volatile ClipboardStore instance;
    private final File configFile;
    private final File entriesFile;
    private final Object configLock = new Object();
    private final Object entriesLock = new Object();

    private ClipboardStore(File dir) {
        StorageLayout.ensure(dir);
        SecurityPaths.restrict(dir);
        configFile = new File(dir, "clipboard-config.json");
        entriesFile = new File(dir, "clipboard.json");
    }

    public static ClipboardStore get(Context context) {
        if (instance == null) {
            synchronized (ClipboardStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "modules");
                    instance = new ClipboardStore(dir);
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public ClipboardConfig getConfig() {
        synchronized (configLock) {
            try {
                return ClipboardConfig.fromJson(JsonStorage.readJson(configFile));
            } catch (Exception ignored) {
                return new ClipboardConfig();
            }
        }
    }

    public void saveConfig(ClipboardConfig config) throws Exception {
        if (config == null) return;
        synchronized (configLock) {
            JsonStorage.writeJsonAtomic(configFile, config.toJson(), true);
            SecurityPaths.restrict(configFile);
        }
    }

    public List<ClipboardEntry> entries(long nowMillis) {
        synchronized (entriesLock) {
            List<ClipboardEntry> out = new ArrayList<>();
            for (ClipboardEntry entry : readEntries()) {
                if (!entry.isExpired(nowMillis)) out.add(entry);
            }
            out.sort(Comparator.comparingLong((ClipboardEntry e) -> e.createdAt).reversed());
            return out;
        }
    }

    public ClipboardEntry find(String id, long nowMillis) {
        if (!ClipboardPolicy.validId(id)) return null;
        synchronized (entriesLock) {
            for (ClipboardEntry entry : readEntries()) {
                if (entry.id.equals(id) && !entry.isExpired(nowMillis)) return entry;
            }
            return null;
        }
    }

    /** Persists one entry, pruning expired items and enforcing historySize. */
    public boolean save(ClipboardEntry entry, int historySize, long nowMillis) throws Exception {
        if (entry == null || !ClipboardPolicy.validId(entry.id)) return false;
        synchronized (entriesLock) {
            List<ClipboardEntry> entries = new ArrayList<>();
            for (ClipboardEntry existing : readEntries()) {
                if (!existing.isExpired(nowMillis) && !existing.id.equals(entry.id)) {
                    entries.add(existing);
                }
            }
            entries.add(entry);
            int cap = Math.max(ClipboardConfig.MIN_HISTORY,
                    Math.min(ClipboardConfig.MAX_HISTORY, historySize));
            entries.sort(Comparator.comparingLong((ClipboardEntry e) -> e.createdAt).reversed());
            while (entries.size() > cap) entries.remove(entries.size() - 1);
            writeEntries(entries);
            return true;
        }
    }

    public boolean delete(String id) throws Exception {
        if (!ClipboardPolicy.validId(id)) return false;
        synchronized (entriesLock) {
            List<ClipboardEntry> entries = readEntries();
            boolean removed = entries.removeIf(entry -> entry.id.equals(id));
            if (removed) writeEntries(entries);
            return removed;
        }
    }

    public void clear() throws Exception {
        synchronized (entriesLock) {
            writeEntries(Collections.emptyList());
        }
    }

    private List<ClipboardEntry> readEntries() {
        List<ClipboardEntry> out = new ArrayList<>();
        try {
            JSONArray arr = JsonStorage.readJsonArray(entriesFile);
            for (int i = 0; i < arr.length(); i++) {
                ClipboardEntry entry = ClipboardEntry.fromJson(arr.optJSONObject(i));
                if (entry != null) out.add(entry);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private void writeEntries(List<ClipboardEntry> entries) throws Exception {
        JSONArray arr = new JSONArray();
        for (ClipboardEntry entry : entries) arr.put(entry.toStoredJson());
        JsonStorage.writeJsonArrayAtomic(entriesFile, arr, true);
        SecurityPaths.restrict(entriesFile);
    }
}
