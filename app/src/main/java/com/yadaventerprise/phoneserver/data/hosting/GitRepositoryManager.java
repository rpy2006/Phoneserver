package com.yadaventerprise.phoneserver.data.hosting;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** GitHub HTTPS API/URL handling for public and token-authenticated private repositories. */
public final class GitRepositoryManager {

    public static final String API_HOST = "api.github.com";
    public static final String DOWNLOAD_HOST = "codeload.github.com";
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 12000;

    private GitRepositoryManager() {
    }

    public static final class Repo {
        public final String owner;
        public final String name;

        public Repo(String owner, String name) {
            this.owner = owner;
            this.name = name;
        }

        public String apiPath() {
            return "/repos/" + owner + "/" + name;
        }

        @Override
        public String toString() {
            return owner + "/" + name;
        }
    }

    public static final class RepoException extends Exception {
        public final int httpStatus;

        public RepoException(String message) {
            this(message, 0);
        }

        public RepoException(String message, int httpStatus) {
            super(SecretRedactor.redact(message));
            this.httpStatus = httpStatus;
        }
    }

    /** Parses only https://github.com/{owner}/{repo}[.git] URLs; no userinfo, query or fragment. */
    public static Repo parseUrl(String raw) throws RepoException {
        if (raw == null) throw new RepoException("Repository URL is required");
        String value = raw.trim();
        if (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        URL url;
        try {
            url = new URL(value);
        } catch (Exception e) {
            throw new RepoException("Enter a valid GitHub repository URL");
        }
        if (!"https".equalsIgnoreCase(url.getProtocol())) {
            throw new RepoException("Use an https://github.com repository URL");
        }
        String host = url.getHost() == null ? "" : url.getHost().toLowerCase(Locale.US);
        if (!"github.com".equals(host) && !"www.github.com".equals(host)) {
            throw new RepoException("Only github.com repositories are supported");
        }
        if (url.getPort() != -1 || url.getUserInfo() != null
                || url.getQuery() != null || url.getRef() != null) {
            throw new RepoException("Repository URL must not contain credentials, ports, query or fragment");
        }
        String path = url.getPath();
        if (path == null || !path.startsWith("/")) {
            throw new RepoException("Expected https://github.com/{owner}/{repository}");
        }
        String[] parts = path.substring(1).split("/");
        if (parts.length != 2 || parts[0].isEmpty() || parts[1].isEmpty()) {
            throw new RepoException("Expected https://github.com/{owner}/{repository}");
        }
        String owner = parts[0];
        String name = parts[1];
        if (name.toLowerCase(Locale.US).endsWith(".git")) name = name.substring(0, name.length() - 4);
        if (!owner.matches("[A-Za-z0-9](?:[A-Za-z0-9_-]{0,38})")
                || !name.matches("[A-Za-z0-9._-]{1,100}") || name.equals(".") || name.equals("..")) {
            throw new RepoException("Invalid GitHub owner or repository name");
        }
        return new Repo(owner, name);
    }

    public static boolean isValidBranch(String branch) {
        return branch != null && branch.matches("[A-Za-z0-9._/-]{1,100}")
                && !branch.startsWith("/") && !branch.endsWith("/")
                && !branch.contains("..") && !branch.contains("//")
                && !branch.contains("@{");
    }

    public static boolean isValidTokenFormat(String token) {
        if (token == null) return false;
        String t = token.trim();
        if (t.length() < 16 || t.length() > 256 || t.matches(".*\\s.*")) return false;
        return t.startsWith("ghp_") || t.startsWith("gho_") || t.startsWith("github_pat_")
                || t.matches("[A-Fa-f0-9]{40}");
    }

    /** Lists branch names for the repository. */
    public static List<String> branches(Repo repo, String token) throws RepoException {
        JSONObject json = getJson(repo.apiPath() + "/branches?per_page=100", token);
        JSONArray arr = json.optJSONArray("branches");
        List<String> out = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) continue;
                String name = item.optString("name", "");
                if (isValidBranch(name)) out.add(name);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** Returns the full commit SHA of the branch head. */
    public static String latestCommit(Repo repo, String branch, String token) throws RepoException {
        if (!isValidBranch(branch)) throw new RepoException("Invalid branch name");
        JSONObject json = getJson(repo.apiPath() + "/commits/" + branch, token);
        String sha = json.optString("sha", "");
        if (!sha.matches("[a-fA-F0-9]{40}")) {
            throw new RepoException("GitHub did not return a valid commit hash");
        }
        return sha.toLowerCase(Locale.US);
    }

    /** Checks API reachability and authentication before starting a download. */
    public static JSONObject repositoryInfo(Repo repo, String token) throws RepoException {
        JSONObject json = getJson(repo.apiPath(), token);
        JSONObject out = new JSONObject();
        try {
            out.put("fullName", json.optString("full_name", repo.toString()));
            out.put("defaultBranch", json.optString("default_branch", "main"));
            out.put("private", json.optBoolean("private", false));
            out.put("description", json.optString("description", ""));
        } catch (Exception ignored) {
        }
        return out;
    }

    /** Public ZIP URL; never contains a token. */
    public static String publicZipUrl(Repo repo, String branch) throws RepoException {
        if (!isValidBranch(branch)) throw new RepoException("Invalid branch name");
        return "https://" + DOWNLOAD_HOST + "/" + repo.owner + "/" + repo.name
                + "/zip/refs/heads/" + branch;
    }

    /** Authenticated ZIP URL for private repositories; token is sent only in the Authorization header. */
    public static String authenticatedZipUrl(Repo repo, String branch) throws RepoException {
        if (!isValidBranch(branch)) throw new RepoException("Invalid branch name");
        return "https://" + API_HOST + repo.apiPath() + "/zipball/" + branch;
    }

    private static JSONObject getJson(String apiPath, String token) throws RepoException {
        HttpURLConnection conn = null;
        try {
            conn = open(new URL("https://" + API_HOST + apiPath), token, true);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw errorForStatus(code, "GitHub API");
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (sb.length() > 256_000) break;
                    sb.append(line).append('\n');
                }
            }
            String body = sb.toString().trim();
            return body.startsWith("[") ? new JSONObject().put("branches", new JSONArray(body))
                    : new JSONObject(body);
        } catch (RepoException e) {
            throw e;
        } catch (Exception e) {
            throw new RepoException("Could not reach GitHub: " + e.getClass().getSimpleName());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    static HttpURLConnection open(URL url, String token, boolean json)
            throws java.io.IOException, RepoException {
        String host = url.getHost() == null ? "" : url.getHost().toLowerCase(Locale.US);
        if (!API_HOST.equals(host) && !DOWNLOAD_HOST.equals(host)) {
            throw new RepoException("Refusing to contact a non-GitHub host");
        }
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setInstanceFollowRedirects(false);
        conn.setRequestProperty("User-Agent", "PhoneServer-Hosting/1.0");
        conn.setRequestProperty("Accept", json ? "application/vnd.github+json" : "application/zip");
        if (json) conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        if (token != null && !token.isEmpty() && API_HOST.equals(host)) {
            conn.setRequestProperty("Authorization", "Bearer " + token);
        }
        return conn;
    }

    static RepoException errorForStatus(int code, String stage) {
        String message;
        if (code == 401) message = "GitHub authentication failed; check your access token";
        else if (code == 403) message = "GitHub access denied or rate limited";
        else if (code == 404) message = stage + " resource not found (repository, branch or private access)";
        else if (code == 429) message = "GitHub rate limit exceeded; try again later";
        else message = stage + " returned HTTP " + code;
        return new RepoException(message, code);
    }
}
