package com.yadaventerprise.phoneserver.data.watchdog;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;

/** Encrypted, atomic JSON store for watchdog counters and the last outcome. */
public final class WatchdogStateStore {

    private static volatile WatchdogStateStore instance;
    private final File file;
    private final Object lock = new Object();
    private WatchdogState cached;

    private WatchdogStateStore(File file) {
        this.file = file;
    }

    public static WatchdogStateStore get(Context context) {
        if (instance == null) {
            synchronized (WatchdogStateStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new WatchdogStateStore(new File(dir, "watchdog-state.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public WatchdogState get() {
        synchronized (lock) {
            ensureLoaded();
            return WatchdogState.copy(cached);
        }
    }

    public void save(WatchdogState state) {
        if (state == null) return;
        synchronized (lock) {
            cached = WatchdogState.copy(state);
            persist();
        }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        try {
            cached = WatchdogState.fromJson(JsonStorage.readJson(file));
        } catch (Exception e) {
            Log.w("WatchdogStateStore", "could not read watchdog state", e);
            cached = new WatchdogState();
        }
    }

    private void persist() {
        try {
            JsonStorage.writeJsonAtomic(file, cached.toJson(), true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e("WatchdogStateStore", "could not save watchdog state", e);
        }
    }
}
