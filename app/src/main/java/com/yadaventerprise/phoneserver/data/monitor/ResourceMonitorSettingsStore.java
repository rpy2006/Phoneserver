package com.yadaventerprise.phoneserver.data.monitor;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;

public final class ResourceMonitorSettingsStore {
    private static volatile ResourceMonitorSettingsStore instance;
    private final File file;
    private final Object lock = new Object();
    private ResourceMonitorSettings cached;

    private ResourceMonitorSettingsStore(File file) { this.file = file; }

    public static ResourceMonitorSettingsStore get(Context context) {
        if (instance == null) {
            synchronized (ResourceMonitorSettingsStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new ResourceMonitorSettingsStore(new File(dir, "resource-monitor-settings.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() { instance = null; }

    public ResourceMonitorSettings get() {
        synchronized (lock) {
            ensureLoaded();
            return ResourceMonitorSettings.copy(cached);
        }
    }

    public void save(ResourceMonitorSettings settings) {
        if (settings == null) return;
        synchronized (lock) {
            cached = ResourceMonitorSettings.copy(settings);
            try {
                JsonStorage.writeJsonAtomic(file, cached.toJson(), true);
                SecurityPaths.restrict(file);
            } catch (Exception e) {
                Log.e("ResourceMonitorSettings", "save failed", e);
            }
        }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        try {
            cached = ResourceMonitorSettings.fromJson(JsonStorage.readJson(file));
        } catch (Exception e) {
            cached = new ResourceMonitorSettings();
        }
    }
}
