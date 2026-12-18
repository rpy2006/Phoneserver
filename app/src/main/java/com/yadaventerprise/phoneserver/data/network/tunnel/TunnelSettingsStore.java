package com.yadaventerprise.phoneserver.data.network.tunnel;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;
import org.json.JSONObject;

/** Encrypted app-private tunnel-manager preferences (no VPN state or secrets). */
public final class TunnelSettingsStore {
    private static final String TAG = "TunnelSettingsStore";
    private static volatile TunnelSettingsStore instance;

    private final File file;
    private String magicDnsSuffix = MagicDns.DEFAULT_SUFFIX;
    private boolean loaded;

    private TunnelSettingsStore(File file) {
        this.file = file;
    }

    public static TunnelSettingsStore get(Context context) {
        if (instance == null) {
            synchronized (TunnelSettingsStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "network");
                    instance = new TunnelSettingsStore(new File(dir, "tunnel-settings.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public synchronized String getMagicDnsSuffix() {
        ensureLoaded();
        return magicDnsSuffix;
    }

    public synchronized void setMagicDnsSuffix(String value) {
        ensureLoaded();
        magicDnsSuffix = MagicDns.normalizeSuffix(value);
        persist();
    }

    private void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            magicDnsSuffix = MagicDns.normalizeSuffix(
                    JsonStorage.readJson(file).optString("magicDnsSuffix", MagicDns.DEFAULT_SUFFIX));
        } catch (Exception e) {
            Log.w(TAG, "could not read tunnel settings", e);
            magicDnsSuffix = MagicDns.DEFAULT_SUFFIX;
        }
    }

    private void persist() {
        try {
            JSONObject root = new JSONObject();
            root.put("version", 1);
            root.put("magicDnsSuffix", magicDnsSuffix);
            JsonStorage.writeJsonAtomic(file, root, true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e(TAG, "could not save tunnel settings", e);
        }
    }
}
