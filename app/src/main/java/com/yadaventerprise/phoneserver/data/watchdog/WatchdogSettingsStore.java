package com.yadaventerprise.phoneserver.data.watchdog;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import java.io.File;

/** Encrypted, atomic JSON store for watchdog settings. */
public final class WatchdogSettingsStore {

    private static volatile WatchdogSettingsStore instance;
    private final File file;
    private final AutomationSettings seed;
    private final Object lock = new Object();
    private WatchdogSettings cached;

    private WatchdogSettingsStore(File file, AutomationSettings seed) {
        this.file = file;
        this.seed = seed;
    }

    public static WatchdogSettingsStore get(Context context) {
        if (instance == null) {
            synchronized (WatchdogSettingsStore.class) {
                if (instance == null) {
                    Context app = context.getApplicationContext();
                    File dir = new File(app.getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    AutomationSettings automation = AutomationSettingsStore.get(app).get();
                    instance = new WatchdogSettingsStore(
                            new File(dir, "watchdog-settings.json"), automation);
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public static void syncFromAutomation(Context context, AutomationSettings automation) {
        WatchdogSettingsStore store = get(context);
        WatchdogSettings settings = store.get();
        settings.monitoringEnabled = automation.autoRestartEnabled;
        settings.autoRecoveryEnabled = automation.autoRestartEnabled;
        settings.monitoringIntervalMinutes =
                WatchdogSettings.clampInterval(automation.watchdogIntervalMinutes);
        settings.notifyFailures = automation.notifyServerFailures || automation.notifyServerRecovery;
        store.save(settings);
    }

    public WatchdogSettings get() {
        synchronized (lock) {
            ensureLoaded();
            return WatchdogSettings.copy(cached);
        }
    }

    public void save(WatchdogSettings settings) {
        if (settings == null) return;
        synchronized (lock) {
            cached = WatchdogSettings.copy(settings);
            persist();
        }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        try {
            org.json.JSONObject json = JsonStorage.readJson(file);
            cached = json.length() == 0
                    ? WatchdogSettings.fromAutomation(seed)
                    : WatchdogSettings.fromJson(json);
        } catch (Exception e) {
            Log.w("WatchdogSettingsStore", "could not read watchdog settings", e);
            cached = WatchdogSettings.fromAutomation(seed);
        }
    }

    private void persist() {
        try {
            JsonStorage.writeJsonAtomic(file, cached.toJson(), true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e("WatchdogSettingsStore", "could not save watchdog settings", e);
        }
    }
}
