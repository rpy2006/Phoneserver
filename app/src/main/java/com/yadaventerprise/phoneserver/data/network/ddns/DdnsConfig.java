package com.yadaventerprise.phoneserver.data.network.ddns;

import org.json.JSONObject;

public class DdnsConfig {
    public boolean enabled;
    public String providerId = DdnsProviderRegistry.PROVIDER_CUSTOM;
    public String hostname = "";
    public String username = "";
    public String password = ""; // stored in encrypted JSON; never logged
    public String token = "";
    public String updateUrl = ""; // for custom provider
    public int intervalMinutes = 30;
    public String lastKnownIp = "";
    public long lastCheckedAt;
    public long lastSuccessAt;
    public String lastStatus = "Not configured";
    public String lastError = "";

    public DdnsConfig copy() {
        return fromJson(toJson());
    }

    public JSONObject toJson() {
        JSONObject j = new JSONObject();
        try {
            j.put("enabled", enabled);
            j.put("providerId", providerId == null ? "" : providerId);
            j.put("hostname", hostname == null ? "" : hostname);
            j.put("username", username == null ? "" : username);
            j.put("password", password == null ? "" : password);
            j.put("token", token == null ? "" : token);
            j.put("updateUrl", updateUrl == null ? "" : updateUrl);
            j.put("intervalMinutes", intervalMinutes);
            j.put("lastKnownIp", lastKnownIp == null ? "" : lastKnownIp);
            j.put("lastCheckedAt", lastCheckedAt);
            j.put("lastSuccessAt", lastSuccessAt);
            j.put("lastStatus", lastStatus == null ? "" : lastStatus);
            j.put("lastError", lastError == null ? "" : lastError);
        } catch (Exception ignored) {}
        return j;
    }

    public static DdnsConfig fromJson(JSONObject j) {
        DdnsConfig c = new DdnsConfig();
        if (j == null) return c;
        c.enabled = j.optBoolean("enabled", false);
        c.providerId = j.optString("providerId", DdnsProviderRegistry.PROVIDER_CUSTOM);
        c.hostname = j.optString("hostname", "").trim();
        c.username = j.optString("username", "").trim();
        c.password = j.optString("password", "");
        c.token = j.optString("token", "");
        c.updateUrl = j.optString("updateUrl", "").trim();
        c.intervalMinutes = clampInterval(j.optInt("intervalMinutes", 30));
        c.lastKnownIp = j.optString("lastKnownIp", "").trim();
        c.lastCheckedAt = j.optLong("lastCheckedAt", 0);
        c.lastSuccessAt = j.optLong("lastSuccessAt", 0);
        c.lastStatus = j.optString("lastStatus", "Not configured");
        c.lastError = j.optString("lastError", "");
        return c;
    }

    public static int clampInterval(int value) {
        if (value < 5) return 5;
        if (value > 1440) return 1440;
        return value;
    }

    public String validate() {
        if (!enabled) return null;
        if (hostname == null || hostname.trim().isEmpty()) return "Hostname is required";
        if (!isSafeHostname(hostname)) return "Hostname is invalid";
        if (providerId == null || providerId.trim().isEmpty()) return "Provider is required";
        if (DdnsProviderRegistry.PROVIDER_CUSTOM.equals(providerId)) {
            if (updateUrl == null || updateUrl.trim().isEmpty()) return "Custom update URL is required";
            if (!isSafeHttpsUrl(updateUrl)) return "Custom update URL must be a valid HTTPS URL";
        } else if (DdnsProviderRegistry.PROVIDER_DUCKDNS.equals(providerId)) {
            if (token == null || token.trim().isEmpty()) return "DuckDNS token is required";
        } else if (DdnsProviderRegistry.PROVIDER_NOIP.equals(providerId)) {
            if (username == null || username.trim().isEmpty()) return "No-IP username is required";
            if (password == null || password.trim().isEmpty()) return "No-IP password is required";
        } else {
            return "Unsupported DDNS provider";
        }
        return null;
    }

    public static boolean isSafeHostname(String value) {
        if (value == null) return false;
        String v = value.trim().toLowerCase(java.util.Locale.US);
        if (v.isEmpty() || v.length() > 253) return false;
        return v.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+");
    }

    public static boolean isSafeHttpsUrl(String value) {
        if (value == null) return false;
        String v = value.trim();
        if (v.isEmpty()) return false;
        // Braced placeholders are expanded by the provider before the request.
        // Substitute a safe value so URI parsing can validate the fixed parts.
        v = v.replace("{hostname}", "placeholder.invalid")
                .replace("{ip}", "127.0.0.1")
                .replace("{token}", "placeholder")
                .replace("{username}", "placeholder")
                .replace("{password}", "placeholder");
        try {
            java.net.URI uri = new java.net.URI(v);
            if (!"https".equalsIgnoreCase(uri.getScheme())) return false;
            String host = uri.getHost();
            if (host == null || host.trim().isEmpty()) return false;
            if (uri.getUserInfo() != null) return false;
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public JSONObject toSafeJson() {
        JSONObject j = toJson();
        try {
            if (!j.optString("password", "").isEmpty()) j.put("password", "********");
            if (!j.optString("token", "").isEmpty()) j.put("token", "********");
        } catch (Exception ignored) {
        }
        return j;
    }
}
