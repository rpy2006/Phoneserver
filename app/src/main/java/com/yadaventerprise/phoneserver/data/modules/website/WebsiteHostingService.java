package com.yadaventerprise.phoneserver.data.modules.website;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.AtomicFile;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.security.PathGuard;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** File operations for managed sites, confined to the existing website folder. */
public final class WebsiteHostingService {

    public static final int MAX_ASSETS_PER_SITE = 100;
    private static final int MAX_DELETE_DEPTH = 8;

    private WebsiteHostingService() {
    }

    public static File sitesRoot(Context context) {
        File dir = new File(ContentStore.getWebsiteDir(context), "sites");
        StorageLayout.ensure(dir);
        SecurityPaths.restrict(dir);
        return dir;
    }

    /** Canonical site root; null when the slug escapes the managed folder. */
    public static File siteRoot(Context context, HostedSite site) {
        if (site == null || !WebsiteHostingPolicy.isValidSlug(site.slug)) return null;
        return PathGuard.safeResolve(sitesRoot(context), site.slug);
    }

    public static HostedSite createSite(Context context, String slug, String name, String visibility)
            throws Exception {
        Context app = context.getApplicationContext();
        String normalized = WebsiteHostingPolicy.normalizeSlug(slug);
        if (normalized.isEmpty()) throw new IllegalArgumentException("invalid site slug");
        String vis = WebsiteHostingPolicy.normalizeVisibility(visibility);
        if (vis.isEmpty()) throw new IllegalArgumentException("invalid visibility");
        WebsiteHostingStore store = WebsiteHostingStore.get(app);
        if (store.findBySlug(normalized) != null) {
            throw new IllegalStateException("a site with that slug already exists");
        }
        HostedSite site = HostedSite.create(StorageLayout.generateId(), System.currentTimeMillis(),
                normalized, name, vis);
        File root = siteRoot(app, site);
        if (root == null) throw new IllegalArgumentException("invalid site root");
        StorageLayout.ensure(root);
        SecurityPaths.restrict(root);
        writeAsset(app, site, "index.html", WebsiteHostingPolicy.starterPage(site.name));
        if (!store.saveSite(site, true)) {
            deleteDirectory(root, 0);
            throw new IllegalStateException("site limit reached");
        }
        return site;
    }

    public static void deleteSite(Context context, String id) throws Exception {
        Context app = context.getApplicationContext();
        WebsiteHostingStore store = WebsiteHostingStore.get(app);
        WebsiteHostingConfig config = store.getConfig();
        HostedSite site = store.getSite(id);
        if (site == null) return;
        File root = siteRoot(app, site);
        if (root != null && PathGuard.isInside(sitesRoot(app), root)) deleteDirectory(root, 0);
        if (config.defaultSiteId.equals(id)) {
            config.defaultSiteId = "";
            store.saveConfig(config);
        }
        store.deleteSite(id);
    }

    public static File resolveAsset(Context context, HostedSite site, String assetPath) {
        if (site == null) return null;
        String normalized = WebsiteHostingPolicy.normalizeAssetPath(assetPath);
        if (normalized == null) return null;
        File root = siteRoot(context, site);
        if (root == null) return null;
        File file = PathGuard.safeResolve(root, normalized);
        return file != null && PathGuard.isInside(root, file) ? file : null;
    }

    public static void writeAsset(Context context, HostedSite site, String assetPath, byte[] bytes)
            throws Exception {
        if (site == null || bytes == null) throw new IllegalArgumentException("invalid asset");
        WebsiteHostingConfig config = WebsiteHostingStore.get(context.getApplicationContext()).getConfig();
        if (bytes.length > config.maxAssetBytes) {
            throw new IllegalArgumentException("asset exceeds the configured size limit");
        }
        File file = resolveAsset(context, site, assetPath);
        if (file == null) throw new IllegalArgumentException("invalid asset path or extension");
        File root = siteRoot(context, site);
        if (listAssets(context, site).length() >= MAX_ASSETS_PER_SITE && !file.exists()) {
            throw new IllegalStateException("asset limit reached for this site");
        }
        File parent = file.getParentFile();
        if (parent != null) {
            StorageLayout.ensure(parent);
            SecurityPaths.restrict(parent);
        }
        File tmp = AtomicFile.tempFile(file, "site");
        try (OutputStream out = new FileOutputStream(tmp)) {
            out.write(bytes);
            out.flush();
        }
        AtomicFile.publish(tmp, file);
        SecurityPaths.restrict(file);
    }

    public static void deleteAsset(Context context, HostedSite site, String assetPath) throws Exception {
        File file = resolveAsset(context, site, assetPath);
        File root = siteRoot(context, site);
        if (file == null || root == null || !PathGuard.isInside(root, file)) {
            throw new IllegalArgumentException("invalid asset path");
        }
        if ("index.html".equals(file.getName())) throw new IllegalArgumentException("cannot delete index.html");
        if (file.exists() && !file.delete()) throw new IOException("could not delete asset");
    }

    public static JSONArray listAssets(Context context, HostedSite site) throws Exception {
        JSONArray arr = new JSONArray();
        File root = siteRoot(context, site);
        if (root == null || !root.exists()) return arr;
        collectAssets(root, root, arr, 0);
        return arr;
    }

    private static void collectAssets(File root, File dir, JSONArray arr, int depth) throws Exception {
        if (depth > MAX_DELETE_DEPTH) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        java.util.Arrays.sort(children, java.util.Comparator.comparing(File::getName));
        for (File child : children) {
            String name = child.getName();
            if (child.isDirectory()) {
                if (name.startsWith(".")) continue;
                collectAssets(root, child, arr, depth + 1);
            } else if (child.isFile() && !name.startsWith(".")) {
                String rootPath = root.getAbsolutePath();
                String childPath = child.getAbsolutePath();
                if (!childPath.startsWith(rootPath + File.separator)) continue;
                String relative = childPath.substring(rootPath.length() + 1)
                        .replace(File.separatorChar, '/');
                if (!WebsiteHostingPolicy.isAllowedAssetPath(relative)) continue;
                JSONObject item = new JSONObject();
                item.put("path", relative);
                item.put("sizeBytes", child.length());
                item.put("mime", WebsiteHostingPolicy.mimeFor(relative));
                arr.put(item);
            }
        }
    }

    public static void recordAccess(Context context, HostedSite site, String path,
                                    int status, String reason) {
        try {
            WebsiteHostingStore store = WebsiteHostingStore.get(context.getApplicationContext());
            WebsiteAccessEntry entry = WebsiteAccessEntry.create(
                    System.currentTimeMillis(), site, path, status, reason);
            store.append(entry, store.getConfig().maxLog);
            if (status >= 200 && status < 300) {
                HostedSite latest = store.getSite(site.id);
                if (latest != null) {
                    latest.requestCount++;
                    store.saveSite(latest, false);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void deleteDirectory(File dir, int depth) {
        if (dir == null || !dir.exists() || depth > MAX_DELETE_DEPTH) return;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory()) deleteDirectory(child, depth + 1);
                else child.delete();
            }
        }
        dir.delete();
    }
}
