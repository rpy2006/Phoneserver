package com.yadaventerprise.phoneserver.service;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogHealthEvaluator;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogHealthResult;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Short loopback heartbeat probe against the existing public /api/v1/health route. */
public final class WatchdogHealthProbe {

    private static final int TIMEOUT_MS = 2500;
    private static final int MAX_BODY_CHARS = 2048;

    private WatchdogHealthProbe() {
    }

    public static WatchdogHealthResult check() {
        long started = System.currentTimeMillis();
        boolean running = ServerService.isServerRunning();
        if (!running) {
            return WatchdogHealthResult.unhealthy(false, "Server process is not running");
        }

        HttpURLConnection connection = null;
        try {
            URL url = new URL("http://127.0.0.1:" + ServerService.PORT + "/api/v1/health");
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setUseCaches(false);
            int code = connection.getResponseCode();
            long latency = System.currentTimeMillis() - started;
            InputStream stream = code >= 200 && code < 400
                    ? connection.getInputStream() : connection.getErrorStream();
            String body = stream == null ? "" : readBody(stream);
            boolean healthy = WatchdogHealthEvaluator.isHealthy(true, code, body);
            String message = healthy
                    ? "Heartbeat OK (" + latency + " ms)"
                    : SystemLogSanitizer.sanitize(WatchdogHealthEvaluator.describe(code, latency));
            return new WatchdogHealthResult(healthy, true, code, latency, message);
        } catch (Exception e) {
            long latency = System.currentTimeMillis() - started;
            String detail = SystemLogSanitizer.sanitize(e.getMessage());
            if (detail.isEmpty()) detail = e.getClass().getSimpleName();
            return new WatchdogHealthResult(false, true, 0, latency,
                    "Heartbeat failed: " + detail);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String readBody(InputStream stream) throws Exception {
        StringBuilder builder = new StringBuilder();
        byte[] buffer = new byte[512];
        int read;
        while ((read = stream.read(buffer)) != -1 && builder.length() < MAX_BODY_CHARS) {
            builder.append(new String(buffer, 0, read, StandardCharsets.UTF_8));
        }
        stream.close();
        return builder.toString();
    }
}
