package com.yadaventerprise.phoneserver.data.transfer;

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

public final class TransferStore {
    private static volatile TransferStore instance;
    private final File metaFile;
    private final File workDir;
    private final Object lock = new Object();

    private TransferStore(File metaFile, File workDir) {
        this.metaFile = metaFile; this.workDir = workDir;
        StorageLayout.ensure(workDir); SecurityPaths.restrict(workDir);
    }

    public static TransferStore get(Context context) {
        if (instance == null) {
            synchronized (TransferStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "file-management");
                    StorageLayout.ensure(dir); SecurityPaths.restrict(dir);
                    instance = new TransferStore(new File(dir, "transfers.json"), new File(dir, "transfer-work"));
                }
            }
        }
        return instance;
    }
    public static synchronized void reset() { instance = null; }
    public File workDir() { return workDir; }

    public List<TransferRecord> list() {
        synchronized (lock) {
            List<TransferRecord> out = readAll();
            Collections.sort(out, new Comparator<TransferRecord>() {
                @Override public int compare(TransferRecord a, TransferRecord b) { return Long.compare(b.updatedAt, a.updatedAt); }
            });
            return out;
        }
    }

    public TransferRecord get(String id) {
        synchronized (lock) {
            for (TransferRecord r : readAll()) if (id != null && id.equals(r.id)) return r;
        }
        return null;
    }

    public void upsert(TransferRecord record) {
        synchronized (lock) {
            List<TransferRecord> all = readAll();
            boolean found = false;
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).id != null && all.get(i).id.equals(record.id)) { all.set(i, record); found = true; break; }
            }
            if (!found) all.add(record);
            // keep bounded
            Collections.sort(all, new Comparator<TransferRecord>() {
                @Override public int compare(TransferRecord a, TransferRecord b) { return Long.compare(b.updatedAt, a.updatedAt); }
            });
            if (all.size() > 200) all = new ArrayList<TransferRecord>(all.subList(0, 200));
            writeAll(all);
        }
    }

    public void remove(String id) {
        synchronized (lock) {
            List<TransferRecord> all = readAll();
            for (int i = all.size()-1; i>=0; i--) if (id != null && id.equals(all.get(i).id)) all.remove(i);
            writeAll(all);
        }
    }

    private List<TransferRecord> readAll() {
        List<TransferRecord> out = new ArrayList<TransferRecord>();
        try {
            JSONArray arr = JsonStorage.readJsonArray(metaFile);
            for (int i = 0; i < arr.length(); i++) { JSONObject o = arr.optJSONObject(i); if (o != null) out.add(TransferRecord.fromJson(o)); }
        } catch (Exception ignored) {}
        return out;
    }
    private void writeAll(List<TransferRecord> list) {
        try {
            JSONArray arr = new JSONArray(); for (TransferRecord r : list) arr.put(r.toJson());
            JsonStorage.writeJsonArrayAtomic(metaFile, arr, true); SecurityPaths.restrict(metaFile);
        } catch (Exception e) { throw new RuntimeException("could not save transfers", e); }
    }
}
