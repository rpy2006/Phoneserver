package com.yadaventerprise.phoneserver.data.sync;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.Test;

/** Exercises the in-house client against a tiny real HTTP WebDAV stand-in. */
public class WebDavSyncClientHttpTest {

    @Test
    public void mkdirUploadListStatAndDownloadRoundTrip() throws Exception {
        DavServer server = new DavServer();
        try {
            String base = "http://127.0.0.1:" + server.port() + "/dav";
            WebDavSyncClient client = new WebDavSyncClient(base, "", "", "");
            client.mkdirs("photos");
            assertTrue(server.dirs.contains("/dav/photos"));

            File source = File.createTempFile("sync-source", ".txt");
            byte[] payload = "hello webdav".getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = new FileOutputStream(source)) {
                out.write(payload);
            }
            String etag = client.upload(source, "photos/hello.txt");
            assertFalse(etag.isEmpty());
            assertArrayEquals(payload, server.files.get("/dav/photos/hello.txt"));

            List<WebDavSyncClient.RemoteEntry> listed = client.list("photos");
            assertEquals(1, listed.size());
            assertEquals("hello.txt", listed.get(0).name);
            assertEquals(payload.length, listed.get(0).size);

            WebDavSyncClient.RemoteEntry stat = client.stat("photos/hello.txt");
            assertNotNull(stat);
            assertEquals("hello.txt", stat.name);

            File dest = new File(source.getParentFile(), "sync-dest-" + System.nanoTime() + ".txt");
            client.download("photos/hello.txt", dest);
            assertArrayEquals(payload, Files.readAllBytes(dest.toPath()));
            //noinspection ResultOfMethodCallIgnored
            source.delete();
            //noinspection ResultOfMethodCallIgnored
            dest.delete();
        } finally {
            server.stop();
        }
    }

    private static final class DavServer implements Runnable {
        final Map<String, byte[]> files = new ConcurrentHashMap<String, byte[]>();
        final Set<String> dirs = ConcurrentHashMap.newKeySet();
        private final ServerSocket socket;
        private final Thread thread;
        private volatile boolean running = true;

        DavServer() throws IOException {
            dirs.add("/dav");
            socket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            thread = new Thread(this, "step6-test-dav");
            thread.setDaemon(true);
            thread.start();
        }

        int port() {
            return socket.getLocalPort();
        }

        void stop() {
            running = false;
            try {
                socket.close();
            } catch (IOException ignored) {
            }
            try {
                thread.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        @Override public void run() {
            while (running) {
                try {
                    Socket client = socket.accept();
                    try {
                        handle(client);
                    } finally {
                        client.close();
                    }
                } catch (IOException e) {
                    if (running) {
                        // A failed request should not abort the whole test server.
                    }
                }
            }
        }

        private void handle(Socket client) throws IOException {
            InputStream in = client.getInputStream();
            String requestLine = readLine(in);
            if (requestLine == null || requestLine.trim().isEmpty()) return;
            String[] parts = requestLine.split(" ");
            String method = parts.length > 0 ? parts[0] : "";
            String path = parts.length > 1 ? parts[1] : "";
            int contentLength = 0;
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                if (line.toLowerCase(java.util.Locale.US).startsWith("content-length:")) {
                    try {
                        contentLength = Integer.parseInt(line.substring(line.indexOf(':') + 1).trim());
                    } catch (NumberFormatException ignored) {
                        contentLength = 0;
                    }
                }
            }
            byte[] body = readFully(in, contentLength);

            if ("PROPFIND".equals(method)) {
                respond(client, 207, "Multi-Status", propfind(path).getBytes(StandardCharsets.UTF_8), null);
            } else if ("PUT".equals(method)) {
                files.put(path, body);
                respond(client, 201, "Created", new byte[0], "\"e" + body.length + "\"");
            } else if ("MKCOL".equals(method)) {
                respond(client, dirs.add(path) ? 201 : 405,
                        dirs.contains(path) ? "Created" : "Method Not Allowed", new byte[0], null);
            } else if ("GET".equals(method)) {
                byte[] content = files.get(path);
                if (content == null) respond(client, 404, "Not Found", new byte[0], null);
                else respond(client, 200, "OK", content, null);
            } else {
                respond(client, 405, "Method Not Allowed", new byte[0], null);
            }
        }

        private String propfind(String requested) {
            StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                    + "<D:multistatus xmlns:D=\"DAV:\">");
            appendResponse(xml, requested, true, 0);
            String prefix = requested.endsWith("/") ? requested : requested + "/";
            List<String> names = new ArrayList<String>();
            for (String dir : dirs) {
                if (dir.equals(requested) || !dir.startsWith(prefix)) continue;
                String rest = dir.substring(prefix.length());
                if (!rest.isEmpty() && rest.indexOf('/') < 0) names.add(rest + "/");
            }
            for (String file : files.keySet()) {
                if (!file.startsWith(prefix)) continue;
                String rest = file.substring(prefix.length());
                if (!rest.isEmpty() && rest.indexOf('/') < 0) names.add(rest);
            }
            for (String name : names) {
                boolean dir = name.endsWith("/");
                byte[] content = dir ? null : files.get(prefix + name);
                appendResponse(xml, prefix + name, dir, content == null ? 0 : content.length);
            }
            return xml.append("</D:multistatus>").toString();
        }

        private static void appendResponse(StringBuilder xml, String href, boolean dir, long length) {
            xml.append("<D:response><D:href>").append(href).append("</D:href><D:propstat><D:prop>");
            if (dir) {
                xml.append("<D:resourcetype><D:collection/></D:resourcetype>");
            } else {
                xml.append("<D:resourcetype/>")
                        .append("<D:getcontentlength>").append(length).append("</D:getcontentlength>")
                        .append("<D:getetag>\"etag-").append(length).append("\"</D:getetag>");
            }
            xml.append("</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>");
        }

        private static void respond(Socket socket, int code, String reason, byte[] body, String etag)
                throws IOException {
            OutputStream out = socket.getOutputStream();
            out.write(("HTTP/1.1 " + code + " " + reason + "\r\n").getBytes(StandardCharsets.US_ASCII));
            if (etag != null) {
                out.write(("ETag: " + etag + "\r\n").getBytes(StandardCharsets.US_ASCII));
            }
            out.write("Content-Type: application/octet-stream\r\n".getBytes(StandardCharsets.US_ASCII));
            out.write(("Content-Length: " + body.length + "\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write("Connection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            if (body.length > 0) out.write(body);
            out.flush();
        }

        private static String readLine(InputStream in) throws IOException {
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

        private static byte[] readFully(InputStream in, int length) throws IOException {
            byte[] out = new byte[length];
            int offset = 0;
            while (offset < length) {
                int read = in.read(out, offset, length - offset);
                if (read < 0) break;
                offset += read;
            }
            if (offset == length) return out;
            byte[] trimmed = new byte[offset];
            System.arraycopy(out, 0, trimmed, 0, offset);
            return trimmed;
        }
    }
}
