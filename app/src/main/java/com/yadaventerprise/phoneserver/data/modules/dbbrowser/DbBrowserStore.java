package com.yadaventerprise.phoneserver.data.modules.dbbrowser;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.json.JSONArray;

public final class DbBrowserStore {
    private static volatile DbBrowserStore instance;
    private final File file;
    private final Object lock = new Object();

    private DbBrowserStore(File dir) {
        StorageLayout.ensure(dir); SecurityPaths.restrict(dir);
        file = new File(dir, "db-browser-queries.json");
    }
    static DbBrowserStore forDir(File dir) { return new DbBrowserStore(dir); }
    public static DbBrowserStore get(Context context) {
        if (instance == null) {
            synchronized (DbBrowserStore.class) {
                if (instance == null) instance = new DbBrowserStore(new File(context.getApplicationContext().getFilesDir(), "modules"));
            }
        }
        return instance;
    }
    public static synchronized void reset() { instance = null; }

    public List<SavedQuery> list() {
        synchronized (lock) {
            List<SavedQuery> out = new ArrayList<>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(file);
                for (int i = 0; i < arr.length(); i++) { SavedQuery q = SavedQuery.fromJson(arr.optJSONObject(i)); if (q != null) out.add(q); }
            } catch (Exception ignored) { }
            out.sort(Comparator.comparingLong((SavedQuery q) -> q.updatedAt).reversed());
            return out;
        }
    }
    public SavedQuery find(String id) {
        if (!DbBrowserPolicy.validId(id)) return null;
        synchronized (lock) { for (SavedQuery q : list()) if (q.id.equals(id)) return q; return null; }
    }
    public boolean save(SavedQuery query) throws Exception {
        if (query == null || !DbBrowserPolicy.validId(query.id)) return false;
        synchronized (lock) {
            List<SavedQuery> items = list(); boolean exists = false;
            for (int i = 0; i < items.size(); i++) if (items.get(i).id.equals(query.id)) { items.set(i, query); exists = true; break; }
            if (!exists) {
                if (items.size() >= DbBrowserPolicy.MAX_SAVED) return false;
                items.add(query);
            }
            write(items); return true;
        }
    }
    public boolean delete(String id) throws Exception {
        if (!DbBrowserPolicy.validId(id)) return false;
        synchronized (lock) { List<SavedQuery> items = list(); boolean removed = items.removeIf(q -> q.id.equals(id)); if (removed) write(items); return removed; }
    }
    private void write(List<SavedQuery> items) throws Exception {
        JSONArray arr = new JSONArray(); for (SavedQuery q : items) arr.put(q.toJson());
        JsonStorage.writeJsonArrayAtomic(file, arr, true); SecurityPaths.restrict(file);
    }
}
