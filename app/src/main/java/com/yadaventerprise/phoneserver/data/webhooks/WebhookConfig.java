package com.yadaventerprise.phoneserver.data.webhooks;

import java.util.LinkedHashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

public class WebhookConfig {
    public String id = "";
    public String name = "";
    public String url = "";
    /** Plaintext HMAC secret; held in memory only, never serialized. */
    public String secret = "";
    /** Keystore ciphertext of {@link #secret}, the only persisted form. */
    public String secretEncrypted = "";
    public boolean enabled = true;
    public String method = "POST";
    public String headersJson = "";
    public int timeoutSeconds = 12;
    public int maxAttempts = 3;
    public final Set<String> events = new LinkedHashSet<>();
    public long createdAt;
    public long lastDeliveryAt;
    public String lastStatus = "";
    public String lastError = "";
    public int failureCount;

    public boolean matches(String event) {
        if (!enabled || event == null) return false;
        if (events.isEmpty() || events.contains("*")) return true;
        return events.contains(event);
    }

    public JSONObject toJson() throws Exception {
        return toJson(false);
    }

    public JSONObject toJson(boolean includeSecret) throws Exception {
        JSONObject json = new JSONObject();
        json.put("id", id);
        json.put("name", name);
        json.put("url", url);
        if (includeSecret && secretEncrypted != null && !secretEncrypted.isEmpty()) {
            json.put("secretEncrypted", secretEncrypted);
        }
        json.put("hasSecret", hasSecret());
        json.put("enabled", enabled);
        json.put("method", method);
        json.put("headersJson", sanitizeHeadersJson(headersJson));
        json.put("timeoutSeconds", timeoutSeconds);
        json.put("maxAttempts", maxAttempts);
        JSONArray array = new JSONArray();
        for (String event : events) array.put(event);
        json.put("events", array);
        json.put("createdAt", createdAt);
        json.put("lastDeliveryAt", lastDeliveryAt);
        json.put("lastStatus", lastStatus);
        json.put("lastError", lastError);
        json.put("failureCount", failureCount);
        return json;
    }


    public boolean hasSecret() {
        return (secret != null && !secret.isEmpty())
                || (secretEncrypted != null && !secretEncrypted.isEmpty());
    }

    private static String sanitizeHeadersJson(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        try {
            JSONObject in = new JSONObject(raw);
            JSONObject out = new JSONObject();
            java.util.Iterator<String> keys = in.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                String v = in.optString(k, "");
                String lk = k.toLowerCase();
                if (lk.contains("authorization") || lk.contains("secret") || lk.contains("token") || lk.contains("cookie") || lk.contains("api-key") || lk.contains("apikey")) {
                    out.put(k, "[redacted]");
                } else {
                    out.put(k, v);
                }
            }
            return out.toString();
        } catch (Exception e) {
            return "";
        }
    }
    public static WebhookConfig fromJson(JSONObject json) {
        WebhookConfig config = new WebhookConfig();
        config.id = json.optString("id", "");
        config.name = json.optString("name", "");
        config.url = json.optString("url", "");
        config.secretEncrypted = json.optString("secretEncrypted", "");
        // Legacy files may still hold plaintext; keep it only in memory so the
        // store can migrate it into Keystore ciphertext on the next save.
        config.secret = config.secretEncrypted.isEmpty() ? json.optString("secret", "") : "";
        config.enabled = json.optBoolean("enabled", true);
        config.method = json.optString("method", "POST");
        if (config.method.trim().isEmpty()) config.method = "POST";
        config.headersJson = json.optString("headersJson", "");
        config.timeoutSeconds = Math.max(1, Math.min(60, json.optInt("timeoutSeconds", 12)));
        config.maxAttempts = Math.max(1, Math.min(5, json.optInt("maxAttempts", 3)));
        JSONArray array = json.optJSONArray("events");
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                String event = array.optString(i, "");
                if (!event.isEmpty()) config.events.add(event);
            }
        }
        config.createdAt = json.optLong("createdAt", 0);
        config.lastDeliveryAt = json.optLong("lastDeliveryAt", 0);
        config.lastStatus = json.optString("lastStatus", "");
        config.lastError = json.optString("lastError", "");
        config.failureCount = json.optInt("failureCount", 0);
        return config;
    }

    public static WebhookConfig copy(WebhookConfig source) {
        WebhookConfig copy = new WebhookConfig();
        copy.id = source.id;
        copy.name = source.name;
        copy.url = source.url;
        copy.secret = source.secret;
        copy.secretEncrypted = source.secretEncrypted;
        copy.enabled = source.enabled;
        copy.method = source.method;
        copy.headersJson = source.headersJson;
        copy.timeoutSeconds = source.timeoutSeconds;
        copy.maxAttempts = source.maxAttempts;
        copy.events.addAll(source.events);
        copy.createdAt = source.createdAt;
        copy.lastDeliveryAt = source.lastDeliveryAt;
        copy.lastStatus = source.lastStatus;
        copy.lastError = source.lastError;
        copy.failureCount = source.failureCount;
        return copy;
    }
}
