package com.yadaventerprise.phoneserver.data.sync;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Minimal WebDAV client for sync. No third-party dependencies and no Android
 * framework calls, so URL/XML/HTTP helpers can be tested on a plain JVM.
 *
 * HttpURLConnection refuses WebDAV methods such as PROPFIND and MKCOL, so this
 * client writes those methods directly over a socket (plain or TLS). Supports
 * PROPFIND (depth 1), GET, PUT, MKCOL and a one-entry PROPFIND stat.
 */
public final class WebDavSyncClient {

    public static final class RemoteEntry {
        public String name;
        public String href;
        public boolean dir;
        public long size = -1;
        public String etag = "";
        public String modified = "";
    }

    private static final String BASE64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    private static final byte[] PROPFIND_BODY = ("<?xml version=\"1.0\" encoding=\"utf-8\"?>"
            + "<D:propfind xmlns:D=\"DAV:\"><D:prop><D:displayname/><D:resourcetype/>"
            + "<D:getcontentlength/><D:getetag/><D:getlastmodified/></D:prop></D:propfind>")
            .getBytes(StandardCharsets.UTF_8);

    private final String baseUrl;
    private final String authHeader;

    public WebDavSyncClient(String baseUrl, String username, String password, String bearerToken) {
        this.baseUrl = trimSlash(baseUrl);
        String auth = "";
        if (bearerToken != null && !bearerToken.trim().isEmpty()) {
            auth = "Bearer " + bearerToken.trim();
        } else if (password != null && !password.isEmpty()) {
            String user = username == null ? "" : username;
            auth = "Basic " + base64((user + ":" + password).getBytes(StandardCharsets.UTF_8));
        }
        this.authHeader = auth;
    }

    public List<RemoteEntry> list(String relativePath) throws Exception {
        String clean = requireSafe(relativePath);
        String url = urlFor(clean);
        Connection connection = open(url, "PROPFIND", PROPFIND_BODY.length,
                "application/xml; charset=utf-8", "1");
        try {
            connection.output.write(PROPFIND_BODY);
            Response response = connection.finish();
            try {
                String xml = response.readAll();
                if (response.code != 207 && response.code != 200) {
                    throw new IOException("PROPFIND failed: HTTP " + response.code);
                }
                return parsePropfind(xml, urlPath(url));
            } finally {
                response.close();
            }
        } finally {
            connection.close();
        }
    }

    /** Returns the current remote entry for one path, or null when it is not present. */
    public RemoteEntry stat(String relativePath) throws Exception {
        String clean = requireSafe(relativePath);
        String name = nameFromHref(decodeSimple(clean));
        if (name.isEmpty()) return null;
        int slash = clean.lastIndexOf('/');
        String parent = slash < 0 ? "" : clean.substring(0, slash);
        for (RemoteEntry entry : list(parent)) {
            if (name.equals(entry.name)) return entry;
        }
        return null;
    }

    public void download(String relativePath, File dest) throws Exception {
        String clean = requireSafe(relativePath);
        Connection connection = open(urlFor(clean), "GET", -1, null, null);
        try {
            Response response = connection.finish();
            if (response.code != 200) {
                String error = response.readAll();
                response.close();
                throw new IOException("GET failed: HTTP " + response.code
                        + (error.isEmpty() ? "" : " " + error));
            }
            File parent = dest.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                response.close();
                throw new IOException("Could not create destination folder");
            }
            File tmp = new File(parent, ".sync-" + System.nanoTime() + ".tmp");
            try (InputStream in = response.body; OutputStream out = new java.io.FileOutputStream(tmp)) {
                copy(in, out);
            } catch (Exception e) {
                deleteQuiet(tmp);
                throw e;
            } finally {
                response.close();
            }
            if (dest.exists() && !dest.delete()) {
                deleteQuiet(tmp);
                throw new IOException("Could not replace local file");
            }
            if (!tmp.renameTo(dest)) {
                deleteQuiet(tmp);
                throw new IOException("Could not save downloaded file");
            }
        } finally {
            connection.close();
        }
    }

    /** Uploads a file and returns an ETag when the server supplies one. */
    public String upload(File src, String relativePath) throws Exception {
        String clean = requireSafe(relativePath);
        ensureParentCollections(clean);
        Connection connection = open(urlFor(clean), "PUT", src.length(), "application/octet-stream", null);
        try {
            // Do not close the socket output stream here; the response is still pending.
            try (InputStream in = new FileInputStream(src)) {
                copy(in, connection.output);
            }
            Response response = connection.finish();
            try {
                if (response.code < 200 || response.code >= 300) {
                    String error = response.readAll();
                    throw new IOException("PUT failed: HTTP " + response.code
                            + (error.isEmpty() ? "" : " " + error));
                }
                String etag = response.header("ETag");
                return etag == null ? "" : etag.trim();
            } finally {
                response.close();
            }
        } finally {
            connection.close();
        }
    }

    public void mkdirs(String relativeDir) throws Exception {
        String clean = requireSafe(relativeDir);
        if (clean.isEmpty()) return;
        String[] parts = clean.split("/");
        String current = "";
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part)) continue;
            current = current.isEmpty() ? part : current + "/" + part;
            mkcol(current);
        }
    }

    private void ensureParentCollections(String relativePath) throws Exception {
        int slash = relativePath.lastIndexOf('/');
        if (slash <= 0) return;
        mkdirs(relativePath.substring(0, slash));
    }

    private void mkcol(String relativeDir) throws Exception {
        Connection connection = open(urlFor(relativeDir), "MKCOL", 0, null, null);
        try {
            Response response = connection.finish();
            try {
                int code = response.code;
                // 201 created; 405/409 already exists; some servers answer 204 for existing collections.
                if (code == 201 || code == 405 || code == 409 || (code >= 200 && code < 300)) return;
                throw new IOException("MKCOL failed: HTTP " + code);
            } finally {
                response.close();
            }
        } finally {
            connection.close();
        }
    }

    private Connection open(String urlString, String method, long contentLength,
                            String contentType, String depth) throws Exception {
        URL url = new URL(urlString);
        String protocol = url.getProtocol() == null ? "" : url.getProtocol().toLowerCase(Locale.US);
        String host = url.getHost();
        if (host == null || host.isEmpty()) throw new IOException("WebDAV URL has no host");
        int port = url.getPort();
        if (port < 0) port = "https".equals(protocol) ? 443 : 80;
        if (!"http".equals(protocol) && !"https".equals(protocol)) {
            throw new IOException("Unsupported WebDAV protocol: " + protocol);
        }

        Socket socket;
        if ("https".equals(protocol)) {
            SSLSocket ssl = (SSLSocket) SSLSocketFactory.getDefault().createSocket();
            ssl.connect(new InetSocketAddress(host, port), 15000);
            SSLParameters parameters = ssl.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            try {
                parameters.setServerNames(Collections.singletonList(new SNIHostName(host)));
            } catch (Exception ignored) {
                // Older runtimes may not expose SNI; endpoint verification still applies.
            }
            ssl.setSSLParameters(parameters);
            ssl.startHandshake();
            socket = ssl;
        } else {
            socket = new Socket();
            socket.connect(new InetSocketAddress(host, port), 15000);
        }
        socket.setSoTimeout(30000);
        socket.setTcpNoDelay(true);

        String target = url.getPath();
        if (target == null || target.isEmpty()) target = "/";
        if (url.getQuery() != null && !url.getQuery().isEmpty()) target += "?" + url.getQuery();
        String hostHeader = host;
        if ((port == 80 && "http".equals(protocol)) || (port == 443 && "https".equals(protocol))) {
            // default port omitted
        } else {
            hostHeader += ":" + port;
        }

        OutputStream output = socket.getOutputStream();
        writeAscii(output, method + " " + target + " HTTP/1.1\r\n");
        writeAscii(output, "Host: " + hostHeader + "\r\n");
        if (!authHeader.isEmpty()) writeAscii(output, "Authorization: " + authHeader + "\r\n");
        writeAscii(output, "User-Agent: PhoneServer-Sync/1.0\r\n");
        writeAscii(output, "Connection: close\r\n");
        if (contentLength >= 0) writeAscii(output, "Content-Length: " + contentLength + "\r\n");
        if (contentType != null && !contentType.isEmpty()) {
            writeAscii(output, "Content-Type: " + contentType + "\r\n");
        }
        if (depth != null && !depth.isEmpty()) writeAscii(output, "Depth: " + depth + "\r\n");
        writeAscii(output, "\r\n");
        output.flush();
        return new Connection(socket, output);
    }

    String urlFor(String relativePath) {
        String clean = normalize(relativePath);
        if (clean.isEmpty()) return baseUrl;
        return baseUrl + "/" + encodePath(clean);
    }

    static String normalize(String path) {
        if (path == null) return "";
        String value = path.replace('\\', '/').trim();
        while (value.startsWith("/")) value = value.substring(1);
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        return value;
    }

    private static String requireSafe(String path) throws IOException {
        String clean = normalize(path);
        for (String part : clean.split("/")) {
            if ("..".equals(part)) throw new IOException("Invalid remote path");
        }
        return clean;
    }

    static String encodePath(String path) {
        String[] parts = normalize(path).split("/");
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (out.length() > 0) out.append('/');
            try {
                out.append(URLEncoder.encode(part, "UTF-8").replace("+", "%20"));
            } catch (Exception e) {
                out.append(part);
            }
        }
        return out.toString();
    }

    /** Parses a depth-1 PROPFIND response, excluding the requested collection itself. */
    static List<RemoteEntry> parsePropfind(String xml, String requestPath) {
        List<RemoteEntry> out = new ArrayList<RemoteEntry>();
        if (xml == null) return out;
        String lower = xml.toLowerCase(Locale.US);
        int pos = 0;
        String requested = normalize(urlPath(requestPath));
        while (pos < lower.length()) {
            int lt = findTag(lower, pos, "response", false);
            if (lt < 0) break;
            int gt = lower.indexOf('>', lt + 1);
            if (gt < 0) break;
            int end = findTag(lower, gt + 1, "response", true);
            if (end < 0) break;
            String block = xml.substring(lt, end);
            RemoteEntry entry = parseResponse(block);
            if (entry != null && !isSelf(entry.href, requested)) out.add(entry);
            pos = lower.indexOf('>', end + 1) + 1;
            if (pos <= 0) break;
        }
        return out;
    }

    private static boolean isSelf(String href, String requested) {
        String hrefPath = normalize(urlPath(href));
        String request = normalize(requested);
        if (hrefPath.equals(request)) return true;
        return !request.isEmpty() && hrefPath.equals(request + "/");
    }

    private static RemoteEntry parseResponse(String block) {
        String href = tagValue(block, "href");
        if (href == null || href.trim().isEmpty()) return null;
        RemoteEntry entry = new RemoteEntry();
        entry.href = href.trim();
        String decoded = decodeSimple(urlPath(entry.href));
        entry.name = nameFromHref(decoded);
        if (entry.name.isEmpty()) return null;
        String lower = block.toLowerCase(Locale.US);
        if (hasLocalTag(lower, "resourcetype") && hasLocalTag(lower, "collection")) entry.dir = true;
        String length = tagValue(block, "getcontentlength");
        if (length != null) {
            try {
                entry.size = Long.parseLong(length.trim());
            } catch (Exception ignored) {
                entry.size = -1;
            }
        }
        String etag = tagValue(block, "getetag");
        if (etag != null) entry.etag = etag.trim();
        String modified = tagValue(block, "getlastmodified");
        if (modified != null) entry.modified = modified.trim();
        return entry;
    }

    static String tagValue(String xml, String localName) {
        if (xml == null) return null;
        String lower = xml.toLowerCase(Locale.US);
        String needle = localName.toLowerCase(Locale.US);
        int pos = 0;
        while (pos < lower.length()) {
            int lt = lower.indexOf('<', pos);
            if (lt < 0) return null;
            int gt = lower.indexOf('>', lt + 1);
            if (gt < 0) return null;
            String tag = lower.substring(lt + 1, gt).trim();
            if (tag.startsWith("/") || tag.startsWith("?") || tag.startsWith("!")) {
                pos = gt + 1;
                continue;
            }
            if (localNameOf(tag).equals(needle)) {
                int closeStart = lower.indexOf("</", gt + 1);
                if (closeStart < 0) return null;
                int closeEnd = lower.indexOf('>', closeStart + 2);
                if (closeEnd < 0) return null;
                String closeTag = lower.substring(closeStart + 2, closeEnd).trim();
                if (!localNameOf(closeTag).equals(needle)) return null;
                return xml.substring(gt + 1, closeStart).trim();
            }
            pos = gt + 1;
        }
        return null;
    }

    private static boolean hasLocalTag(String lowerXml, String localName) {
        int pos = 0;
        while (pos < lowerXml.length()) {
            int lt = lowerXml.indexOf('<', pos);
            if (lt < 0) return false;
            int gt = lowerXml.indexOf('>', lt + 1);
            if (gt < 0) return false;
            String tag = lowerXml.substring(lt + 1, gt).trim();
            String openTag = tag.startsWith("/") ? tag.substring(1) : tag;
            if (openTag.endsWith("/")) openTag = openTag.substring(0, openTag.length() - 1);
            if (!tag.startsWith("/") && !tag.startsWith("?") && !tag.startsWith("!")
                    && localNameOf(openTag).equals(localName.toLowerCase(Locale.US))) {
                return true;
            }
            pos = gt + 1;
        }
        return false;
    }

    /** Finds an opening or closing response tag with any XML namespace prefix. */
    private static int findTag(String lowerXml, int from, String localName, boolean closing) {
        int pos = from;
        while (pos < lowerXml.length()) {
            int lt = lowerXml.indexOf('<', pos);
            if (lt < 0) return -1;
            int gt = lowerXml.indexOf('>', lt + 1);
            if (gt < 0) return -1;
            String tag = lowerXml.substring(lt + 1, gt).trim();
            boolean isClosing = tag.startsWith("/");
            if (isClosing == closing && localNameOf(tag.startsWith("/") ? tag.substring(1) : tag)
                    .equals(localName.toLowerCase(Locale.US))) {
                return lt;
            }
            pos = gt + 1;
        }
        return -1;
    }

    private static String localNameOf(String tag) {
        int colon = tag.indexOf(':');
        String name = colon >= 0 ? tag.substring(colon + 1) : tag;
        int space = name.indexOf(' ');
        return space >= 0 ? name.substring(0, space) : name;
    }

    static String nameFromHref(String href) {
        String value = href == null ? "" : href;
        int query = value.indexOf('?');
        if (query >= 0) value = value.substring(0, query);
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        int slash = value.lastIndexOf('/');
        return slash >= 0 ? value.substring(slash + 1) : value;
    }

    static String urlPath(String href) {
        if (href == null) return "";
        String value = href.trim();
        int scheme = value.indexOf("://");
        int start = scheme >= 0 ? value.indexOf('/', scheme + 3) : value.indexOf('/');
        if (start >= 0) value = value.substring(start);
        int query = value.indexOf('?');
        return query >= 0 ? value.substring(0, query) : value;
    }

    static String decodeSimple(String value) {
        if (value == null) return "";
        try {
            return URLDecoder.decode(value.replace("+", "%2B"), "UTF-8");
        } catch (Exception e) {
            return value;
        }
    }

    private static void writeAscii(OutputStream out, String value) throws IOException {
        out.write(value.getBytes(StandardCharsets.US_ASCII));
    }

    private static String readAsciiLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int value;
        while ((value = in.read()) != -1) {
            if (value == '\r') {
                int next = in.read();
                if (next != '\n' && next != -1) line.write(next);
                break;
            }
            if (value == '\n') break;
            line.write(value);
        }
        if (line.size() == 0 && value == -1) return null;
        return new String(line.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
        out.flush();
    }

    private static void deleteQuiet(File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    private static String trimSlash(String value) {
        if (value == null) return "";
        String result = value.trim();
        while (result.endsWith("/")) result = result.substring(0, result.length() - 1);
        return result;
    }

    private static String base64(byte[] data) {
        StringBuilder out = new StringBuilder(((data.length + 2) / 3) * 4);
        int i = 0;
        while (i + 2 < data.length) {
            int value = ((data[i] & 0xff) << 16) | ((data[i + 1] & 0xff) << 8) | (data[i + 2] & 0xff);
            out.append(BASE64.charAt((value >> 18) & 0x3f));
            out.append(BASE64.charAt((value >> 12) & 0x3f));
            out.append(BASE64.charAt((value >> 6) & 0x3f));
            out.append(BASE64.charAt(value & 0x3f));
            i += 3;
        }
        int remaining = data.length - i;
        if (remaining == 1) {
            int value = (data[i] & 0xff) << 16;
            out.append(BASE64.charAt((value >> 18) & 0x3f));
            out.append(BASE64.charAt((value >> 12) & 0x3f));
            out.append("==");
        } else if (remaining == 2) {
            int value = ((data[i] & 0xff) << 16) | ((data[i + 1] & 0xff) << 8);
            out.append(BASE64.charAt((value >> 18) & 0x3f));
            out.append(BASE64.charAt((value >> 12) & 0x3f));
            out.append(BASE64.charAt((value >> 6) & 0x3f));
            out.append('=');
        }
        return out.toString();
    }

    private static final class Connection {
        final Socket socket;
        final OutputStream output;

        Connection(Socket socket, OutputStream output) {
            this.socket = socket;
            this.output = output;
        }

        Response finish() throws IOException {
            InputStream in = socket.getInputStream();
            String status = readAsciiLine(in);
            if (status == null) throw new EOFException("Empty WebDAV response");
            String[] parts = status.split(" ", 3);
            int code;
            try {
                code = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            } catch (NumberFormatException e) {
                throw new IOException("Invalid WebDAV response: " + status);
            }
            Map<String, String> headers = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
            String line;
            while ((line = readAsciiLine(in)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    headers.put(line.substring(0, colon).trim(), line.substring(colon + 1).trim());
                }
            }
            InputStream body;
            String transfer = headers.get("Transfer-Encoding");
            if (transfer != null && transfer.toLowerCase(Locale.US).contains("chunked")) {
                body = new ChunkedInputStream(in);
            } else if (code == 204 || code == 304 || (code >= 100 && code < 200)) {
                body = new ByteArrayInputStream(new byte[0]);
            } else {
                String lengthHeader = headers.get("Content-Length");
                long length = -1;
                if (lengthHeader != null) {
                    try {
                        length = Long.parseLong(lengthHeader.trim());
                    } catch (NumberFormatException ignored) {
                        length = -1;
                    }
                }
                body = length >= 0 ? new LimitedInputStream(in, length) : in;
            }
            return new Response(code, headers, body);
        }

        void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static final class Response implements Closeable {
        final int code;
        final Map<String, String> headers;
        final InputStream body;

        Response(int code, Map<String, String> headers, InputStream body) {
            this.code = code;
            this.headers = headers;
            this.body = body;
        }

        String header(String name) {
            return headers.get(name);
        }

        String readAll() throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            copy(body, out);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }

        @Override public void close() throws IOException {
            body.close();
        }
    }

    private static final class LimitedInputStream extends InputStream {
        private final InputStream in;
        private long remaining;

        LimitedInputStream(InputStream in, long remaining) {
            this.in = in;
            this.remaining = remaining;
        }

        @Override public int read() throws IOException {
            byte[] one = new byte[1];
            int read = read(one, 0, 1);
            return read < 0 ? -1 : one[0] & 0xff;
        }

        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            if (remaining <= 0) return -1;
            int read = in.read(buffer, offset, (int) Math.min(length, remaining));
            if (read > 0) remaining -= read;
            return read;
        }

        @Override public void close() throws IOException {
            in.close();
        }
    }

    private static final class ChunkedInputStream extends InputStream {
        private final InputStream in;
        private int remaining;
        private boolean done;

        ChunkedInputStream(InputStream in) {
            this.in = in;
        }

        @Override public int read() throws IOException {
            byte[] one = new byte[1];
            int read = read(one, 0, 1);
            return read < 0 ? -1 : one[0] & 0xff;
        }

        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length <= 0) return 0;
            if (done) return -1;
            while (remaining == 0) {
                String sizeLine = readAsciiLine(in);
                if (sizeLine == null) throw new EOFException("Truncated chunked response");
                int semicolon = sizeLine.indexOf(';');
                String hex = (semicolon >= 0 ? sizeLine.substring(0, semicolon) : sizeLine).trim();
                if (hex.isEmpty()) continue;
                try {
                    remaining = Integer.parseInt(hex, 16);
                } catch (NumberFormatException e) {
                    throw new IOException("Invalid chunk size: " + hex);
                }
                if (remaining == 0) {
                    readAsciiLine(in); // final CRLF
                    while (true) {
                        String trailer = readAsciiLine(in);
                        if (trailer == null || trailer.isEmpty()) break;
                    }
                    done = true;
                    return -1;
                }
            }
            int read = in.read(buffer, offset, Math.min(length, remaining));
            if (read < 0) throw new EOFException("Truncated chunk data");
            remaining -= read;
            if (remaining == 0) readAsciiLine(in); // chunk terminator
            return read;
        }

        @Override public void close() throws IOException {
            in.close();
        }
    }
}
