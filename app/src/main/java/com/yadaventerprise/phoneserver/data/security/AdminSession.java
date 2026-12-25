package com.yadaventerprise.phoneserver.data.security;

import org.json.JSONObject;

public final class AdminSession {
    public String id = "";
    public String tokenHash = "";
    public String csrfToken = "";
    public long createdAt;
    public long expiresAt;
    public long lastSeenAt;
    public String ip = "";
    public String userAgent = "";
    public boolean revoked;

    public boolean isExpired(long now) {
        return expiresAt > 0 && now >= expiresAt;
    }

    public boolean isActive(long now, long idleTimeoutMs) {
        if (revoked || isExpired(now)) return false;
        return idleTimeoutMs <= 0 || lastSeenAt <= 0 || (now - lastSeenAt) <= idleTimeoutMs;
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("id", id);
            json.put("tokenHash", tokenHash);
            json.put("csrfToken", csrfToken);
            json.put("createdAt", createdAt);
            json.put("expiresAt", expiresAt);
            json.put("lastSeenAt", lastSeenAt);
            json.put("ip", ip);
            json.put("userAgent", userAgent);
            json.put("revoked", revoked);
        } catch (Exception ignored) {
        }
        return json;
    }

    public static AdminSession fromJson(JSONObject json) {
        AdminSession s = new AdminSession();
        if (json == null) return s;
        s.id = json.optString("id", "");
        s.tokenHash = json.optString("tokenHash", "");
        s.csrfToken = json.optString("csrfToken", "");
        s.createdAt = json.optLong("createdAt", 0);
        s.expiresAt = json.optLong("expiresAt", 0);
        s.lastSeenAt = json.optLong("lastSeenAt", 0);
        s.ip = json.optString("ip", "");
        s.userAgent = json.optString("userAgent", "");
        s.revoked = json.optBoolean("revoked", false);
        return s;
    }

    public AdminSession copy() {
        AdminSession c = new AdminSession();
        c.id = id;
        c.tokenHash = tokenHash;
        c.csrfToken = csrfToken;
        c.createdAt = createdAt;
        c.expiresAt = expiresAt;
        c.lastSeenAt = lastSeenAt;
        c.ip = ip;
        c.userAgent = userAgent;
        c.revoked = revoked;
        return c;
    }
}
