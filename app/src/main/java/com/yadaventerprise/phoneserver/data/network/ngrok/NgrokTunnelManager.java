package com.yadaventerprise.phoneserver.data.network.ngrok;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.reliability.DiagnosticRedactor;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import com.yadaventerprise.phoneserver.data.remote.RemoteAuditEntry;
import com.yadaventerprise.phoneserver.data.remote.RemoteAuditStore;
import com.yadaventerprise.phoneserver.service.ServerService;
import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Supervises the official ngrok v3 agent as a single child process of PhoneServer.
 *
 * <p>The agent forwards one public HTTPS endpoint to the existing {@link ServerService}
 * HTTP listener on {@code 127.0.0.1:<port>}; no second web server is created. All work
 * happens on a dedicated background thread. The authtoken is decrypted only in memory
 * and passed via the child environment (never argv, config file, logs or API responses).
 */
public final class NgrokTunnelManager {

    public static final String BINARY_NAME = "libngrok_agent.so";
    /** SHA-256 of the pinned official ngrok v3.39.17 linux-arm64 agent. */
    public static final String BINARY_SHA256 =
            "b0830922fa50b65f537587468c82d2115c7866b85eae9cf51e5d27db56abf097";
    public static final int CONTROL_PORT = 4040;
    private static final String CONTROL_BASE = "http://127.0.0.1:" + CONTROL_PORT;
    private static final String ENDPOINT_NAME = "phoneserver";
    private static final String TAG = "NgrokTunnelManager";
    private static final long[] RETRY_MS = {3000L, 6000L, 12000L, 24000L, 60000L};

    private static volatile NgrokTunnelManager instance;

    private final Context app;
    private final NgrokConfigStore store;
    private final Object stateLock = new Object();
    private final Deque<String> outputTail = new ArrayDeque<>(24);
    private final List<Listener> listeners = new ArrayList<>();

    private volatile String status = "Disconnected";
    private volatile String publicUrl = "";
    private volatile String localUpstream = "";
    private volatile String lastError = "";
    private volatile long startedAt = 0L;
    private volatile long lastAttemptAt = 0L;
    private volatile int failureCount = 0;
    private volatile int generation = 0;
    private volatile Process process = null;

    private HandlerThread thread;
    private Handler handler;
    private boolean receiverRegistered = false;
    private final BroadcastReceiver connectivityReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            onNetworkChanged();
        }
    };

    public interface Listener {
        void onStateChanged();
    }

    private NgrokTunnelManager(Context context) {
        this.app = context.getApplicationContext();
        this.store = NgrokConfigStore.get(app);
        JSONObject saved = store.get();
        this.lastError = saved.optString("lastError", "");
        this.lastAttemptAt = saved.optLong("lastAttemptAt", 0L);
    }

    public static NgrokTunnelManager get(Context context) {
        if (instance == null) {
            synchronized (NgrokTunnelManager.class) {
                if (instance == null) instance = new NgrokTunnelManager(context);
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public void addListener(Listener listener) {
        synchronized (stateLock) {
            if (!listeners.contains(listener)) listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        synchronized (stateLock) {
            listeners.remove(listener);
        }
    }

    // ---- configuration ----

    public static boolean isValidToken(String token) {
        if (token == null) return false;
        String t = token.trim();
        return t.length() >= 16 && t.length() <= 256 && t.matches("[A-Za-z0-9_-]+");
    }

    public boolean hasToken() {
        return store.hasToken();
    }

    public boolean setToken(String token) {
        if (!isValidToken(token)) return false;
        store.setToken(token.trim());
        lastError = "";
        notifyListeners();
        return true;
    }

    public void clearToken(String actor, String remoteIp) {
        stop(actor, remoteIp);
        store.clearToken();
        store.patch("publicExposureConfirmed", false);
        lastError = "";
        audit("ngrok.token_removed", actor, remoteIp, "authtoken removed and tunnel stopped", true);
        notifyListeners();
    }

    public void setAutoReconnect(boolean enabled) {
        store.patch("autoReconnect", enabled);
        if (!enabled) cancelPending();
        notifyListeners();
    }

    public void setPublicExposureConfirmed(boolean confirmed) {
        store.patch("publicExposureConfirmed", confirmed);
        notifyListeners();
    }

    // ---- lifecycle commands (all non-blocking) ----

    public void start(String actor, String remoteIp) {
        ensureWorker();
        handler.post(() -> beginStart(actor, remoteIp));
    }

    public void stop(String actor, String remoteIp) {
        ensureWorker();
        store.patch("desiredRunning", false);
        handler.post(() -> {
            cancelPending();
            stopProcess();
            status = "Disconnected";
            publicUrl = "";
            localUpstream = "";
            startedAt = 0L;
            failureCount = 0;
            saveRuntimeState();
            audit("ngrok.tunnel_stopped", actor, remoteIp, "tunnel stopped by administrator", true);
            notifyListeners();
        });
    }

    public void reconnect(String actor, String remoteIp) {
        ensureWorker();
        handler.post(() -> {
            cancelPending();
            stopProcess();
            status = "Disconnected";
            publicUrl = "";
            startedAt = 0L;
            saveRuntimeState();
            beginStart(actor, remoteIp);
        });
    }

    public void onServerStateChanged(boolean serverRunning) {
        if (!serverRunning) {
            if (process != null || !"Disconnected".equals(status)) {
                ensureWorker();
                handler.post(() -> {
                    cancelPending();
                    stopProcess();
                    status = "Disconnected";
                    publicUrl = "";
                    localUpstream = "";
                    startedAt = 0L;
                    saveRuntimeState();
                    audit("ngrok.tunnel_suspended", "system", "",
                            "local HTTP listener stopped; ngrok process terminated", true);
                    notifyListeners();
                });
            }
            return;
        }
        JSONObject cfg = store.get();
        if (cfg.optBoolean("desiredRunning", false) && cfg.optBoolean("publicExposureConfirmed", false)
                && hasToken() && (process == null || !isAlive(process))) {
            ensureWorker();
            handler.post(this::beginRecovery);
        }
    }

    public void onNetworkChanged() {
        JSONObject cfg = store.get();
        if (!cfg.optBoolean("desiredRunning", false)) return;
        ensureWorker();
        handler.post(() -> {
            if (process != null && isAlive(process) && !"Connected".equals(status)) {
                return; // start attempt already in flight
            }
            if ("Connected".equals(status) && process != null && isAlive(process)) return;
            beginRecovery();
        });
    }

    public void shutdown() {
        try {
            handler.removeCallbacksAndMessages(null);
        } catch (Exception ignored) {
        }
        stopProcess();
        if (receiverRegistered) {
            try {
                app.unregisterReceiver(connectivityReceiver);
            } catch (Exception ignored) {
            }
            receiverRegistered = false;
        }
        if (thread != null) {
            try {
                thread.quitSafely();
            } catch (Exception ignored) {
            }
            thread = null;
            handler = null;
        }
    }

    /** Synchronous loopback inspection API check. Call off the main thread. */
    public JSONObject testConnection() {
        JSONObject result = new JSONObject();
        try {
            JSONObject statusJson = getJson(CONTROL_BASE + "/api/status", 1500);
            boolean online = "online".equalsIgnoreCase(statusJson.optString("status", ""));
            result.put("online", online);
            result.put("agentVersion", statusJson.optString("agent_version", ""));
            String discovered = discoverPublicUrl();
            result.put("publicUrl", discovered);
            result.put("loopbackOnly", true);
            if (!online || discovered.isEmpty()) {
                result.put("ok", false);
                result.put("error", "ngrok agent is not online on 127.0.0.1:" + CONTROL_PORT);
            } else {
                result.put("ok", true);
            }
        } catch (Exception e) {
            try {
                result.put("ok", false);
                result.put("online", false);
                result.put("error", redact(sanitize(e.getMessage()), ""));
            } catch (Exception ignored) {
            }
        }
        return result;
    }

    /** Returns a public HTTPS URL for a server path without changing stored state. */
    public String publicUrlFor(String path) {
        if (!"Connected".equals(status) || publicUrl.isEmpty()) return "";
        String base = publicUrl.endsWith("/") ? publicUrl.substring(0, publicUrl.length() - 1) : publicUrl;
        if (path == null || path.isEmpty()) return base + "/";
        String p = path.startsWith("/") ? path : "/" + path;
        try {
            // Validate that path stays a normal server route, never a filesystem path.
            new URL(base + p).toURI();
        } catch (Exception e) {
            return "";
        }
        return base + p;
    }

    /** Creates and remembers a public link for a website path or share route. */
    public String publicLink(String path) {
        String link = publicUrlFor(path);
        if (!link.isEmpty()) store.patch("lastPublicLink", link);
        return link;
    }

    // ---- status ----

    public JSONObject statusJson() {
        JSONObject o = new JSONObject();
        try {
        JSONObject cfg = store.get();
        File binary = resolveBinary(app);
        long now = System.currentTimeMillis();
        o.put("status", status);
        o.put("connected", "Connected".equals(status));
        o.put("publicUrl", "Connected".equals(status) ? publicUrl : "");
        o.put("lastPublicUrl", cfg.optString("lastPublicUrl", ""));
        o.put("lastPublicLink", cfg.optString("lastPublicLink", ""));
        o.put("upstream", localUpstream.isEmpty() ? "http://127.0.0.1:" + ServerService.PORT : localUpstream);
        o.put("upstreamPort", ServerService.PORT);
        o.put("localIp", NetworkUtils.getLocalIpAddress());
        o.put("localUrl", "http://" + safeHost(NetworkUtils.getLocalIpAddress())
                + ":" + ServerService.PORT);
        o.put("serverRunning", ServerService.isServerRunning());
        o.put("startedAt", startedAt);
        o.put("durationSeconds", startedAt > 0 && "Connected".equals(status)
                ? Math.max(0, (now - startedAt) / 1000L) : 0L);
        o.put("lastAttemptAt", lastAttemptAt);
        o.put("lastAttemptText", lastAttemptAt > 0
                ? new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                        .format(new java.util.Date(lastAttemptAt)) : "-");
        o.put("lastError", redact(sanitize(lastError), ""));
        o.put("hasToken", hasToken());
        o.put("tokenEncrypted", NgrokSecretStore.isEncrypted(cfg.optString("encryptedToken")));
        o.put("autoReconnect", cfg.optBoolean("autoReconnect", true));
        o.put("publicExposureConfirmed", cfg.optBoolean("publicExposureConfirmed", false));
        o.put("desiredRunning", cfg.optBoolean("desiredRunning", false));
        o.put("agentInstalled", binary != null && binary.isFile());
        o.put("agentVersion", "3.39.17");
        o.put("controlApi", CONTROL_BASE + "/api");
        o.put("inspectionLoopbackOnly", true);
        o.put("updatedAt", now);
        } catch (Exception ignored) {
        }
        return o;
    }

    public static String safeHost(String host) {
        return host == null || host.isEmpty() ? "localhost" : host;
    }

    // ---- background worker ----

    private synchronized void ensureWorker() {
        if (thread == null || !thread.isAlive()) {
            thread = new HandlerThread("PhoneServer-NgrokSupervisor");
            thread.start();
            handler = new Handler(thread.getLooper());
        }
        if (!receiverRegistered) {
            try {
                app.registerReceiver(connectivityReceiver,
                        new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
                receiverRegistered = true;
            } catch (Exception ignored) {
            }
        }
    }

    private void beginRecovery() {
        if (!store.get().optBoolean("desiredRunning", false)) return;
        String token = store.decryptToken();
        if (!isValidToken(token)) {
            status = "Error";
            lastError = "ngrok authtoken is missing or invalid";
            saveRuntimeState();
            notifyListeners();
            return;
        }
        beginStart("system", "");
    }

    private void beginStart(String actor, String remoteIp) {
        int myGen = ++generation;
        lastAttemptAt = System.currentTimeMillis();
        JSONObject cfg = store.get();
        String token = store.decryptToken();
        if (!isValidToken(token)) {
            status = "Error";
            lastError = "ngrok authtoken is missing or invalid. Configure a token before creating a tunnel.";
            store.patch("lastAttemptAt", lastAttemptAt);
            saveRuntimeState();
            audit("ngrok.start_rejected", actor, remoteIp, "missing or invalid authtoken", false);
            notifyListeners();
            return;
        }
        if (!cfg.optBoolean("publicExposureConfirmed", false)) {
            status = "Error";
            lastError = "Confirm public exposure before starting a tunnel.";
            saveRuntimeState();
            audit("ngrok.start_rejected", actor, remoteIp, "public exposure not confirmed", false);
            notifyListeners();
            return;
        }
        if (!ServerService.isServerRunning()) {
            status = "Error";
            lastError = "Start the PhoneServer HTTP server before creating a public tunnel.";
            saveRuntimeState();
            audit("ngrok.start_rejected", actor, remoteIp, "local HTTP server not running", false);
            notifyListeners();
            return;
        }
        File binary = resolveBinary(app);
        if (binary == null || !binary.isFile()) {
            status = "Error";
            lastError = "Official ngrok agent is not bundled for this CPU architecture.";
            saveRuntimeState();
            audit("ngrok.start_rejected", actor, remoteIp, "ngrok agent binary unavailable", false);
            notifyListeners();
            return;
        }
        String digest = sha256(binary);
        if (!BINARY_SHA256.equalsIgnoreCase(digest)) {
            status = "Error";
            lastError = "ngrok agent checksum verification failed; execution blocked.";
            saveRuntimeState();
            audit("ngrok.start_rejected", actor, remoteIp, "agent checksum mismatch", false);
            notifyListeners();
            return;
        }
        if (process != null && isAlive(process)) {
            status = "Connected";
            notifyListeners();
            return;
        }

        store.patch("desiredRunning", true);
        status = "Connecting";
        lastError = "";
        outputTail.clear();
        notifyListeners();

        try {
            File workDir = new File(app.getFilesDir(), "ngrok");
            if (!workDir.exists()) workDir.mkdirs();
            SecurityPaths.restrict(workDir);
            File configFile = new File(workDir, "agent.yml");
            writeAgentConfig(configFile, ServerService.PORT);

            ProcessBuilder pb = new ProcessBuilder(
                    binary.getAbsolutePath(), "start",
                    "--config", configFile.getAbsolutePath(),
                    ENDPOINT_NAME);
            pb.directory(workDir);
            pb.environment().put("NGROK_AUTHTOKEN", token);
            pb.environment().put("SSL_CERT_DIR", "/system/etc/security/cacerts");
            pb.environment().put("HOME", workDir.getAbsolutePath());
            pb.environment().put("XDG_CONFIG_HOME", workDir.getAbsolutePath());
            pb.redirectErrorStream(false);
            Process started = pb.start();
            this.process = started;
            drain(started.getInputStream(), token);
            drain(started.getErrorStream(), token);
            waitForEndpoint(started, myGen, token, actor, remoteIp);
        } catch (Exception e) {
            if (myGen == generation) {
                status = "Error";
                lastError = redact(sanitize(e.getMessage()), token);
                saveRuntimeState();
                audit("ngrok.start_failed", actor, remoteIp, "could not launch ngrok agent", false);
                notifyListeners();
                scheduleRetry(false);
            }
        }
    }

    private void waitForEndpoint(Process p, int myGen, String token, String actor, String remoteIp) {
        long deadline = System.currentTimeMillis() + 25_000L;
        String url = "";
        while (System.currentTimeMillis() < deadline) {
            if (myGen != generation) return;
            if (!isAlive(p)) {
                onProcessExited(myGen, actor, remoteIp);
                return;
            }
            try {
                JSONObject agentStatus = getJson(CONTROL_BASE + "/api/status", 1200);
                if ("online".equalsIgnoreCase(agentStatus.optString("status", ""))) {
                    url = discoverPublicUrl();
                    if (!url.isEmpty() && isEndpointReachable(url)) {
                        if (myGen != generation) return;
                        status = "Connected";
                        publicUrl = url;
                        localUpstream = "http://127.0.0.1:" + ServerService.PORT;
                        startedAt = System.currentTimeMillis();
                        lastAttemptAt = startedAt;
                        lastError = "";
                        failureCount = 0;
                        saveRuntimeState();
                        audit("ngrok.tunnel_started", actor, remoteIp,
                                "public HTTPS endpoint online for upstream port " + ServerService.PORT, true);
                        notifyListeners();
                        return;
                    }
                }
            } catch (Exception ignored) {
            }
            try {
                Thread.sleep(600L);
            } catch (InterruptedException e) {
                if (myGen == generation) onProcessExited(myGen, actor, remoteIp);
                return;
            }
        }
        if (myGen != generation) return;
        status = "Error";
        lastError = outputTail.isEmpty()
                ? "ngrok agent did not establish a public endpoint before timeout"
                : sanitize(outputTail.peekLast());
        saveRuntimeState();
        audit("ngrok.start_failed", actor, remoteIp, "public endpoint readiness timeout", false);
        notifyListeners();
        scheduleRetry(true);
    }

    private boolean authenticationRejected() {
        synchronized (outputTail) {
            for (String line : outputTail) {
                if (line.contains("ERR_NGROK_105") || line.toLowerCase(Locale.US).contains("authentication failed")) {
                    return true;
                }
            }
        }
        return false;
    }

    private void onProcessExited(int myGen, String actor, String remoteIp) {
        if (myGen != generation) return;
        Process p = process;
        this.process = null;
        String detail = outputTail.isEmpty() ? "ngrok agent exited unexpectedly" : sanitize(outputTail.peekLast());
        status = "Error";
        publicUrl = "";
        startedAt = 0L;
        lastError = redact(detail, "");
        saveRuntimeState();
        audit("ngrok.tunnel_disconnected", actor, remoteIp, "agent process exited", false);
        notifyListeners();
        if (authenticationRejected()) {
            store.patch("desiredRunning", false);
            lastError = "ngrok rejected the authtoken (ERR_NGROK_105); replace it in ngrok settings";
            saveRuntimeState();
            notifyListeners();
            return;
        }
        scheduleRetry(true);
    }

    private void scheduleRetry(boolean incrementFailure) {
        if (authenticationRejected()) {
            store.patch("desiredRunning", false);
            return;
        }
        if (incrementFailure) failureCount++;
        JSONObject cfg = store.get();
        if (!cfg.optBoolean("desiredRunning", false) || !cfg.optBoolean("autoReconnect", true)) return;
        if (!ServerService.isServerRunning() || !isNetworkAvailable()) return;
        int idx = Math.max(0, Math.min(failureCount - 1, RETRY_MS.length - 1));
        long delay = RETRY_MS[idx];
        handler.postDelayed(this::beginRecovery, delay);
    }

    private void cancelPending() {
        generation++;
        if (handler != null) handler.removeCallbacksAndMessages(null);
    }

    private void stopProcess() {
        Process p = process;
        process = null;
        if (p == null) return;
        p.destroy();
        long deadline = System.currentTimeMillis() + 2000L;
        while (System.currentTimeMillis() < deadline && isAlive(p)) {
            try {
                Thread.sleep(100L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (isAlive(p)) p.destroy();
    }

    /** API 24-compatible liveness check (Process.isAlive requires API 26). */
    private static boolean isAlive(Process p) {
        if (p == null) return false;
        try {
            p.exitValue();
            return false;
        } catch (IllegalThreadStateException e) {
            return true;
        }
    }

    private void saveRuntimeState() {
        try {
            JSONObject cfg = store.get();
            cfg.put("lastError", redact(sanitize(lastError), ""));
            cfg.put("lastAttemptAt", lastAttemptAt);
            if ("Connected".equals(status) && !publicUrl.isEmpty()) cfg.put("lastPublicUrl", publicUrl);
            store.save(cfg);
        } catch (Exception ignored) {
        }
    }

    private void notifyListeners() {
        List<Listener> copy;
        synchronized (stateLock) {
            copy = new ArrayList<>(listeners);
        }
        for (Listener l : copy) {
            try {
                l.onStateChanged();
            } catch (Exception ignored) {
            }
        }
    }

    private void audit(String event, String actor, String ip, String details, boolean allowed) {
        try {
            RemoteAuditStore.get(app).append(event, actor == null || actor.isEmpty() ? "admin" : actor,
                    "ngrok.tunnel", ip == null ? "" : ip, sanitize(details), allowed);
        } catch (Exception e) {
            Log.w(TAG, "could not record ngrok audit entry", e);
        }
    }

    // ---- loopback agent API ----

    private static String discoverPublicUrl() {
        try {
            JSONObject endpoints = getJson(CONTROL_BASE + "/api/endpoints", 1500);
            JSONArray arr = endpoints.optJSONArray("endpoints");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject e = arr.optJSONObject(i);
                    if (e == null) continue;
                    String name = e.optString("name", "");
                    String url = e.optString("url", "");
                    if ((ENDPOINT_NAME.equals(name) || url.startsWith("https://")) && validPublicUrl(url)) {
                        return url;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        try {
            JSONObject tunnels = getJson(CONTROL_BASE + "/api/tunnels", 1500);
            JSONArray arr = tunnels.optJSONArray("tunnels");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject t = arr.optJSONObject(i);
                    if (t == null) continue;
                    String url = t.optString("public_url", "");
                    if (validPublicUrl(url)) return url;
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    static boolean validPublicUrl(String url) {
        if (url == null || !url.startsWith("https://")) return false;
        try {
            URL u = new URL(url);
            String host = u.getHost();
            return host != null && host.contains(".") && !"localhost".equals(host)
                    && !host.startsWith("127.") && !host.startsWith("10.") && !host.startsWith("192.168.");
        } catch (Exception e) {
            return false;
        }
    }

    /** Checks that the reported public endpoint actually serves an HTTP response. */
    private static boolean isEndpointReachable(String url) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url + "/").openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);
            conn.setInstanceFollowRedirects(false);
            int code = conn.getResponseCode();
            conn.getInputStream().close();
            return code > 0 && code < 500;
        } catch (Exception e) {
            // A non-2xx HTTP response still proves the endpoint is reachable.
            try {
                return conn != null && conn.getResponseCode() > 0 && conn.getResponseCode() < 500;
            } catch (Exception ignored) {
                return false;
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static JSONObject getJson(String url, int timeoutMs) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            if (conn.getResponseCode() != 200) throw new IllegalStateException("HTTP " + conn.getResponseCode());
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
                return new JSONObject(sb.toString());
            }
        } finally {
            conn.disconnect();
        }
    }

    private boolean isNetworkAvailable() {
        try {
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            NetworkInfo info = cm.getActiveNetworkInfo();
            return info != null && info.isConnected();
        } catch (Exception e) {
            return true;
        }
    }

    // ---- config & process output hygiene ----

    /**
     * Returns a verified, owner-executable path to the bundled agent.
     * Android extracts native libraries without exec permission, so the extracted file is
     * chmod'd in place and copied to app-private storage only if that is not possible.
     * The SHA-256 digest is verified before the file can be executed.
     */
    static File resolveBinary(Context context) {
        try {
            String dir = context.getApplicationInfo().nativeLibraryDir;
            if (dir == null || dir.isEmpty()) return null;
            File src = new File(dir, BINARY_NAME);
            if (!src.isFile()) return null;
            String cached = cachedBinaryPath;
            if (!cached.isEmpty() && cachedBinaryLength == src.length()
                    && cachedBinaryModified == src.lastModified()) {
                File hit = new File(cached);
                if (hit.isFile()) return hit;
            }
            if (!BINARY_SHA256.equalsIgnoreCase(sha256(src))) return null;
            //noinspection ResultOfMethodCallIgnored
            src.setExecutable(true, true);
            if (src.canExecute()) {
                cacheBinary(src);
                return src;
            }
            File outDir = new File(context.getApplicationContext().getFilesDir(), "ngrok");
            if (!outDir.exists() && !outDir.mkdirs()) return null;
            SecurityPaths.restrict(outDir);
            File dst = new File(outDir, BINARY_NAME);
            if (!dst.isFile() || !BINARY_SHA256.equalsIgnoreCase(sha256(dst))) {
                File tmp = new File(outDir, BINARY_NAME + ".tmp");
                try (java.io.InputStream in = new FileInputStream(src);
                     java.io.OutputStream out = new java.io.FileOutputStream(tmp, false)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    out.flush();
                }
                if (!BINARY_SHA256.equalsIgnoreCase(sha256(tmp))) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    return null;
                }
                if (!tmp.renameTo(dst)) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    return null;
                }
            }
            //noinspection ResultOfMethodCallIgnored
            dst.setReadable(true, true);
            //noinspection ResultOfMethodCallIgnored
            dst.setWritable(true, true);
            //noinspection ResultOfMethodCallIgnored
            dst.setExecutable(true, true);
            if (dst.isFile()) {
                cacheBinary(dst);
                return dst;
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static volatile String cachedBinaryPath = "";
    private static volatile long cachedBinaryLength = -1;
    private static volatile long cachedBinaryModified = -1;

    private static void cacheBinary(File verified) {
        cachedBinaryPath = verified.getAbsolutePath();
        cachedBinaryLength = verified.length();
        cachedBinaryModified = verified.lastModified();
    }

    static String sha256(File file) {
        try (FileInputStream in = new FileInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format(Locale.US, "%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    static String writeAgentConfig(File file, int upstreamPort) throws Exception {
        String yaml = "version: 3\n"
                + "agent:\n"
                + "  web_addr: 127.0.0.1:" + CONTROL_PORT + "\n"
                + "  update_check: false\n"
                + "  remote_management: false\n"
                + "  inspect_db_size: 1048576\n"
                + "endpoints:\n"
                + "  - name: " + ENDPOINT_NAME + "\n"
                + "    upstream:\n"
                + "      url: http://127.0.0.1:" + upstreamPort + "\n"
                + "    traffic_policy:\n"
                + "      on_http_request:\n"
                + "        - expressions:\n"
                + "            - req.url.path.startsWith('/admin')\n"
                + "          actions:\n"
                + "            - type: custom-response\n"
                + "              config:\n"
                + "                status_code: 403\n"
                + "                body: PhoneServer admin is not publicly exposed\n"
                + "        - expressions:\n"
                + "            - req.url.path.startsWith('/api/v1/admin')\n"
                + "          actions:\n"
                + "            - type: custom-response\n"
                + "              config:\n"
                + "                status_code: 403\n"
                + "                body: PhoneServer admin API is not publicly exposed\n";
        try (FileWriter writer = new FileWriter(file, false)) {
            writer.write(yaml);
        }
        SecurityPaths.restrict(file);
        return yaml;
    }

    private void drain(final java.io.InputStream stream, final String token) {
        Thread t = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String clean = redact(sanitize(line), token);
                    if (clean.length() > 400) clean = clean.substring(0, 400);
                    synchronized (outputTail) {
                        outputTail.addLast(clean);
                        while (outputTail.size() > 24) outputTail.removeFirst();
                    }
                }
            } catch (Exception ignored) {
            }
        }, "PhoneServer-NgrokOutput");
        t.setDaemon(true);
        t.start();
    }

    static String sanitize(String value) {
        return value == null ? "" : DiagnosticRedactor.sanitize(value.trim());
    }

    /** Removes the authtoken and any token-bearing key/value pairs from diagnostics. */
    public static String redact(String value, String token) {
        if (value == null || value.isEmpty()) return "";
        String out = value;
        if (token != null && !token.isEmpty()) out = out.replace(token, "[REDACTED]");
        out = out.replaceAll("(?i)(NGROK_AUTHTOKEN|authtoken|token)\\s*[=:]\\s*[^\\s,;}'\"]+", "$1=[REDACTED]");
        out = out.replaceAll("\\b(\\d{1,3})\\.(\\d{1,3})\\.\\d{1,3}\\.\\d{1,3}\\b", "$1.$2.*.*");
        return out;
    }
}
