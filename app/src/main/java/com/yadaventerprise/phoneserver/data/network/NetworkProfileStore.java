package com.yadaventerprise.phoneserver.data.network;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettings;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettingsStore;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfig;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfigStore;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Stores named network profiles and applies them atomically with rollback. */
public final class NetworkProfileStore {
    private static final String TAG = "NetworkProfileStore";
    private static volatile NetworkProfileStore instance;

    private final Context appContext;
    private final File file;
    private final Object lock = new Object();
    private final Map<String, NetworkProfile> profiles = new LinkedHashMap<>();
    private String activeProfileId = "";
    private boolean loaded;

    private NetworkProfileStore(Context context) {
        this.appContext = context.getApplicationContext();
        File dir = new File(appContext.getFilesDir(), "network");
        this.file = new File(dir, "profiles.json");
    }

    public static NetworkProfileStore get(Context context) {
        if (instance == null) {
            synchronized (NetworkProfileStore.class) {
                if (instance == null) instance = new NetworkProfileStore(context);
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public List<NetworkProfile> list() {
        synchronized (lock) {
            ensureLoaded();
            List<NetworkProfile> result = new ArrayList<>();
            for (NetworkProfile p : profiles.values()) result.add(p.copy());
            Collections.sort(result, Comparator.comparingLong((NetworkProfile p) -> p.updatedAt).reversed());
            return result;
        }
    }

    public String getActiveProfileId() {
        synchronized (lock) {
            ensureLoaded();
            return activeProfileId;
        }
    }

    public NetworkProfile save(NetworkProfile profile) {
        if (profile == null) return null;
        NetworkProfile clean = profile.copy();
        if (clean.id == null || clean.id.trim().isEmpty()) clean.id = java.util.UUID.randomUUID().toString();
        clean.type = NetworkProfile.normalizeType(clean.type);
        clean.name = clean.name == null ? "" : clean.name.trim();
        if (clean.name.isEmpty()) clean.name = NetworkProfile.defaultName(clean.type);
        String err = clean.validate();
        if (err != null) throw new IllegalArgumentException(err);
        long now = System.currentTimeMillis();
        if (clean.createdAt <= 0) clean.createdAt = now;
        clean.updatedAt = now;
        synchronized (lock) {
            ensureLoaded();
            profiles.put(clean.id, clean);
            persist();
            return clean.copy();
        }
    }

    public void delete(String id) {
        if (id == null || id.trim().isEmpty()) return;
        synchronized (lock) {
            ensureLoaded();
            if (profiles.remove(id) != null) {
                if (id.equals(activeProfileId)) activeProfileId = "";
                persist();
            }
        }
    }

    public NetworkProfile captureCurrent(String name, String type) {
        NetworkProfile p = new NetworkProfile();
        p.name = name;
        p.type = NetworkProfile.normalizeType(type);
        p.remoteSettings = RemoteSettingsStore.get(appContext).get();
        p.httpsConfig = HttpsConfigStore.get(appContext).get();
        p.allowRemoteFileAccess = ContentStore.getAllowRemoteAccess(appContext);
        p.bandwidth = BandwidthSettingsStore.get(appContext).get();
        return save(p);
    }

    public NetworkProfile createPreset(String type) {
        NetworkProfile preset = NetworkProfile.preset(type);
        // keep unique names if already exists
        String base = preset.name;
        int n = 2;
        synchronized (lock) {
            ensureLoaded();
            while (nameExistsLocked(preset.name, null)) {
                preset.name = base + " " + n++;
            }
        }
        return save(preset);
    }

    private boolean nameExistsLocked(String name, String ignoreId) {
        for (NetworkProfile p : profiles.values()) {
            if (ignoreId != null && ignoreId.equals(p.id)) continue;
            if (p.name != null && p.name.equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    /** Validates and applies a profile. Previous config is restored on failure. */
    public synchronized NetworkProfile apply(String id) throws Exception {
        NetworkProfile target;
        synchronized (lock) {
            ensureLoaded();
            NetworkProfile p = profiles.get(id);
            if (p == null) throw new IllegalArgumentException("Profile not found");
            String err = p.validate();
            if (err != null) throw new IllegalArgumentException(err);
            target = p.copy();
        }

        // Snapshot current state for rollback.
        RemoteSettings prevRemote = RemoteSettingsStore.get(appContext).get();
        HttpsConfig prevHttps = HttpsConfigStore.get(appContext).get();
        boolean prevAllowFiles = ContentStore.getAllowRemoteAccess(appContext);
        BandwidthSettings prevBandwidth = BandwidthSettingsStore.get(appContext).get();
        String prevActive;
        synchronized (lock) { prevActive = activeProfileId; }

        try {
            // Apply in safe order: bandwidth (local only), then configs.
            BandwidthSettingsStore.get(appContext).save(target.bandwidth);
            BandwidthLimiter.get().configure(target.bandwidth);

            ContentStore.setAllowRemoteAccess(appContext, target.allowRemoteFileAccess);
            HttpsConfigStore.get(appContext).save(target.httpsConfig);
            RemoteSettingsStore.get(appContext).save(target.remoteSettings);

            synchronized (lock) {
                activeProfileId = target.id;
                persist();
            }
            return target;
        } catch (Exception e) {
            // Roll back best-effort.
            try { RemoteSettingsStore.get(appContext).save(prevRemote); } catch (Exception ignored) {}
            try { HttpsConfigStore.get(appContext).save(prevHttps); } catch (Exception ignored) {}
            try { ContentStore.setAllowRemoteAccess(appContext, prevAllowFiles); } catch (Exception ignored) {}
            try { BandwidthSettingsStore.get(appContext).save(prevBandwidth); } catch (Exception ignored) {}
            try { BandwidthLimiter.get().configure(prevBandwidth); } catch (Exception ignored) {}
            synchronized (lock) { activeProfileId = prevActive; persist(); }
            throw e;
        }
    }

    private void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            JSONObject root = JsonStorage.readJson(file);
            activeProfileId = root.optString("activeProfileId", "");
            JSONArray arr = root.optJSONArray("profiles");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item == null) continue;
                    NetworkProfile p = NetworkProfile.fromJson(item);
                    if (p.id == null || p.id.trim().isEmpty()) continue;
                    profiles.put(p.id, p);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "could not read network profiles", e);
        }
    }

    private void persist() {
        try {
            JSONArray arr = new JSONArray();
            for (NetworkProfile p : profiles.values()) arr.put(p.toJson());
            JSONObject root = new JSONObject();
            root.put("version", 1);
            root.put("activeProfileId", activeProfileId == null ? "" : activeProfileId);
            root.put("profiles", arr);
            JsonStorage.writeJsonAtomic(file, root, true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e(TAG, "could not save network profiles", e);
        }
    }
}
