package com.yadaventerprise.phoneserver.data.network.ddns;

import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Resolves the device's public IP using a small set of well-known HTTPS echo
 * services. Each attempt is bounded and certificate validation is left intact.
 * Results must be a public IP literal; private/loopback values are rejected so
 * a captive portal cannot be mistaken for a public address.
 */
public final class PublicIpResolver {

    private static final String[] ENDPOINTS = {
            "https://api.ipify.org",
            "https://ifconfig.me/ip",
            "https://ipinfo.io/ip",
    };
    private static final int TIMEOUT_MS = 5000;
    private static final int MAX_BYTES = 128;

    private PublicIpResolver() {
    }

    public static Result resolve() {
        StringBuilder errors = new StringBuilder();
        for (String endpoint : ENDPOINTS) {
            HttpURLConnection connection = null;
            try {
                URI uri = new URI(endpoint);
                connection = (HttpURLConnection) uri.toURL().openConnection();
                connection.setConnectTimeout(TIMEOUT_MS);
                connection.setReadTimeout(TIMEOUT_MS);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestMethod("GET");
                int status = connection.getResponseCode();
                if (status < 200 || status >= 300) {
                    append(errors, endpoint + " returned HTTP " + status);
                    continue;
                }
                String body = readBounded(connection);
                String candidate = body.trim();
                if (!NetworkUtils.isIpLiteral(candidate)) {
                    append(errors, endpoint + " returned a non-IP response");
                    continue;
                }
                String kind = NetworkUtils.classify(java.net.InetAddress.getByName(candidate));
                if (!NetworkUtils.KIND_PUBLIC.equals(kind)) {
                    append(errors, endpoint + " returned a non-public address");
                    continue;
                }
                return new Result(candidate, "");
            } catch (Exception e) {
                append(errors, endpoint + " failed (" + safeName(e) + ")");
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        return new Result("", errors.length() == 0 ? "no public IP service available" : errors.toString());
    }

    private static String readBounded(HttpURLConnection connection) throws Exception {
        try (InputStream in = connection.getInputStream()) {
            byte[] buffer = new byte[MAX_BYTES];
            int total = 0;
            while (total < MAX_BYTES) {
                int read = in.read(buffer, total, MAX_BYTES - total);
                if (read < 0) break;
                total += read;
            }
            return new String(buffer, 0, total, java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private static void append(StringBuilder builder, String text) {
        if (builder.length() > 0) builder.append("; ");
        builder.append(text);
    }

    private static String safeName(Exception e) {
        String name = e.getClass().getSimpleName();
        return name == null || name.trim().isEmpty() ? "error" : name.toLowerCase(Locale.US);
    }

    public static final class Result {
        public final String ip;
        public final String error;

        Result(String ip, String error) {
            this.ip = ip == null ? "" : ip.trim();
            this.error = error == null ? "" : error;
        }

        public boolean ok() {
            return !ip.isEmpty();
        }
    }
}
