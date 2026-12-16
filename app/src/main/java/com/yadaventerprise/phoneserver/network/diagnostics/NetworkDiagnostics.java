package com.yadaventerprise.phoneserver.network.diagnostics;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLHandshakeException;

/**
 * Small, dependency-free network checks. Every check has a hard timeout and is
 * intended to be called off the UI thread. Public targets are rejected for
 * port/HTTP checks so an authenticated caller cannot turn this into an open
 * proxy or SSRF primitive.
 */
public final class NetworkDiagnostics {

    public static final int TIMEOUT_MS = 2000;
    private static final int MAX_BODY_BYTES = 8192;

    private NetworkDiagnostics() {
    }

    /** Runs one check by name. Unknown types return an explicit error result. */
    public static NetworkDiagnostic run(Context context, String type, String target, int port) {
        String name = type == null ? "" : type.toLowerCase(Locale.US);
        switch (name) {
            case "dns":
                return dns(target);
            case "ping":
                return ping(target);
            case "port":
                return port(target, port);
            case "http":
                return http(target);
            case "connectivity":
                return connectivity(context);
            default:
                NetworkDiagnostic result = new NetworkDiagnostic("unknown", target);
                result.error = "unknown diagnostic type";
                return result;
        }
    }

    /** Runs the standard check set. Results are in a stable, documented order. */
    public static List<NetworkDiagnostic> runAll(Context context, String hostOrIp, int port,
                                                  String httpUrl) {
        List<NetworkDiagnostic> results = new ArrayList<>();
        results.add(dns(hostOrIp));
        results.add(ping(hostOrIp));
        results.add(port(hostOrIp, port));
        results.add(http(httpUrl));
        results.add(connectivity(context));
        return results;
    }

    /** DNS resolution with a bounded wait. Hostnames are not used for any connection check. */
    public static NetworkDiagnostic dns(String host) {
        String target = host == null ? "" : host.trim();
        NetworkDiagnostic result = new NetworkDiagnostic("dns", target);
        long start = System.nanoTime();
        if (!target.matches("[A-Za-z0-9]([A-Za-z0-9.-]{0,252})")) {
            result.status = NetworkDiagnostic.STATUS_ERROR;
            result.error = "invalid hostname";
            return finish(result, start);
        }
        try {
            List<InetAddress> addresses = timed(() -> Arrays.asList(InetAddress.getAllByName(target)));
            if (addresses.isEmpty()) {
                result.status = NetworkDiagnostic.STATUS_FAIL;
                result.detail = "no addresses returned";
            } else {
                StringBuilder detail = new StringBuilder(addresses.size() + " address(es): ");
                for (int i = 0; i < Math.min(5, addresses.size()); i++) {
                    if (i > 0) detail.append(", ");
                    detail.append(addresses.get(i).getHostAddress());
                }
                result.status = NetworkDiagnostic.STATUS_PASS;
                result.detail = detail.toString();
            }
        } catch (Exception e) {
            result.status = NetworkDiagnostic.STATUS_ERROR;
            result.error = describe(e);
        }
        return finish(result, start);
    }

    /**
     * Best-effort reachability check. Android does not guarantee ICMP for
     * unprivileged apps, so a failure is reported as such rather than being
     * presented as proof that the host is down.
     */
    public static NetworkDiagnostic ping(String ip) {
        String target = ip == null ? "" : ip.trim();
        NetworkDiagnostic result = new NetworkDiagnostic("ping", target);
        long start = System.nanoTime();
        InetAddress address = allowedLiteral(target, result);
        if (address == null) return finish(result, start);
        try {
            boolean reachable = timed(() -> address.isReachable(TIMEOUT_MS));
            result.status = reachable ? NetworkDiagnostic.STATUS_PASS : NetworkDiagnostic.STATUS_FAIL;
            result.detail = reachable ? "reply received"
                    : "no reply within " + TIMEOUT_MS + " ms (ICMP may be unavailable on Android)";
        } catch (Exception e) {
            result.status = NetworkDiagnostic.STATUS_ERROR;
            result.error = describe(e);
        }
        return finish(result, start);
    }

    /** TCP connect check restricted to loopback, private and link-local IP literals. */
    public static NetworkDiagnostic port(String ip, int port) {
        String target = ip == null ? "" : ip.trim();
        NetworkDiagnostic result = new NetworkDiagnostic("port", target + ":" + port);
        long start = System.nanoTime();
        if (port < 1 || port > 65535) {
            result.status = NetworkDiagnostic.STATUS_ERROR;
            result.error = "port must be between 1 and 65535";
            return finish(result, start);
        }
        InetAddress address = allowedLiteral(target, result);
        if (address == null) return finish(result, start);
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(address, port), TIMEOUT_MS);
            result.status = NetworkDiagnostic.STATUS_PASS;
            result.detail = "TCP connect succeeded";
        } catch (SocketTimeoutException e) {
            result.status = NetworkDiagnostic.STATUS_FAIL;
            result.error = "timed out after " + TIMEOUT_MS + " ms";
        } catch (ConnectException e) {
            result.status = NetworkDiagnostic.STATUS_FAIL;
            result.error = "connection refused";
        } catch (Exception e) {
            result.status = NetworkDiagnostic.STATUS_ERROR;
            result.error = describe(e);
        }
        return finish(result, start);
    }

    /** HTTP/HTTPS check with certificate validation left intact and no redirects. */
    public static NetworkDiagnostic http(String url) {
        String target = url == null ? "" : url.trim();
        NetworkDiagnostic result = new NetworkDiagnostic("http", target);
        long start = System.nanoTime();
        try {
            URI uri = new URI(target);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.US);
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                result.status = NetworkDiagnostic.STATUS_ERROR;
                result.error = "only http and https URLs are allowed";
                return finish(result, start);
            }
            if (uri.getHost() == null || uri.getUserInfo() != null
                    || uri.getRawQuery() != null || uri.getRawFragment() != null) {
                result.status = NetworkDiagnostic.STATUS_ERROR;
                result.error = "URL must be an origin or path without credentials, query or fragment";
                return finish(result, start);
            }
            InetAddress address = allowedLiteral(uri.getHost(), result);
            if (address == null) return finish(result, start);

            HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
            try {
                connection.setConnectTimeout(TIMEOUT_MS);
                connection.setReadTimeout(TIMEOUT_MS);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestMethod("GET");
                int status = connection.getResponseCode();
                int bytes = 0;
                if (status >= 200 && status < 400) {
                    try (InputStream in = connection.getInputStream()) {
                        byte[] buffer = new byte[2048];
                        while (bytes < MAX_BODY_BYTES) {
                            int read = in.read(buffer, 0, Math.min(buffer.length, MAX_BODY_BYTES - bytes));
                            if (read < 0) break;
                            bytes += read;
                        }
                    }
                }
                result.status = status >= 200 && status < 400
                        ? NetworkDiagnostic.STATUS_PASS : NetworkDiagnostic.STATUS_FAIL;
                result.detail = "HTTP " + status + " · " + bytes + " byte(s) read";
            } finally {
                connection.disconnect();
            }
        } catch (SSLHandshakeException e) {
            result.status = NetworkDiagnostic.STATUS_ERROR;
            result.error = "certificate is not trusted by this device (validation was not bypassed)";
        } catch (SocketTimeoutException e) {
            result.status = NetworkDiagnostic.STATUS_ERROR;
            result.error = "timed out after " + TIMEOUT_MS + " ms";
        } catch (ConnectException e) {
            result.status = NetworkDiagnostic.STATUS_FAIL;
            result.error = "connection refused";
        } catch (Exception e) {
            result.status = NetworkDiagnostic.STATUS_ERROR;
            result.error = describe(e);
        }
        return finish(result, start);
    }

    /** Reports the active Android network only; never claims internet reachability. */
    public static NetworkDiagnostic connectivity(Context context) {
        NetworkDiagnostic result = new NetworkDiagnostic("connectivity", "active Android network");
        long start = System.nanoTime();
        if (context == null) {
            result.status = NetworkDiagnostic.STATUS_ERROR;
            result.error = "no app context";
            return finish(result, start);
        }
        try {
            ConnectivityManager manager =
                    (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (manager == null) {
                result.status = NetworkDiagnostic.STATUS_ERROR;
                result.error = "ConnectivityManager unavailable";
                return finish(result, start);
            }
            Network network = manager.getActiveNetwork();
            boolean connected = network != null;
            String transport = "none";
            if (network != null) {
                NetworkCapabilities caps = manager.getNetworkCapabilities(network);
                if (caps != null) {
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) transport = "Wi-Fi";
                    else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) transport = "cellular";
                    else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) transport = "Ethernet";
                    else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) transport = "VPN";
                    connected = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                            || caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
                }
            }
            result.status = connected ? NetworkDiagnostic.STATUS_PASS : NetworkDiagnostic.STATUS_FAIL;
            result.detail = "active network: " + transport
                    + (connected ? " · connected" : " · not connected");
        } catch (Exception e) {
            result.status = NetworkDiagnostic.STATUS_ERROR;
            result.error = describe(e);
        }
        return finish(result, start);
    }

    /** Rejects public, link-local and non-literal targets before any socket is opened. */
    public static boolean isAllowedLiteral(String host) {
        if (!NetworkUtils.isIpLiteral(host)) return false;
        try {
            String kind = NetworkUtils.classify(InetAddress.getByName(host.trim()));
            return NetworkUtils.KIND_LOOPBACK.equals(kind) || NetworkUtils.KIND_PRIVATE.equals(kind);
        } catch (Exception e) {
            return false;
        }
    }

    private static InetAddress allowedLiteral(String target, NetworkDiagnostic result) {
        String value = target == null ? "" : target.trim();
        if (!NetworkUtils.isIpLiteral(value)) {
            result.status = NetworkDiagnostic.STATUS_ERROR;
            result.error = "use an IP address literal for this check";
            return null;
        }
        if (!isAllowedLiteral(value)) {
            result.status = NetworkDiagnostic.STATUS_ERROR;
            result.error = "public and link-local targets are not allowed; use loopback or private";
            return null;
        }
        try {
            return InetAddress.getByName(value);
        } catch (Exception e) {
            result.status = NetworkDiagnostic.STATUS_ERROR;
            result.error = "invalid IP address";
            return null;
        }
    }

    private static <T> T timed(Callable<T> task) throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "PhoneServer-Diagnostic");
            thread.setDaemon(true);
            return thread;
        });
        try {
            Future<T> future = executor.submit(task);
            return future.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    private static NetworkDiagnostic finish(NetworkDiagnostic result, long startNanos) {
        result.durationMillis = Math.max(0, (System.nanoTime() - startNanos) / 1_000_000L);
        return result;
    }

    private static String describe(Throwable e) {
        String message = e.getMessage();
        if (message == null || message.trim().isEmpty()) return e.getClass().getSimpleName();
        String safe = message.replaceAll("[\\r\\n]+", " ");
        if (safe.length() > 180) safe = safe.substring(0, 180);
        return safe;
    }
}
