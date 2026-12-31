package com.yadaventerprise.phoneserver.network.http;

import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerConfig;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerNode;
import com.yadaventerprise.phoneserver.network.tls.TlsCertificateFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Real HTTP/1.1 streaming and WebSocket forwarder from {@link SimpleHttpServer}
 * to an authenticated PhoneServer node. Unlike the fixed host-based
 * {@link ReverseProxyClient}, this preserves end-to-end headers, authorization
 * and file-sharing permissions (each node enforces its own access control),
 * streams request/response bodies without a memory cap, and tunnels WebSocket
 * upgrades. No redirects are followed and every destination is validated.
 */
final class LoadBalancerForwarder {

    private static final int MAX_HEADER_LINE = 8192;
    private static final int MAX_HEADERS = 100;
    private static final int CHUNK = 8192;
    private static final int TUNNEL_IDLE_TIMEOUT_MS = 60_000;

    static final class Result {
        int status;
        long bytesIn;
        long bytesOut;
        boolean failed;
        boolean responseStarted;
        String error = "";
    }

    /** Preserves upstream header names, order and repeated values (e.g. Set-Cookie). */
    private static final class ResponseHeaders {
        final LinkedHashMap<String, String> names = new LinkedHashMap<>();
        final Map<String, List<String>> values = new HashMap<>();

        void put(String name, String value) {
            String key = lower(name);
            names.putIfAbsent(key, name);
            values.computeIfAbsent(key, ignored -> new ArrayList<>()).add(value);
        }
    }

    private LoadBalancerForwarder() {
    }

    /** Returns null when valid, otherwise a short target reason. */
    static String validateTarget(String rawTarget) {
        if (rawTarget == null || rawTarget.isEmpty() || rawTarget.charAt(0) != '/') {
            return "absolute or empty request target is not allowed";
        }
        for (int i = 0; i < rawTarget.length(); i++) {
            char c = rawTarget.charAt(i);
            if (c < 0x20 || c == 0x7f || c == '\\') return "unsafe request target";
        }
        return null;
    }

    static boolean isWebSocketUpgrade(Map<String, String> headers) {
        if (headers == null) return false;
        boolean upgrade = false;
        boolean connection = false;
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() == null || e.getValue() == null) continue;
            String key = lower(e.getKey());
            String value = lower(e.getValue());
            if (key.equals("upgrade") && value.contains("websocket")) upgrade = true;
            if (key.equals("connection") && value.contains("upgrade")) connection = true;
        }
        return upgrade && connection;
    }

    static Result forward(SimpleHttpServer.Request req, InputStream clientIn, OutputStream clientOut,
                          Socket clientSocket, LoadBalancerNode node, String secret,
                          LoadBalancerConfig config, boolean webSocket) {
        Result result = new Result();
        String addressError = node.validateResolvedAddress();
        String targetError = validateTarget(req.rawTarget);
        if (addressError != null || targetError != null) {
            result.error = addressError != null ? addressError : targetError;
            result.status = 403;
            return result;
        }
        if (secret == null || secret.isEmpty()) {
            result.error = "node secret unavailable";
            result.status = 502;
            return result;
        }
        try {
            return forwardToAddress(req, clientIn, clientOut, clientSocket, node, secret,
                    config, webSocket, InetAddress.getByName(node.host));
        } catch (Exception e) {
            result.error = "node address could not be resolved";
            result.status = 502;
            result.failed = true;
            return result;
        }
    }

    /** Performs the actual I/O for an already-validated destination address. */
    static Result forwardToAddress(SimpleHttpServer.Request req, InputStream clientIn,
                                   OutputStream clientOut, Socket clientSocket,
                                   LoadBalancerNode node, String secret,
                                   LoadBalancerConfig config, boolean webSocket,
                                   InetAddress address) {
        Result result = new Result();
        Socket upstream = null;
        try {
            upstream = openUpstream(node, address, config.connectTimeoutMs, config.readTimeoutMs);
            if (isWebSocketUpgrade(req.headers)) webSocket = true;
            writeUpstreamRequest(upstream.getOutputStream(), req, node, secret, webSocket);

            String statusLine = readLine(upstream.getInputStream());
            int status = parseStatus(statusLine);
            if (status <= 0) {
                result.error = "invalid upstream response";
                result.status = 502;
                return result;
            }
            result.status = status;
            ResponseHeaders responseHeaders = readHeaders(upstream.getInputStream());

            if (webSocket && status == 101) {
                writeUpgradeResponse(clientOut, statusLine, responseHeaders);
                result.responseStarted = true;
                SimpleHttpServer.noteStatus(101);
                tunnel(clientSocket, upstream, clientIn, clientOut);
                result.bytesIn = count(clientIn);
                result.bytesOut = count(clientOut);
                return result;
            }
            if (webSocket && status != 101) {
                // Upstream refused the upgrade; relay the normal HTTP error.
                result.status = status;
            }

            SimpleHttpServer.noteStatus(status);
            writeResponseHead(clientOut, statusLine, status, responseHeaders);
            result.responseStarted = true;
            long responseBytes = streamResponse(upstream.getInputStream(), clientOut);
            SimpleHttpServer.noteResponseBytes(responseBytes);
            result.bytesOut = responseBytes;
            result.bytesIn = count(clientIn);
            if (status >= 500) {
                result.failed = true;
                result.error = "upstream returned " + status;
            }
        } catch (SocketTimeoutException e) {
            result.error = "upstream timed out";
            result.status = 504;
            result.failed = true;
        } catch (IOException e) {
            result.error = "upstream connection failed";
            result.status = 502;
            result.failed = true;
        } finally {
            closeQuietly(upstream);
        }
        return result;
    }

    private static Socket openUpstream(LoadBalancerNode node, InetAddress address,
                                       int connectTimeoutMs, int readTimeoutMs) throws IOException {
        Socket socket;
        if (node.secure) {
            SSLSocketFactory factory = sslFactory(node.certFingerprint);
            socket = (SSLSocket) factory.createSocket();
            socket.connect(new InetSocketAddress(address, node.port), connectTimeoutMs);
            ((SSLSocket) socket).startHandshake();
        } else {
            socket = new Socket();
            socket.connect(new InetSocketAddress(address, node.port), connectTimeoutMs);
        }
        socket.setSoTimeout(readTimeoutMs);
        return socket;
    }

    static SSLSocketFactory sslFactory(String fingerprint) throws IOException {
        try {
            if (fingerprint == null || fingerprint.isEmpty()) {
                return (SSLSocketFactory) SSLSocketFactory.getDefault();
            }
            final String expected = fingerprint;
            TrustManager[] managers = new TrustManager[]{new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType)
                        throws CertificateException {
                    throw new CertificateException("client certificates are not accepted");
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType)
                        throws CertificateException {
                    if (chain == null || chain.length == 0) {
                        throw new CertificateException("no server certificate");
                    }
                    for (X509Certificate certificate : chain) {
                        if (TlsCertificateFactory.matchesFingerprint(certificate, expected)) return;
                    }
                    throw new CertificateException("server certificate fingerprint does not match");
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }};
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, managers, new SecureRandom());
            return context.getSocketFactory();
        } catch (Exception e) {
            throw new IOException("TLS setup failed", e);
        }
    }

    private static void writeUpstreamRequest(OutputStream out, SimpleHttpServer.Request req,
                                             LoadBalancerNode node, String secret,
                                             boolean webSocket) throws IOException {
        StringBuilder head = new StringBuilder();
        head.append(req.method).append(' ').append(req.rawTarget).append(" HTTP/1.1\r\n");
        Map<String, String> forwarded = new HashMap<>();
        for (Map.Entry<String, String> e : req.headers.entrySet()) {
            if (e.getKey() == null || e.getValue() == null) continue;
            String key = lower(e.getKey());
            if (isHopByHop(key) || key.equals("host")) continue;
            if (webSocket && (key.equals("upgrade") || key.equals("connection"))) {
                continue; // written explicitly below
            }
            forwarded.put(e.getKey(), e.getValue());
        }
        String originalHost = headerValue(req.headers, "host");
        for (Map.Entry<String, String> e : forwarded.entrySet()) {
            head.append(e.getKey()).append(": ").append(e.getValue()).append("\r\n");
        }
        if (webSocket) {
            head.append("Connection: Upgrade\r\nUpgrade: websocket\r\n");
        } else {
            head.append("Connection: close\r\n");
        }
        head.append("Host: ").append(node.host).append(':').append(node.port).append("\r\n");
        head.append("X-PhoneServer-Cluster-Key: ").append(secret).append("\r\n");
        head.append("X-Forwarded-Host: ").append(safeHeader(originalHost)).append("\r\n");
        head.append("X-Forwarded-Proto: ").append(req.secure ? "https" : "http").append("\r\n");
        String forwardedFor = safeHeader(headerValue(req.headers, "x-forwarded-for"));
        head.append("X-Forwarded-For: ").append(forwardedFor.isEmpty()
                ? safeHeader(req.remoteIp)
                : forwardedFor + ", " + safeHeader(req.remoteIp)).append("\r\n");

        long contentLength = req.contentLength;
        if (req.bodyStream != null) {
            if (contentLength >= 0) {
                head.append("Content-Length: ").append(contentLength).append("\r\n");
                head.append("\r\n");
                out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
                copyExact(req.bodyStream, out, contentLength);
            } else {
                head.append("Transfer-Encoding: chunked\r\n\r\n");
                out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
                copyChunked(req.bodyStream, out);
            }
        } else {
            int length = req.body == null ? 0 : req.body.length;
            head.append("Content-Length: ").append(length).append("\r\n\r\n");
            out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
            if (length > 0) out.write(req.body, 0, length);
        }
        out.flush();
    }

    private static void writeResponseHead(OutputStream out, String statusLine, int status,
                                          ResponseHeaders headers) throws IOException {
        StringBuilder head = new StringBuilder();
        head.append(statusLine).append("\r\n");
        for (Map.Entry<String, String> e : headers.names.entrySet()) {
            String lower = e.getKey();
            if (isHopByHop(lower) || lower.equals("content-length")
                    || lower.equals("transfer-encoding")) continue;
            for (String value : headers.values.get(lower)) {
                head.append(e.getValue()).append(": ").append(value).append("\r\n");
            }
        }
        // SimpleHttpServer closes every client socket after one response.
        head.append("Connection: close\r\n\r\n");
        out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
    }

    private static void writeUpgradeResponse(OutputStream out, String statusLine,
                                             ResponseHeaders headers) throws IOException {
        StringBuilder head = new StringBuilder();
        head.append(statusLine).append("\r\n");
        for (Map.Entry<String, String> e : headers.names.entrySet()) {
            String lower = e.getKey();
            if (lower.startsWith("proxy-") || lower.equals("keep-alive")
                    || lower.equals("transfer-encoding") || lower.equals("trailers")
                    || lower.equals("te")) continue;
            for (String value : headers.values.get(lower)) {
                head.append(e.getValue()).append(": ").append(value).append("\r\n");
            }
        }
        head.append("\r\n");
        out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
    }

    private static long streamResponse(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[CHUNK];
        long total = 0;
        int read;
        while ((read = in.read(buf)) != -1) {
            out.write(buf, 0, read);
            total += read;
        }
        out.flush();
        return total;
    }

    private static void copyExact(InputStream in, OutputStream out, long length) throws IOException {
        if (length < 0) return;
        byte[] buf = new byte[CHUNK];
        long remaining = length;
        while (remaining > 0) {
            int read = in.read(buf, 0, (int) Math.min(buf.length, remaining));
            if (read < 0) throw new IOException("upstream request body ended early");
            out.write(buf, 0, read);
            remaining -= read;
        }
    }

    private static void copyChunked(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[CHUNK];
        int read;
        while ((read = in.read(buf)) != -1) {
            out.write(Integer.toHexString(read).getBytes(StandardCharsets.US_ASCII));
            out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
            out.write(buf, 0, read);
            out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
        }
        out.write("0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
    }

    private static void tunnel(Socket client, Socket upstream, InputStream clientIn,
                               OutputStream clientOut) {
        try {
            client.setSoTimeout(TUNNEL_IDLE_TIMEOUT_MS);
            upstream.setSoTimeout(TUNNEL_IDLE_TIMEOUT_MS);
        } catch (java.net.SocketException ignored) {
        }
        final Thread upstreamToClient = new Thread(() -> {
            try {
                streamResponse(upstream.getInputStream(), clientOut);
                client.shutdownOutput();
            } catch (IOException ignored) {
            } finally {
                closeQuietly(client);
                closeQuietly(upstream);
            }
        }, "PhoneServer-LB-WebSocketDown");
        upstreamToClient.setDaemon(true);
        upstreamToClient.start();
        try {
            byte[] buf = new byte[CHUNK];
            int read;
            InputStream in = clientIn;
            OutputStream out = upstream.getOutputStream();
            while ((read = in.read(buf)) != -1) {
                out.write(buf, 0, read);
                out.flush();
            }
            upstream.shutdownOutput();
            upstreamToClient.join(1000L);
        } catch (IOException ignored) {
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } finally {
            closeQuietly(client);
            closeQuietly(upstream);
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int prev = -1;
        int c;
        while ((c = in.read()) != -1) {
            if (prev == '\r' && c == '\n') {
                byte[] bytes = buf.toByteArray();
                return new String(bytes, 0, Math.max(0, bytes.length - 1), StandardCharsets.ISO_8859_1);
            }
            buf.write(c);
            if (buf.size() > MAX_HEADER_LINE) throw new IOException("upstream header line too long");
            prev = c;
        }
        if (buf.size() == 0) throw new IOException("upstream closed before response");
        return buf.toString("ISO-8859-1");
    }

    private static ResponseHeaders readHeaders(InputStream in) throws IOException {
        ResponseHeaders headers = new ResponseHeaders();
        for (int i = 0; i < MAX_HEADERS; i++) {
            String line = readLine(in);
            if (line.isEmpty()) break;
            int colon = line.indexOf(':');
            if (colon <= 0) continue;
            headers.put(line.substring(0, colon).trim(), line.substring(colon + 1).trim());
        }
        return headers;
    }

    private static int parseStatus(String statusLine) {
        if (statusLine == null || !statusLine.startsWith("HTTP/")) return -1;
        String[] parts = statusLine.split(" ");
        if (parts.length < 2) return -1;
        try {
            int status = Integer.parseInt(parts[1]);
            return status >= 100 && status <= 599 ? status : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static boolean isHopByHop(String key) {
        String lower = lower(key);
        return lower.equals("connection") || lower.equals("keep-alive")
                || lower.equals("proxy-authenticate") || lower.equals("proxy-authorization")
                || lower.equals("te") || lower.equals("trailers")
                || lower.equals("transfer-encoding") || lower.equals("upgrade");
    }

    private static String safeHeader(String value) {
        if (value == null) return "";
        return value.replace('\r', ' ').replace('\n', ' ').trim();
    }

    private static String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.US);
    }

    private static String headerValue(Map<String, String> headers, String key) {
        if (headers == null) return "";
        String direct = headers.get(key);
        if (direct != null) return direct;
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() != null && key.equals(lower(e.getKey()))) return e.getValue();
        }
        return "";
    }

    private static long count(InputStream in) {
        return in instanceof SimpleHttpServer.CountingStream
                ? ((SimpleHttpServer.CountingStream) in).count() : 0;
    }

    private static long count(OutputStream out) {
        return out instanceof SimpleHttpServer.CountingStream
                ? ((SimpleHttpServer.CountingStream) out).count() : 0;
    }

    private static void closeQuietly(Socket socket) {
        if (socket == null) return;
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
