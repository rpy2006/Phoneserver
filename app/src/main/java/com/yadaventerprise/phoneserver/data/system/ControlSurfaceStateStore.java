package com.yadaventerprise.phoneserver.data.system;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;

/** Encrypted, atomic JSON store for Quick Settings tile and widget diagnostics. */
public final class ControlSurfaceStateStore {

    private static volatile ControlSurfaceStateStore instance;
    private final File file;
    private final Object lock = new Object();
    private ControlSurfaceState cached;

    private ControlSurfaceStateStore(File file) {
        this.file = file;
    }

    public static ControlSurfaceStateStore get(Context context) {
        if (instance == null) {
            synchronized (ControlSurfaceStateStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new ControlSurfaceStateStore(new File(dir, "control-surface-state.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public ControlSurfaceState get() {
        synchronized (lock) {
            ensureLoaded();
            return ControlSurfaceState.copy(cached);
        }
    }

    public void save(ControlSurfaceState state) {
        if (state == null) return;
        synchronized (lock) {
            cached = ControlSurfaceState.copy(state);
            persist();
        }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        try {
            cached = ControlSurfaceState.fromJson(JsonStorage.readJson(file));
        } catch (Exception e) {
            Log.w("ControlSurfaceStateStore", "could not read control surface state", e);
            cached = new ControlSurfaceState();
        }
    }

    private void persist() {
        try {
            JsonStorage.writeJsonAtomic(file, cached.toJson(), true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e("ControlSurfaceStateStore", "could not save control surface state", e);
        }
    }
}
