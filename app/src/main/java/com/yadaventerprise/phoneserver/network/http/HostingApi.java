package com.yadaventerprise.phoneserver.network.http;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentConfig;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentLogger;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentManager;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentRecoveryManager;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentStatus;
import com.yadaventerprise.phoneserver.data.hosting.DeploymentStorage;
import com.yadaventerprise.phoneserver.data.hosting.GitRepositoryManager;
import com.yadaventerprise.phoneserver.data.hosting.SecretRedactor;
import com.yadaventerprise.phoneserver.data.hosting.runtime.RuntimeRegistry;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Authenticated API for GitHub-based hosting. Env values and GitHub tokens are never returned;
 * building, starting and approving deployments require administrator privileges.
 */
public final class HostingApi {

    public static final String BASE = "/api/v1/hosting";

    private HostingApi() {
    }

    public static boolean isHostingPath(List<String> parts) {
        return !parts.isEmpty() && "hosting".equals(parts.get(0));
    }

    public static void handle(Context context, SimpleHttpServer.Request req, OutputStream out,
                              DataApi.Auth auth, List<String> parts) throws Exception {
        String method = req.method == null ? "GET" : req.method.toUpperCase(Locale.US);
        if (parts.size() < 2) {
            DataApi.requireMethod(method, "GET");
            DataApi.requireSystemRead(auth);
            DeploymentStorage storage = DeploymentStorage.get(context);
            JSONObject result = new JSONObject();
            result.put("deployments", deploymentsJson(storage));
            result.put("runtimes", RuntimeRegistry.statusJson(context));
            result.put("hasGitHubToken", storage.hasGitHubToken());
            result.put("events", storage.allEvents(50));
            result.put("credentialsUrl", BASE + "/credentials");
            DataApi.sendJson(context, req, out, 200, result);
            return;
        }
        String sub = parts.get(1);
        if ("runtimes".equals(sub)) {
            DataApi.requireMethod(method, "GET");
            DataApi.requireSystemRead(auth);
            DataApi.sendJson(context, req, out, 200,
                    new JSONObject().put("runtimes", RuntimeRegistry.statusJson(context)));
            return;
        }
        if ("events".equals(sub)) {
            DataApi.requireMethod(method, "GET");
            DataApi.requireSystemRead(auth);
            DataApi.sendJson(context, req, out, 200,
                    new JSONObject().put("events",
                            DeploymentStorage.get(context).allEvents(100)));
            return;
        }
        if ("credentials".equals(sub)) {
            requireAdmin(auth);
            DataApi.requirePermission(auth, TokenPolicy.SYSTEM_WRITE);
            DeploymentStorage storage = DeploymentStorage.get(context);
            if ("GET".equals(method)) {
                DataApi.sendJson(context, req, out, 200,
                        new JSONObject().put("hasGitHubToken", storage.hasGitHubToken()));
                return;
            }
            if ("POST".equals(method)) {
                JSONObject body = DataApi.readJson(req);
                String token = body.optString("token", "");
                if (token.isEmpty()) throw new DataException("token is required", 400);
                if (!GitRepositoryManager.isValidTokenFormat(token)) {
                    throw new DataException("unrecognized GitHub token format", 400);
                }
                if (!storage.setGitHubToken(token)) {
                    throw new DataException("could not encrypt and store token", 500);
                }
                DataApi.sendJson(context, req, out, 200,
                        new JSONObject().put("stored", true).put("hasGitHubToken", true));
                return;
            }
            if ("DELETE".equals(method)) {
                storage.removeGitHubToken();
                DataApi.sendJson(context, req, out, 200,
                        new JSONObject().put("removed", true).put("hasGitHubToken", false));
                return;
            }
            throw new DataException("method not allowed", 405);
        }
        if ("inspect".equals(sub)) {
            DataApi.requireMethod(method, "POST");
            DataApi.requireSystemRead(auth);
            JSONObject body = DataApi.readJson(req);
            String url = body.optString("repoUrl", "");
            GitRepositoryManager.Repo repo = GitRepositoryManager.parseUrl(url);
            String token = tokenFor(auth, body, context);
            JSONObject result = GitRepositoryManager.repositoryInfo(repo, token);
            result.put("branches", new JSONArray(GitRepositoryManager.branches(repo, token)));
            String branch = body.optString("branch", result.optString("defaultBranch", "main"));
            if (!branch.isEmpty()) {
                if (!GitRepositoryManager.isValidBranch(branch)) {
                    throw new DataException("Invalid branch name", 400);
                }
                try {
                    result.put("commitHash", GitRepositoryManager.latestCommit(repo, branch, token));
                } catch (Exception ignored) {
                    result.put("commitHash", "");
                }
            }
            DataApi.sendJson(context, req, out, 200, result);
            return;
        }
        if ("recover".equals(sub)) {
            DataApi.requireMethod(method, "POST");
            requireAdmin(auth);
            DataApi.requirePermission(auth, TokenPolicy.SYSTEM_WRITE);
            DeploymentRecoveryManager.get(context).recover();
            DataApi.sendJson(context, req, out, 200, new JSONObject().put("recovered", true));
            return;
        }
        if ("deployments".equals(sub)) {
            if (parts.size() == 2) {
                if ("GET".equals(method)) {
                    DataApi.requireSystemRead(auth);
                    DataApi.sendJson(context, req, out, 200,
                            new JSONObject().put("deployments", deploymentsJson(
                                    DeploymentStorage.get(context))));
                    return;
                }
                if ("POST".equals(method)) {
                    requireAdmin(auth);
                    DataApi.requirePermission(auth, TokenPolicy.SYSTEM_WRITE);
                    JSONObject body = DataApi.readJson(req);
                    DeploymentManager manager = manager(context);
                    String token = tokenFor(auth, body, context);
                    if (!token.isEmpty() && body.optBoolean("saveToken", false)) {
                        if (!GitRepositoryManager.isValidTokenFormat(token)) {
                            throw new DataException("unrecognized GitHub token format", 400);
                        }
                        manager.storage().setGitHubToken(token);
                    }
                    DeploymentConfig config = manager.create(body.optString("repoUrl", ""),
                            body.optString("branch", "main"), body.optString("sourceDir", ""),
                            body.optString("visibility", "public"), envFrom(body.optJSONObject("env")),
                            token, body.optBoolean("approved", false));
                    if (body.optBoolean("startNow", true)) {
                        manager.deployAsync(config.id, token);
                    }
                    DataApi.sendJson(context, req, out, 201,
                            new JSONObject().put("deployment", config.toPublicJson()));
                    return;
                }
                throw new DataException("method not allowed", 405);
            }
            String id = parts.get(2);
            DeploymentStorage storage = DeploymentStorage.get(context);
            DeploymentConfig config = storage.get(id);
            if (config == null) throw DataException.notFound("deployment");
            if (parts.size() == 3) {
                if ("GET".equals(method)) {
                    DataApi.requireSystemRead(auth);
                    JSONObject result = config.toPublicJson();
                    result.put("events", storage.events(id));
                    result.put("logs", DeploymentLogger.forContext(context).read(id, 100));
                    result.put("siteUrl", config.hostedSiteSlug.isEmpty()
                            ? "" : "/sites/" + config.hostedSiteSlug + "/");
                    DataApi.sendJson(context, req, out, 200, result);
                    return;
                }
                if ("DELETE".equals(method)) {
                    requireAdmin(auth);
                    DataApi.requirePermission(auth, TokenPolicy.SYSTEM_WRITE);
                    manager(context).delete(id);
                    DataApi.sendJson(context, req, out, 200, new JSONObject().put("deleted", true));
                    return;
                }
                if ("PATCH".equals(method)) {
                    requireAdmin(auth);
                    DataApi.requirePermission(auth, TokenPolicy.SYSTEM_WRITE);
                    JSONObject body = DataApi.readJson(req);
                    if (body.has("approved")) config.approved = body.optBoolean("approved", false);
                    if (body.has("branch")) {
                        String branch = body.optString("branch", "");
                        if (!GitRepositoryManager.isValidBranch(branch)) {
                            throw new DataException("Invalid branch name", 400);
                        }
                        config.branch = branch;
                    }
                    if (body.has("sourceDir")) config.sourceDir = body.optString("sourceDir", "");
                    if (body.has("buildCommand")) config.buildCommand = body.optString("buildCommand", "");
                    if (body.has("startCommand")) config.startCommand = body.optString("startCommand", "");
                    if (body.has("visibility")) {
                        config.visibility = DeploymentManager.normalizeVisibility(
                                body.optString("visibility", "public"));
                    }
                    if (body.has("env")) {
                        Map<String, String> env = envFrom(body.optJSONObject("env"));
                        if (env != null) {
                            config.env.putAll(env);
                            config.env.put("PORT", String.valueOf(config.internalPort));
                        }
                    }
                    storage.save(config, false);
                    DataApi.sendJson(context, req, out, 200,
                            new JSONObject().put("deployment", config.toPublicJson()));
                    return;
                }
                throw new DataException("method not allowed", 405);
            }
            String action = parts.get(3);
            if (parts.size() != 4) throw DataException.notFound("endpoint");
            requireAdmin(auth);
            DataApi.requirePermission(auth, TokenPolicy.SYSTEM_WRITE);
            DeploymentManager manager = manager(context);
            if ("deploy".equals(action) || "redeploy".equals(action)) {
                DataApi.requireMethod(method, "POST");
                String token = tokenFor(auth, DataApi.readJson(req), context);
                manager.deployAsync(id, token);
                DataApi.sendJson(context, req, out, 202, config.toPublicJson());
                return;
            }
            if ("cancel".equals(action)) {
                DataApi.requireMethod(method, "POST");
                manager.cancel(id);
                DataApi.sendJson(context, req, out, 200, storage.get(id).toPublicJson());
                return;
            }
            if ("stop".equals(action)) {
                DataApi.requireMethod(method, "POST");
                manager.stop(id);
                DataApi.sendJson(context, req, out, 200, storage.get(id).toPublicJson());
                return;
            }
            if ("logs".equals(action)) {
                DataApi.requireMethod(method, "GET");
                int limit = 100;
                try {
                    String raw = req.query == null ? null : req.query.get("limit");
                    if (raw != null) limit = Integer.parseInt(raw);
                } catch (Exception ignored) {
                }
                DataApi.sendJson(context, req, out, 200,
                        new JSONObject().put("logs", DeploymentLogger.forContext(context)
                                .read(id, limit)));
                return;
            }
            if ("events".equals(action)) {
                DataApi.requireMethod(method, "GET");
                DataApi.sendJson(context, req, out, 200,
                        new JSONObject().put("events", storage.events(id)));
                return;
            }
            if ("proxy".equals(action)) {
                DataApi.requireMethod(method, "POST");
                JSONObject body = DataApi.readJson(req);
                boolean enable = body.optBoolean("enable", true);
                if (enable) manager.prepareProxyRule(config, true);
                else manager.removeProxyRule(config);
                DataApi.sendJson(context, req, out, 200,
                        new JSONObject().put("proxyHost", config.proxyHost)
                                .put("internalPort", config.internalPort)
                                .put("siteUrl", config.hostedSiteSlug.isEmpty()
                                        ? "" : "/sites/" + config.hostedSiteSlug + "/"));
                return;
            }
            throw DataException.notFound("endpoint");
        }
        throw DataException.notFound("endpoint");
    }

    private static void requireAdmin(DataApi.Auth auth) throws DataException {
        if (auth == null || !auth.admin) {
            throw DataException.forbidden("administrator access required for hosting actions");
        }
    }

    /** Uses the saved Keystore-encrypted token unless an admin supplied one explicitly. */
    private static String tokenFor(DataApi.Auth auth, JSONObject body, Context context)
            throws DataException {
        if (auth == null || !auth.admin) return "";
        String token = body == null ? "" : body.optString("token", "").trim();
        if (!token.isEmpty()) {
            if (!GitRepositoryManager.isValidTokenFormat(token)) {
                throw new DataException("unrecognized GitHub token format", 400);
            }
            return token;
        }
        return DeploymentStorage.get(context).getGitHubToken();
    }

    private static Map<String, String> envFrom(JSONObject env) throws DataException {
        if (env == null) return null;
        Map<String, String> out = new LinkedHashMap<>();
        JSONArray keys = env.names();
        if (keys == null) return out;
        for (int i = 0; i < keys.length(); i++) {
            String key = keys.optString(i, "");
            if (!DeploymentConfig.isValidEnvKey(key)) {
                throw new DataException("invalid environment variable name: "
                        + SecretRedactor.redact(key), 400);
            }
            out.put(key, env.optString(key, ""));
        }
        return out;
    }

    private static JSONArray deploymentsJson(DeploymentStorage storage) {
        JSONArray arr = new JSONArray();
        for (DeploymentConfig c : storage.list()) arr.put(c.toPublicJson());
        return arr;
    }

    private static DeploymentManager manager(Context context) {
        return DeploymentRecoveryManager.get(context).manager();
    }
}
