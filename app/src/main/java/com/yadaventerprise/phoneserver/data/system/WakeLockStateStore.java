package com.yadaventerprise.phoneserver.data.system;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;

/** Encrypted, atomic JSON store for wake-lock policy diagnostics. */
public final class WakeLockStateStore {

    private static volatile WakeLockStateStore instance;
    private final File file;
    private final Object lock = new Object();
    private WakeLockState cached;

    private WakeLockStateStore(File file) { this.file = file; }

    public static WakeLockStateStore get(Context context) {
        if (instance == null) {
            synchronized (WakeLockStateStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new WakeLockStateStore(new File(dir, "wakelock-state.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() { instance = null; }

    public WakeLockState get() {
        synchronized (lock) { ensureLoaded(); return WakeLockState.copy(cached); }
    }

    public void save(WakeLockState state) {
        if (state == null) return;
        synchronized (lock) { cached = WakeLockState.copy(state); persist(); }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        try { cached = WakeLockState.fromJson(JsonStorage.readJson(file)); }
        catch (Exception e) { Log.w("WakeLockStateStore", "could not read wake-lock state", e); cached = new WakeLockState(); }
    }

    private void persist() {
        try { JsonStorage.writeJsonAtomic(file, cached.toJson(), true); SecurityPaths.restrict(file); }
        catch (Exception e) { Log.e("WakeLockStateStore", "could not save wake-lock state", e); }
    }
}
