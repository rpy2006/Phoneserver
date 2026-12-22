package com.yadaventerprise.phoneserver.data.modules.website;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import org.json.JSONObject;

/** Redacted access record for a hosted site (never stores IPs or credentials). */
public final class WebsiteAccessEntry {

    public long time;
    public String siteId = "";
    public String slug = "";
    public String path = "";
    public int status;
    public String reason = "";

    public static WebsiteAccessEntry create(long time, HostedSite site, String path,
                                            int status, String reason) {
        WebsiteAccessEntry entry = new WebsiteAccessEntry();
        entry.time = time;
        entry.siteId = WebsiteHostingPolicy.sanitizeId(site == null ? "" : site.id);
        entry.slug = site == null ? "" : site.slug;
        entry.path = WebsiteHostingPolicy.sanitizeName(path, 180);
        entry.status = status;
        entry.reason = WebsiteHostingPolicy.sanitizeName(reason, 80);
        return entry;
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("time", time);
            json.put("siteId", siteId);
            json.put("slug", slug);
            json.put("path", path);
            json.put("status", status);
            json.put("reason", reason);
        } catch (Exception ignored) {
        }
        return json;
    }

    public static WebsiteAccessEntry fromJson(JSONObject json) {
        if (json == null) return null;
        WebsiteAccessEntry entry = new WebsiteAccessEntry();
        entry.time = json.optLong("time");
        entry.siteId = SystemLogSanitizer.sanitize(json.optString("siteId"));
        entry.slug = SystemLogSanitizer.sanitize(json.optString("slug"));
        entry.path = SystemLogSanitizer.sanitize(json.optString("path"));
        entry.status = json.optInt("status");
        entry.reason = SystemLogSanitizer.sanitize(json.optString("reason"));
        return entry;
    }
}
