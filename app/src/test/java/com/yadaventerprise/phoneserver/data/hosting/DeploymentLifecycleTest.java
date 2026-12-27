package com.yadaventerprise.phoneserver.data.hosting;

import static org.junit.Assert.*;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.modules.website.HostedSite;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingPolicy;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingStore;
import com.yadaventerprise.phoneserver.data.security.InMemorySecretBox;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Robolectric integration coverage for static hosting, cancellation, recovery and proxy opt-in. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class DeploymentLifecycleTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private Context context;
    private DeploymentStorage storage;
    private DeploymentManager manager;

    @Before
    public void setUp() throws Exception {
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.newFolder("data"));
        ContentStore.setPassword(context, "");
        ContentStore.setAllowRemoteAccess(context, true);
        DeploymentRecoveryManager.reset();
        WebsiteHostingStore.reset();
        storage = new DeploymentStorage(new File(context.getFilesDir(), "hosting"),
                new InMemorySecretBox());
        DeploymentStorage.setInstanceForTests(storage);
        manager = new DeploymentManager(context, storage, DeploymentLogger.forContext(context));
        WebsiteHostingConfigHelper.enableHosting();
    }

    @Test
    public void publishesStaticSiteThroughExistingHttpServerWithoutHiddenFiles() throws Exception {
        DeploymentConfig config = savedConfig("dpl_static", 19020);
        config.visibility = "public";
        config.framework = "Static HTML/CSS/JS";
        File source = tmp.newFolder("static-src");
        write(source, "index.html", "<h1>Deployed</h1>");
        write(source, "app.js", "console.log('ok');");
        write(source, ".env", "SECRET=DO_NOT_PUBLISH");
        write(source, ".git/config", "private");
        write(source, "notes.txt", "only allowed web assets are copied");

        assertTrue(WebsiteHostingPolicy.isAllowedAssetPath("index.html"));
        publishStatic(config, source);

        assertEquals("status=" + storage.get(config.id).status
                        + " error=" + storage.get(config.id).lastError,
                DeploymentStatus.RUNNING, storage.get(config.id).status);
        HostedSite site = WebsiteHostingStore.get(context).findBySlug(config.hostedSiteSlug);
        assertNotNull(site);
        assertTrue(site.enabled);
        assertEquals("public", site.visibility);

        File root = com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingService
                .siteRoot(context, site);
        assertNotNull(root);
        assertTrue("source=" + java.util.Arrays.toString(source.listFiles())
                        + " root=" + java.util.Arrays.toString(root.listFiles()),
                new File(root, "index.html").isFile());
        assertTrue(new File(root, "app.js").isFile());
        assertFalse("hidden files must never be published", new File(root, ".env").exists());
        assertFalse("git metadata must never be published", new File(root, ".git").exists());
    }

    @Test
    public void mapsVisibilityAndProtectsPrivateStaticSites() throws Exception {
        assertEquals("public", DeploymentManager.mapVisibility("unlisted"));
        assertEquals("password", DeploymentManager.mapVisibility("password"));
        assertEquals("private", DeploymentManager.mapVisibility("private"));

        DeploymentConfig config = savedConfig("dpl_private", 19021);
        config.visibility = "private";
        File source = tmp.newFolder("private-src");
        write(source, "index.html", "<h1>Private</h1>");
        publishStatic(config, source);

        HostedSite site = WebsiteHostingStore.get(context).findBySlug(config.hostedSiteSlug);
        assertNotNull(site);
        assertEquals("private", site.visibility);
    }

    @Test
    public void cancelsInFlightDeploymentAndRecordsTransition() throws Exception {
        DeploymentConfig config = savedConfig("dpl_cancel", 19022);
        manager.cancel(config.id);
        DeploymentConfig after = storage.get(config.id);
        assertEquals(DeploymentStatus.CANCELLED, after.status);
        assertTrue(storage.events(config.id).toString().contains("Cancelled by user"));
    }

    @Test
    public void recoversInterruptedDeploymentsAndDeadBackendsAfterRestart() throws Exception {
        DeploymentConfig interrupted = savedConfig("dpl_interrupted", 19023);
        assertTrue("initial transition failed",
                storage.transition(interrupted.id, DeploymentStatus.DOWNLOADING, "Fetching"));

        DeploymentConfig deadBackend = savedConfig("dpl_backend", 19024);
        deadBackend.projectKind = "BACKEND";
        deadBackend.runtime = "nodejs";
        deadBackend.startCommand = "npm run start";
        deadBackend.status = DeploymentStatus.RUNNING;
        storage.save(deadBackend, false);

        DeploymentConfig staticSite = savedConfig("dpl_ok", 19025);
        staticSite.projectKind = "STATIC";
        staticSite.status = DeploymentStatus.RUNNING;
        staticSite.hostedSiteSlug = "gh-ok123456";
        storage.save(staticSite, false);

        DeploymentRecoveryManager.reset();
        assertEquals(3, DeploymentRecoveryManager.get(context).recover());

        assertEquals(DeploymentStatus.STOPPED, storage.get(interrupted.id).status);
        assertEquals(DeploymentStatus.STOPPED, storage.get(deadBackend.id).status);
        assertEquals(DeploymentStatus.RUNNING, storage.get(staticSite.id).status);
        assertTrue("events=" + storage.events(interrupted.id),
                storage.events(interrupted.id).toString().contains("Interrupted by app restart"));
    }

    @Test
    public void proxyRuleIsDisabledByDefaultAndOnlyAddedOnOptIn() throws Exception {
        DeploymentConfig config = savedConfig("dpl_proxy", 19026);
        assertFalse(manager.prepareProxyRule(config, false).enabled);
        assertTrue(com.yadaventerprise.phoneserver.data.network.proxy.ProxyRuleStore
                .get(context).list().isEmpty());

        manager.prepareProxyRule(config, true);
        java.util.List<com.yadaventerprise.phoneserver.data.network.proxy.ProxyRule> rules =
                com.yadaventerprise.phoneserver.data.network.proxy.ProxyRuleStore.get(context).list();
        assertEquals(1, rules.size());
        assertEquals("127.0.0.1", rules.get(0).upstreamHost);
        assertEquals(config.internalPort, rules.get(0).upstreamPort);
        assertFalse("public reverse proxy must not be enabled by default", rules.get(0).enabled);
        manager.removeProxyRule(config);
        assertTrue(com.yadaventerprise.phoneserver.data.network.proxy.ProxyRuleStore
                .get(context).list().isEmpty());
    }

    @Test
    public void reservesServicePortsAndRejectsOccupiedInternalPorts() throws Exception {
        assertFalse(storage.isPortAvailable(8080, ""));
        assertFalse(storage.isPortAvailable(8443, ""));
        assertFalse(storage.isPortAvailable(4040, ""));
        assertFalse(storage.isPortAvailable(8090, ""));

        DeploymentConfig one = savedConfig("dpl_port_a", 19030);
        assertFalse(storage.isPortAvailable(19030, "dpl_port_b"));
        assertTrue(storage.isPortAvailable(19030, one.id));
        int allocated = storage.allocatePort();
        assertTrue(allocated >= DeploymentStorage.MIN_INTERNAL_PORT);
        assertTrue(allocated <= DeploymentStorage.MAX_INTERNAL_PORT);
        assertNotEquals(19030, allocated);
    }

    private DeploymentConfig savedConfig(String id, int port) {
        DeploymentConfig c = new DeploymentConfig();
        c.id = id;
        c.projectName = "test-site";
        c.repoUrl = "https://github.com/octocat/Hello-World";
        c.branch = "main";
        c.commitHash = "0123456789abcdef0123456789abcdef01234567";
        c.hostedSiteSlug = WebsiteHostingPolicy.normalizeSlug(
                "gh-" + id.substring(4, Math.min(id.length(), 12)));
        c.internalPort = port;
        c.status = DeploymentStatus.QUEUED;
        c.env.put("API_SECRET", "TOP_SECRET_ENV_VALUE");
        assertTrue(storage.save(c, true));
        return c;
    }

    private void publishStatic(DeploymentConfig config, File source) throws Exception {
        Method method = DeploymentManager.class.getDeclaredMethod(
                "publishStatic", DeploymentConfig.class, File.class, java.util.List.class);
        method.setAccessible(true);
        method.invoke(manager, config, source, Collections.singletonList("TOP_SECRET_ENV_VALUE"));
    }

    private static void write(File dir, String relative, String content) throws Exception {
        File file = new File(dir, relative);
        if (file.getParentFile() != null) {
            assertTrue(file.getParentFile().mkdirs() || file.getParentFile().isDirectory());
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static final class WebsiteHostingConfigHelper {
        static void enableHosting() throws Exception {
            WebsiteHostingStore store = WebsiteHostingStore.get(RuntimeEnvironment.getApplication());
            com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingConfig cfg =
                    store.getConfig();
            cfg.enabled = true;
            store.saveConfig(cfg);
        }

        static String slug(String id) {
            return com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingPolicy
                    .normalizeSlug("gh-" + id.substring(4, 12));
        }
    }
}
