package com.yadaventerprise.phoneserver.data.system;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;

/** Encrypted, atomic JSON store for network monitor diagnostics. */
public final class NetworkMonitorStateStore {
    private static volatile NetworkMonitorStateStore instance;
    private final File file;
    private final Object lock = new Object();
    private NetworkMonitorState cached;

    private NetworkMonitorStateStore(File file) { this.file = file; }

    public static NetworkMonitorStateStore get(Context context) {
        if (instance == null) {
            synchronized (NetworkMonitorStateStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new NetworkMonitorStateStore(new File(dir, "network-monitor-state.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() { instance = null; }

    public NetworkMonitorState get() {
        synchronized (lock) { ensureLoaded(); return NetworkMonitorState.copy(cached); }
    }

    public void save(NetworkMonitorState state) {
        if (state == null) return;
        synchronized (lock) { cached = NetworkMonitorState.copy(state); persist(); }
    }


    private void ensureLoaded() {
        if (cached != null) return;
        try { cached = NetworkMonitorState.fromJson(JsonStorage.readJson(file)); }
        catch (Exception e) { Log.w("NetworkMonitorStateStore", "could not read network monitor state", e); cached = new NetworkMonitorState(); }
    }

    private void persist() {
        try { JsonStorage.writeJsonAtomic(file, cached.toJson(), true); SecurityPaths.restrict(file); }
        catch (Exception e) { Log.e("NetworkMonitorStateStore", "could not save network monitor state", e); }
    }
}
