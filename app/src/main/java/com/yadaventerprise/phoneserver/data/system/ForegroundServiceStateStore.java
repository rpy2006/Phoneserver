package com.yadaventerprise.phoneserver.data.system;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;

/** Encrypted, atomic JSON store for foreground-service startup diagnostics. */
public final class ForegroundServiceStateStore {

    private static volatile ForegroundServiceStateStore instance;
    private final File file;
    private final Object lock = new Object();
    private ForegroundServiceState cached;

    private ForegroundServiceStateStore(File file) {
        this.file = file;
    }

    public static ForegroundServiceStateStore get(Context context) {
        if (instance == null) {
            synchronized (ForegroundServiceStateStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new ForegroundServiceStateStore(new File(dir, "foreground-service-state.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public ForegroundServiceState get() {
        synchronized (lock) {
            ensureLoaded();
            return ForegroundServiceState.copy(cached);
        }
    }

    public void save(ForegroundServiceState state) {
        if (state == null) return;
        synchronized (lock) {
            cached = ForegroundServiceState.copy(state);
            persist();
        }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        try {
            cached = ForegroundServiceState.fromJson(JsonStorage.readJson(file));
        } catch (Exception e) {
            Log.w("ForegroundServiceStateStore", "could not read foreground service state", e);
            cached = new ForegroundServiceState();
        }
    }

    private void persist() {
        try {
            JsonStorage.writeJsonAtomic(file, cached.toJson(), true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e("ForegroundServiceStateStore", "could not save foreground service state", e);
        }
    }
}
