package com.yadaventerprise.phoneserver.data.modules.website;

import org.json.JSONObject;

/** Global policy for the managed multi-site hosting surface. */
public final class WebsiteHostingConfig {

    public static final int MIN_SITES = 1;
    public static final int MAX_SITES = 32;
    public static final int MIN_ASSET_BYTES = 4096;
    public static final int MAX_ASSET_BYTES = 1024 * 1024;
    public static final int DEFAULT_ASSET_BYTES = 256 * 1024;
    public static final int MIN_LOG = 20;
    public static final int MAX_LOG = 300;

    /** Legacy "/" and website-asset serving stay active until multi-site is enabled. */
    public boolean enabled = false;
    public String defaultSiteId = "";
    public int maxSites = 12;
    public int maxAssetBytes = DEFAULT_ASSET_BYTES;
    public int maxLog = 100;

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("enabled", enabled);
            json.put("defaultSiteId", defaultSiteId);
            json.put("maxSites", maxSites);
            json.put("maxAssetBytes", maxAssetBytes);
            json.put("maxLog", maxLog);
            json.put("urlPrefix", "/sites/{slug}/");
        } catch (Exception ignored) {
        }
        return json;
    }

    public static WebsiteHostingConfig fromJson(JSONObject json) {
        WebsiteHostingConfig config = new WebsiteHostingConfig();
        if (json == null) return config;
        config.enabled = json.optBoolean("enabled", false);
        config.defaultSiteId = WebsiteHostingPolicy.sanitizeId(json.optString("defaultSiteId"));
        config.maxSites = Math.max(MIN_SITES, Math.min(MAX_SITES, json.optInt("maxSites", 12)));
        config.maxAssetBytes = Math.max(MIN_ASSET_BYTES,
                Math.min(MAX_ASSET_BYTES, json.optInt("maxAssetBytes", DEFAULT_ASSET_BYTES)));
        config.maxLog = Math.max(MIN_LOG, Math.min(MAX_LOG, json.optInt("maxLog", 100)));
        return config;
    }

    public static WebsiteHostingConfig copy(WebsiteHostingConfig other) {
        return fromJson(other == null ? null : other.toJson());
    }
}
