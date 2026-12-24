package com.yadaventerprise.phoneserver.service;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.modules.website.HostedSite;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteAccessEntry;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingStore;
import com.yadaventerprise.phoneserver.data.network.ddns.DdnsConfig;
import com.yadaventerprise.phoneserver.data.network.ddns.DdnsStore;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfig;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfigStore;
import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.net.URI;
import java.util.List;
import java.util.Locale;

/**
 * Derives real addresses, HTTPS status and hosted-site URLs from existing configuration.
 * Nothing is hardcoded or invented: when no local address or configured remote host
 * exists, the corresponding fields are empty.
 */
public final class WidgetAddressProvider {

    public static final class Info {
        public final String localAddress;
        public final String remoteHost;
        public final String httpsLabel;
        public final String dashboardUrl;
        public final boolean httpsEnabled;
        public final boolean httpsRunning;

        private Info(String localAddress, String remoteHost, String httpsLabel,
                     String dashboardUrl, boolean httpsEnabled, boolean httpsRunning) {
            this.localAddress = localAddress;
            this.remoteHost = remoteHost;
            this.httpsLabel = httpsLabel;
            this.dashboardUrl = dashboardUrl;
            this.httpsEnabled = httpsEnabled;
            this.httpsRunning = httpsRunning;
        }
    }

    private WidgetAddressProvider() {
    }

    public static Info get(Context context) {
        if (context == null) {
            return new Info("", "", "HTTPS unavailable", "", false, false);
        }
        Context app = context.getApplicationContext();
        HttpsConfig https = HttpsConfigStore.get(app).get();
        boolean httpsRunning = https.enabled && ServerService.isHttpsRunning();
        String ip = NetworkUtils.getLocalIpAddress();
        String localAddress = ip == null || ip.isEmpty()
                ? "" : ip + ":" + ServerService.PORT;

        String httpsLabel;
        if (!https.enabled) {
            httpsLabel = "HTTPS off";
        } else if (httpsRunning) {
            httpsLabel = String.format(Locale.US, "HTTPS on · %d", https.port);
        } else {
            httpsLabel = String.format(Locale.US, "HTTPS starting · %d", https.port);
        }

        String publicOrigin = HttpsConfig.cleanUrl(https.publicUrl);
        String remoteHost = hostLabel(publicOrigin);
        if (remoteHost.isEmpty()) {
            try {
                DdnsConfig ddns = DdnsStore.get(app).get();
                if (ddns.enabled && DdnsConfig.isSafeHostname(ddns.hostname)) {
                    remoteHost = ddns.hostname.toLowerCase(Locale.US);
                }
            } catch (RuntimeException ignored) {
            }
        }

        String origin = "";
        if (httpsRunning && !publicOrigin.isEmpty()) {
            origin = publicOrigin;
        } else if (httpsRunning && ip != null && !ip.isEmpty()) {
            origin = "https://" + ip + ":" + https.port;
        } else if (ip != null && !ip.isEmpty()) {
            origin = "http://" + ip + ":" + ServerService.PORT;
        }
        return new Info(localAddress, remoteHost, httpsLabel, origin, https.enabled, httpsRunning);
    }

    /** Full URL for one hosted website, or empty when no reachable base address is configured. */
    public static String siteUrl(Context context, HostedSite site) {
        if (context == null) return "";
        return siteUrl(get(context).dashboardUrl, site);
    }

    static String siteUrl(String origin, HostedSite site) {
        if (site == null || origin == null || origin.isEmpty()) return "";
        String path = site.urlPath();
        if (path == null || !path.startsWith("/sites/")) return "";
        return trimSlash(origin) + path;
    }

    /** Short display label with the actual host/path, truncated for a widget row. */
    public static String siteLabel(Context context, HostedSite site) {
        if (site == null) return "";
        String name = site.name == null || site.name.trim().isEmpty()
                ? site.slug : site.name.trim();
        String url = siteUrl(context, site);
        String location = url.isEmpty() ? site.urlPath() : hostPath(url);
        String label = name + " · " + location;
        return truncate(label, 64);
    }

    /**
     * Last observed HTTP status for this site from the real Website Hosting access log,
     * or an empty string when no actual access data exists.
     */
    public static String siteAvailability(Context context, HostedSite site) {
        if (context == null || site == null) return "";
        try {
            List<WebsiteAccessEntry> log = WebsiteHostingStore.get(context).accessLog(200);
            for (WebsiteAccessEntry entry : log) {
                if (entry == null || entry.status <= 0) continue;
                boolean match = (entry.siteId != null && entry.siteId.equals(site.id))
                        || (entry.slug != null && entry.slug.equals(site.slug));
                if (match) return "HTTP " + entry.status;
            }
        } catch (RuntimeException ignored) {
        }
        return "";
    }

    private static String hostLabel(String origin) {
        if (origin == null || origin.isEmpty()) return "";
        try {
            URI uri = new URI(origin);
            String host = uri.getHost();
            if (host == null) return "";
            return uri.getPort() > 0 ? host + ":" + uri.getPort() : host;
        } catch (Exception e) {
            return "";
        }
    }

    private static String hostPath(String url) {
        try {
            URI uri = new URI(url);
            String host = uri.getHost();
            if (host == null) return truncate(url, 40);
            String base = uri.getPort() > 0 ? host + ":" + uri.getPort() : host;
            return base + (uri.getPath() == null ? "" : uri.getPath());
        } catch (Exception e) {
            return truncate(url, 40);
        }
    }

    private static String trimSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    public static String truncate(String value, int max) {
        String safe = value == null ? "" : value.replace('\n', ' ').replace('\r', ' ').trim();
        return safe.length() <= max ? safe : safe.substring(0, max - 1) + '\u2026';
    }
}
