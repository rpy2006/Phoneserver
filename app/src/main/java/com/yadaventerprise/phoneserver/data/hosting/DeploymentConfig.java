package com.yadaventerprise.phoneserver.data.hosting;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Independent configuration for one GitHub deployment.
 *
 * <p>Environment values are encrypted at rest by {@link DeploymentStorage}; this object holds
 * them only in memory while a deployment is prepared. Callers must never serialize raw values
 * into logs, public HTTP responses or deployment files.
 */
public final class DeploymentConfig {

    public String id = "";
    public String projectName = "";
    public String repoUrl = "";
    public String branch = "main";
    public String commitHash = "";
    public String sourceDir = "";
    public String buildDir = "";
    public String runtime = "";
    public String runtimeVersion = "";
    public String buildCommand = "";
    public String startCommand = "";
    public int internalPort = 0;
    public String projectKind = "";
    public String framework = "";
    public String visibility = "public";
    public String hostedSiteSlug = "";
    public String proxyHost = "";
    public boolean approved = false;
    public DeploymentStatus status = DeploymentStatus.QUEUED;
    public String lastError = "";
    public long createdAt = 0L;
    public long updatedAt = 0L;
    public final Map<String, String> env = new LinkedHashMap<>();

    public DeploymentConfig() {
    }

    public DeploymentConfig copy() {
        return fromJson(toJson(true), true);
    }

    /** Serializes the config; when {@code includeEnv} is false, env values are omitted. */
    public JSONObject toJson(boolean includeEnv) {
        JSONObject j = new JSONObject();
        try {
            j.put("id", id);
            j.put("projectName", projectName);
            j.put("repoUrl", repoUrl);
            j.put("branch", branch);
            j.put("commitHash", commitHash);
            j.put("sourceDir", sourceDir);
            j.put("buildDir", buildDir);
            j.put("runtime", runtime);
            j.put("runtimeVersion", runtimeVersion);
            j.put("buildCommand", buildCommand);
            j.put("startCommand", startCommand);
            j.put("internalPort", internalPort);
            j.put("projectKind", projectKind);
            j.put("framework", framework);
            j.put("visibility", visibility);
            j.put("hostedSiteSlug", hostedSiteSlug);
            j.put("proxyHost", proxyHost);
            j.put("approved", approved);
            j.put("status", status.name());
            j.put("lastError", lastError);
            j.put("createdAt", createdAt);
            j.put("updatedAt", updatedAt);
            if (includeEnv) {
                JSONObject envJson = new JSONObject();
                for (Map.Entry<String, String> e : env.entrySet()) {
                    envJson.put(e.getKey(), e.getValue());
                }
                j.put("env", envJson);
            }
        } catch (Exception ignored) {
        }
        return j;
    }

    public static DeploymentConfig fromJson(JSONObject j) {
        return fromJson(j, true);
    }

    public static DeploymentConfig fromJson(JSONObject j, boolean includeEnv) {
        DeploymentConfig c = new DeploymentConfig();
        if (j == null) return c;
        c.id = j.optString("id", "");
        c.projectName = j.optString("projectName", "");
        c.repoUrl = j.optString("repoUrl", "");
        c.branch = j.optString("branch", "main");
        c.commitHash = j.optString("commitHash", "");
        c.sourceDir = j.optString("sourceDir", "");
        c.buildDir = j.optString("buildDir", "");
        c.runtime = j.optString("runtime", "");
        c.runtimeVersion = j.optString("runtimeVersion", "");
        c.buildCommand = j.optString("buildCommand", "");
        c.startCommand = j.optString("startCommand", "");
        c.internalPort = j.optInt("internalPort", 0);
        c.projectKind = j.optString("projectKind", "");
        c.framework = j.optString("framework", "");
        c.visibility = j.optString("visibility", "public");
        c.hostedSiteSlug = j.optString("hostedSiteSlug", "");
        c.proxyHost = j.optString("proxyHost", "");
        c.approved = j.optBoolean("approved", false);
        c.status = DeploymentStatus.parse(j.optString("status", ""), DeploymentStatus.QUEUED);
        c.lastError = j.optString("lastError", "");
        c.createdAt = j.optLong("createdAt", 0L);
        c.updatedAt = j.optLong("updatedAt", 0L);
        if (includeEnv) {
            JSONObject envJson = j.optJSONObject("env");
            if (envJson != null) {
                JSONArray keys = envJson.names();
                if (keys != null) {
                    for (int i = 0; i < keys.length(); i++) {
                        String key = keys.optString(i, "");
                        if (isValidEnvKey(key)) c.env.put(key, envJson.optString(key, ""));
                    }
                }
            }
        }
        return c;
    }

    /** Safe projection for UI/admin responses: never includes environment values or tokens. */
    public JSONObject toPublicJson() {
        JSONObject j = toJson(false);
        try {
            j.put("envKeys", new JSONArray(env.keySet()));
        } catch (Exception ignored) {
        }
        return j;
    }

    public static boolean isValidEnvKey(String key) {
        return key != null && key.matches("[A-Za-z_][A-Za-z0-9_]{0,63}");
    }

    public static boolean isValidVisibility(String value) {
        if (value == null) return false;
        String v = value.trim().toLowerCase(Locale.US);
        return "public".equals(v) || "private".equals(v) || "password".equals(v)
                || "unlisted".equals(v);
    }

    public Map<String, String> envSnapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(env));
    }
}
