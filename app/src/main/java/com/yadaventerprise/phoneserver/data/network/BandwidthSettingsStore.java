package com.yadaventerprise.phoneserver.data.network;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;
import org.json.JSONObject;

/** Encrypted app-private settings for PhoneServer transfer throttling. */
public final class BandwidthSettingsStore {
    private static final String TAG = "BandwidthSettingsStore";
    private static volatile BandwidthSettingsStore instance;

    private final File file;
    private final Object lock = new Object();
    private BandwidthSettings cached;

    private BandwidthSettingsStore(File file) {
        this.file = file;
    }

    public static BandwidthSettingsStore get(Context context) {
        if (instance == null) {
            synchronized (BandwidthSettingsStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "network");
                    instance = new BandwidthSettingsStore(new File(dir, "bandwidth.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public BandwidthSettings get() {
        synchronized (lock) {
            ensureLoaded();
            return cached.copy();
        }
    }

    public BandwidthSettings save(BandwidthSettings settings) {
        if (settings == null) return get();
        synchronized (lock) {
            BandwidthSettings clean = settings.copy();
            clean.downloadKbps = BandwidthSettings.clampKbps(clean.downloadKbps);
            clean.uploadKbps = BandwidthSettings.clampKbps(clean.uploadKbps);
            cached = clean;
            persist();
            return cached.copy();
        }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        try {
            cached = BandwidthSettings.fromJson(JsonStorage.readJson(file));
        } catch (Exception e) {
            Log.w(TAG, "could not read bandwidth settings", e);
            cached = new BandwidthSettings();
        }
    }

    private void persist() {
        try {
            JSONObject root = cached.toJson();
            root.put("version", 1);
            JsonStorage.writeJsonAtomic(file, root, true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e(TAG, "could not save bandwidth settings", e);
        }
    }
}
