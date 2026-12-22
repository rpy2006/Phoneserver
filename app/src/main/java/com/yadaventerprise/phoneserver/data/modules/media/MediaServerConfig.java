package com.yadaventerprise.phoneserver.data.modules.media;

import java.security.SecureRandom;
import org.json.JSONObject;

/** Policy and signing secret for the Media Server. Stored encrypted at rest. */
public final class MediaServerConfig {

    public static final int MIN_ITEMS = 50;
    public static final int MAX_ITEMS = 5000;
    public static final int MIN_PLAYLISTS = 1;
    public static final int MAX_PLAYLISTS = 100;
    public static final int MIN_HISTORY = 20;
    public static final int MAX_HISTORY = 300;
    public static final int MIN_TICKET_SECONDS = 60;
    public static final int MAX_TICKET_SECONDS = 900;

    public boolean enabled = true;
    /** Empty means all projects visible to the caller; otherwise one project. */
    public String projectId = "";
    public int maxItems = 1000;
    public int maxPlaylists = 50;
    public int maxHistory = 100;
    public int ticketTtlSeconds = 600;
    public String signingSecret = "";

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("enabled", enabled);
            json.put("projectId", projectId);
            json.put("maxItems", maxItems);
            json.put("maxPlaylists", maxPlaylists);
            json.put("maxHistory", maxHistory);
            json.put("ticketTtlSeconds", ticketTtlSeconds);
            json.put("signingSecret", signingSecret);
        } catch (Exception ignored) {
        }
        return json;
    }

    public static MediaServerConfig fromJson(JSONObject json) {
        MediaServerConfig config = new MediaServerConfig();
        if (json == null) return config;
        config.enabled = json.optBoolean("enabled", true);
        config.projectId = MediaServerPolicy.sanitizeId(json.optString("projectId"));
        config.maxItems = Math.max(MIN_ITEMS, Math.min(MAX_ITEMS, json.optInt("maxItems", 1000)));
        config.maxPlaylists = Math.max(MIN_PLAYLISTS,
                Math.min(MAX_PLAYLISTS, json.optInt("maxPlaylists", 50)));
        config.maxHistory = Math.max(MIN_HISTORY, Math.min(MAX_HISTORY, json.optInt("maxHistory", 100)));
        config.ticketTtlSeconds = Math.max(MIN_TICKET_SECONDS,
                Math.min(MAX_TICKET_SECONDS, json.optInt("ticketTtlSeconds", 600)));
        config.signingSecret = MediaServerPolicy.sanitizeSecret(json.optString("signingSecret"));
        if (config.signingSecret.isEmpty()) config.signingSecret = generateSecret();
        return config;
    }

    /** API-visible view; the signing secret is never exposed over HTTP. */
    public JSONObject publicJson() {
        JSONObject json = toJson();
        try {
            json.remove("signingSecret");
            json.put("signingConfigured", !signingSecret.isEmpty());
        } catch (Exception ignored) {
        }
        return json;
    }

    public static MediaServerConfig copy(MediaServerConfig other) {
        return fromJson(other == null ? null : other.toJson());
    }

    public static String generateSecret() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) out.append(String.format("%02x", b & 0xff));
        return out.toString();
    }
}
