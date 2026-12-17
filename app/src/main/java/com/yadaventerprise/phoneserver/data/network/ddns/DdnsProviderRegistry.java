package com.yadaventerprise.phoneserver.data.network.ddns;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class DdnsProviderRegistry {
    public static final String PROVIDER_DUCKDNS = "duckdns";
    public static final String PROVIDER_NOIP = "noip";
    public static final String PROVIDER_CUSTOM = "custom";

    private static final Map<String, DdnsProvider> PROVIDERS;

    static {
        Map<String, DdnsProvider> map = new LinkedHashMap<>();
        map.put(PROVIDER_DUCKDNS, new DdnsProvider() {
            @Override public String id() { return PROVIDER_DUCKDNS; }
            @Override public String label() { return "DuckDNS"; }
            @Override public String buildUpdateUrl(DdnsConfig config, String ip) throws Exception {
                String domain = stripDomainSuffix(config.hostname, ".duckdns.org");
                return "https://www.duckdns.org/update?domains=" + enc(domain)
                        + "&token=" + enc(config.token)
                        + "&ip=" + enc(ip);
            }
        });
        map.put(PROVIDER_NOIP, new DdnsProvider() {
            @Override public String id() { return PROVIDER_NOIP; }
            @Override public String label() { return "No-IP"; }
            @Override public String buildUpdateUrl(DdnsConfig config, String ip) throws Exception {
                // No-IP accepts credentials in URL; we only build it, never log it.
                return "https://" + enc(config.username) + ":" + enc(config.password)
                        + "@dynupdate.no-ip.com/nic/update?hostname=" + enc(config.hostname)
                        + "&myip=" + enc(ip);
            }
        });
        map.put(PROVIDER_CUSTOM, new DdnsProvider() {
            @Override public String id() { return PROVIDER_CUSTOM; }
            @Override public String label() { return "Custom HTTPS URL"; }
            @Override public String buildUpdateUrl(DdnsConfig config, String ip) throws Exception {
                String url = config.updateUrl == null ? "" : config.updateUrl.trim();
                if (!DdnsConfig.isSafeHttpsUrl(url)) throw new IllegalArgumentException("Custom update URL must be HTTPS");
                // simple placeholders
                return url.replace("{hostname}", enc(config.hostname))
                        .replace("{ip}", enc(ip))
                        .replace("{token}", enc(config.token))
                        .replace("{username}", enc(config.username))
                        .replace("{password}", enc(config.password));
            }
        });
        PROVIDERS = Collections.unmodifiableMap(map);
    }

    private DdnsProviderRegistry() {}

    public static DdnsProvider get(String id) {
        DdnsProvider p = PROVIDERS.get(id);
        return p == null ? PROVIDERS.get(PROVIDER_CUSTOM) : p;
    }

    public static List<DdnsProvider> all() {
        return new ArrayList<>(PROVIDERS.values());
    }

    static String enc(String value) throws UnsupportedEncodingException {
        return URLEncoder.encode(value == null ? "" : value.trim(), "UTF-8");
    }

    static String stripDomainSuffix(String host, String suffix) {
        String v = host == null ? "" : host.trim().toLowerCase(java.util.Locale.US);
        if (v.endsWith(suffix)) v = v.substring(0, v.length() - suffix.length());
        int dot = v.indexOf('.');
        if (dot > 0) v = v.substring(0, dot);
        return v;
    }
}
