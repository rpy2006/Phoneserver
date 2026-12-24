package com.yadaventerprise.phoneserver.data.system;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;

/** Encrypted, atomic JSON store for the last storage diagnostic snapshot. */
public final class StorageDiagnosticsStateStore {

    private static volatile StorageDiagnosticsStateStore instance;
    private final File file;
    private final Object lock = new Object();
    private StorageSnapshot cached;

    private StorageDiagnosticsStateStore(File file) { this.file = file; }

    public static StorageDiagnosticsStateStore get(Context context) {
        if (instance == null) {
            synchronized (StorageDiagnosticsStateStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new StorageDiagnosticsStateStore(new File(dir, "storage-diagnostics-state.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() { instance = null; }

    public StorageSnapshot get() {
        synchronized (lock) { ensureLoaded(); return StorageSnapshot.copy(cached); }
    }

    public void save(StorageSnapshot snapshot) {
        if (snapshot == null) return;
        synchronized (lock) { cached = StorageSnapshot.copy(snapshot); persist(); }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        try { cached = StorageSnapshot.fromJson(JsonStorage.readJson(file)); }
        catch (Exception e) { Log.w("StorageDiagnosticsStateStore", "could not read storage diagnostics", e); cached = new StorageSnapshot(); }
    }

    private void persist() {
        try { JsonStorage.writeJsonAtomic(file, cached.toJson(), true); SecurityPaths.restrict(file); }
        catch (Exception e) { Log.e("StorageDiagnosticsStateStore", "could not save storage diagnostics", e); }
    }
}
