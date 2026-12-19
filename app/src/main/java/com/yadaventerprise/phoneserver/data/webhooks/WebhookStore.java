package com.yadaventerprise.phoneserver.data.webhooks;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.HostSecretBox;
import com.yadaventerprise.phoneserver.data.security.SecretBox;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.security.SecuritySecretStore;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public final class WebhookStore {

    private static volatile WebhookStore instance;
    private static volatile SecretBox injectedBox;

    private final File file;
    private final Object lock = new Object();
    private List<WebhookConfig> cached;

    private WebhookStore(File file) {
        this.file = file;
    }

    public static WebhookStore get(Context context) {
        if (instance == null) {
            synchronized (WebhookStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "webhooks");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new WebhookStore(new File(dir, "webhooks.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    /** Test seam; production always uses the Android Keystore box. */
    public static synchronized void setSecretBox(SecretBox box) {
        injectedBox = box;
    }

    private static SecretBox box() {
        SecretBox injected = injectedBox;
        if (injected != null) return injected;
        try {
            if ("robolectric".equalsIgnoreCase(android.os.Build.FINGERPRINT)) {
                return new HostSecretBox();
            }
        } catch (Throwable ignored) {
            // Not a test runtime.
        }
        return SecuritySecretStore.BOX;
    }

    public List<WebhookConfig> all() {
        synchronized (lock) {
            ensureLoaded();
            List<WebhookConfig> result = new ArrayList<>();
            for (WebhookConfig config : cached) result.add(WebhookConfig.copy(config));
            return result;
        }
    }

    public WebhookConfig get(String id) {
        synchronized (lock) {
            ensureLoaded();
            for (WebhookConfig config : cached) {
                if (config.id.equals(id)) return WebhookConfig.copy(config);
            }
            return null;
        }
    }

    public void save(WebhookConfig config) {
        if (config == null) return;
        synchronized (lock) {
            ensureLoaded();
            WebhookConfig stored = WebhookConfig.copy(config);
            // An explicit save replaces the secret; any previous ciphertext is
            // stale, so it is re-encrypted from the supplied value below.
            stored.secretEncrypted = "";
            boolean found = false;
            for (int i = 0; i < cached.size(); i++) {
                if (cached.get(i).id.equals(stored.id)) {
                    cached.set(i, stored);
                    found = true;
                    break;
                }
            }
            if (!found) cached.add(stored);
            persist();
        }
    }

    public void delete(String id) {
        synchronized (lock) {
            ensureLoaded();
            for (int i = 0; i < cached.size(); i++) {
                if (cached.get(i).id.equals(id)) {
                    cached.remove(i);
                    persist();
                    return;
                }
            }
        }
    }

    public void recordDelivery(String id, boolean success, int statusCode, String error) {
        synchronized (lock) {
            ensureLoaded();
            for (WebhookConfig config : cached) {
                if (!config.id.equals(id)) continue;
                config.lastDeliveryAt = System.currentTimeMillis();
                config.lastStatus = success ? "success" : "failed";
                config.lastError = error == null ? "" : error;
                config.failureCount = success ? 0 : config.failureCount + 1;
                persist();
                return;
            }
        }
    }

    private void ensureLoaded() {
        if (cached != null) return;
        cached = new ArrayList<>();
        try {
            JSONArray array = JsonStorage.readJsonArray(file);
            for (int i = 0; i < array.length(); i++) {
                JSONObject json = array.optJSONObject(i);
                if (json == null) continue;
                WebhookConfig config = WebhookConfig.fromJson(json);
                if (!config.secretEncrypted.isEmpty()) {
                    try {
                        SecretBox secrets = box();
                        config.secret = secrets.isEncrypted(config.secretEncrypted)
                                ? secrets.decrypt(config.secretEncrypted) : "";
                        if (config.secret.isEmpty()) config.secretEncrypted = "";
                    } catch (Exception e) {
                        // Unreadable secret is dropped; signing fails closed
                        // instead of sending an HMAC with an unknown key.
                        config.secret = "";
                        config.secretEncrypted = "";
                        Log.w("WebhookStore", "could not open webhook secret");
                    }
                }
                cached.add(config);
            }
        } catch (Exception e) {
            Log.w("WebhookStore", "could not read webhooks", e);
        }
    }

    private void persist() {
        try {
            JSONArray array = new JSONArray();
            for (WebhookConfig config : cached) {
                if (config.secret != null && !config.secret.isEmpty()) {
                    config.secretEncrypted = box().encrypt(config.secret);
                } else {
                    config.secretEncrypted = "";
                }
                // includeSecret writes only ciphertext; plaintext is never
                // serialized to JSON.
                array.put(config.toJson(true));
            }
            JsonStorage.writeJsonArrayAtomic(file, array, true);
            SecurityPaths.restrict(file);
        } catch (Exception e) {
            Log.e("WebhookStore", "could not save webhooks", e);
        }
    }
}
