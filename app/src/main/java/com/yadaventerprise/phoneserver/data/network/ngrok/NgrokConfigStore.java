package com.yadaventerprise.phoneserver.data.network.ngrok;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.remote.RemotePaths;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import org.json.JSONObject;

/** File-based settings and last known tunnel state; never stores a plaintext token. */
public final class NgrokConfigStore {
    private static volatile NgrokConfigStore instance;
    private final File file;
    private final Object lock = new Object();

    private NgrokConfigStore(File file) {
        this.file = file;
    }

    public static NgrokConfigStore get(Context context) {
        if (instance == null) {
            synchronized (NgrokConfigStore.class) {
                if (instance == null) {
                    instance = new NgrokConfigStore(RemotePaths.file(context, "ngrok-tunnel.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public JSONObject get() {
        synchronized (lock) {
            JSONObject o = new JSONObject();
            try {
            o.put("encryptedToken", "");
            o.put("autoReconnect", true);
            o.put("publicExposureConfirmed", false);
            o.put("desiredRunning", false);
            o.put("lastPublicUrl", "");
            o.put("lastPublicLink", "");
            o.put("lastError", "");
            o.put("lastAttemptAt", 0L);
            o.put("startedAt", 0L);
            } catch (Exception ignored) {
            }
            if (!file.exists()) return o;
            try (FileReader reader = new FileReader(file)) {
                StringBuilder sb = new StringBuilder();
                char[] buf = new char[4096];
                int n;
                while ((n = reader.read(buf)) > 0) sb.append(buf, 0, n);
                JSONObject stored = new JSONObject(sb.toString());
                o.put("encryptedToken", NgrokSecretStore.isEncrypted(stored.optString("encryptedToken"))
                        ? stored.optString("encryptedToken") : "");
                o.put("autoReconnect", stored.optBoolean("autoReconnect", true));
                o.put("publicExposureConfirmed", stored.optBoolean("publicExposureConfirmed", false));
                o.put("desiredRunning", stored.optBoolean("desiredRunning", false));
                o.put("lastPublicUrl", safeUrl(stored.optString("lastPublicUrl")));
                o.put("lastPublicLink", safeLink(stored.optString("lastPublicLink")));
                o.put("lastError", truncate(stored.optString("lastError"), 300));
                o.put("lastAttemptAt", stored.optLong("lastAttemptAt", 0L));
                o.put("startedAt", stored.optLong("startedAt", 0L));
            } catch (Exception ignored) {
            }
            return o;
        }
    }

    public void save(JSONObject state) {
        synchronized (lock) {
            try {
                File dir = file.getParentFile();
                if (dir != null && !dir.exists()) dir.mkdirs();
                SecurityPaths.restrict(dir);
                JSONObject out = new JSONObject();
                String encrypted = state.optString("encryptedToken", "");
                out.put("encryptedToken", NgrokSecretStore.isEncrypted(encrypted) ? encrypted : "");
                out.put("autoReconnect", state.optBoolean("autoReconnect", true));
                out.put("publicExposureConfirmed", state.optBoolean("publicExposureConfirmed", false));
                out.put("desiredRunning", state.optBoolean("desiredRunning", false));
                out.put("lastPublicUrl", safeUrl(state.optString("lastPublicUrl")));
                out.put("lastPublicLink", safeLink(state.optString("lastPublicLink")));
                out.put("lastError", truncate(state.optString("lastError"), 300));
                out.put("lastAttemptAt", state.optLong("lastAttemptAt", 0L));
                out.put("startedAt", state.optLong("startedAt", 0L));
                try (FileWriter writer = new FileWriter(file, false)) {
                    writer.write(out.toString());
                }
                SecurityPaths.restrict(file);
            } catch (Exception ignored) {
            }
        }
    }

    public void patch(String key, Object value) {
        try {
            JSONObject o = get();
            o.put(key, value);
            save(o);
        } catch (Exception ignored) {
        }
    }

    public boolean hasToken() {
        return !NgrokSecretStore.decrypt(get().optString("encryptedToken")).isEmpty();
    }

    public String decryptToken() {
        return NgrokSecretStore.decrypt(get().optString("encryptedToken"));
    }

    public void setToken(String token) {
        try {
            JSONObject o = get();
            o.put("encryptedToken", NgrokSecretStore.encrypt(token));
            o.put("lastError", "");
            save(o);
        } catch (Exception ignored) {
        }
    }

    public void clearToken() {
        try {
            JSONObject o = get();
            o.put("encryptedToken", "");
            o.put("desiredRunning", false);
            o.put("lastPublicUrl", "");
            o.put("lastPublicLink", "");
            o.put("lastError", "");
            save(o);
        } catch (Exception ignored) {
        }
    }

    static String safeUrl(String url) {
        if (url == null) return "";
        String v = url.trim();
        return v.startsWith("https://") && v.length() <= 300 ? v : "";
    }

    static String safeLink(String url) {
        return NgrokTunnelManager.validPublicUrl(url) && url.length() <= 400 ? url.trim() : "";
    }

    static String truncate(String s, int max) {
        if (s == null) return "";
        String v = s.trim();
        return v.length() > max ? v.substring(0, max) : v;
    }
}
