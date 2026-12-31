package com.yadaventerprise.phoneserver.network.http;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.network.proxy.ProxyRule;
import com.yadaventerprise.phoneserver.data.network.proxy.ProxyRuleStore;
import com.yadaventerprise.phoneserver.data.security.AccessLogEntry;
import com.yadaventerprise.phoneserver.data.security.AccessLogStore;
import com.yadaventerprise.phoneserver.data.security.FileAccessAudit;
import com.yadaventerprise.phoneserver.data.security.IntrusionDetector;
import com.yadaventerprise.phoneserver.data.security.IpBlockStore;
import com.yadaventerprise.phoneserver.data.security.SecuritySettingsStore;
import com.yadaventerprise.phoneserver.data.database.Records;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import com.yadaventerprise.phoneserver.data.security.TokenPolicyStore;
import com.yadaventerprise.phoneserver.data.servers.ApiEndpointStore;
import com.yadaventerprise.phoneserver.data.tokens.TokenStore;
import com.yadaventerprise.phoneserver.data.stats.DeviceStats;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.webhooks.WebhookDispatcher;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.files.TrashStore;
import com.yadaventerprise.phoneserver.data.files.TrashEntry;
import com.yadaventerprise.phoneserver.data.files.FileVersion;
import com.yadaventerprise.phoneserver.data.files.FileVersionStore;
import com.yadaventerprise.phoneserver.model.ApiEndpointConfig;
import com.yadaventerprise.phoneserver.model.KeyValue;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfigStore;
import com.yadaventerprise.phoneserver.security.PathGuard;
import com.yadaventerprise.phoneserver.service.ServerService;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import javax.net.ssl.SSLContext;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * A small, dependency-free HTTP server built on plain java.net sockets.
 *
 * Public (no password needed):
 *   GET  /                 -> website/index.html
 *   GET  /status           -> basic JSON status
 *
 * Protected by the access password (see ContentStore.getPassword), sent as
 * either header "X-Auth-Password" or query param "pw":
 *   GET  /files/<path>          -> downloads a file
 *   GET  /api/browse?path=..    -> JSON listing of a folder
 *   POST /api/mkdir             -> JSON body {"path":"..","name":".."}
 *   POST /api/delete            -> JSON body {"path":".."}  (file or folder, recursive)
 *   POST /api/rename            -> JSON body {"path":"..","newName":".."}
 *   POST /api/upload?path=..    -> multipart/form-data, field "file"
 *   GET  /api/versions?path=..  -> JSON version history of a public file
 *   GET  /api/versions/download?versionId=.., POST /api/versions/restore,
 *        POST|DELETE /api/versions/delete
 *   GET  /api/<custom>          -> user-defined JSON endpoints (unprotected, unrelated to files)
 *
 * One thread per connection. Simple on purpose - this runs on a phone, not a
 * data-center box, and simple code is far easier to keep working than clever code.
 */
public class SimpleHttpServer {

    private static final String TAG = "SimpleHttpServer";

    /** Longest request/header line accepted; anything larger is treated as a malformed request. */
    private static final int MAX_HEADER_LINE = 8192;
    /** Maximum number of request headers accepted. */
    private static final int MAX_HEADERS = 100;
    /** How long a client may stay silent before its connection is dropped (slowloris defence). */
    private static final int CLIENT_TIMEOUT_MS = 15_000;
    /** Maximum simultaneous client threads, so a connection flood cannot exhaust the device. */
    private static final int MAX_CLIENTS = 64;
    /** Bundled admin files are immutable for the life of the process. */
    private static final Map<String, byte[]> ADMIN_ASSET_CACHE = new ConcurrentHashMap<>();
    /** Bundled website template files, used until the user edits the on-device site. */
    private static final Map<String, byte[]> WEBSITE_ASSET_CACHE = new ConcurrentHashMap<>();

    private final int port;
    private final Context appContext;
    private final SSLContext sslContext;
    private final Semaphore clientSlots = new Semaphore(MAX_CLIENTS);
    private final Set<Socket> activeSockets = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private volatile boolean running = false;
    private volatile String lastStartError = "";

    public SimpleHttpServer(Context context, int port) {
        this(context, port, null);
    }

    public SimpleHttpServer(Context context, int port, SSLContext sslContext) {
        this.appContext = context.getApplicationContext();
        this.port = port;
        this.sslContext = sslContext;
    }

    public boolean isSecure() {
        return sslContext != null;
    }

    public boolean isRunning() {
        return running;
    }

    public int getPort() {
        return serverSocket != null && serverSocket.isBound() ? serverSocket.getLocalPort() : port;
    }

    public synchronized boolean start() {
        if (running) return true;
        lastStartError = "";
        try {
            serverSocket = sslContext == null
                    ? new ServerSocket()
                    : sslContext.getServerSocketFactory().createServerSocket();
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new InetSocketAddress(port));
            running = true;
            acceptThread = new Thread(this::acceptLoop, "PhoneServer-Accept");
            acceptThread.start();
            Log.i(TAG, "Server started on port " + getPort());
            return true;
        } catch (IOException e) {
            lastStartError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            Log.e(TAG, "Failed to start server", e);
            if (serverSocket != null) {
                try {
                    serverSocket.close();
                } catch (IOException ignored) {
                }
                serverSocket = null;
            }
            running = false;
            return false;
        }
    }

    public String getLastStartError() {
        return lastStartError;
    }

    public int getActiveClientCount() {
        return MAX_CLIENTS - clientSlots.availablePermits();
    }

    public synchronized void stop() {
        stopGracefully(0);
    }

    public synchronized void stopGracefully(long waitMillis) {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {
        }
        serverSocket = null;
        long deadline = System.currentTimeMillis() + Math.max(0, waitMillis);
        while (waitMillis > 0 && clientSlots.availablePermits() < MAX_CLIENTS) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) break;
            try {
                wait(Math.min(50, remaining));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        for (Socket active : new ArrayList<>(activeSockets)) {
            try {
                active.close();
            } catch (IOException ignored) {
            }
        }
        if (acceptThread != null) acceptThread.interrupt();
        Log.i(TAG, "Server stopped");
    }

    private void acceptLoop() {
        while (running) {
            Socket client;
            try {
                client = serverSocket.accept();
            } catch (IOException e) {
                if (running) Log.e(TAG, "Accept failed", e);
                continue;
            }
            String remoteIp = client.getInetAddress() != null
                    ? client.getInetAddress().getHostAddress() : "unknown";
            ConnectionRecord record = ConnectionMonitor.begin(remoteIp);
            record.secure = isSecure();
            if (!clientSlots.tryAcquire()) {
                // Too many clients already being served: shed load instead of spawning unbounded threads.
                try {
                    client.getOutputStream().write("HTTP/1.1 503 Service Unavailable\r\nConnection: close\r\nContent-Length: 0\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                } catch (IOException ignored) {
                }
                ConnectionMonitor.complete(record, 503, 0, false, "load shed");
                try {
                    client.close();
                } catch (IOException ignored) {
                }
                continue;
            }
            try {
                Thread t = new Thread(() -> handleClient(client, record), "PhoneServer-Client");
                t.start();
            } catch (Throwable t) {
                ConnectionMonitor.complete(record, 503, 0, false, "client thread unavailable");
                clientSlots.release();
                try {
                    client.close();
                } catch (IOException ignored) {
                }
                Log.e(TAG, "Could not start client thread", t);
            }
        }
    }

    // ---- request reading (byte-safe, so binary uploads survive intact) ----

    /**
     * Cap for request bodies buffered into memory for the JSON data API. Larger
     * bodies (file uploads) are streamed straight off the socket instead, so a
     * phone is never asked to hold a big upload in RAM. Multipart uploads, which
     * are parsed in memory, are rejected above this size.
     */
    static final int MAX_BUFFERED_API_BODY = 64 * 1024 * 1024;

    public static class Request {
        public String method;
        public String path;
        /** Original request target including the query string, used by the reverse proxy. */
        public String rawTarget = "";
        public boolean secure;
        public String remoteIp = "unknown";
        Map<String, String> query = new HashMap<>();
        public Map<String, String> headers = new HashMap<>();
        byte[] body = new byte[0];
        /** When non-null the body was NOT buffered and must be read from here. */
        java.io.InputStream bodyStream;
        long contentLength = -1;
        /** Set when a buffered body exceeded {@link #MAX_BUFFERED_API_BODY}. */
        boolean bodyTooLarge = false;
        long startedAtMillis;
        int responseStatus;
        long responseBytes;
        public String actor = "anonymous";
        String tokenId = "";
        boolean blocked;
        boolean quotaReserved;
        /** Set for live client connections so the load balancer can tunnel WebSockets. */
        java.net.Socket socket;
        java.io.InputStream rawInput;
    }

    private static final ThreadLocal<Request> CURRENT_REQUEST = new ThreadLocal<>();

    /** Called by response writers so the access log records the real status code. */
    static void noteStatus(int code) {
        Request req = CURRENT_REQUEST.get();
        if (req != null) req.responseStatus = code;
    }

    static void noteResponseBytes(long bytes) {
        Request req = CURRENT_REQUEST.get();
        if (req != null && bytes > 0) req.responseBytes = bytes;
    }

    static void noteActor(String actor, String tokenId) {
        Request req = CURRENT_REQUEST.get();
        if (req == null) return;
        req.actor = actor == null ? "anonymous" : actor;
        req.tokenId = tokenId == null ? "" : tokenId;
    }

    private String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int prev = -1;
        int c;
        while ((c = in.read()) != -1) {
            if (prev == '\r' && c == '\n') {
                byte[] bytes = buf.toByteArray();
                return new String(bytes, 0, bytes.length - 1, StandardCharsets.ISO_8859_1);
            }
            buf.write(c);
            if (buf.size() > MAX_HEADER_LINE) throw new IOException("header line too long");
            prev = c;
        }
        if (buf.size() == 0) return null;
        return buf.toString("ISO-8859-1");
    }

    private Request readRequest(InputStream in) throws IOException {
        String requestLine = readLine(in);
        if (requestLine == null || requestLine.isEmpty()) return null;

        Request req = new Request();
        req.secure = sslContext != null;
        String[] parts = requestLine.split(" ");
        if (parts.length < 2) return null;
        req.method = parts[0];

        String fullPath = parts[1];
        req.rawTarget = fullPath;
        int q = fullPath.indexOf('?');
        if (q >= 0) {
            req.path = fullPath.substring(0, q);
            parseQuery(fullPath.substring(q + 1), req.query);
        } else {
            req.path = fullPath;
        }

        String line;
        int headerCount = 0;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            if (++headerCount > MAX_HEADERS) throw new IOException("too many headers");
            int colon = line.indexOf(':');
            if (colon > 0) {
                String key = line.substring(0, colon).trim().toLowerCase(Locale.US);
                String value = line.substring(colon + 1).trim();
                req.headers.put(key, value);
            }
        }

        int contentLength = 0;
        String cl = req.headers.get("content-length");
        if (cl != null) {
            try {
                contentLength = Integer.parseInt(cl.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        req.contentLength = contentLength;

        // Large binary uploads are streamed straight off the socket by the data
        // API instead of being buffered, so the device never holds a whole
        // multi-hundred-megabyte file in memory just to receive it.
        if (DataApi.wantsStreamedBody(req.method, req.path, req.headers)
                || WebDavHandler.wantsStreamedBody(req.method, req.path)
                || ("/api/upload/chunk".equals(req.path) && ("POST".equalsIgnoreCase(req.method) || "PUT".equalsIgnoreCase(req.method)))) {
            req.bodyStream = in;
            return req;
        }

        // Every non-streamed body is bounded, regardless of path. Before this
        // cap, a request to any non-API path could declare a huge Content-Length
        // and make the device allocate that much memory before authentication.
        if (contentLength > MAX_BUFFERED_API_BODY) {
            req.bodyTooLarge = true;
            return req;
        }
        if (contentLength > 0) {
            req.body = readExactly(in, contentLength);
        }

        return req;
    }

    private byte[] readExactly(InputStream in, int length) throws IOException {
        // Grow with the bytes that actually arrive instead of pre-allocating the
        // declared Content-Length. A client that only sends a header can no
        // longer make the device reserve (and possibly exhaust) memory upfront.
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(Math.min(length, 8192));
        byte[] chunk = new byte[8192];
        int remaining = length;
        while (remaining > 0) {
            int r = in.read(chunk, 0, Math.min(chunk.length, remaining));
            if (r == -1) break;
            buffer.write(chunk, 0, r);
            remaining -= r;
        }
        return buffer.toByteArray();
    }

    private void parseQuery(String query, Map<String, String> out) {
        if (query == null || query.isEmpty()) return;
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            try {
                if (eq >= 0) {
                    String key = URLDecoder.decode(pair.substring(0, eq), "UTF-8");
                    String value = URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                    out.put(key, value);
                } else if (!pair.isEmpty()) {
                    out.put(URLDecoder.decode(pair, "UTF-8"), "");
                }
            } catch (Exception ignored) {
            }
        }
    }

    // ---- connection handling ----

    /** Common byte counter exposed to the load-balancer forwarder. */
    interface CountingStream {
        long count();
    }

    /** Wraps the socket's InputStream just to count bytes actually read from a client. */
    private static class CountingInputStream extends InputStream implements CountingStream {
        private final InputStream delegate;
        private long count = 0;

        CountingInputStream(InputStream delegate) {
            this.delegate = delegate;
        }

        @Override
        public int read() throws IOException {
            int value = delegate.read();
            if (value >= 0) {
                count++;
                com.yadaventerprise.phoneserver.data.network.BandwidthLimiter.get().acquireUpload(1);
            }
            return value;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int read = delegate.read(b, off, len);
            if (read > 0) {
                count += read;
                com.yadaventerprise.phoneserver.data.network.BandwidthLimiter.get().acquireUpload(read);
            }
            return read;
        }

        @Override
        public long count() {
            return count;
        }
    }

    /** Wraps the socket's OutputStream just to count bytes written, for real traffic stats. */
    private static class CountingOutputStream extends OutputStream implements CountingStream {
        private final OutputStream delegate;
        private long count = 0;

        CountingOutputStream(OutputStream delegate) {
            this.delegate = delegate;
        }

        @Override
        public void write(int b) throws IOException {
            com.yadaventerprise.phoneserver.data.network.BandwidthLimiter.get().acquireDownload(1);
            delegate.write(b);
            count++;
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            if (len > 0) com.yadaventerprise.phoneserver.data.network.BandwidthLimiter.get().acquireDownload(len);
            delegate.write(b, off, len);
            count += len;
        }

        @Override
        public void flush() throws IOException {
            delegate.flush();
        }

        @Override
        public long count() {
            return count;
        }
    }

    private void handleClient(Socket socket, ConnectionRecord record) {
        Request req = null;
        CountingInputStream in = null;
        CountingOutputStream out = null;
        long started = System.currentTimeMillis();
        activeSockets.add(socket);
        try (Socket s = socket) {
            s.setSoTimeout(CLIENT_TIMEOUT_MS);
            in = new CountingInputStream(s.getInputStream());
            req = readRequest(in);
            if (req == null) return;

            req.startedAtMillis = started;
            out = new CountingOutputStream(s.getOutputStream());
            req.remoteIp = s.getInetAddress() != null ? s.getInetAddress().getHostAddress() : "unknown";
            req.socket = s;
            req.rawInput = in;
            ConnectionMonitor.update(record, req.method, req.path, in.count());
            CURRENT_REQUEST.set(req);

            if (IpBlockStore.get(appContext).isBlocked(req.remoteIp)) {
                req.blocked = true;
                IntrusionDetector.recordBlockedRequest(appContext, req.remoteIp, req.method, req.path);
                writeResponse(out, 403, "application/json",
                        "{\"error\":\"this IP is blocked\"}".getBytes(StandardCharsets.UTF_8));
                return;
            }

            route(req, out);
            req.responseBytes = out == null ? 0 : out.count();

            String ip = req.remoteIp;
            String userAgent = req.headers.get("user-agent");
            ServerStats.get().recordRequest(ip, userAgent, req.path, req.body.length, (int) out.count());
        } catch (IOException e) {
            Log.e(TAG, "Client handling error", e);
        } finally {
            int outcomeStatus = req == null ? 0 : (req.blocked ? 403 : req.responseStatus);
            long responseBytes = out == null ? 0 : out.count();
            String reason = req == null ? "request not read"
                    : (req.blocked ? "blocked" : "");
            ConnectionMonitor.update(record, req == null ? null : req.method,
                    req == null ? null : req.path, in == null ? 0 : in.count());
            ServerStats.get().recordOutcome(outcomeStatus, req != null && req.blocked,
                    System.currentTimeMillis() - started);
            ConnectionMonitor.complete(record, outcomeStatus, responseBytes,
                    req != null && req.blocked, reason);
            logAccess(req, out, started);
            CURRENT_REQUEST.remove();
            activeSockets.remove(socket);
            clientSlots.release();
            synchronized (this) {
                notifyAll();
            }
        }
    }

    private void logAccess(Request req, CountingOutputStream out, long started) {
        if (req == null) return;
        try {
            // File operations are always audited (a security control), even
            // when the ordinary access log is disabled. One enriched entry is
            // written for file routes, covering legacy files, uploads, WebDAV,
            // shares and remote file routes without a second audit system.
            boolean fileRoute = FileAccessAudit.isFileRoute(req.path);
            boolean logEnabled = SecuritySettingsStore.get(appContext).get().accessLogEnabled;
            if (!fileRoute && !logEnabled) return;

            AccessLogEntry entry = new AccessLogEntry();
            entry.time = started;
            entry.ip = req.remoteIp == null ? "" : req.remoteIp;
            entry.method = req.method == null ? "" : req.method;
            entry.path = req.path == null ? "" : req.path;
            entry.status = req.blocked ? 403 : req.responseStatus;
            entry.actor = req.actor;
            entry.tokenId = req.tokenId;
            entry.userAgent = req.headers.get("user-agent");
            entry.bytesIn = req.contentLength > 0 ? req.contentLength : req.body.length;
            entry.bytesOut = out == null ? 0 : out.count();
            entry.durationMs = System.currentTimeMillis() - started;
            entry.blocked = req.blocked;
            if (fileRoute) {
                FileAccessAudit.decorate(entry, req, entry.status, req.blocked);
            }
            AccessLogStore.get(appContext).append(entry);
        } catch (Exception e) {
            Log.w(TAG, "could not write access log", e);
        }
    }

    /** Authorization for a password- or admin-gated hosted website. */
    boolean isAuthorizedForSite(Request req, boolean write, boolean adminOnly) {
        String bearer = bearerToken(req);
        if (bearer != null) {
            Records.ApiTokenRecord token = TokenStore.verify(appContext, bearer);
            if (token != null) {
                TokenPolicy policy = TokenPolicyStore.get(appContext).get(token.id, token);
                boolean ok = policy.isExpired() ? false : (adminOnly
                        ? policy.isAdmin()
                        : policy.can(write ? TokenPolicy.FILES_WRITE : TokenPolicy.FILES_READ));
                if (ok) {
                    noteActor("token", token.id);
                    return true;
                }
            }
            IntrusionDetector.recordAuthFailure(appContext, req.remoteIp, req.method, req.path,
                    "invalid API token");
            return false;
        }
        if (adminOnly) {
            String stored = ContentStore.getPassword(appContext);
            if (stored == null || stored.isEmpty()) return false;
        }
        return isAuthorized(req);
    }

    boolean isAuthorizedForFiles(Request req, boolean write) {
        String bearer = bearerToken(req);
        if (bearer != null) {
            Records.ApiTokenRecord token = TokenStore.verify(appContext, bearer);
            if (token != null) {
                TokenPolicy policy = TokenPolicyStore.get(appContext).get(token.id, token);
                String needed = write ? TokenPolicy.FILES_WRITE : TokenPolicy.FILES_READ;
                if (!policy.isExpired() && policy.can(needed)) {
                    noteActor("token", token.id);
                    return true;
                }
            }
            IntrusionDetector.recordAuthFailure(appContext, req.remoteIp, req.method, req.path,
                    "invalid API token");
            return false;
        }
        return isAuthorized(req);
    }

    private String bearerToken(Request req) {
        String auth = req.headers.get("authorization");
        if (auth == null) return null;
        String lower = auth.toLowerCase(Locale.US);
        if (lower.startsWith("bearer ")) return auth.substring("bearer ".length()).trim();
        return null;
    }

    private boolean isAuthorized(Request req) {
        String stored = ContentStore.getPassword(appContext);
        if (stored == null || stored.isEmpty()) return true;

        if (CredentialVerifier.verify(appContext, req)) {
            noteActor("password", "");
            return true;
        }
        String detail = CredentialVerifier.rejectedQueryPassword(appContext, req)
                ? "query-string credentials are disabled" : "wrong access password";
        IntrusionDetector.recordAuthFailure(appContext, req.remoteIp, req.method, req.path, detail);
        return false;
    }

    /** Returns true when the request was handled as a reverse-proxy request. */
    private boolean handleReverseProxy(Request req, OutputStream out) throws IOException {
        ProxyRule rule = ProxyRuleStore.get(appContext).findForHost(req.headers.get("host"));
        if (rule == null) return false;
        if (!rule.matchesPath(req.path)) {
            ZeroTrustPipeline.recordDecision(appContext, req, false, "proxy_path_denied",
                    "reverse proxy path not allowed");
            writeResponse(out, 403, "application/json",
                    "{\"error\":\"proxy path not allowed\"}".getBytes(StandardCharsets.UTF_8));
            return true;
        }
        boolean write = req.method != null && (req.method.equals("POST") || req.method.equals("PUT")
                || req.method.equals("PATCH") || req.method.equals("DELETE"));
        if (rule.requireAuth && !isAuthorizedForFiles(req, write)) {
            ZeroTrustPipeline.recordDecision(appContext, req, false, "proxy_auth_denied",
                    "reverse proxy credential rejected");
            writeUnauthorized(out);
            return true;
        }
        ReverseProxyClient.Result result = ReverseProxyClient.forward(
                rule, req.method, req.rawTarget, req.body, req.headers,
                getPort(), HttpsConfigStore.get(appContext).get().port);
        if (!result.error.isEmpty()) Log.w(TAG, "reverse proxy: " + result.error);
        noteResponseBytes(result.body.length);
        writeResponse(out, result.status, result.contentType, result.body);
        return true;
    }

    void route(Request req, OutputStream out) throws IOException {
        String path = req.path;

        if (IntrusionDetector.isSuspiciousPath(path)) {
            IntrusionDetector.recordSuspicious(appContext, req.remoteIp, req.method, path,
                    "suspicious request path");
            writeResponse(out, 403, "application/json",
                    "{\"error\":\"request rejected\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }

        // A buffered body that exceeded the cap is refused for every route, not
        // just the versioned API, so a large Content-Length can never be used to
        // make the device allocate unbounded memory before authentication.
        if (req.bodyTooLarge) {
            writeResponse(out, 413, "application/json",
                    "{\"error\":\"request body too large\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }

        // One zero-trust pre-flight gate for every sensitive surface: IP block,
        // remote-access switches, transport, path safety. Handler-level
        // authentication and authorization still run afterwards.
        ZeroTrustPipeline.Decision zeroTrust = ZeroTrustPipeline.enforce(appContext, req);
        if (!zeroTrust.allowed) {
            writeResponse(out, zeroTrust.status, "application/json",
                    ZeroTrustPipeline.denialJson(zeroTrust).getBytes(StandardCharsets.UTF_8));
            return;
        }

        // Load-balancing gateway: only for explicitly allowed hosts, never for
        // local management routes. Forwards real requests to authenticated
        // PhoneServer nodes; unmatched hosts continue to local routes.
        if (LoadBalancerGateway.get().handle(appContext, req, req.socket,
                req.rawInput, out)) {
            return;
        }

        // Host-based reverse proxy. Off by default, and only for explicitly
        // configured hosts with a fixed loopback/private upstream. Unmatched
        // hosts continue to use the normal local routes below.
        if (handleReverseProxy(req, out)) {
            return;
        }

        if (PairingApi.isPairingPath(path)) {
            PairingApi.handle(appContext, req, out);
            return;
        }

        // The versioned data/storage API has its own authentication, rate
        // limiting and CORS handling, so it is routed before anything else.
        if (DataApi.isApiPath(path)) {
            DataApi.handle(appContext, req, out);
            return;
        }

        if (WebDavHandler.isDavPath(path)) {
            if (!ContentStore.getAllowRemoteAccess(appContext)) {
                writeResponse(out, 403, "application/json",
                        "{\"error\":\"remote file access is disabled on this device\"}".getBytes(StandardCharsets.UTF_8));
                return;
            }
            if (!isAuthorizedForFiles(req, WebDavHandler.requiresWrite(req.method))) {
                writeUnauthorized(out);
                return;
            }
            WebDavHandler.handle(appContext, req, out);
            return;
        }

        if (ShareHandler.isSharePath(path)) {
            ShareHandler.handle(appContext, req, out, isSecure());
            return;
        }

        if (path.equals("/admin") || path.equals("/admin/")) {
            serveAdminAsset(out, "index.html");
            return;
        }
        if (path.startsWith("/admin/")) {
            String rel = path.substring("/admin/".length());
            if (rel.isEmpty()) rel = "index.html";
            if (!serveAdminAsset(out, rel)) {
                // SPA fallback for in-app routes; keep static asset 404s for missing files with extensions.
                if (rel.contains(".")) {
                    writeResponse(out, 404, "text/plain", "404 Not Found".getBytes(StandardCharsets.UTF_8));
                } else {
                    serveAdminAsset(out, "index.html");
                }
            }
            return;
        }

        if (path.equals("/") || path.equals("/index.html")) {
            com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingConfig siteConfig =
                    com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingStore.get(appContext).getConfig();
            com.yadaventerprise.phoneserver.data.modules.website.HostedSite defaultSite =
                    siteConfig.enabled && !siteConfig.defaultSiteId.isEmpty()
                            ? com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingStore
                                    .get(appContext).getSite(siteConfig.defaultSiteId) : null;
            if (defaultSite != null && !defaultSite.enabled) defaultSite = null;
            if (defaultSite != null) {
                ModulesApi.serveHostedSite(appContext, req, out, this, defaultSite, "index.html");
            } else {
                serveWebsite(out);
            }
            return;
        }
        if (path.equals("/media/stream")) {
            ModulesApi.serveMediaStream(appContext, req, out, this);
            return;
        }
        if (path.startsWith("/sites/")) {
            String rest = path.substring("/sites/".length());
            int slash = rest.indexOf('/');
            String slug = slash >= 0 ? rest.substring(0, slash) : rest;
            String asset = slash >= 0 ? rest.substring(slash + 1) : "index.html";
            ModulesApi.serveHostedSiteBySlug(appContext, req, out, this, slug, asset);
            return;
        }
        if (ModulesApi.isStatusPagePath(path)) {
            ModulesApi.serveStatusPage(appContext, req, out);
            return;
        }
        if (path.equals("/status")) {
            ModulesApi.recordLegacyStatusSample(appContext);
            String json = "{\"server\":\"android-phone\",\"status\":\"online\",\"time\":\""
                    + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                    + "\"}";
            writeResponse(out, 200, "application/json", json.getBytes(StandardCharsets.UTF_8));
            return;
        }

        boolean fileApi = path.equals("/api/browse") || path.startsWith("/files/") || path.equals("/files")
                || path.equals("/api/mkdir") || path.equals("/api/delete")
                || path.equals("/api/rename") || path.equals("/api/upload")
                || path.equals("/api/upload/session") || path.equals("/api/upload/status")
                || path.equals("/api/upload/chunk") || path.equals("/api/upload/complete")
                || path.equals("/api/upload/abort")
                || path.equals("/api/versions") || path.startsWith("/api/versions/");

        // "Allow remote access" is the documented master switch for the file
        // management surface. It was previously saved but never checked.
        if (fileApi && !ContentStore.getAllowRemoteAccess(appContext)) {
            writeResponse(out, 403, "application/json",
                    "{\"error\":\"remote file access is disabled on this device\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }

        // everything below this line requires the access password (if one is set)
        if (fileApi || path.equals("/api/stats")) {
            boolean write = req.method != null && (req.method.equals("POST") || req.method.equals("PUT")
                    || req.method.equals("PATCH") || req.method.equals("DELETE"));
            if (!isAuthorizedForFiles(req, write)) {
                writeUnauthorized(out);
                return;
            }
        }

        if (path.equals("/api/browse")) {
            serveBrowse(out, req.query.get("path"));
        } else if (path.equals("/api/stats")) {
            serveStats(out);
        } else if (path.equals("/api/mkdir") && req.method.equals("POST")) {
            handleMkdir(out, req.body);
        } else if (path.equals("/api/delete") && req.method.equals("POST")) {
            handleDelete(out, req.body);
        } else if (path.equals("/api/rename") && req.method.equals("POST")) {
            handleRename(out, req.body);
        } else if (path.equals("/api/upload/session") && req.method.equals("POST")) {
            handlePublicUploadSession(out, req);
        } else if (path.equals("/api/upload/status") && req.method.equals("GET")) {
            handlePublicUploadStatus(out, req);
        } else if (path.equals("/api/upload/chunk") && (req.method.equals("POST") || req.method.equals("PUT"))) {
            handlePublicUploadChunk(out, req);
        } else if (path.equals("/api/upload/complete") && req.method.equals("POST")) {
            handlePublicUploadComplete(out, req);
        } else if (path.equals("/api/upload/abort") && req.method.equals("POST")) {
            handlePublicUploadAbort(out, req);
        } else if (path.equals("/api/upload") && req.method.equals("POST")) {
            handleUpload(out, req);
        } else if (path.equals("/api/versions") && req.method.equals("GET")) {
            handleVersionList(out, req);
        } else if (path.equals("/api/versions/download") && req.method.equals("GET")) {
            handleVersionDownload(out, req);
        } else if (path.equals("/api/versions/restore") && req.method.equals("POST")) {
            handleVersionRestore(out, req.body);
        } else if (path.equals("/api/versions/delete")
                && (req.method.equals("POST") || req.method.equals("DELETE"))) {
            handleVersionDelete(out, req);
        } else if (path.equals("/files")) {
            serveFileListingHtml(out);
        } else if (path.startsWith("/files/")) {
            serveFile(out, req, path.substring("/files/".length()));
        } else if (path.startsWith("/api/")) {
            if (!ContentStore.getAllowRemoteAccess(appContext)) {
                writeResponse(out, 403, "application/json",
                        "{\"error\":\"remote file access is disabled on this device\"}".getBytes(StandardCharsets.UTF_8));
                return;
            }
            boolean write = req.method != null && (req.method.equals("POST") || req.method.equals("PUT")
                    || req.method.equals("PATCH") || req.method.equals("DELETE"));
            if (!isAuthorizedForFiles(req, write)) {
                writeUnauthorized(out);
                return;
            }
            serveCustomApi(out, req.path, req.method);
        } else if (!serveWebsiteAsset(out, path)) {
            writeResponse(out, 404, "text/plain", "404 Not Found".getBytes(StandardCharsets.UTF_8));
        }
    }

    // ---- handlers ----

    private byte[] readAsset(String name) throws IOException {
        try (InputStream in = appContext.getAssets().open(name)) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[16384];
            int read;
            while ((read = in.read(chunk)) != -1) buffer.write(chunk, 0, read);
            return buffer.toByteArray();
        } catch (IOException ignored) {
            return null;
        }
    }

    private byte[] readBundledWebsiteAsset(String name) throws IOException {
        byte[] cached = WEBSITE_ASSET_CACHE.get(name);
        if (cached != null) return cached;
        byte[] bytes = readAsset(name);
        if (bytes != null) WEBSITE_ASSET_CACHE.putIfAbsent(name, bytes);
        return bytes;
    }

    private void serveWebsite(OutputStream out) throws IOException {
        File site = ContentStore.getWebsiteFile(appContext);
        byte[] bytes = site.exists() ? readFile(site) : null;
        if (bytes == null) bytes = readBundledWebsiteAsset("website/index.html");
        if (bytes == null) bytes = ContentStore.DEFAULT_HTML.getBytes(StandardCharsets.UTF_8);
        writeResponse(out, 200, "text/html; charset=utf-8", bytes);
    }

    /**
     * Serves any other file the user has uploaded into the website folder -
     * style.css, script.js, images, etc. - so relative links/references in
     * their index.html resolve correctly. Public, same as "/" itself.
     * Returns false (caller should 404) if no matching file exists.
     */
    private boolean serveAdminAsset(OutputStream out, String name) throws IOException {
        try {
            name = URLDecoder.decode(name == null ? "" : name, "UTF-8");
        } catch (Exception ignored) {
        }
        if (name == null || name.isEmpty()) name = "index.html";
        if (name.contains("..") || name.startsWith("/") || name.contains("\\")) return false;
        byte[] bytes = readBundledWebsiteAsset("admin/" + name);
        if (bytes == null) return false;
        String mime = guessMime(name);
        // Admin UI assets are versioned with the app; never serve stale JS/CSS from browser cache.
        sendResponse(out, appContext, 200, mime, bytes, "Cache-Control: no-store");
        return true;
    }

    private boolean serveWebsiteAsset(OutputStream out, String path) throws IOException {
        String name;
        try {
            name = URLDecoder.decode(path, "UTF-8");
        } catch (Exception e) {
            name = path;
        }
        File file = ContentStore.resolveSafeWebsitePath(appContext, name);
        if (file == null) return false;
        if (file.exists() && file.isFile()) {
            byte[] bytes = readFile(file);
            writeResponse(out, 200, guessMime(file.getName()), bytes);
            return true;
        }
        String bundled = name.startsWith("/") ? name.substring(1) : name;
        if (bundled.isEmpty()) return false;
        byte[] bytes = readBundledWebsiteAsset("website/" + bundled);
        if (bytes == null) return false;
        writeResponse(out, 200, guessMime(bundled), bytes);
        return true;
    }

    private void serveStats(OutputStream out) throws IOException {
        try {
            ServerStats stats = ServerStats.get();
            JSONObject result = new JSONObject();
            result.put("requestCount", stats.getRequestCount());
            result.put("bytesUp", stats.getBytesUp());
            result.put("bytesDown", stats.getBytesDown());
            result.put("activeClients", stats.getActiveClientCount());
            result.put("ramUsedPercent", DeviceStats.getRamUsedPercent(appContext));
            result.put("appCpuPercent", DeviceStats.getAppCpuPercent());
            result.put("uptimeMillis", ServerService.getUptimeMillis());

            JSONArray clientsJson = new JSONArray();
            for (ServerStats.ClientInfo c : stats.getClients()) {
                JSONObject clientJson = new JSONObject();
                clientJson.put("ip", c.ip);
                clientJson.put("os", c.os);
                clientJson.put("browser", c.browser);
                clientJson.put("lastSeen", c.lastSeenMillis);
                clientsJson.put(clientJson);
            }
            result.put("clients", clientsJson);

            JSONArray endpointsJson = new JSONArray();
            for (java.util.Map.Entry<String, Integer> entry : stats.getTopEndpoints(6)) {
                JSONObject e = new JSONObject();
                e.put("path", entry.getKey());
                e.put("count", entry.getValue());
                endpointsJson.put(e);
            }
            result.put("topEndpoints", endpointsJson);

            JSONArray activityJson = new JSONArray();
            for (ServerStats.ActivityEvent event : stats.getRecentActivity()) {
                JSONObject e = new JSONObject();
                e.put("type", event.type);
                e.put("message", event.message);
                e.put("time", event.timeMillis);
                activityJson.put(e);
            }
            result.put("recentActivity", activityJson);

            writeResponse(out, 200, "application/json", result.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            writeResponse(out, 500, "application/json", "{\"error\":\"server error\"}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private void serveBrowse(OutputStream out, String relativePath) throws IOException {
        File dir = ContentStore.resolveSafePath(appContext, relativePath);
        if (dir == null || !dir.exists() || !dir.isDirectory()) {
            writeResponse(out, 404, "application/json", "{\"error\":\"folder not found\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }
        try {
            JSONObject result = new JSONObject();
            result.put("path", relativePath == null ? "" : relativePath);
            JSONArray entries = new JSONArray();
            File[] children = dir.listFiles();
            if (children != null) {
                for (File f : children) {
                    if (!ContentStore.getShowHiddenFiles(appContext) && ContentStore.isHiddenName(f.getName())) continue;
                    JSONObject entry = new JSONObject();
                    entry.put("name", f.getName());
                    entry.put("isDir", f.isDirectory());
                    entry.put("size", f.isDirectory() ? 0 : f.length());
                    entry.put("modified", f.lastModified());
                    entries.put(entry);
                }
            }
            result.put("entries", entries);
            writeResponse(out, 200, "application/json", result.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            writeResponse(out, 500, "application/json", "{\"error\":\"server error\"}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private void handleMkdir(OutputStream out, byte[] body) throws IOException {
        try {
            JSONObject json = new JSONObject(new String(body, StandardCharsets.UTF_8));
            String path = json.optString("path", "");
            String name = json.optString("name", "");
            if (name.isEmpty() || name.contains("/") || name.contains("..")) {
                writeResponse(out, 400, "application/json", "{\"error\":\"invalid folder name\"}".getBytes(StandardCharsets.UTF_8));
                return;
            }
            File parent = ContentStore.resolveSafePath(appContext, path);
            if (parent == null) {
                writeResponse(out, 400, "application/json", "{\"error\":\"invalid path\"}".getBytes(StandardCharsets.UTF_8));
                return;
            }
            File newDir = new File(parent, name);
            boolean ok = newDir.exists() || newDir.mkdirs();
            writeResponse(out, ok ? 200 : 500, "application/json",
                    (ok ? "{\"status\":\"ok\"}" : "{\"error\":\"could not create folder\"}").getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            writeResponse(out, 400, "application/json", "{\"error\":\"bad request\"}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private void handleDelete(OutputStream out, byte[] body) throws IOException {
        try {
            JSONObject json = new JSONObject(new String(body, StandardCharsets.UTF_8));
            String path = json.optString("path", "");
            boolean permanent = json.optBoolean("permanent", false);
            File target = ContentStore.resolveSafePath(appContext, path);
            if (target == null || !target.exists()) {
                writeResponse(out, 404, "application/json", "{\"error\":\"not found\"}".getBytes(StandardCharsets.UTF_8));
                return;
            }
            boolean ok;
            if (permanent) {
                ok = deleteRecursive(target);
            } else {
                TrashStore.get(appContext).movePublicPathToTrash(appContext, path);
                ok = true;
            }
            String body2 = ok
                    ? (permanent ? "{\"status\":\"ok\",\"recycled\":false}" : "{\"status\":\"ok\",\"recycled\":true}")
                    : "{\"error\":\"delete failed\"}";
            writeResponse(out, ok ? 200 : 500, "application/json", body2.getBytes(StandardCharsets.UTF_8));
        } catch (DataException e) {
            writeResponse(out, e.httpStatus(), "application/json", ("{\"error\":\"" + e.getMessage().replace("\"","'") + "\"}").getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            writeResponse(out, 400, "application/json", "{\"error\":\"bad request\"}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private void handleVersionList(OutputStream out, Request req) throws IOException {
        String path = req.query.get("path");
        String normalized = FileVersionStore.normalizeKey(path);
        if (normalized.isEmpty() || PathGuard.normalizeRelative(path) == null) {
            writeResponse(out, 400, "application/json",
                    "{\"error\":\"a valid path is required\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }
        try {
            JSONArray versions = new JSONArray();
            for (FileVersion v : FileVersionStore.get(appContext).listPublicVersions(normalized)) {
                JSONObject o = new JSONObject();
                o.put("id", v.id);
                o.put("name", v.originalName);
                o.put("path", v.fileId);
                o.put("sizeBytes", v.sizeBytes);
                o.put("mimeType", v.mimeType);
                o.put("checksum", v.checksum);
                o.put("createdAt", v.createdAt);
                o.put("reason", v.reason);
                o.put("downloadPath", "/api/versions/download?versionId=" + v.id);
                versions.put(o);
            }
            JSONObject body = new JSONObject();
            body.put("path", normalized);
            body.put("versions", versions);
            writeResponse(out, 200, "application/json", body.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            writeResponse(out, 500, "application/json",
                    "{\"error\":\"could not read versions\"}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private void handleVersionDownload(OutputStream out, Request req) throws IOException {
        String versionId = req.query.get("versionId");
        if (versionId == null || versionId.trim().isEmpty()) {
            writeResponse(out, 400, "application/json",
                    "{\"error\":\"versionId is required\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }
        try {
            FileVersionStore store = FileVersionStore.get(appContext);
            FileVersion version = store.get(versionId);
            if (!"public".equals(version.source)) {
                writeResponse(out, 400, "application/json",
                        "{\"error\":\"only public file versions are served here\"}"
                                .getBytes(StandardCharsets.UTF_8));
                return;
            }
            File content = store.contentFile(versionId);
            String mime = version.mimeType == null || version.mimeType.isEmpty()
                    ? guessMime(version.originalName) : version.mimeType;
            serveFileWithRange(appContext, out, req, content, mime, version.originalName, false);
        } catch (DataException e) {
            writeResponse(out, e.httpStatus(), "application/json",
                    ("{\"error\":\"" + escapeJson(e.getMessage()) + "\"}").getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            writeResponse(out, 500, "application/json",
                    "{\"error\":\"could not read version\"}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private void handleVersionRestore(OutputStream out, byte[] body) throws IOException {
        String versionId = null;
        try {
            if (body != null && body.length > 0) {
                versionId = new JSONObject(new String(body, StandardCharsets.UTF_8))
                        .optString("versionId", "");
            }
        } catch (Exception ignored) {
        }
        if (versionId == null || versionId.trim().isEmpty()) {
            writeResponse(out, 400, "application/json",
                    "{\"error\":\"versionId is required\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }
        try {
            FileVersionStore store = FileVersionStore.get(appContext);
            FileVersion version = store.get(versionId);
            if (!"public".equals(version.source)) {
                writeResponse(out, 400, "application/json",
                        "{\"error\":\"only public file versions can be restored here\"}"
                                .getBytes(StandardCharsets.UTF_8));
                return;
            }
            store.restorePublicVersion(appContext, versionId);
            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("restored", true);
            result.put("path", version.fileId);
            result.put("versionId", versionId);
            writeResponse(out, 200, "application/json", result.toString().getBytes(StandardCharsets.UTF_8));
        } catch (DataException e) {
            writeResponse(out, e.httpStatus(), "application/json",
                    ("{\"error\":\"" + escapeJson(e.getMessage()) + "\"}").getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            writeResponse(out, 500, "application/json",
                    "{\"error\":\"could not restore version\"}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private void handleVersionDelete(OutputStream out, Request req) throws IOException {
        String versionId = req.query.get("versionId");
        if (versionId == null || versionId.trim().isEmpty()) {
            try {
                if (req.body != null && req.body.length > 0) {
                    versionId = new JSONObject(new String(req.body, StandardCharsets.UTF_8))
                            .optString("versionId", "");
                }
            } catch (Exception ignored) {
            }
        }
        if (versionId == null || versionId.trim().isEmpty()) {
            writeResponse(out, 400, "application/json",
                    "{\"error\":\"versionId is required\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }
        try {
            FileVersionStore store = FileVersionStore.get(appContext);
            FileVersion version = store.get(versionId);
            if (!"public".equals(version.source)) {
                writeResponse(out, 400, "application/json",
                        "{\"error\":\"only public file versions can be deleted here\"}"
                                .getBytes(StandardCharsets.UTF_8));
                return;
            }
            store.deleteVersion(versionId);
            JSONObject result = new JSONObject();
            result.put("ok", true);
            result.put("deleted", true);
            result.put("versionId", versionId);
            writeResponse(out, 200, "application/json", result.toString().getBytes(StandardCharsets.UTF_8));
        } catch (DataException e) {
            writeResponse(out, e.httpStatus(), "application/json",
                    ("{\"error\":\"" + escapeJson(e.getMessage()) + "\"}").getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            writeResponse(out, 500, "application/json",
                    "{\"error\":\"could not delete version\"}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String escapeJson(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", " ").replace("\n", " ");
    }

    private boolean deleteRecursive(File file) {
        if (file == null || !file.exists()) return true;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    if (!deleteRecursive(child)) return false;
                }
            }
        }
        return file.delete();
    }

    private void handleRename(OutputStream out, byte[] body) throws IOException {
        try {
            JSONObject json = new JSONObject(new String(body, StandardCharsets.UTF_8));
            String path = json.optString("path", "");
            String newName = json.optString("newName", "");
            if (newName.isEmpty() || newName.contains("/") || newName.contains("..")) {
                writeResponse(out, 400, "application/json", "{\"error\":\"invalid name\"}".getBytes(StandardCharsets.UTF_8));
                return;
            }
            File target = ContentStore.resolveSafePath(appContext, path);
            if (target == null || !target.exists()) {
                writeResponse(out, 404, "application/json", "{\"error\":\"not found\"}".getBytes(StandardCharsets.UTF_8));
                return;
            }
            File renamed = new File(target.getParentFile(), newName);
            boolean ok = target.renameTo(renamed);
            writeResponse(out, ok ? 200 : 500, "application/json",
                    (ok ? "{\"status\":\"ok\"}" : "{\"error\":\"rename failed\"}").getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            writeResponse(out, 400, "application/json", "{\"error\":\"bad request\"}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private void handlePublicUploadSession(OutputStream out, Request req) throws IOException {
        try {
            JSONObject body = req.body == null ? new JSONObject() : new JSONObject(new String(req.body, StandardCharsets.UTF_8));
            String path = body.optString("path", req.query.containsKey("path") ? req.query.get("path") : "");
            String name = body.optString("name", null);
            if (name == null || name.trim().isEmpty()) throw new IllegalArgumentException("name is required");
            String safeName = PathGuard.sanitizeFileName(name);
            File dir = ContentStore.resolveSafePath(appContext, path);
            if (dir == null) throw new IllegalArgumentException("invalid path");
            if (!dir.exists()) dir.mkdirs();
            File dest = new File(dir, safeName);
            if (!PathGuard.isInside(dir, dest)) throw new IllegalArgumentException("invalid file name");
            String rel = relativePublicPath(dest);
            if (rel == null) throw new IllegalArgumentException("invalid path");
            long total = body.has("totalBytes") ? body.optLong("totalBytes", -1) : -1;
            if (total > ZeroTrustPipeline.maxDeclaredUploadBytes(appContext)) {
                throw new IllegalArgumentException("declared upload size exceeds the configured limit");
            }
            String expectedChecksum = body.optString("expectedChecksum", "");
            com.yadaventerprise.phoneserver.data.transfer.UploadSessionStore.Session s =
                    com.yadaventerprise.phoneserver.data.transfer.UploadSessionStore.get(appContext)
                            .create(appContext, "public", "", safeName, body.optString("mimeType", ""), total, "", "", expectedChecksum, rel);
            JSONObject resp = new JSONObject();
            resp.put("id", s.id); resp.put("nextOffset", s.receivedBytes); resp.put("receivedBytes", s.receivedBytes);
            resp.put("totalBytes", s.totalBytes); resp.put("path", rel); resp.put("status", s.status);
            writeResponse(out, 201, "application/json", resp.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            String msg = e.getMessage() == null ? "bad request" : e.getMessage().replace("\"","'");
            writeResponse(out, 400, "application/json", ("{\"error\":\"" + msg + "\"}").getBytes(StandardCharsets.UTF_8));
        }
    }

    private void handlePublicUploadStatus(OutputStream out, Request req) throws IOException {
        try {
            String id = req.query.get("id");
            com.yadaventerprise.phoneserver.data.transfer.UploadSessionStore.Session s = com.yadaventerprise.phoneserver.data.transfer.UploadSessionStore.get(appContext).get(id);
            if (s == null || !"public".equals(s.projectId)) { writeResponse(out, 404, "application/json", "{\"error\":\"upload session not found\"}".getBytes(StandardCharsets.UTF_8)); return; }
            JSONObject resp = s.toJson(); resp.put("nextOffset", s.receivedBytes);
            writeResponse(out, 200, "application/json", resp.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            writeResponse(out, 400, "application/json", "{\"error\":\"bad request\"}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private void handlePublicUploadChunk(OutputStream out, Request req) throws IOException {
        try {
            String id = req.query.get("id");
            String off = req.headers.get("x-upload-offset");
            if (off == null) off = req.query.get("offset");
            if (id == null || off == null) { writeResponse(out, 400, "application/json", "{\"error\":\"id and offset are required\"}".getBytes(StandardCharsets.UTF_8)); return; }
            long offset = Long.parseLong(off.trim());
            com.yadaventerprise.phoneserver.data.transfer.UploadSessionStore store = com.yadaventerprise.phoneserver.data.transfer.UploadSessionStore.get(appContext);
            com.yadaventerprise.phoneserver.data.transfer.UploadSessionStore.Session s = store.get(id);
            if (s == null || !"public".equals(s.projectId)) { writeResponse(out, 404, "application/json", "{\"error\":\"upload session not found\"}".getBytes(StandardCharsets.UTF_8)); return; }
            if (offset != s.receivedBytes) {
                JSONObject conflict = s.toJson(); conflict.put("error","offset mismatch"); conflict.put("expectedOffset", s.receivedBytes);
                writeResponse(out, 409, "application/json", conflict.toString().getBytes(StandardCharsets.UTF_8)); return;
            }
            if (req.body != null && req.body.length > 0 && (req.contentLength <= 0 || req.body.length == req.contentLength)) {
                s = store.append(id, offset, req.body, req.body.length);
            } else if (req.bodyStream != null && req.contentLength > 0) {
                s = store.appendFromStream(id, offset, req.bodyStream, req.contentLength);
            } else {
                writeResponse(out, 400, "application/json", "{\"error\":\"chunk body required\"}".getBytes(StandardCharsets.UTF_8)); return;
            }
            JSONObject resp = s.toJson(); resp.put("nextOffset", s.receivedBytes);
            writeResponse(out, 200, "application/json", resp.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            String msg = e.getMessage() == null ? "bad request" : e.getMessage().replace("\"","'");
            int code = msg.contains("offset mismatch") ? 409 : 400;
            writeResponse(out, code, "application/json", ("{\"error\":\"" + msg + "\"}").getBytes(StandardCharsets.UTF_8));
        }
    }

    private void handlePublicUploadComplete(OutputStream out, Request req) throws IOException {
        try {
            JSONObject body = req.body == null ? new JSONObject() : new JSONObject(new String(req.body, StandardCharsets.UTF_8));
            String id = body.optString("id", req.query.get("id"));
            com.yadaventerprise.phoneserver.data.transfer.UploadSessionStore store = com.yadaventerprise.phoneserver.data.transfer.UploadSessionStore.get(appContext);
            com.yadaventerprise.phoneserver.data.transfer.UploadSessionStore.Session s = store.get(id);
            if (s == null || !"public".equals(s.projectId)) { writeResponse(out, 404, "application/json", "{\"error\":\"upload session not found\"}".getBytes(StandardCharsets.UTF_8)); return; }
            if (s.totalBytes >= 0 && s.receivedBytes != s.totalBytes) { writeResponse(out, 409, "application/json", "{\"error\":\"upload incomplete\"}".getBytes(StandardCharsets.UTF_8)); return; }
            File part = new File(s.tempPath);
            if (!part.exists()) { writeResponse(out, 410, "application/json", "{\"error\":\"upload data missing\"}".getBytes(StandardCharsets.UTF_8)); return; }
            if (s.expectedChecksum != null && !s.expectedChecksum.isEmpty()) {
                String actual = sha256File(part);
                if (!s.expectedChecksum.equalsIgnoreCase(actual)) { store.mark(id, "failed"); writeResponse(out, 409, "application/json", "{\"error\":\"checksum mismatch\"}".getBytes(StandardCharsets.UTF_8)); return; }
            }
            File dest = ContentStore.resolveSafePath(appContext, s.targetPath);
            if (dest == null) { writeResponse(out, 400, "application/json", "{\"error\":\"invalid destination\"}".getBytes(StandardCharsets.UTF_8)); return; }
            File parent = dest.getParentFile(); if (parent != null && !parent.exists()) parent.mkdirs();
            if (dest.exists() && dest.isFile()) {
                try { com.yadaventerprise.phoneserver.data.files.FileVersionStore.get(appContext).snapshotPublicFile(appContext, dest, s.targetPath, "before-upload-overwrite"); } catch (Exception ignored) {}
            }
            // move/copy
            if (!part.renameTo(dest)) {
                try (java.io.InputStream in = new java.io.FileInputStream(part); java.io.OutputStream os = new java.io.FileOutputStream(dest)) {
                    byte[] buf = new byte[8192]; int n; while ((n=in.read(buf))!=-1) os.write(buf,0,n);
                }
                try { part.delete(); } catch (Exception ignored) {}
            }
            ContentStore.scanFile(appContext, dest);
            ServerStats.get().logUpload(dest.getName(), (int)Math.min(dest.length(), Integer.MAX_VALUE));
            store.remove(id);
            JSONObject resp = new JSONObject(); resp.put("status","ok"); resp.put("name", dest.getName()); resp.put("path", s.targetPath);
            writeResponse(out, 201, "application/json", resp.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            String msg = e.getMessage() == null ? "bad request" : e.getMessage().replace("\"","'");
            writeResponse(out, 400, "application/json", ("{\"error\":\"" + msg + "\"}").getBytes(StandardCharsets.UTF_8));
        }
    }

    private void handlePublicUploadAbort(OutputStream out, Request req) throws IOException {
        try {
            JSONObject body = req.body == null ? new JSONObject() : new JSONObject(new String(req.body, StandardCharsets.UTF_8));
            String id = body.optString("id", req.query.get("id"));
            com.yadaventerprise.phoneserver.data.transfer.UploadSessionStore.get(appContext).remove(id);
            writeResponse(out, 200, "application/json", "{\"status\":\"ok\"}".getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            writeResponse(out, 400, "application/json", "{\"error\":\"bad request\"}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String sha256File(File file) {
        try (java.io.InputStream in = new java.io.FileInputStream(file)) {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192]; int n; while ((n=in.read(buf))!=-1) md.update(buf,0,n);
            StringBuilder sb = new StringBuilder(); for (byte b : md.digest()) { sb.append(Character.forDigit((b>>4)&0xF,16)); sb.append(Character.forDigit(b&0xF,16)); }
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    private void handleUpload(OutputStream out, Request req) throws IOException {
        String contentType = req.headers.get("content-type");
        if (contentType == null || !contentType.contains("multipart/form-data") || !contentType.contains("boundary=")) {
            writeResponse(out, 400, "application/json", "{\"error\":\"expected multipart/form-data\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }
        String boundary = contentType.substring(contentType.indexOf("boundary=") + "boundary=".length());
        if (boundary.startsWith("\"") && boundary.endsWith("\"")) {
            boundary = boundary.substring(1, boundary.length() - 1);
        }

        MultipartParser.ParsedFile parsed = MultipartParser.parseSingleFile(req.body, boundary);
        if (parsed == null) {
            writeResponse(out, 400, "application/json", "{\"error\":\"no file found in upload\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }

        String targetPath = req.query.get("path");
        File dir = ContentStore.resolveSafePath(appContext, targetPath);
        if (dir == null) {
            writeResponse(out, 400, "application/json", "{\"error\":\"invalid path\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }
        if (!dir.exists()) dir.mkdirs();

        // Never trust the browser-supplied filename: strip directories and
        // reserved characters, then re-check containment before writing.
        String filename = PathGuard.sanitizeFileName(parsed.filename);
        File destFile = new File(dir, filename);
        if (!PathGuard.isInside(dir, destFile)) {
            writeResponse(out, 400, "application/json", "{\"error\":\"invalid file name\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }
        if (destFile.exists() && destFile.isFile()) {
            String rel = relativePublicPath(destFile);
            if (rel != null) {
                try { com.yadaventerprise.phoneserver.data.files.FileVersionStore.get(appContext).snapshotPublicFile(appContext, destFile, rel, "before-upload-overwrite"); } catch (Exception ignored) {}
            }
        }
        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(destFile)) {
            fos.write(parsed.bytes);
        }
        ContentStore.scanFile(appContext, destFile);
        ServerStats.get().logUpload(filename, parsed.bytes.length);
        JSONObject hookData = new JSONObject();
        try {
            hookData.put("name", filename);
            hookData.put("size", parsed.bytes.length);
            hookData.put("source", "website");
        } catch (Exception ignored) {
        }
        WebhookDispatcher.emit(appContext, WebhookDispatcher.EVENT_FILE_UPLOADED, hookData);
        JSONObject response = new JSONObject();
        try {
            response.put("status", "ok");
            response.put("name", filename);
        } catch (Exception ignored) {
        }
        writeResponse(out, 200, "application/json", response.toString().getBytes(StandardCharsets.UTF_8));
    }

    private void serveFileListingHtml(OutputStream out) throws IOException {
        File dir = ContentStore.getPublicFilesDir(appContext);
        StringBuilder html = new StringBuilder();
        html.append("<html><head><title>Files</title></head><body style='font-family:sans-serif;background:#0D0F14;color:#F2F4F8'>");
        html.append("<h2>Shared Files</h2><ul>");
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (!ContentStore.getShowHiddenFiles(appContext) && ContentStore.isHiddenName(f.getName())) continue;
                String name = f.getName();
                html.append("<li>");
                if (f.isDirectory()) {
                    html.append("[folder] ").append(escapeHtml(name));
                } else {
                    html.append("<a style='color:#2979FF' href='/files/").append(urlEncodePath(name))
                            .append("'>").append(escapeHtml(name)).append("</a>");
                }
                html.append("</li>");
            }
        }
        html.append("</ul></body></html>");
        writeResponse(out, 200, "text/html; charset=utf-8", html.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** Escapes text for HTML so a crafted file name cannot inject markup or script. */
    static String escapeHtml(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Percent-encodes a single path segment for use in a URL (spaces become %20, not +). */
    static String urlEncodePath(String name) {
        try {
            return URLEncoder.encode(name, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return "";
        }
    }

    private void serveFile(OutputStream out, Request req, String encodedName) throws IOException {
        String name;
        try {
            name = URLDecoder.decode(encodedName, "UTF-8");
        } catch (Exception e) {
            name = encodedName;
        }
        File file = ContentStore.resolveSafePath(appContext, name);
        if (file == null || !file.exists() || !file.isFile()) {
            writeResponse(out, 404, "text/plain", "File not found".getBytes(StandardCharsets.UTF_8));
            return;
        }
        serveFileWithRange(appContext, out, req, file, guessMime(file.getName()), file.getName(), false);
        JSONObject data = new JSONObject();
        try {
            data.put("name", file.getName());
            data.put("size", file.length());
            data.put("ip", req == null ? "unknown" : req.remoteIp);
            data.put("source", "website");
        } catch (Exception ignored) {
        }
        WebhookDispatcher.emit(appContext, WebhookDispatcher.EVENT_FILE_DOWNLOADED, data);
    }

    static void serveFileWithRange(Context context, OutputStream out, Request req, File file,
                                   String contentType, String downloadName, boolean attachment) throws IOException {
        long length = file.length();
        long start = 0;
        long end = length - 1;
        int code = 200;
        String range = req == null ? null : req.headers.get("range");
        if (range != null && range.startsWith("bytes=")) {
            String spec = range.substring("bytes=".length()).trim();
            int dash = spec.indexOf('-');
            try {
                if (dash > 0) {
                    start = Long.parseLong(spec.substring(0, dash).trim());
                    String endPart = spec.substring(dash + 1).trim();
                    if (!endPart.isEmpty()) end = Long.parseLong(endPart);
                } else if (dash == 0) {
                    long suffix = Long.parseLong(spec.substring(1).trim());
                    start = Math.max(0, length - suffix);
                }
            } catch (NumberFormatException e) { start = 0; end = length - 1; }
            if (start > end || start >= length) {
                noteStatus(416);
                String headers = "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */" + length + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
                out.write(headers.getBytes(StandardCharsets.UTF_8));
                out.flush();
                return;
            }
            if (end >= length) end = length - 1;
            code = 206;
        }
        long contentLength = end - start + 1;
        noteStatus(code);
        StringBuilder headers = new StringBuilder();
        headers.append("HTTP/1.1 ").append(code).append(' ').append(code == 206 ? "Partial Content" : "OK").append("\r\n");
        headers.append("Content-Type: ").append(contentType == null ? "application/octet-stream" : contentType).append("\r\n");
        headers.append("Content-Length: ").append(contentLength).append("\r\n");
        headers.append("Accept-Ranges: bytes\r\n");
        headers.append("X-Content-Type-Options: nosniff\r\n");
        if (code == 206) headers.append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(length).append("\r\n");
        headers.append("Content-Disposition: ").append(attachment ? "attachment" : "inline").append("; filename=\"").append(safeHeaderName(downloadName)).append("\"\r\n");
        String cors = corsHeaderLine(context); if (!cors.isEmpty()) headers.append(cors);
        headers.append("Connection: close\r\n\r\n");
        out.write(headers.toString().getBytes(StandardCharsets.UTF_8));
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file, "r")) {
            raf.seek(start);
            byte[] buffer = new byte[8192];
            long remaining = contentLength;
            while (remaining > 0) {
                int toRead = (int) Math.min(buffer.length, remaining);
                int r = raf.read(buffer, 0, toRead);
                if (r == -1) break;
                out.write(buffer, 0, r);
                remaining -= r;
            }
        }
        out.flush();
    }

    private static String safeHeaderName(String name) {
        if (name == null || name.trim().isEmpty()) return "download";
        return name.replace("\\", "_").replace("\"", "_").replace("\r", "_").replace("\n", "_");
    }

    private void serveCustomApi(OutputStream out, String path, String method) throws IOException {
        ApiEndpointConfig config = ApiEndpointStore.find(appContext, path, method);
        if (config != null) {
            writeResponse(out, 200, "application/json",
                    config.body.getBytes(StandardCharsets.UTF_8), config.headers);
            return;
        }
        if (ApiEndpointStore.pathExists(appContext, path)) {
            writeResponse(out, 405, "application/json",
                    "{\"error\":\"this endpoint doesn't accept that method\"}".getBytes(StandardCharsets.UTF_8));
        } else {
            writeResponse(out, 404, "application/json",
                    "{\"error\":\"no endpoint at this path\"}".getBytes(StandardCharsets.UTF_8));
        }
    }

    // ---- response writing ----

    static void sendResponse(OutputStream out, Context context, int code, String contentType,
                              byte[] body, String... extraHeaders) throws IOException {
        noteStatus(code);
        String status = statusText(code);
        StringBuilder headers = new StringBuilder();
        headers.append("HTTP/1.1 ").append(code).append(" ").append(status).append("\r\n");
        headers.append("Content-Type: ").append(contentType).append("\r\n");
        headers.append("Content-Length: ").append(body == null ? 0 : body.length).append("\r\n");
        headers.append("Connection: close\r\n");
        String origins = ContentStore.getAllowedOrigins(context);
        if (origins != null && !origins.trim().isEmpty()) {
            headers.append("Access-Control-Allow-Origin: ").append(origins.trim()).append("\r\n");
        }
        if (extraHeaders != null) {
            for (String header : extraHeaders) {
                if (header != null && !header.trim().isEmpty()) headers.append(header).append("\r\n");
            }
        }
        headers.append("\r\n");
        out.write(headers.toString().getBytes(StandardCharsets.UTF_8));
        if (body != null) out.write(body);
        out.flush();
    }

    private static String statusText(int code) {
        if (code == 200) return "OK";
        if (code == 201) return "Created";
        if (code == 204) return "No Content";
        if (code == 207) return "Multi-Status";
        if (code == 302) return "Found";
        if (code == 303) return "See Other";
        if (code == 400) return "Bad Request";
        if (code == 401) return "Unauthorized";
        if (code == 403) return "Forbidden";
        if (code == 404) return "Not Found";
        if (code == 405) return "Method Not Allowed";
        if (code == 409) return "Conflict";
        if (code == 410) return "Gone";
        if (code == 412) return "Precondition Failed";
        if (code == 413) return "Payload Too Large";
        if (code == 423) return "Locked";
        if (code == 429) return "Too Many Requests";
        if (code == 500) return "Internal Server Error";
        if (code == 501) return "Not Implemented";
        if (code == 507) return "Insufficient Storage";
        return "Error";
    }

    private void writeUnauthorized(OutputStream out) throws IOException {
        noteStatus(401);
        byte[] body = "{\"error\":\"unauthorized\"}".getBytes(StandardCharsets.UTF_8);
        String headers = "HTTP/1.1 401 Unauthorized\r\n"
                + "Content-Type: application/json\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "WWW-Authenticate: Basic realm=\"PhoneServer\"\r\n"
                + "Connection: close\r\n"
                + corsHeaderLine(appContext)
                + "\r\n";
        out.write(headers.getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    /**
     * The configured CORS origin line (may be empty). Credentials are never
     * advertised, so a wildcard origin can never be combined with them.
     */
    private static String corsHeaderLine(Context context) {
        String origins = ContentStore.getAllowedOrigins(context);
        if (origins == null) return "";
        origins = origins.trim();
        if (origins.isEmpty()) return "";
        return "Access-Control-Allow-Origin: " + origins + "\r\n";
    }

    private void writeResponse(OutputStream out, int code, String contentType, byte[] body) throws IOException {
        writeResponse(out, code, contentType, body, null);
    }

    void writeResponse(OutputStream out, int code, String contentType, byte[] body, List<KeyValue> extraHeaders) throws IOException {
        noteStatus(code);
        String status = code == 200 ? "OK" : code == 403 ? "Forbidden" : code == 404 ? "Not Found"
                : code == 400 ? "Bad Request" : code == 401 ? "Unauthorized" : code == 405 ? "Method Not Allowed"
                : code == 413 ? "Payload Too Large" : code == 429 ? "Too Many Requests"
                : code == 410 ? "Gone" : code == 303 ? "See Other"
                : code == 500 ? "Internal Server Error" : "Error";
        StringBuilder headers = new StringBuilder();
        headers.append("HTTP/1.1 ").append(code).append(" ").append(status).append("\r\n");
        headers.append("Content-Type: ").append(contentType).append("\r\n");
        headers.append("Content-Length: ").append(body.length).append("\r\n");
        headers.append("Connection: close\r\n");
        String cors = corsHeaderLine(appContext);
        if (!cors.isEmpty()) headers.append(cors);
        if (extraHeaders != null) {
            for (KeyValue kv : extraHeaders) {
                if (kv.key == null || kv.key.trim().isEmpty()) continue;
                // Content-Type/Content-Length/Connection are already controlled above - don't let a
                // custom header silently break the response framing.
                String lowerKey = kv.key.trim().toLowerCase(Locale.US);
                if (lowerKey.equals("content-length") || lowerKey.equals("connection")) continue;
                headers.append(kv.key.trim()).append(": ").append(kv.value == null ? "" : kv.value).append("\r\n");
            }
        }
        headers.append("\r\n");
        out.write(headers.toString().getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    private String relativePublicPath(File file) {
        try {
            File root = ContentStore.getPublicFilesDir(appContext);
            String rootPath = root.getCanonicalPath();
            String p = file.getCanonicalPath();
            if (p.equals(rootPath)) return "";
            if (p.startsWith(rootPath + File.separator)) {
                return p.substring(rootPath.length() + 1).replace(File.separatorChar, '/');
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private byte[] readFile(File file) throws IOException {
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] buffer = new byte[(int) file.length()];
            int read = 0;
            while (read < buffer.length) {
                int r = fis.read(buffer, read, buffer.length - read);
                if (r == -1) break;
                read += r;
            }
            return buffer;
        }
    }

    private String guessMime(String name) {
        String lower = name.toLowerCase(Locale.US);
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html";
        if (lower.endsWith(".css")) return "text/css";
        if (lower.endsWith(".js")) return "application/javascript";
        if (lower.endsWith(".json")) return "application/json";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".pdf")) return "application/pdf";
        if (lower.endsWith(".txt")) return "text/plain";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".3gp")) return "video/3gpp";
        if (lower.endsWith(".mkv")) return "video/x-matroska";
        return "application/octet-stream";
    }
}
