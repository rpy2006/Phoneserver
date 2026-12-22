package com.yadaventerprise.phoneserver.data.modules.website;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class WebsiteHostingModuleTest {

    @Before
    public void setUp() throws Exception {
        WebsiteHostingStore.reset();
        WebsiteHostingStore store = WebsiteHostingStore.get(RuntimeEnvironment.getApplication());
        WebsiteHostingConfig config = store.getConfig();
        config.enabled = true;
        store.saveConfig(config);
        for (HostedSite site : store.sites()) {
            WebsiteHostingService.deleteSite(RuntimeEnvironment.getApplication(), site.id);
        }
        store.clearLog();
    }

    @Test
    public void policyRejectsUnsafeSlugsAndAssetPaths() {
        assertEquals("my-site-2", WebsiteHostingPolicy.normalizeSlug("  MY-Site-2 "));
        assertTrue(WebsiteHostingPolicy.isValidSlug("a"));
        assertFalse(WebsiteHostingPolicy.isValidSlug("-bad"));
        assertFalse(WebsiteHostingPolicy.isValidSlug("../etc"));
        assertFalse(WebsiteHostingPolicy.isValidSlug("a".repeat(40)));

        assertEquals("index.html", WebsiteHostingPolicy.normalizeAssetPath(""));
        assertEquals("css/site.css", WebsiteHostingPolicy.normalizeAssetPath("/css/site.css"));
        assertNull(WebsiteHostingPolicy.normalizeAssetPath("../secret.html"));
        assertNull(WebsiteHostingPolicy.normalizeAssetPath(".git/config"));
        assertNull(WebsiteHostingPolicy.normalizeAssetPath("a\\..\\b.html"));
        assertTrue(WebsiteHostingPolicy.isAllowedAssetPath("app.js"));
        assertFalse(WebsiteHostingPolicy.isAllowedAssetPath("shell.php"));
        assertFalse(WebsiteHostingPolicy.isAllowedAssetPath("noextension"));
        assertTrue(WebsiteHostingPolicy.contentSecurityPolicy().contains("connect-src 'none'"));
        assertTrue(WebsiteHostingPolicy.contentSecurityPolicy().contains("form-action 'none'"));
    }

    @Test
    public void configClampsBoundsAndRoundTrips() throws Exception {
        WebsiteHostingConfig config = WebsiteHostingConfig.fromJson(new JSONObject()
                .put("enabled", true)
                .put("maxSites", 999)
                .put("maxAssetBytes", 1)
                .put("maxLog", 9999));
        assertTrue(config.enabled);
        assertEquals(WebsiteHostingConfig.MAX_SITES, config.maxSites);
        assertEquals(WebsiteHostingConfig.MIN_ASSET_BYTES, config.maxAssetBytes);
        assertEquals(WebsiteHostingConfig.MAX_LOG, config.maxLog);
        assertEquals(config.maxSites, WebsiteHostingConfig.copy(config).maxSites);
    }

    @Test
    public void createsSiteWithEscapedStarterPageAndRejectsDuplicateSlug() throws Exception {
        HostedSite site = WebsiteHostingService.createSite(
                RuntimeEnvironment.getApplication(), "Landing", "<b>Hello</b>", "public");
        assertEquals("landing", site.slug);
        assertFalse(site.name.contains("<b>"));
        assertEquals("/sites/landing/", site.urlPath());
        File root = WebsiteHostingService.siteRoot(RuntimeEnvironment.getApplication(), site);
        assertNotNull(root);
        File index = WebsiteHostingService.resolveAsset(
                RuntimeEnvironment.getApplication(), site, "index.html");
        assertNotNull(index);
        assertTrue(index.exists());
        String html = new String(java.nio.file.Files.readAllBytes(index.toPath()), StandardCharsets.UTF_8);
        assertTrue(html.contains("<h1>Hello</h1>"));
        assertFalse(html.contains("<b>Hello</b>"));
        assertEquals("&lt;b&gt;Hi&lt;/b&gt;", WebsiteHostingPolicy.escapeHtml("<b>Hi</b>"));
        assertEquals(1, WebsiteHostingService.listAssets(RuntimeEnvironment.getApplication(), site).length());

        try {
            WebsiteHostingService.createSite(RuntimeEnvironment.getApplication(), "landing", "Dup", "public");
            org.junit.Assert.fail("duplicate slug should be rejected");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("already exists"));
        }
    }

    @Test
    public void assetWritesResolveSafelyAndTraversalIsBlocked() throws Exception {
        HostedSite site = WebsiteHostingService.createSite(
                RuntimeEnvironment.getApplication(), "assets", "Assets", WebsiteHostingPolicy.VISIBILITY_PRIVATE);
        WebsiteHostingService.writeAsset(RuntimeEnvironment.getApplication(), site,
                "css/site.css", "body{color:#2e7d32}".getBytes(StandardCharsets.UTF_8));
        File css = WebsiteHostingService.resolveAsset(
                RuntimeEnvironment.getApplication(), site, "css/site.css");
        assertNotNull(css);
        assertTrue(css.exists());
        assertEquals(2, WebsiteHostingService.listAssets(RuntimeEnvironment.getApplication(), site).length());

        assertNull(WebsiteHostingService.resolveAsset(
                RuntimeEnvironment.getApplication(), site, "../../secret.html"));
        assertNull(WebsiteHostingService.resolveAsset(
                RuntimeEnvironment.getApplication(), site, "css/../../secret.js"));
        try {
            WebsiteHostingService.writeAsset(RuntimeEnvironment.getApplication(), site,
                    "../escape.html", "x".getBytes(StandardCharsets.UTF_8));
            org.junit.Assert.fail("traversal should be rejected");
        } catch (IllegalArgumentException expected) {
        }
        try {
            WebsiteHostingService.writeAsset(RuntimeEnvironment.getApplication(), site,
                    "big.js", new byte[WebsiteHostingConfig.MAX_ASSET_BYTES + 1]);
            org.junit.Assert.fail("oversized asset should be rejected");
        } catch (IllegalArgumentException expected) {
        }
        try {
            WebsiteHostingService.deleteAsset(RuntimeEnvironment.getApplication(), site, "index.html");
            org.junit.Assert.fail("index.html should be protected");
        } catch (IllegalArgumentException expected) {
        }
        WebsiteHostingService.deleteAsset(RuntimeEnvironment.getApplication(), site, "css/site.css");
        assertFalse(css.exists());
    }

    @Test
    public void storeTracksSitesAndRedactedAccessLog() throws Exception {
        WebsiteHostingStore store = WebsiteHostingStore.get(RuntimeEnvironment.getApplication());
        HostedSite site = WebsiteHostingService.createSite(
                RuntimeEnvironment.getApplication(), "blog", "Blog", "public");
        assertNotNull(store.findBySlug("blog"));
        assertNotNull(store.getSite(site.id));
        WebsiteHostingConfig config = store.getConfig();
        config.defaultSiteId = site.id;
        store.saveConfig(config);
        assertEquals(site.id, store.getConfig().defaultSiteId);

        for (int i = 0; i < WebsiteHostingConfig.MIN_LOG + 5; i++) {
            store.append(WebsiteAccessEntry.create(i, site, "index.html", 200, "served"),
                    WebsiteHostingConfig.MIN_LOG);
        }
        List<WebsiteAccessEntry> log = store.accessLog(100);
        assertEquals(WebsiteHostingConfig.MIN_LOG, log.size());
        JSONObject first = log.get(0).toJson();
        assertFalse(first.toString().contains("127.0.0.1"));
        assertEquals(200, first.optInt("status"));
        store.clearLog();
        assertTrue(store.accessLog(10).isEmpty());

        WebsiteHostingService.deleteSite(RuntimeEnvironment.getApplication(), site.id);
        assertNull(store.findBySlug("blog"));
        assertEquals("", store.getConfig().defaultSiteId);
    }
}
