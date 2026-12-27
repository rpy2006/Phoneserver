package com.yadaventerprise.phoneserver.ui.hosting;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentLogger;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentManager;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentRecoveryManager;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentStorage;
import com.yadaventerprise.phoneserver.data.hosting.GitRepositoryManager;
import com.yadaventerprise.phoneserver.data.hosting.SecretRedactor;
import com.yadaventerprise.phoneserver.data.hosting.runtime.RuntimeRegistry;
import com.yadaventerprise.phoneserver.service.ServerService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** In-process UI controller delegating to the same hosting subsystem as HostingApi. */
public final class HostingController {

    public static final class HostingException extends Exception {
        public HostingException(String message) {
            super(SecretRedactor.redact(message == null ? "Operation failed" : message));
        }
    }

    private HostingController() {
    }

    public static DeploymentManager manager(Context context) {
        return DeploymentRecoveryManager.get(context.getApplicationContext()).manager();
    }

    public static DeploymentStorage storage(Context context) {
        return manager(context).storage();
    }

    public static DeploymentLogger logger(Context context) {
        return manager(context).logger();
    }

    public static boolean serverRunning() {
        return ServerService.isServerRunning();
    }

    public static JSONObject overview(Context context) {
        DeploymentStorage store = storage(context);
        JSONObject out = new JSONObject();
        try {
            JSONArray deployments = new JSONArray();
            for (DeploymentConfig c : store.list()) deployments.put(c.toPublicJson());
            out.put("deployments", deployments);
            out.put("runtimes", RuntimeRegistry.statusJson(context));
            out.put("hasGitHubToken", store.hasGitHubToken());
            out.put("serverRunning", serverRunning());
            int running = 0;
            for (DeploymentConfig c : store.list()) {
                if (c.status.name().equals("RUNNING")) running++;
            }
            out.put("runningCount", running);
        } catch (Exception ignored) {
        }
        return out;
    }

    public static JSONObject inspect(Context context, String repoUrl, String token, String branch)
            throws HostingException {
        try {
            GitRepositoryManager.Repo repo = GitRepositoryManager.parseUrl(repoUrl);
            String secret = token != null && !token.isEmpty() ? token.trim()
                    : storage(context).getGitHubToken();
            JSONObject out = GitRepositoryManager.repositoryInfo(repo, secret);
            out.put("branches", new JSONArray(GitRepositoryManager.branches(repo, secret)));
            String selected = branch == null || branch.trim().isEmpty()
                    ? out.optString("defaultBranch", "main") : branch.trim();
            if (!GitRepositoryManager.isValidBranch(selected)) {
                throw new HostingException("Invalid branch name");
            }
            try {
                out.put("commitHash", GitRepositoryManager.latestCommit(repo, selected, secret));
            } catch (Exception ignored) {
                out.put("commitHash", "");
            }
            return out;
        } catch (GitRepositoryManager.RepoException e) {
            throw new HostingException(e.getMessage());
        } catch (HostingException e) {
            throw e;
        } catch (Exception e) {
            throw new HostingException("Inspection failed: " + e.getClass().getSimpleName());
        }
    }

    public static boolean saveGitHubToken(Context context, String token) {
        if (!GitRepositoryManager.isValidTokenFormat(token)) return false;
        return storage(context).setGitHubToken(token);
    }

    public static void removeGitHubToken(Context context) {
        storage(context).removeGitHubToken();
    }

    public static DeploymentConfig create(Context context, String repoUrl, String branch,
                                          String sourceDir, String visibility,
                                          Map<String, String> env, String token, boolean approved)
            throws HostingException {
        try {
            String secret = token != null && !token.isEmpty() ? token.trim()
                    : storage(context).getGitHubToken();
            return manager(context).create(repoUrl, branch, sourceDir, visibility, env, secret, approved);
        } catch (Exception e) {
            throw new HostingException(e.getMessage());
        }
    }

    public static void deployAsync(Context context, String id, String token) {
        String secret = token != null && !token.isEmpty() ? token.trim()
                : storage(context).getGitHubToken();
        manager(context).deployAsync(id, secret);
    }

    public static void cancel(Context context, String id) {
        manager(context).cancel(id);
    }

    public static void stop(Context context, String id) {
        manager(context).stop(id);
    }

    public static void delete(Context context, String id) {
        manager(context).delete(id);
    }

    public static void update(Context context, String id, JSONObject changes) throws HostingException {
        DeploymentConfig config = storage(context).get(id);
        if (config == null) throw new HostingException("Deployment not found");
        try {
            if (changes.has("approved")) config.approved = changes.optBoolean("approved");
            if (changes.has("branch")) {
                String branch = changes.optString("branch", "");
                if (!GitRepositoryManager.isValidBranch(branch)) {
                    throw new HostingException("Invalid branch name");
                }
                config.branch = branch;
            }
            if (changes.has("sourceDir")) config.sourceDir = changes.optString("sourceDir", "");
            if (changes.has("buildCommand")) config.buildCommand = changes.optString("buildCommand", "");
            if (changes.has("startCommand")) config.startCommand = changes.optString("startCommand", "");
            if (changes.has("visibility")) {
                config.visibility = DeploymentManager.normalizeVisibility(
                        changes.optString("visibility", "public"));
            }
            if (changes.has("env")) {
                JSONObject env = changes.optJSONObject("env");
                if (env != null) {
                    JSONArray keys = env.names();
                    if (keys != null) {
                        for (int i = 0; i < keys.length(); i++) {
                            String key = keys.optString(i, "");
                            if (DeploymentConfig.isValidEnvKey(key)) {
                                config.env.put(key, env.optString(key, ""));
                            }
                        }
                    }
                    config.env.put("PORT", String.valueOf(config.internalPort));
                }
            }
            if (!storage(context).save(config, false)) {
                throw new HostingException("Could not save deployment configuration");
            }
        } catch (HostingException e) {
            throw e;
        } catch (Exception e) {
            throw new HostingException("Could not update configuration");
        }
    }

    public static void setProxy(Context context, String id, boolean enable) {
        DeploymentConfig config = storage(context).get(id);
        if (config == null) return;
        if (enable) manager(context).prepareProxyRule(config, true);
        else manager(context).removeProxyRule(config);
    }

    public static JSONArray events(Context context, String id) {
        return storage(context).events(id);
    }

    public static JSONArray logs(Context context, String id) {
        return logger(context).read(id, 200);
    }

    public static String siteUrl(Context context, String id) {
        DeploymentConfig config = storage(context).get(id);
        if (config == null || config.hostedSiteSlug.isEmpty()) return "";
        return "/sites/" + config.hostedSiteSlug + "/";
    }

    public static List<String> envKeys(Context context, String id) {
        DeploymentConfig config = storage(context).get(id);
        List<String> out = new ArrayList<>();
        if (config != null) out.addAll(config.env.keySet());
        return out;
    }

    public static Map<String, String> envSnapshot(Context context, String id) {
        DeploymentConfig config = storage(context).get(id);
        return config == null ? new LinkedHashMap<>() : config.env;
    }
}
