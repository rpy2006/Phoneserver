package com.yadaventerprise.phoneserver.data.network.tunnel;

import java.util.Locale;

/** Validation for MagicDNS lookups; resolution itself uses NetworkDiagnostics. */
public final class MagicDns {

    public static final String DEFAULT_SUFFIX = "ts.net";

    private MagicDns() {
    }

    public static String normalizeSuffix(String value) {
        if (value == null) return DEFAULT_SUFFIX;
        String suffix = value.trim().toLowerCase(Locale.US);
        while (suffix.startsWith(".")) suffix = suffix.substring(1);
        while (suffix.endsWith(".")) suffix = suffix.substring(0, suffix.length() - 1);
        if (suffix.isEmpty()) return DEFAULT_SUFFIX;
        if (!suffix.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+")) {
            return DEFAULT_SUFFIX;
        }
        return suffix;
    }

    /** True only for a hostname inside the configured MagicDNS suffix. */
    public static boolean isAllowedName(String name, String suffix) {
        String normalized = normalizeSuffix(suffix);
        if (name == null) return false;
        String value = name.trim().toLowerCase(Locale.US);
        while (value.endsWith(".")) value = value.substring(0, value.length() - 1);
        if (!value.endsWith("." + normalized)) return false;
        return value.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+");
    }
}
