package com.yadaventerprise.phoneserver.data.network.ddns;

import android.content.Context;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Performs one authenticated-free DDNS update cycle and records its status. */
public final class DdnsUpdater {

    private static final int TIMEOUT_MS = 7000;
    private static final int MAX_BYTES = 512;

    private DdnsUpdater() {
    }

    /** Returns a short human-readable summary of what happened. */
    public static synchronized String runOnce(Context context, boolean force) {
        DdnsStore store = DdnsStore.get(context);
        DdnsConfig config = store.get();
        if (!config.enabled) {
            return store.updateStatus("disabled", "", false, null).lastStatus;
        }
        String problem = config.validate();
        if (problem != null) {
            return store.updateStatus("configuration error", problem, false, null).lastStatus;
        }

        PublicIpResolver.Result resolved = PublicIpResolver.resolve();
        if (!resolved.ok()) {
            return store.updateStatus("public IP lookup failed", resolved.error, false, null).lastStatus;
        }
        String ip = resolved.ip;
        if (!force && ip.equals(config.lastKnownIp) && config.lastSuccessAt > 0) {
            return store.updateStatus("unchanged", "", false, ip).lastStatus;
        }

        HttpURLConnection connection = null;
        try {
            DdnsProvider provider = DdnsProviderRegistry.get(config.providerId);
            String url = provider.buildUpdateUrl(config, ip);
            URI uri = new URI(url);
            if (!"https".equalsIgnoreCase(uri.getScheme())) {
                throw new IllegalArgumentException("update endpoint must be HTTPS");
            }
            connection = (HttpURLConnection) uri.toURL().openConnection();
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("GET");
            int status = connection.getResponseCode();
            String body = readBounded(connection).trim();

            // DuckDNS reports logical failure in the body even with HTTP 200.
            boolean duckFailure = DdnsProviderRegistry.PROVIDER_DUCKDNS.equals(config.providerId)
                    && "ko".equalsIgnoreCase(body);
            boolean ok = status >= 200 && status < 300 && !duckFailure;
            String detail = ok ? "HTTP " + status : "HTTP " + status + (duckFailure ? " · provider rejected update" : "");
            return store.updateStatus(ok ? "updated" : "update failed", detail, ok, ip).lastStatus;
        } catch (Exception e) {
            // Never include the URL or exception message: they can contain tokens.
            String name = e.getClass().getSimpleName();
            String detail = "request failed (" + (name == null ? "error" : name.toLowerCase(Locale.US)) + ")";
            return store.updateStatus("update failed", detail, false, ip).lastStatus;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String readBounded(HttpURLConnection connection) {
        StringBuilder text = new StringBuilder();
        try (InputStream in = connection.getErrorStream() != null
                ? connection.getErrorStream() : connection.getInputStream()) {
            byte[] buffer = new byte[256];
            int total = 0;
            while (total < MAX_BYTES) {
                int read = in.read(buffer, 0, Math.min(buffer.length, MAX_BYTES - total));
                if (read < 0) break;
                total += read;
                text.append(new String(buffer, 0, read, StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
        return text.toString();
    }
}
