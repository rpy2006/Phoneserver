package com.yadaventerprise.phoneserver.data.network.ddns;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.network.NetworkSecretStore;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;
import org.json.JSONObject;

public final class DdnsStore {
    private static final String TAG = "DdnsStore";
    private static volatile DdnsStore instance;

    private final File file;
    private final Object lock = new Object();
    private DdnsConfig cached;

    private DdnsStore(File file) { this.file = file; }

    public static DdnsStore get(Context context) {
        if (instance == null) {
            synchronized (DdnsStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "network");
                    instance = new DdnsStore(new File(dir, "ddns.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() { instance = null; }

    public DdnsConfig get() {
        synchronized (lock) {
            ensureLoaded();
            DdnsConfig copy = cached.copy();
            copy.password = NetworkSecretStore.decrypt(copy.password);
            copy.token = NetworkSecretStore.decrypt(copy.token);
            return copy;
        }
    }

    public DdnsConfig save(DdnsConfig config) {
        if (config == null) return get();
        synchronized (lock) {
            DdnsConfig clean = config.copy();
            // Encrypt secrets before persisting; never store plain credentials.
            String plainPassword = clean.password;
            String plainToken = clean.token;
            clean.password = NetworkSecretStore.encrypt(plainPassword);
            clean.token = NetworkSecretStore.encrypt(plainToken);
            if (plainPassword != null && !plainPassword.isEmpty() && clean.password.isEmpty()) {
                Log.e(TAG, "could not encrypt password with Android Keystore; it will not be persisted");
            }
            if (plainToken != null && !plainToken.isEmpty() && clean.token.isEmpty()) {
                Log.e(TAG, "could not encrypt token with Android Keystore; it will not be persisted");
            }
            cached = clean;
            persist();
            return get();
        }
    }

    public DdnsConfig updateStatus(String status, String error, boolean success, String ip) {
        synchronized (lock) {
            ensureLoaded();
            long now = System.currentTimeMillis();
            cached.lastCheckedAt = now;
            cached.lastStatus = status == null ? "" : status;
            cached.lastError = error == null ? "" : error;
            if (success) {
                cached.lastSuccessAt = now;
                if (ip != null && !ip.trim().isEmpty()) cached.lastKnownIp = ip.trim();
            }
            persist();
            return get();
        }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        try {
            cached = DdnsConfig.fromJson(JsonStorage.readJson(file));
        } catch (Exception e) {
            Log.w(TAG, "could not read DDNS config", e);
            cached = new DdnsConfig();
        }
    }

    private void persist() {
        try {
            JSONObject json = cached.toJson();
            json.put("version", 1);
            JsonStorage.writeJsonAtomic(file, json, true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e(TAG, "could not save DDNS config", e);
        }
    }
}
