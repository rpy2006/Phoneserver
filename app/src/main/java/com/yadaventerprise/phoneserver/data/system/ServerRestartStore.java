package com.yadaventerprise.phoneserver.data.system;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;

/** Encrypted, atomic JSON store for server restart state and last restart timestamp. */
public final class ServerRestartStore {

    private static volatile ServerRestartStore instance;
    private final File file;
    private final Object lock = new Object();
    private ServerRestartState cached;

    private ServerRestartStore(File file) {
        this.file = file;
    }

    public static ServerRestartStore get(Context context) {
        if (instance == null) {
            synchronized (ServerRestartStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new ServerRestartStore(new File(dir, "restart-state.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public ServerRestartState get() {
        synchronized (lock) {
            ensureLoaded();
            return ServerRestartState.copy(cached);
        }
    }

    public void save(ServerRestartState state) {
        if (state == null) return;
        synchronized (lock) {
            cached = ServerRestartState.copy(state);
            persist();
        }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        try {
            cached = ServerRestartState.fromJson(JsonStorage.readJson(file));
        } catch (Exception e) {
            Log.w("ServerRestartStore", "could not read restart state", e);
            cached = new ServerRestartState();
        }
    }

    private void persist() {
        try {
            JsonStorage.writeJsonAtomic(file, cached.toJson(), true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e("ServerRestartStore", "could not save restart state", e);
        }
    }
}
