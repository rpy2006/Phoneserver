package com.yadaventerprise.phoneserver.data.hosting;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.hosting.runtime.RuntimeManager;
import com.yadaventerprise.phoneserver.data.modules.website.HostedSite;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingConfig;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingPolicy;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingService;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingStore;
import com.yadaventerprise.phoneserver.data.network.proxy.ProxyRule;
import com.yadaventerprise.phoneserver.data.network.proxy.ProxyRuleStore;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.security.PathGuard;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/**
 * Orchestrates GitHub repository deployments through every lifecycle state.
 *
 * <p>Static projects are registered with the existing {@link WebsiteHostingStore} and served by
 * {@code /sites/{slug}/}. Dynamic backends require an explicitly approved command and a verified
 * Android-compatible runtime; reverse-proxy rules are only created on explicit user opt-in.
 */
public final class DeploymentManager {

    public static final int MAX_STATIC_FILES = 200;
    public static final int MAX_STATIC_FILE_BYTES = 256 * 1024;
    private static final long STARTUP_HEALTH_TIMEOUT_MS = 3000L;

    private final Context app;
    private final DeploymentStorage storage;
    private final DeploymentLogger logger;
    private final ProcessManager processes;
    private final BuildManager buildManager;
    private final ExecutorService executor =
            Executors.newSingleThreadExecutor(r -> new Thread(r, "PhoneServer-deploy"));
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private String activeDeploymentId = "";

    public DeploymentManager(Context context, DeploymentStorage storage, DeploymentLogger logger) {
        this.app = context.getApplicationContext();
        this.storage = storage;
        this.logger = logger;
        this.processes = new ProcessManager(logger);
        this.buildManager = new BuildManager(processes, logger);
    }

    public DeploymentStorage storage() {
        return storage;
    }

    public DeploymentLogger logger() {
        return logger;
    }

    public ProcessManager processes() {
        return processes;
    }

    public File releasesDir() {
        File dir = new File(storageDir(), "releases");
        StorageLayout.ensure(dir);
        SecurityPaths.restrict(dir);
        return dir;
    }

    private File storageDir() {
        return new File(app.getFilesDir(), "hosting");
    }

    /** Creates a queued deployment config; no repository is downloaded yet. */
    public DeploymentConfig create(String repoUrl, String branch, String sourceDir,
                                   String visibility, Map<String, String> env, String githubToken,
                                   boolean approved) throws Exception {
        GitRepositoryManager.Repo repo = GitRepositoryManager.parseUrl(repoUrl);
        String safeBranch = branch == null || branch.trim().isEmpty() ? "main" : branch.trim();
        if (!GitRepositoryManager.isValidBranch(safeBranch)) {
            throw new IllegalArgumentException("Invalid branch name");
        }
        String subdir = sourceDir == null ? "" : sourceDir.trim().replace('\\', '/');
        while (subdir.startsWith("/")) subdir = subdir.substring(1);
        while (subdir.endsWith("/")) subdir = subdir.substring(0, subdir.length() - 1);
        if (!subdir.isEmpty() && (subdir.contains("..") || subdir.indexOf('\\') >= 0
                || subdir.indexOf('\0') >= 0 || !subdir.matches("[A-Za-z0-9._/-]{1,160}"))) {
            throw new IllegalArgumentException("Invalid source directory");
        }
        String vis = normalizeVisibility(visibility);
        String id = "dpl_" + StorageLayout.generateId().substring(0, 16);
        int port = storage.allocatePort();
        if (port == 0) throw new IllegalStateException("No internal deployment port is available");

        DeploymentConfig config = new DeploymentConfig();
        config.id = id;
        config.projectName = repo.name;
        config.repoUrl = "https://github.com/" + repo.owner + "/" + repo.name;
        config.branch = safeBranch;
        config.sourceDir = subdir;
        config.visibility = vis;
        config.hostedSiteSlug = WebsiteHostingPolicy.normalizeSlug("gh-" + id.substring(4, 12));
        config.internalPort = port;
        config.approved = approved;
        config.status = DeploymentStatus.QUEUED;
        config.createdAt = System.currentTimeMillis();
        if (env != null) {
            for (Map.Entry<String, String> e : env.entrySet()) {
                if (DeploymentConfig.isValidEnvKey(e.getKey())) {
                    config.env.put(e.getKey(), e.getValue());
                }
            }
        }
        config.env.put("PORT", String.valueOf(port));
        // Validate credentials and commit availability before accepting the import.
        JSONObject info = GitRepositoryManager.repositoryInfo(repo, githubToken);
        config.commitHash = GitRepositoryManager.latestCommit(repo, safeBranch, githubToken);
        config.projectName = WebsiteHostingPolicy.sanitizeName(
                info.optString("fullName", repo.name), 60);
        if (!storage.save(config, true)) {
            throw new IllegalStateException("Deployment limit reached");
        }
        transition(config, DeploymentStatus.QUEUED, "Import accepted for " + repo);
        return config;
    }

    public static String normalizeVisibility(String value) {
        String v = value == null || value.trim().isEmpty() ? "public" : value.trim().toLowerCase(Locale.US);
        if (v.equals("private") || v.equals("password") || v.equals("unlisted")) return v;
        return "public";
    }

    /** Schedules a deployment on the single deployment worker. */
    public void deployAsync(String id, String githubToken) {
        if (!DeploymentStorage.isValidId(id)) return;
        synchronized (this) {
            if (activeDeploymentId.equals(id)) return;
            activeDeploymentId = id;
        }
        cancelled.set(false);
        executor.execute(() -> {
            try {
                DeploymentConfig config = storage.get(id);
                if (config != null) deployNow(config, githubToken);
            } finally {
                synchronized (this) {
                    if (activeDeploymentId.equals(id)) activeDeploymentId = "";
                }
            }
        });
    }

    public void cancel(String id) {
        if (activeDeploymentId.equals(id)) cancelled.set(true);
        processes.cancel(id);
        DeploymentConfig config = storage.get(id);
        if (config != null && config.status.isInFlight()) {
            transition(config, DeploymentStatus.CANCELLED, "Cancelled by user");
            logger.info(id, "Deployment cancelled");
        }
    }

    /** Executes the full lifecycle synchronously (also used directly by unit tests). */
    public void deployNow(DeploymentConfig config, String githubToken) {
        if (config == null || storage.get(config.id) == null) return;
        String id = config.id;
        List<String> secrets = new ArrayList<>(config.env.values());
        if (githubToken != null && !githubToken.isEmpty()) secrets.add(githubToken);
        try {
            transition(config, DeploymentStatus.DOWNLOADING, "Fetching commit " + safeSha(config.commitHash));
            GitRepositoryManager.Repo repo = GitRepositoryManager.parseUrl(config.repoUrl);
            String branch = config.branch;
            if (config.commitHash.matches("[a-fA-F0-9]{40}")) {
                // Branch ZIP is fetched; commit is recorded and pinned for the next redeploy check.
                logger.info(id, "Tracking branch " + branch + " at commit " + config.commitHash);
            }
            File work = new File(releasesDir(), id);
            if (work.exists()) deleteRecursive(work, 0);
            StorageLayout.ensure(work);
            SecurityPaths.restrict(work);
            File zip = new File(work, "source.zip");
            String zipUrl = (githubToken == null || githubToken.isEmpty())
                    ? GitRepositoryManager.publicZipUrl(repo, branch)
                    : GitRepositoryManager.authenticatedZipUrl(repo, branch);
            RepositoryDownloader.download(zipUrl, zip, githubToken,
                    (received, total) -> { }, this::isCancelled);
            checkCancelled(config);

            transition(config, DeploymentStatus.VALIDATING, "Verifying archive safety");
            File extracted = new File(work, "src");
            StorageLayout.ensure(extracted);
            File repoRoot = RepositoryValidator.extract(zip, extracted, (a, b) -> { }, this::isCancelled);
            //noinspection ResultOfMethodCallIgnored
            zip.delete();
            checkCancelled(config);

            transition(config, DeploymentStatus.DETECTING, "Detecting project type");
            ProjectDetector.Detection detected = ProjectDetector.detect(repoRoot, config.sourceDir);
            if (!detected.error.isEmpty()) {
                fail(config, detected.error, secrets);
                return;
            }
            config.projectKind = detected.kind.name();
            config.framework = detected.framework;
            if (config.runtime.isEmpty()) config.runtime = detected.runtime;
            if (config.runtimeVersion.isEmpty()) config.runtimeVersion = detected.runtimeVersion;
            if (config.buildCommand.isEmpty()) config.buildCommand = detected.buildCommand;
            if (config.startCommand.isEmpty()) config.startCommand = detected.startCommand;
            if (config.buildDir.isEmpty()) config.buildDir = detected.buildDir;
            storage.save(config, false);
            logger.info(id, "Detected " + detected.framework + " (" + detected.kind
                    + ") via " + detected.detectedBy, secrets);
            checkCancelled(config);

            File source = ProjectDetector.resolveSource(repoRoot, config.sourceDir);
            if (source == null) {
                fail(config, "Selected source directory is missing", secrets);
                return;
            }

            if (ProjectDetector.Kind.STATIC.equals(detected.kind)) {
                publishStatic(config, source, secrets);
                return;
            }

            // Non-static: never execute imported scripts without explicit approval.
            if (!config.approved) {
                fail(config, "Approval required: review build/start commands before enabling "
                        + detected.framework + " deployment", secrets);
                return;
            }
            String runtimeRefusal = RuntimeManager.checkUsable(app, config);
            if (!runtimeRefusal.isEmpty()) {
                fail(config, runtimeRefusal, secrets);
                return;
            }

            if (ProjectDetector.Kind.FRONTEND_BUILD.equals(detected.kind)) {
                File dist = config.buildDir.isEmpty() ? new File(source, "dist")
                        : ProjectDetector.resolveSource(source, config.buildDir);
                if (dist == null || !new File(dist, "index.html").isFile()) {
                    transition(config, DeploymentStatus.BUILDING, "Running approved build command");
                    String buildError = buildManager.build(app, config, source, secrets, this::isCancelled);
                    if (buildError != null) {
                        if (buildError.equals("CANCELLED")) {
                            transition(config, DeploymentStatus.CANCELLED, "Cancelled during build");
                            return;
                        }
                        fail(config, buildError, secrets);
                        return;
                    }
                }
                if (dist == null || !new File(dist, "index.html").isFile()) {
                    fail(config, "Build did not produce index.html in " + config.buildDir, secrets);
                    return;
                }
                publishStatic(config, dist, secrets);
                return;
            }

            // Backend application: spawn the approved argv on its own loopback port.
            if (!storage.isPortAvailable(config.internalPort, id)) {
                fail(config, "Internal port " + config.internalPort + " is already in use", secrets);
                return;
            }
            transition(config, DeploymentStatus.STARTING,
                    "Starting approved runtime command on 127.0.0.1:" + config.internalPort);
            List<String> argv = RuntimeManager.forDeployment(app, config).startCommand(config);
            boolean started = processes.start(id, source, argv, config.env, secrets);
            if (!started) {
                fail(config, "Runtime process exited during startup", secrets);
                return;
            }
            if (!RuntimeManager.forDeployment(app, config)
                    .healthCheck(config.internalPort, STARTUP_HEALTH_TIMEOUT_MS)) {
                processes.stop(id);
                fail(config, "Health check failed on 127.0.0.1:" + config.internalPort
                        + "; check deployment logs", secrets);
                return;
            }
            config.status = DeploymentStatus.RUNNING;
            storage.save(config, false);
            transition(config, DeploymentStatus.RUNNING,
                    "Backend healthy on 127.0.0.1:" + config.internalPort);
            logger.info(id, "Deployment running; reverse proxy integration is available on explicit opt-in", secrets);
        } catch (RepositoryDownloader.CancelledException e) {
            if (config.status != DeploymentStatus.CANCELLED) {
                transition(config, DeploymentStatus.CANCELLED, "Cancelled during deployment");
            }
            logger.info(id, "Deployment cancelled");
        } catch (Exception e) {
            fail(config, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), secrets);
        }
    }

    /** Copies allowed static assets into the existing WebsiteHostingStore site directory. */
    private void publishStatic(DeploymentConfig config, File source, List<String> secrets)
            throws Exception {
        String id = config.id;
        HostedSite existing = WebsiteHostingStore.get(app).findBySlug(config.hostedSiteSlug);
        File backup = null;
        if (existing != null) {
            transition(config, DeploymentStatus.ROLLING_BACK, "Snapshotting previous release");
            backup = new File(new File(storageDir(), "backups"), id + "-" + System.currentTimeMillis());
            File siteRoot = WebsiteHostingService.siteRoot(app, existing);
            if (siteRoot != null && siteRoot.isDirectory()) {
                copyDirectory(siteRoot, backup, 0);
            }
        }
        transition(config, DeploymentStatus.STARTING, "Publishing static site to /sites/"
                + config.hostedSiteSlug + "/");
        HostedSite site = existing == null ? HostedSite.create(
                "site_" + StorageLayout.generateId().substring(0, 12),
                System.currentTimeMillis(), config.hostedSiteSlug, config.projectName,
                mapVisibility(config.visibility))
                : HostedSite.copy(existing);
        site.name = WebsiteHostingPolicy.sanitizeName(config.projectName, 80);
        site.visibility = mapVisibility(config.visibility);
        site.enabled = true;
        site.updatedAt = System.currentTimeMillis();
        File root = WebsiteHostingService.siteRoot(app, site);
        if (root == null || !PathGuard.isInside(WebsiteHostingService.sitesRoot(app), root)) {
            fail(config, "Invalid hosted site directory", secrets);
            return;
        }
        if (root.exists()) deleteRecursive(root, 0);
        StorageLayout.ensure(root);
        SecurityPaths.restrict(root);
        try {
            copyStaticAssets(root, source, 0, new int[1]);
        } catch (Exception e) {
            if (backup != null && backup.isDirectory()) {
                transition(config, DeploymentStatus.ROLLING_BACK, "Restoring previous release");
                copyDirectory(backup, root, 0);
            }
            throw e;
        }
        WebsiteHostingStore store = WebsiteHostingStore.get(app);
        WebsiteHostingConfig global = store.getConfig();
        global.enabled = true;
        store.saveConfig(global);
        if (!store.saveSite(site, existing == null)) {
            throw new IllegalStateException("Could not register hosted site");
        }
        config.hostedSiteSlug = site.slug;
        config.status = DeploymentStatus.RUNNING;
        config.lastError = "";
        storage.save(config, false);
        transition(config, DeploymentStatus.RUNNING, "Static site served at /sites/" + site.slug + "/");
        logger.info(id, "Published " + config.framework + " static site at /sites/" + site.slug + "/", secrets);
    }

    public static String mapVisibility(String value) {
        String v = value == null ? "public" : value.trim().toLowerCase(Locale.US);
        if (WebsiteHostingPolicy.VISIBILITY_PRIVATE.equals(v)
                || WebsiteHostingPolicy.VISIBILITY_PASSWORD.equals(v)) return v;
        return WebsiteHostingPolicy.VISIBILITY_PUBLIC;
    }

    private void copyStaticAssets(File root, File dir, int depth, int[] count)
            throws IOException {
        if (depth > 8) throw new IOException("Static project nesting is too deep");
        File[] children = dir.listFiles();
        if (children == null) return;
        Arrays.sort(children, java.util.Comparator.comparing(File::getName));
        for (File child : children) {
            if (isCancelled()) throw new RepositoryDownloader.CancelledException();
            String name = child.getName();
            if (name.startsWith(".")) continue; // never publish hidden files or .env
            String relative = root.getAbsolutePath().equals(dir.getAbsolutePath())
                    ? name : relativePath(root, dir) + "/" + name;
            if (child.isDirectory()) {
                File target = safeInside(root, relative);
                StorageLayout.ensure(target);
                SecurityPaths.restrict(target);
                copyStaticAssets(root, child, depth + 1, count);
            } else if (child.isFile()) {
                if (!WebsiteHostingPolicy.isAllowedAssetPath(relative)) continue;
                if (++count[0] > MAX_STATIC_FILES || child.length() > MAX_STATIC_FILE_BYTES) {
                    throw new IOException("Static site exceeds file count or size limits");
                }
                File target = safeInside(root, relative);
                try (InputStream in = new FileInputStream(child);
                     OutputStream out = new FileOutputStream(target)) {
                    byte[] buf = new byte[16 * 1024];
                    int n;
                    while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                    out.flush();
                }
                SecurityPaths.restrict(target);
            }
        }
    }

    /** Prepares (disabled by default) reverse-proxy metadata for a dynamic backend. */
    public ProxyRule prepareProxyRule(DeploymentConfig config, boolean enable) {
        if (config == null || config.internalPort <= 0) return null;
        ProxyRule rule = new ProxyRule();
        rule.id = "dpl-" + config.id;
        rule.enabled = false;
        rule.publicHost = "dpl-" + config.hostedSiteSlug + ".local";
        rule.upstreamHost = "127.0.0.1";
        rule.upstreamPort = config.internalPort;
        rule.requireTls = false;
        rule.requireAuth = true;
        rule.pathPrefix = "/app/" + config.hostedSiteSlug + "/";
        if (rule.validate() != null) return null;
        if (enable) {
            ProxyRuleStore store = ProxyRuleStore.get(app);
            boolean exists = false;
            for (ProxyRule existing : store.list()) {
                if (rule.id.equals(existing.id)) exists = true;
            }
            if (!exists) store.add(rule);
            store.setEnabled(true);
            config.proxyHost = rule.publicHost;
            storage.save(config, false);
        }
        return rule;
    }

    public void removeProxyRule(DeploymentConfig config) {
        if (config == null) return;
        ProxyRuleStore.get(app).remove("dpl-" + config.id);
        config.proxyHost = "";
        storage.save(config, false);
    }

    public boolean stop(String id) {
        DeploymentConfig config = storage.get(id);
        if (config == null) return false;
        processes.stop(id);
        boolean ok = transition(config, DeploymentStatus.STOPPED, "Stopped by user");
        logger.info(id, "Deployment stopped");
        return ok;
    }

    public boolean delete(String id) {
        DeploymentConfig config = storage.get(id);
        if (config == null) return false;
        if (config.status.isInFlight()) cancel(id);
        processes.stop(id);
        removeProxyRule(config);
        if (!config.hostedSiteSlug.isEmpty()) {
            HostedSite site = WebsiteHostingStore.get(app).findBySlug(config.hostedSiteSlug);
            if (site != null) {
                try {
                    WebsiteHostingService.deleteSite(app, site.id);
                } catch (Exception ignored) {
                }
            }
        }
        deleteRecursive(new File(releasesDir(), id), 0);
        storage.delete(id);
        logger.clear(id);
        return true;
    }

    /** Called from ServerService on startup: reconciles persisted state with live processes. */
    public void recover() {
        for (DeploymentConfig config : storage.list()) {
            if (config.status.isInFlight()) {
                transition(config, DeploymentStatus.STOPPED,
                        "Interrupted by app restart; redeploy to resume");
                logger.info(config.id, "Recovered interrupted deployment after restart");
            } else if (config.status == DeploymentStatus.RUNNING
                    && "BACKEND".equals(config.projectKind)) {
                if (!processes.isRunning(config.id)) {
                    transition(config, DeploymentStatus.STOPPED,
                            "Process was not alive after app restart");
                    logger.info(config.id, "Recovered stopped backend after restart");
                }
            }
        }
    }

    public boolean isCancelled() {
        return cancelled.get();
    }

    private void checkCancelled(DeploymentConfig config) throws RepositoryDownloader.CancelledException {
        if (isCancelled()) {
            transition(config, DeploymentStatus.CANCELLED, "Cancelled by user");
            throw new RepositoryDownloader.CancelledException();
        }
    }

    void fail(DeploymentConfig config, String reason, List<String> secrets) {
        if (isCancelled()) {
            transition(config, DeploymentStatus.CANCELLED, "Cancelled by user");
            return;
        }
        String clean = SecretRedactor.redact(reason == null ? "Deployment failed" : reason, secrets);
        config.lastError = clean.length() > 400 ? clean.substring(0, 400) : clean;
        storage.save(config, false);
        transition(config, DeploymentStatus.FAILED, clean);
        logger.error(config.id, clean, secrets);
    }

    private boolean transition(DeploymentConfig config, DeploymentStatus status, String reason) {
        return storage.transition(config.id, status, reason, config);
    }

    private static String safeSha(String sha) {
        return sha == null ? "" : sha.replaceAll("[^a-fA-F0-9]", "");
    }

    private static String relativePath(File root, File dir) {
        String r = root.getAbsolutePath();
        String d = dir.getAbsolutePath();
        return d.startsWith(r + File.separator) ? d.substring(r.length() + 1)
                .replace(File.separatorChar, '/') : "";
    }

    private static File safeInside(File root, String relative) throws IOException {
        File target = PathGuard.safeResolve(root, relative);
        if (target == null || !PathGuard.isInside(root, target)) {
            throw new IOException("Path escapes hosted site directory");
        }
        return target;
    }

    private static void copyDirectory(File from, File to, int depth) throws IOException {
        if (depth > 8 || !from.isDirectory()) return;
        StorageLayout.ensure(to);
        File[] children = from.listFiles();
        if (children == null) return;
        for (File child : children) {
            String rel = relativePath(from, child);
            if (rel.isEmpty()) continue;
            File target = PathGuard.safeResolve(to, rel);
            if (target == null || !PathGuard.isInside(to, target)) continue;
            if (child.isDirectory()) copyDirectory(child, target, depth + 1);
            else if (child.isFile() && child.length() <= MAX_STATIC_FILE_BYTES) {
                try (InputStream in = new FileInputStream(child);
                     OutputStream out = new FileOutputStream(target)) {
                    byte[] buf = new byte[16 * 1024];
                    int n;
                    while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                }
            }
        }
    }

    public static void deleteRecursive(File dir, int depth) {
        if (dir == null || !dir.exists() || depth > 10) return;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory()) deleteRecursive(child, depth + 1);
                else child.delete();
            }
        }
        dir.delete();
    }
}
