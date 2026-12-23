package com.yadaventerprise.phoneserver.data.modules.qr;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public final class QrStore {
    private static volatile QrStore instance;
    private final File configFile;
    private final File itemsFile;
    private final Object configLock = new Object();
    private final Object itemsLock = new Object();

    private QrStore(File dir) {
        StorageLayout.ensure(dir); SecurityPaths.restrict(dir);
        configFile = new File(dir, "qr-config.json");
        itemsFile = new File(dir, "qr-items.json");
    }
    static QrStore forDir(File dir) { return new QrStore(dir); }
    public static QrStore get(Context context) {
        if (instance == null) {
            synchronized (QrStore.class) {
                if (instance == null) instance = new QrStore(new File(context.getApplicationContext().getFilesDir(), "modules"));
            }
        }
        return instance;
    }
    public static synchronized void reset() { instance = null; }

    public QrConfig getConfig() {
        synchronized (configLock) { try { return QrConfig.fromJson(JsonStorage.readJson(configFile)); } catch (Exception e) { return new QrConfig(); } }
    }
    public void saveConfig(QrConfig config) throws Exception {
        if (config == null) return;
        synchronized (configLock) { JsonStorage.writeJsonAtomic(configFile, config.toJson(), true); SecurityPaths.restrict(configFile); }
    }

    public List<QrEntry> entries() {
        synchronized (itemsLock) {
            List<QrEntry> out = new ArrayList<>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(itemsFile);
                for (int i = 0; i < arr.length(); i++) { QrEntry e = QrEntry.fromJson(arr.optJSONObject(i)); if (e != null) out.add(e); }
            } catch (Exception ignored) { }
            out.sort(Comparator.comparingLong((QrEntry e) -> e.updatedAt).reversed());
            return out;
        }
    }
    public QrEntry find(String id) {
        if (!QrPolicy.validId(id)) return null;
        synchronized (itemsLock) { for (QrEntry e : entries()) if (e.id.equals(id)) return e; return null; }
    }
    public boolean save(QrEntry entry, int maxItems) throws Exception {
        if (entry == null || !QrPolicy.validId(entry.id)) return false;
        synchronized (itemsLock) {
            List<QrEntry> items = entries(); boolean exists = false;
            for (int i = 0; i < items.size(); i++) if (items.get(i).id.equals(entry.id)) { items.set(i, entry); exists = true; break; }
            if (!exists) {
                if (items.size() >= Math.max(QrConfig.MIN_ITEMS, Math.min(QrConfig.MAX_ITEMS, maxItems))) return false;
                items.add(entry);
            }
            write(items); return true;
        }
    }
    public boolean delete(String id) throws Exception {
        if (!QrPolicy.validId(id)) return false;
        synchronized (itemsLock) { List<QrEntry> items = entries(); boolean removed = items.removeIf(e -> e.id.equals(id)); if (removed) write(items); return removed; }
    }
    private void write(List<QrEntry> items) throws Exception {
        JSONArray arr = new JSONArray(); for (QrEntry e : items) arr.put(e.toStoredJson());
        JsonStorage.writeJsonArrayAtomic(itemsFile, arr, true); SecurityPaths.restrict(itemsFile);
    }
}
