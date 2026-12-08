package com.yadaventerprise.phoneserver.network.remote;

import android.content.ContentResolver;
import android.net.Uri;
import com.yadaventerprise.phoneserver.data.stats.StatsSnapshot;
import com.yadaventerprise.phoneserver.model.RemoteEntry;
import com.yadaventerprise.phoneserver.model.ServerProfile;
import com.yadaventerprise.phoneserver.network.tls.TlsClient;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import javax.net.ssl.HttpsURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Talks to another phone running PhoneServer over plain HTTP. All methods here
 * do blocking network I/O and must be called from a background thread.
 */
public class RemoteApiClient {

    public static class ApiException extends Exception {
        public ApiException(String message) {
            super(message);
        }
    }

    public static class PairingResult {
        public String token;
        public String fingerprint;
        public String baseUrl;
        public String serverName;
    }

    public static class RemoteRestartStatus {
        public boolean serverRunning;
        public boolean httpsRunning;
        public long uptimeMillis;
        public String status = "";
        public boolean inProgress;
        public String restartId = "";
        public String progressMessage = "";
        public long lastRestartRequestMillis;
        public long lastRestartCompletedMillis;
        public boolean lastRestartSuccess;
        public String lastRestartError = "";
        public String watchdogStatus = "";

        public static RemoteRestartStatus fromJson(JSONObject json) {
            RemoteRestartStatus s = new RemoteRestartStatus();
            if (json == null) return s;
            JSONObject r = json.has("restart") ? json.optJSONObject("restart") : json;
            if (r == null) r = json;
            s.serverRunning = json.optBoolean("serverRunning", r.optBoolean("serverRunning", false));
            s.httpsRunning = json.optBoolean("httpsRunning", r.optBoolean("httpsRunning", false));
            s.uptimeMillis = json.optLong("uptimeMillis", r.optLong("uptimeMillis", 0));
            s.status = r.optString("status", "");
            s.inProgress = r.optBoolean("inProgress", false);
            s.restartId = r.optString("restartId", "");
            s.progressMessage = r.optString("progressMessage", "");
            s.lastRestartRequestMillis = r.optLong("lastRestartRequestMillis", 0);
            s.lastRestartCompletedMillis = r.optLong("lastRestartCompletedMillis", 0);
            s.lastRestartSuccess = r.optBoolean("lastRestartSuccess", false);
            s.lastRestartError = r.optString("lastRestartError", "");
            s.watchdogStatus = json.optString("watchdogStatus", r.optString("watchdogStatus", ""));
            return s;
        }
    }

    public interface ReconnectCallback {
        void onProgress(String phase, String detail);
    }

    private static final String USER_AGENT = "PhoneServer-App/1.0 (Android)";

    private static String encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    public static boolean isHttpsRequiredForRemoteRestart(ServerProfile profile) {
        if (profile == null) return false;
        return profile.usesHttps() || isLoopbackHost(profile.ip);
    }

    private static boolean isLoopbackHost(String host) {
        if (host == null) return false;
        String trimmed = host.trim();
        return "127.0.0.1".equals(trimmed)
                || "localhost".equalsIgnoreCase(trimmed)
                || "::1".equals(trimmed)
                || "0:0:0:0:0:0:0:1".equals(trimmed);
    }

    public static RemoteRestartStatus restartServer(ServerProfile profile) throws ApiException {
        if (profile == null) throw new ApiException("No server profile selected");
        if (!isHttpsRequiredForRemoteRestart(profile)) {
            throw new ApiException("HTTPS is required for remote server restart. Update this server's scheme to HTTPS.");
        }
        try {
            JSONObject body = new JSONObject();
            body.put("confirm", true);
            JSONObject json = postJsonForResult(profile, "/api/v1/remote/server/restart", body);
            return RemoteRestartStatus.fromJson(json);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(e.getMessage() != null ? e.getMessage() : "Failed to restart server");
        }
    }

    public static RemoteRestartStatus getRemoteServerStatus(ServerProfile profile) throws ApiException {
        if (profile == null) throw new ApiException("No server profile selected");
        JSONObject json = getJson(profile, "/api/v1/remote/server/status");
        return RemoteRestartStatus.fromJson(json);
    }

    public static RemoteRestartStatus awaitReconnect(ServerProfile profile, long timeoutMs,
                                                     long pollIntervalMs, ReconnectCallback callback)
            throws ApiException {
        if (profile == null) throw new ApiException("No server profile selected");
        long deadline = System.currentTimeMillis() + Math.max(2000L, timeoutMs);
        long sleepMs = Math.max(250L, pollIntervalMs);
        try {
            Thread.sleep(450L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException("Reconnect interrupted");
        }
        while (System.currentTimeMillis() < deadline) {
            if (callback != null) {
                callback.onProgress("reconnecting",
                        "Reconnecting to " + profile.ip + ":" + profile.port + "…");
            }
            try {
                RemoteRestartStatus status = getRemoteServerStatus(profile);
                if (status.inProgress) {
                    if (callback != null) {
                        callback.onProgress(status.status,
                                status.progressMessage.isEmpty()
                                        ? "Server restart in progress…" : status.progressMessage);
                    }
                } else if (status.serverRunning) {
                    if (callback != null) {
                        callback.onProgress("verifying", "Server online; verified healthy");
                    }
                    return status;
                }
            } catch (ApiException e) {
                // Fallback if server is temporarily down during restart or lacks /remote/server/status
                if (isOnline(profile)) {
                    RemoteRestartStatus fallback = new RemoteRestartStatus();
                    fallback.serverRunning = true;
                    fallback.httpsRunning = profile.usesHttps();
                    fallback.lastRestartCompletedMillis = System.currentTimeMillis();
                    fallback.lastRestartSuccess = true;
                    if (callback != null) {
                        callback.onProgress("completed", "Server is back online");
                    }
                    return fallback;
                }
            }
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) break;
            try {
                Thread.sleep(Math.min(sleepMs, remaining));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ApiException("Reconnect interrupted");
            }
        }
        throw new ApiException("Could not reconnect to " + profile.ip + ":" + profile.port
                + " within " + (timeoutMs / 1000L) + "s. Verify Wi-Fi/network, HTTPS settings, "
                + "or check Watchdog on the target device.");
    }

    /** Quick reachability check - hits the public /status endpoint with a short timeout. No password needed. */
    public static boolean isOnline(ServerProfile profile) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(profile.baseUrl() + "/status");
            conn = openConnection(profile, url);
            conn.setConnectTimeout(2500);
            applyAuth(conn, profile);
            conn.setReadTimeout(2500);
            int code = conn.getResponseCode();
            return code == 200;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static StatsSnapshot getStats(ServerProfile profile) throws ApiException {
        JSONObject json = getJson(profile, "/api/stats");
        try {
            StatsSnapshot snap = new StatsSnapshot();
            snap.requestCount = json.optLong("requestCount", 0);
            snap.bytesUp = json.optLong("bytesUp", 0);
            snap.bytesDown = json.optLong("bytesDown", 0);
            snap.activeClients = json.optInt("activeClients", 0);
            snap.ramUsedPercent = json.optInt("ramUsedPercent", 0);
            snap.appCpuPercent = json.optInt("appCpuPercent", 0);
            snap.uptimeMillis = json.optLong("uptimeMillis", 0);

            JSONArray clientsArr = json.optJSONArray("clients");
            if (clientsArr != null) {
                for (int i = 0; i < clientsArr.length(); i++) {
                    JSONObject c = clientsArr.getJSONObject(i);
                    StatsSnapshot.ClientEntry entry = new StatsSnapshot.ClientEntry();
                    entry.ip = c.optString("ip");
                    entry.os = c.optString("os");
                    entry.browser = c.optString("browser");
                    entry.lastSeen = c.optLong("lastSeen");
                    snap.clients.add(entry);
                }
            }

            JSONArray endpointsArr = json.optJSONArray("topEndpoints");
            if (endpointsArr != null) {
                for (int i = 0; i < endpointsArr.length(); i++) {
                    JSONObject e = endpointsArr.getJSONObject(i);
                    StatsSnapshot.EndpointEntry entry = new StatsSnapshot.EndpointEntry();
                    entry.path = e.optString("path");
                    entry.count = e.optInt("count");
                    snap.topEndpoints.add(entry);
                }
            }

            JSONArray activityArr = json.optJSONArray("recentActivity");
            if (activityArr != null) {
                for (int i = 0; i < activityArr.length(); i++) {
                    JSONObject a = activityArr.getJSONObject(i);
                    StatsSnapshot.ActivityEntry entry = new StatsSnapshot.ActivityEntry();
                    entry.type = a.optString("type");
                    entry.message = a.optString("message");
                    entry.time = a.optLong("time");
                    snap.recentActivity.add(entry);
                }
            }

            return snap;
        } catch (Exception e) {
            throw new ApiException("Unexpected stats response from server");
        }
    }

    public static List<RemoteEntry> browse(ServerProfile profile, String path) throws ApiException {
        String query = "path=" + encode(path == null ? "" : path);
        JSONObject json = getJson(profile, "/api/browse?" + query);
        List<RemoteEntry> result = new ArrayList<>();
        try {
            JSONArray entries = json.getJSONArray("entries");
            for (int i = 0; i < entries.length(); i++) {
                JSONObject e = entries.getJSONObject(i);
                result.add(new RemoteEntry(
                        e.getString("name"),
                        e.getBoolean("isDir"),
                        e.optLong("size", 0),
                        e.optLong("modified", 0)
                ));
            }
        } catch (Exception e) {
            throw new ApiException("Unexpected response from server");
        }
        return result;
    }

    public static void mkdir(ServerProfile profile, String path, String name) throws ApiException {
        try {
            JSONObject body = new JSONObject();
            body.put("path", path == null ? "" : path);
            body.put("name", name);
            postJson(profile, "/api/mkdir", body);
        } catch (Exception e) {
            throw new ApiException(e.getMessage() != null ? e.getMessage() : "Failed to create folder");
        }
    }

    public static void delete(ServerProfile profile, String path) throws ApiException {
        try {
            JSONObject body = new JSONObject();
            body.put("path", path);
            postJson(profile, "/api/delete", body);
        } catch (Exception e) {
            throw new ApiException(e.getMessage() != null ? e.getMessage() : "Delete failed");
        }
    }

    public static void rename(ServerProfile profile, String path, String newName) throws ApiException {
        try {
            JSONObject body = new JSONObject();
            body.put("path", path);
            body.put("newName", newName);
            postJson(profile, "/api/rename", body);
        } catch (Exception e) {
            throw new ApiException(e.getMessage() != null ? e.getMessage() : "Rename failed");
        }
    }

    public static void upload(ServerProfile profile, String targetPath, ContentResolver resolver, Uri fileUri, String filename) throws ApiException {
        String boundary = "PhoneServerBoundary" + UUID.randomUUID();
        HttpURLConnection conn = null;
        try {
            byte[] header = ("--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n"
                    + "Content-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8);
            byte[] footer = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);

            ByteArrayOutputStream fileBuffer = new ByteArrayOutputStream();
            try (InputStream in = resolver.openInputStream(fileUri)) {
                if (in == null) throw new IOException("Could not read file");
                byte[] buffer = new byte[8192];
                int len;
                while ((len = in.read(buffer)) != -1) {
                    fileBuffer.write(buffer, 0, len);
                }
            }
            byte[] fileBytes = fileBuffer.toByteArray();

            int totalLength = header.length + fileBytes.length + footer.length;

            URL url = new URL(profile.baseUrl() + "/api/upload?path=" + encode(targetPath == null ? "" : targetPath));
            conn = openConnection(profile, url);
            conn.setDoOutput(true);
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(10000);
            applyAuth(conn, profile);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            // Fixed-length streaming so the request carries a real Content-Length
            // header - our server reads the body by that header and does not
            // understand chunked transfer encoding.
            conn.setFixedLengthStreamingMode(totalLength);

            try (OutputStream out = conn.getOutputStream()) {
                out.write(header);
                out.write(fileBytes);
                out.write(footer);
            }

            int code = conn.getResponseCode();
            if (code != 200) {
                throw new ApiException("Upload failed (server responded " + code + ")");
            }
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException("Upload failed: " + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Downloads a remote file into destFile. path uses "/" separators, e.g. "photos/trip.jpg". */
    public static void download(ServerProfile profile, String path, File destFile) throws ApiException {
        HttpURLConnection conn = null;
        try {
            String[] segments = path.split("/");
            StringBuilder encodedPath = new StringBuilder();
            for (String seg : segments) {
                if (seg.isEmpty()) continue;
                if (encodedPath.length() > 0) encodedPath.append("/");
                encodedPath.append(encode(seg));
            }
            URL url = new URL(profile.baseUrl() + "/files/" + encodedPath);
            conn = openConnection(profile, url);
            conn.setConnectTimeout(10000);
            applyAuth(conn, profile);
            conn.setReadTimeout(30000);

            int code = conn.getResponseCode();
            if (code != 200) {
                throw new ApiException("Download failed (server responded " + code + ")");
            }

            try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(destFile)) {
                byte[] buffer = new byte[8192];
                int len;
                while ((len = in.read(buffer)) != -1) {
                    out.write(buffer, 0, len);
                }
            }
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException("Download failed: " + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static PairingResult redeemPairing(ServerProfile profile, String code, String deviceName)
            throws ApiException {
        HttpURLConnection conn = null;
        try {
            JSONObject body = new JSONObject();
            body.put("code", code);
            body.put("deviceName", deviceName == null ? "Android device" : deviceName);
            URL url = new URL(profile.baseUrl() + "/api/pair");
            conn = openConnection(profile, url);
            conn.setDoOutput(true);
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Content-Type", "application/json");
            try (OutputStream out = conn.getOutputStream()) {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int response = conn.getResponseCode();
            InputStream stream = response >= 200 && response < 300
                    ? conn.getInputStream() : conn.getErrorStream();
            String text = readAll(stream);
            if (response != 201 && response != 200) {
                String message = "Pairing failed (" + response + ")";
                try {
                    JSONObject error = new JSONObject(text);
                    if (error.has("error")) message = error.getString("error");
                } catch (Exception ignored) {
                }
                throw new ApiException(message);
            }
            JSONObject json = new JSONObject(text);
            PairingResult result = new PairingResult();
            result.token = json.optString("token", "");
            result.fingerprint = json.optString("fingerprint", "");
            result.baseUrl = json.optString("baseUrl", profile.baseUrl());
            result.serverName = json.optString("serverName", profile.name);
            if (result.token.isEmpty()) throw new ApiException("Server did not return a token");
            return result;
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException("Pairing failed: " + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static HttpURLConnection openConnection(ServerProfile profile, URL url) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        if (connection instanceof HttpsURLConnection) {
            TlsClient.configure((HttpsURLConnection) connection,
                    profile == null ? null : profile.fingerprint);
        }
        return connection;
    }

    private static void applyAuth(HttpURLConnection connection, ServerProfile profile) {
        connection.setRequestProperty("User-Agent", USER_AGENT);
        if (profile == null) return;
        if (profile.token != null && !profile.token.isEmpty()) {
            connection.setRequestProperty("Authorization", "Bearer " + profile.token);
        } else if (profile.password != null && !profile.password.isEmpty()) {
            connection.setRequestProperty("X-Auth-Password", profile.password);
        }
    }

    // ---- low-level helpers ----

    private static JSONObject getJson(ServerProfile profile, String pathAndQuery) throws ApiException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(profile.baseUrl() + pathAndQuery);
            conn = openConnection(profile, url);
            conn.setConnectTimeout(8000);
            applyAuth(conn, profile);
            conn.setReadTimeout(15000);
            int code = conn.getResponseCode();
            InputStream stream = code == 200 ? conn.getInputStream() : conn.getErrorStream();
            String text = readAll(stream);
            if (code == 401) throw new ApiException("Wrong password");
            if (code != 200) throw new ApiException("Server responded " + code);
            return new JSONObject(text);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException("Could not reach server: " + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static void postJson(ServerProfile profile, String path, JSONObject body) throws ApiException {
        postJsonForResult(profile, path, body);
    }

    private static JSONObject postJsonForResult(ServerProfile profile, String path, JSONObject body) throws ApiException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(profile.baseUrl() + path);
            conn = openConnection(profile, url);
            conn.setDoOutput(true);
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(8000);
            applyAuth(conn, profile);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("Content-Type", "application/json");
            try (OutputStream out = conn.getOutputStream()) {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            InputStream stream = code == 200 ? conn.getInputStream() : conn.getErrorStream();
            String text = readAll(stream);
            if (code == 401) throw new ApiException("Authentication failed (401)");
            if (code != 200) {
                String message = "Server responded " + code;
                try {
                    JSONObject err = new JSONObject(text);
                    if (err.has("error")) message = err.getString("error");
                } catch (Exception ignored) {
                }
                throw new ApiException(message);
            }
            return text == null || text.trim().isEmpty() ? new JSONObject() : new JSONObject(text);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException("Could not reach server: " + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int len;
        while ((len = in.read(chunk)) != -1) {
            buffer.write(chunk, 0, len);
        }
        return buffer.toString("UTF-8");
    }
}
