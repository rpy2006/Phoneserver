package com.yadaventerprise.phoneserver.data.system;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;

/** Encrypted, atomic JSON store for local app-lock diagnostics. */
public final class AppLockStateStore {

    private static volatile AppLockStateStore instance;
    private final File file;
    private final Object lock = new Object();
    private AppLockState cached;

    private AppLockStateStore(File file) {
        this.file = file;
    }

    public static AppLockStateStore get(Context context) {
        if (instance == null) {
            synchronized (AppLockStateStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new AppLockStateStore(new File(dir, "app-lock-state.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public AppLockState get() {
        synchronized (lock) {
            ensureLoaded();
            return AppLockState.copy(cached);
        }
    }

    public void save(AppLockState state) {
        if (state == null) return;
        synchronized (lock) {
            cached = AppLockState.copy(state);
            persist();
        }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        try {
            cached = AppLockState.fromJson(JsonStorage.readJson(file));
        } catch (Exception e) {
            Log.w("AppLockStateStore", "could not read app lock state", e);
            cached = new AppLockState();
        }
    }

    private void persist() {
        try {
            JsonStorage.writeJsonAtomic(file, cached.toJson(), true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e("AppLockStateStore", "could not save app lock state", e);
        }
    }
}
