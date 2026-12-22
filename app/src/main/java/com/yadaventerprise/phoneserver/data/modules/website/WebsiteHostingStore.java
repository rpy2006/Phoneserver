package com.yadaventerprise.phoneserver.data.modules.website;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Encrypted, app-private site catalogue, configuration and access history. */
public final class WebsiteHostingStore {

    private static volatile WebsiteHostingStore instance;
    private final File configFile;
    private final File sitesFile;
    private final File logFile;
    private final Object configLock = new Object();
    private final Object sitesLock = new Object();
    private final Object logLock = new Object();

    private WebsiteHostingStore(File dir) {
        StorageLayout.ensure(dir);
        SecurityPaths.restrict(dir);
        this.configFile = new File(dir, "website-hosting-config.json");
        this.sitesFile = new File(dir, "website-hosting-sites.json");
        this.logFile = new File(dir, "website-hosting-access.json");
    }

    public static WebsiteHostingStore get(Context context) {
        if (instance == null) {
            synchronized (WebsiteHostingStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "modules");
                    instance = new WebsiteHostingStore(dir);
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public WebsiteHostingConfig getConfig() {
        synchronized (configLock) {
            try {
                return WebsiteHostingConfig.fromJson(JsonStorage.readJson(configFile));
            } catch (Exception ignored) {
                return new WebsiteHostingConfig();
            }
        }
    }

    public void saveConfig(WebsiteHostingConfig config) throws Exception {
        if (config == null) return;
        synchronized (configLock) {
            JsonStorage.writeJsonAtomic(configFile, config.toJson(), true);
            SecurityPaths.restrict(configFile);
        }
    }

    public List<HostedSite> sites() {
        synchronized (sitesLock) {
            List<HostedSite> out = new ArrayList<>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(sitesFile);
                for (int i = 0; i < arr.length(); i++) {
                    HostedSite site = HostedSite.fromJson(arr.optJSONObject(i));
                    if (site != null) out.add(site);
                }
            } catch (Exception ignored) {
            }
            return out;
        }
    }

    public HostedSite getSite(String id) {
        if (id == null) return null;
        synchronized (sitesLock) {
            for (HostedSite site : sites()) {
                if (site.id.equals(id)) return site;
            }
            return null;
        }
    }

    public HostedSite findBySlug(String slug) {
        if (slug == null) return null;
        String normalized = WebsiteHostingPolicy.normalizeSlug(slug);
        if (normalized.isEmpty()) return null;
        synchronized (sitesLock) {
            for (HostedSite site : sites()) {
                if (site.slug.equals(normalized)) return site;
            }
            return null;
        }
    }

    /** Saves or updates a site, returning false when the slug or site cap conflicts. */
    public boolean saveSite(HostedSite site, boolean creating) throws Exception {
        if (site == null || site.id.isEmpty() || !WebsiteHostingPolicy.isValidSlug(site.slug)) return false;
        synchronized (sitesLock) {
            List<HostedSite> all = sites();
            boolean found = false;
            for (int i = 0; i < all.size(); i++) {
                HostedSite existing = all.get(i);
                if (existing.id.equals(site.id)) {
                    if (!existing.slug.equals(site.slug) && findBySlugRaw(all, site.slug) != null) return false;
                    all.set(i, HostedSite.copy(site));
                    found = true;
                    break;
                }
            }
            if (!found) {
                if (creating && (all.size() >= getConfig().maxSites || findBySlugRaw(all, site.slug) != null)) {
                    return false;
                }
                all.add(HostedSite.copy(site));
            }
            persistSites(all);
            return true;
        }
    }

    public void deleteSite(String id) throws Exception {
        if (id == null) return;
        synchronized (sitesLock) {
            List<HostedSite> all = sites();
            JSONArray arr = new JSONArray();
            boolean changed = false;
            for (HostedSite site : all) {
                if (site.id.equals(id)) changed = true;
                else arr.put(site.toJson());
            }
            if (changed) {
                JsonStorage.writeJsonArrayAtomic(sitesFile, arr, true);
                SecurityPaths.restrict(sitesFile);
            }
        }
    }

    public List<WebsiteAccessEntry> accessLog(int limit) {
        int max = Math.max(1, Math.min(WebsiteHostingConfig.MAX_LOG, limit));
        synchronized (logLock) {
            List<WebsiteAccessEntry> out = new ArrayList<>();
            try {
                JSONArray arr = JsonStorage.readJsonArray(logFile);
                int start = Math.max(0, arr.length() - max);
                for (int i = start; i < arr.length(); i++) {
                    WebsiteAccessEntry entry = WebsiteAccessEntry.fromJson(arr.optJSONObject(i));
                    if (entry != null) out.add(entry);
                }
            } catch (Exception ignored) {
            }
            out.sort((a, b) -> Long.compare(b.time, a.time));
            return out;
        }
    }

    public void append(WebsiteAccessEntry entry, int maxLog) throws Exception {
        if (entry == null) return;
        int cap = Math.max(WebsiteHostingConfig.MIN_LOG,
                Math.min(WebsiteHostingConfig.MAX_LOG, maxLog));
        synchronized (logLock) {
            JSONArray arr = JsonStorage.readJsonArray(logFile);
            arr.put(entry.toJson());
            if (arr.length() > cap) {
                JSONArray trimmed = new JSONArray();
                for (int i = arr.length() - cap; i < arr.length(); i++) trimmed.put(arr.opt(i));
                arr = trimmed;
            }
            JsonStorage.writeJsonArrayAtomic(logFile, arr, true);
            SecurityPaths.restrict(logFile);
        }
    }

    public void clearLog() throws Exception {
        synchronized (logLock) {
            JsonStorage.writeJsonArrayAtomic(logFile, new JSONArray(), true);
            SecurityPaths.restrict(logFile);
        }
    }

    private static HostedSite findBySlugRaw(List<HostedSite> all, String slug) {
        for (HostedSite site : all) {
            if (site.slug.equals(slug)) return site;
        }
        return null;
    }

    private void persistSites(List<HostedSite> all) throws Exception {
        JSONArray arr = new JSONArray();
        for (HostedSite site : all) arr.put(site.toJson());
        JsonStorage.writeJsonArrayAtomic(sitesFile, arr, true);
        SecurityPaths.restrict(sitesFile);
    }
}
