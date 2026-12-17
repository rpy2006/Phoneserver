package com.yadaventerprise.phoneserver.network.http;

import com.yadaventerprise.phoneserver.data.network.proxy.ProxyRule;
import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Forwards a request to the fixed internal destination of a {@link ProxyRule}.
 * There is no caller-supplied destination URL, redirects are not followed and
 * only literal loopback/private upstreams are accepted, so this is a reverse
 * proxy and not an open proxy or an SSRF primitive.
 */
public final class ReverseProxyClient {

    private static final int TIMEOUT_MS = 6000;
    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private static final Set<String> METHODS = new HashSet<>(
            Arrays.asList("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS"));
    /** Only innocuous headers are forwarded; credentials are never relayed. */
    private static final Set<String> FORWARD_HEADERS = new HashSet<>(
            Arrays.asList("content-type", "accept", "accept-language", "user-agent", "cache-control"));

    private ReverseProxyClient() {
    }

    public static Result forward(ProxyRule rule, String method, String rawTarget, byte[] body,
                                 Map<String, String> headers, int localPort, int localTlsPort) {
        if (rule == null) return error(403, "no matching proxy rule");
        String invalid = rule.validate();
        if (invalid != null) return error(403, "proxy rule is not valid: " + invalid);

        String verb = method == null ? "GET" : method.toUpperCase(Locale.US);
        if (!METHODS.contains(verb)) return error(405, "method not allowed by proxy");

        try {
            InetAddress address = InetAddress.getByName(rule.upstreamHost);
            String kind = NetworkUtils.classify(address);
            boolean loopback = NetworkUtils.KIND_LOOPBACK.equals(kind);
            if ((loopback && rule.upstreamPort == localPort)
                    || (loopback && localTlsPort > 0 && rule.upstreamPort == localTlsPort)) {
                return error(403, "proxy target is this server");
            }
        } catch (Exception e) {
            return error(403, "invalid proxy target");
        }

        String pathAndQuery = normalizeTarget(rawTarget);
        if (pathAndQuery == null) return error(400, "invalid proxy request target");

        HttpURLConnection connection = null;
        try {
            String scheme = rule.requireTls ? "https" : "http";
            String target = scheme + "://" + rule.upstreamHost + ":" + rule.upstreamPort + pathAndQuery;
            URI uri = new URI(target);
            connection = (HttpURLConnection) uri.toURL().openConnection();
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod(verb);

            if (headers != null) {
                for (String key : FORWARD_HEADERS) {
                    String value = headers.get(key);
                    if (value != null && safeHeader(value)) {
                        connection.setRequestProperty(key, value);
                    }
                }
            }

            byte[] payload = body == null ? new byte[0] : body;
            if (payload.length > 0 && ("POST".equals(verb) || "PUT".equals(verb) || "PATCH".equals(verb))) {
                connection.setDoOutput(true);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(payload);
                }
            }

            int status = connection.getResponseCode();
            InputStream stream = connection.getErrorStream();
            if (stream == null) stream = connection.getInputStream();
            byte[] response = readBounded(stream);
            String contentType = clean(connection.getContentType());
            if (contentType.isEmpty()) contentType = "application/octet-stream";
            return new Result(status, contentType, response, "");
        } catch (Exception e) {
            // Exception text can contain the upstream URL; never echo it to clients.
            String name = e.getClass().getSimpleName();
            return error(502, "upstream request failed (" + (name == null ? "error"
                    : name.toLowerCase(Locale.US)) + ")");
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /** Keeps only a single path+query component and rejects injection characters. */
    private static String normalizeTarget(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        String value = raw.trim();
        if (!value.startsWith("/") || value.startsWith("//")) return null;
        if (value.contains("://") || value.contains("\\")) return null;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7f) return null;
            if (!isAllowedUriChar(c)) return null;
        }
        try {
            new URI(value); // parses percent-encoding without re-encoding it
            return value;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isAllowedUriChar(char c) {
        if (c >= 'a' && c <= 'z') return true;
        if (c >= 'A' && c <= 'Z') return true;
        if (c >= '0' && c <= '9') return true;
        return "-._~:/?#[]@!$&'()*+,;=%".indexOf(c) >= 0;
    }

    private static boolean safeHeader(String value) {
        return value.indexOf('\r') < 0 && value.indexOf('\n') < 0;
    }

    private static String clean(String value) {
        if (value == null) return "";
        return value.replace("\r", "").replace("\n", "").trim();
    }

    private static byte[] readBounded(InputStream in) throws Exception {
        if (in == null) return new byte[0];
        try (InputStream stream = in) {
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream(8192);
            byte[] chunk = new byte[8192];
            int total = 0;
            while (total < MAX_RESPONSE_BYTES) {
                int read = stream.read(chunk, 0, Math.min(chunk.length, MAX_RESPONSE_BYTES - total));
                if (read < 0) break;
                total += read;
                buffer.write(chunk, 0, read);
            }
            return buffer.toByteArray();
        }
    }

    private static Result error(int status, String detail) {
        return new Result(status, "text/plain",
                detail.getBytes(StandardCharsets.UTF_8), detail);
    }

    public static final class Result {
        public final int status;
        public final String contentType;
        public final byte[] body;
        public final String error;

        Result(int status, String contentType, byte[] body, String error) {
            this.status = status;
            this.contentType = contentType == null ? "text/plain" : contentType;
            this.body = body == null ? new byte[0] : body;
            this.error = error == null ? "" : error;
        }
    }
}
