package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerConfig;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerNode;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

/** Real loopback socket verification of streaming and WebSocket forwarding. */
public class LoadBalancerForwarderTest {

    private static LoadBalancerNode node(int port) {
        LoadBalancerNode node = new LoadBalancerNode();
        node.id = "node-1";
        node.name = "Stub node";
        node.host = "127.0.0.1";
        node.port = port;
        return node;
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
            prev = c;
        }
        return buf.toString("ISO-8859-1");
    }

    private static Map<String, String> readHeaders(InputStream in) throws IOException {
        Map<String, String> headers = new HashMap<>();
        String line;
        while (!(line = readLine(in)).isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                headers.put(line.substring(0, colon).toLowerCase(java.util.Locale.US),
                        line.substring(colon + 1).trim());
            }
        }
        return headers;
    }

    @Test
    public void forwardsHeadersAuthAndStreamingBodyWithoutMemoryCap() throws Exception {
        byte[] payload = new byte[256 * 1024];
        for (int i = 0; i < payload.length; i++) payload[i] = (byte) (i % 251);

        AtomicReference<String> seenRequestLine = new AtomicReference<>();
        AtomicReference<Map<String, String>> seenHeaders = new AtomicReference<>();
        AtomicReference<byte[]> seenBody = new AtomicReference<>();
        try (ServerSocket stub = new ServerSocket(0)) {
            Thread server = new Thread(() -> {
                try (Socket s = stub.accept()) {
                    s.setSoTimeout(5000);
                    InputStream in = s.getInputStream();
                    seenRequestLine.set(readLine(in));
                    seenHeaders.set(readHeaders(in));
                    int length = Integer.parseInt(seenHeaders.get().get("content-length"));
                    byte[] body = new byte[length];
                    int off = 0;
                    while (off < length) {
                        int read = in.read(body, off, length - off);
                        if (read < 0) break;
                        off += read;
                    }
                    seenBody.set(body);
                    byte[] response = new byte[128 * 1024];
                    for (int i = 0; i < response.length; i++) response[i] = (byte) (i % 197);
                    String head = "HTTP/1.1 206 Partial Content\r\n"
                            + "Content-Type: application/octet-stream\r\n"
                            + "X-Node-Id: node-1\r\n\r\n";
                    OutputStream out = s.getOutputStream();
                    out.write(head.getBytes(StandardCharsets.ISO_8859_1));
                    out.write(response);
                    out.flush();
                } catch (Exception ignored) {
                }
            });
            server.setDaemon(true);
            server.start();

            SimpleHttpServer.Request req = new SimpleHttpServer.Request();
            req.method = "PUT";
            req.path = "/files/big.bin";
            req.rawTarget = "/files/big.bin?part=1";
            req.body = payload;
            req.contentLength = payload.length;
            req.remoteIp = "192.168.1.55";
            req.headers.put("Authorization", "Bearer secret-client-token");
            req.headers.put("Content-Type", "application/octet-stream");
            req.headers.put("Host", "192.168.1.8:8080");
            req.headers.put("Connection", "keep-alive");

            ByteArrayOutputStream clientOut = new ByteArrayOutputStream();
            LoadBalancerConfig config = new LoadBalancerConfig();
            LoadBalancerForwarder.Result result = LoadBalancerForwarder.forwardToAddress(
                    req, new ByteArrayInputStream(new byte[0]), clientOut, null,
                    node(stub.getLocalPort()), "pst_shared_cluster_key_123", config, false,
                    InetAddress.getByName("127.0.0.1"));
            server.join(5000);

            assertEquals(206, result.status);
            assertFalse(result.failed);
            assertEquals("PUT /files/big.bin?part=1 HTTP/1.1", seenRequestLine.get());
            assertEquals("Bearer secret-client-token", seenHeaders.get().get("authorization"));
            assertEquals("pst_shared_cluster_key_123", seenHeaders.get().get("x-phoneserver-cluster-key"));
            assertEquals("192.168.1.55", seenHeaders.get().get("x-forwarded-for"));
            assertEquals("192.168.1.8:8080", seenHeaders.get().get("x-forwarded-host"));
            assertTrue(seenHeaders.get().containsKey("content-type"));
            org.junit.Assert.assertArrayEquals(payload, seenBody.get());

            String rawResponse = new String(clientOut.toByteArray(), StandardCharsets.ISO_8859_1);
            assertTrue(rawResponse.startsWith("HTTP/1.1 206 Partial Content\r\n"));
            assertTrue(rawResponse.contains("X-Node-Id: node-1\r\n"));
            assertTrue(rawResponse.contains("Content-Type: application/octet-stream\r\n"));
            assertTrue(rawResponse.contains("Connection: close\r\n"));
            byte[] responseBytes = clientOut.toByteArray();
            int bodyStart = rawResponse.indexOf("\r\n\r\n") + 4;
            assertEquals(128 * 1024, responseBytes.length - bodyStart);
            assertEquals((byte) 42, responseBytes[bodyStart + 42]);
        }
    }

    @Test
    public void tunnelsWebSocketUpgradeFramesBothDirections() throws Exception {
        try (ServerSocket stub = new ServerSocket(0);
             ServerSocket clientAcceptor = new ServerSocket(0)) {
            CountDownLatch upgraded = new CountDownLatch(1);
            Thread server = new Thread(() -> {
                try (Socket upstream = stub.accept()) {
                    InputStream in = upstream.getInputStream();
                    assertEquals("GET /ws HTTP/1.1", readLine(in));
                    Map<String, String> headers = readHeaders(in);
                    assertEquals("websocket", headers.get("upgrade"));
                    assertEquals("pst_shared_cluster_key_123",
                            headers.get("x-phoneserver-cluster-key"));
                    OutputStream out = upstream.getOutputStream();
                    out.write(("HTTP/1.1 101 Switching Protocols\r\n"
                            + "Upgrade: websocket\r\nConnection: Upgrade\r\n"
                            + "Sec-WebSocket-Accept: testaccept==\r\n\r\n")
                            .getBytes(StandardCharsets.ISO_8859_1));
                    out.flush();
                    upgraded.countDown();
                    int b = in.read();
                    if (b >= 0) {
                        out.write(b);
                        out.flush();
                    }
                } catch (Exception ignored) {
                }
            });
            server.setDaemon(true);
            server.start();

            AtomicReference<LoadBalancerForwarder.Result> forwarded = new AtomicReference<>();
            Thread forwarder = new Thread(() -> {
                try (Socket accepted = clientAcceptor.accept()) {
                    SimpleHttpServer.Request req = new SimpleHttpServer.Request();
                    req.method = "GET";
                    req.path = "/ws";
                    req.rawTarget = "/ws";
                    req.remoteIp = "192.168.1.55";
                    req.headers.put("Upgrade", "websocket");
                    req.headers.put("Connection", "Upgrade");
                    req.headers.put("Sec-WebSocket-Key", "dGhlIHNhbXBsZSBub25jZQ==");
                    req.headers.put("Sec-WebSocket-Version", "13");
                    forwarded.set(LoadBalancerForwarder.forwardToAddress(
                            req, accepted.getInputStream(), accepted.getOutputStream(),
                            accepted, node(stub.getLocalPort()), "pst_shared_cluster_key_123",
                            new LoadBalancerConfig(), true,
                            InetAddress.getByName("127.0.0.1")));
                } catch (Exception ignored) {
                }
            });
            forwarder.setDaemon(true);
            forwarder.start();

            try (Socket client = new Socket("127.0.0.1", clientAcceptor.getLocalPort())) {
                client.setSoTimeout(5000);
                InputStream in = client.getInputStream();
                String status = readLine(in);
                Map<String, String> headers = readHeaders(in);
                assertEquals("HTTP/1.1 101 Switching Protocols", status);
                assertEquals("testaccept==", headers.get("sec-websocket-accept"));
                assertTrue(upgraded.await(3, TimeUnit.SECONDS));
                client.getOutputStream().write('Z');
                client.getOutputStream().flush();
                assertEquals('Z', in.read());
            }
            forwarder.join(5000);
            server.join(5000);
            assertTrue(forwarded.get() != null && forwarded.get().responseStarted);
        }
    }
}
