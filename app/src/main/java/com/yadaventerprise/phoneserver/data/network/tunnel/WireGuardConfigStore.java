package com.yadaventerprise.phoneserver.data.network.tunnel;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.network.NetworkSecretStore;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Encrypted, app-private WireGuard configuration storage. Private and
 * preshared keys are Keystore-encrypted before they are written to JSON.
 */
public final class WireGuardConfigStore {
    private static final String TAG = "WireGuardConfigStore";
    private static volatile WireGuardConfigStore instance;

    private final File file;
    private final Object lock = new Object();
    private List<WireGuardConfig> cached = new ArrayList<>();
    private boolean loaded;

    private WireGuardConfigStore(File file) {
        this.file = file;
    }

    public static WireGuardConfigStore get(Context context) {
        if (instance == null) {
            synchronized (WireGuardConfigStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "network");
                    instance = new WireGuardConfigStore(new File(dir, "wireguard.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public synchronized List<WireGuardConfig> list() {
        synchronized (lock) {
            ensureLoaded();
            List<WireGuardConfig> result = new ArrayList<>();
            for (WireGuardConfig config : cached) result.add(decrypt(config));
            return result;
        }
    }

    public synchronized WireGuardConfig save(WireGuardConfig config) {
        if (config == null) return null;
        synchronized (lock) {
            ensureLoaded();
            String problem = config.validate();
            if (problem != null) return null;
            WireGuardConfig clean = config.copy();
            if (clean.id == null || clean.id.trim().isEmpty()) {
                clean.id = "wg-" + System.currentTimeMillis();
            }
            List<WireGuardConfig> next = new ArrayList<>();
            for (WireGuardConfig existing : cached) {
                if (!clean.id.equals(existing.id)) next.add(existing);
            }
            WireGuardConfig stored = encrypt(clean);
            next.add(stored);
            cached = next;
            persist();
            return decrypt(stored);
        }
    }

    public synchronized void remove(String id) {
        synchronized (lock) {
            ensureLoaded();
            List<WireGuardConfig> next = new ArrayList<>();
            for (WireGuardConfig config : cached) {
                if (config.id == null || !config.id.equals(id)) next.add(config);
            }
            cached = next;
            persist();
        }
    }

    private static WireGuardConfig encrypt(WireGuardConfig config) {
        WireGuardConfig copy = config.copy();
        String secret = copy.privateKey;
        if (secret != null && !secret.isEmpty()) {
            String encrypted = NetworkSecretStore.encrypt(secret);
            if (encrypted.isEmpty()) {
                Log.e(TAG, "could not encrypt private key; it will not be persisted");
            }
            copy.privateKey = encrypted;
        }
        for (WireGuardConfig.Peer peer : copy.peers) {
            if (peer.presharedKey != null && !peer.presharedKey.isEmpty()) {
                String encrypted = NetworkSecretStore.encrypt(peer.presharedKey);
                if (encrypted.isEmpty()) {
                    Log.e(TAG, "could not encrypt preshared key; it will not be persisted");
                }
                peer.presharedKey = encrypted;
            }
        }
        return copy;
    }

    private static WireGuardConfig decrypt(WireGuardConfig config) {
        WireGuardConfig copy = config.copy();
        copy.privateKey = NetworkSecretStore.decrypt(copy.privateKey);
        for (WireGuardConfig.Peer peer : copy.peers) {
            peer.presharedKey = NetworkSecretStore.decrypt(peer.presharedKey);
        }
        return copy;
    }

    private void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            JSONObject root = JsonStorage.readJson(file);
            JSONArray array = root.optJSONArray("configs");
            if (array == null) return;
            for (int i = 0; i < array.length(); i++) {
                WireGuardConfig config = WireGuardConfig.fromJson(array.optJSONObject(i));
                // Stored secrets are encrypted; validate the decrypted view.
                if (decrypt(config).validate() == null) cached.add(config);
            }
        } catch (Exception e) {
            Log.w(TAG, "could not read WireGuard configurations", e);
            cached = new ArrayList<>();
        }
    }

    private void persist() {
        try {
            JSONObject root = new JSONObject();
            root.put("version", 1);
            JSONArray array = new JSONArray();
            for (WireGuardConfig config : cached) array.put(config.toJson());
            root.put("configs", array);
            JsonStorage.writeJsonAtomic(file, root, true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e(TAG, "could not save WireGuard configurations", e);
        }
    }
}
