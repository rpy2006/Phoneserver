package com.yadaventerprise.phoneserver.data.modules.website;

import org.json.JSONObject;

/** Metadata for one managed static website under <websiteDir>/sites/<slug>/. */
public final class HostedSite {

    public String id = "";
    public String slug = "";
    public String name = "";
    public String visibility = WebsiteHostingPolicy.VISIBILITY_PUBLIC;
    public boolean enabled = true;
    public long createdAt;
    public long updatedAt;
    public long requestCount;

    public static HostedSite create(String id, long now, String slug, String name, String visibility) {
        HostedSite site = new HostedSite();
        site.id = WebsiteHostingPolicy.sanitizeId(id);
        site.slug = WebsiteHostingPolicy.normalizeSlug(slug);
        site.name = WebsiteHostingPolicy.sanitizeName(name, 80);
        site.visibility = WebsiteHostingPolicy.normalizeVisibility(visibility);
        if (site.visibility.isEmpty()) site.visibility = WebsiteHostingPolicy.VISIBILITY_PUBLIC;
        site.createdAt = now;
        site.updatedAt = now;
        return site;
    }

    public String urlPath() {
        return "/sites/" + slug + "/";
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("id", id);
            json.put("slug", slug);
            json.put("name", name);
            json.put("visibility", visibility);
            json.put("enabled", enabled);
            json.put("createdAt", createdAt);
            json.put("updatedAt", updatedAt);
            json.put("requestCount", requestCount);
            json.put("urlPath", urlPath());
        } catch (Exception ignored) {
        }
        return json;
    }

    public static HostedSite fromJson(JSONObject json) {
        if (json == null) return null;
        HostedSite site = new HostedSite();
        site.id = WebsiteHostingPolicy.sanitizeId(json.optString("id"));
        site.slug = WebsiteHostingPolicy.normalizeSlug(json.optString("slug"));
        site.name = WebsiteHostingPolicy.sanitizeName(json.optString("name"), 80);
        site.visibility = WebsiteHostingPolicy.normalizeVisibility(json.optString("visibility"));
        if (site.visibility.isEmpty()) site.visibility = WebsiteHostingPolicy.VISIBILITY_PUBLIC;
        site.enabled = json.optBoolean("enabled", true);
        site.createdAt = json.optLong("createdAt");
        site.updatedAt = json.optLong("updatedAt");
        site.requestCount = Math.max(0, json.optLong("requestCount"));
        return site.id.isEmpty() || site.slug.isEmpty() ? null : site;
    }

    public static HostedSite copy(HostedSite other) {
        return fromJson(other == null ? null : other.toJson());
    }
}
