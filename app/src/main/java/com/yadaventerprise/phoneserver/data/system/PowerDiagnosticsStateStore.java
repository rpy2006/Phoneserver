package com.yadaventerprise.phoneserver.data.system;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;

/** Encrypted, atomic JSON store for the last power/thermal diagnostic snapshot. */
public final class PowerDiagnosticsStateStore {

    private static volatile PowerDiagnosticsStateStore instance;
    private final File file;
    private final Object lock = new Object();
    private PowerSnapshot cached;

    private PowerDiagnosticsStateStore(File file) { this.file = file; }

    public static PowerDiagnosticsStateStore get(Context context) {
        if (instance == null) {
            synchronized (PowerDiagnosticsStateStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new PowerDiagnosticsStateStore(new File(dir, "power-diagnostics-state.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() { instance = null; }

    public PowerSnapshot get() {
        synchronized (lock) { ensureLoaded(); return PowerSnapshot.copy(cached); }
    }

    public void save(PowerSnapshot snapshot) {
        if (snapshot == null) return;
        synchronized (lock) { cached = PowerSnapshot.copy(snapshot); persist(); }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        try { cached = PowerSnapshot.fromJson(JsonStorage.readJson(file)); }
        catch (Exception e) { Log.w("PowerDiagnosticsStateStore", "could not read power diagnostics", e); cached = new PowerSnapshot(); }
    }

    private void persist() {
        try { JsonStorage.writeJsonAtomic(file, cached.toJson(), true); SecurityPaths.restrict(file); }
        catch (Exception e) { Log.e("PowerDiagnosticsStateStore", "could not save power diagnostics", e); }
    }
}
