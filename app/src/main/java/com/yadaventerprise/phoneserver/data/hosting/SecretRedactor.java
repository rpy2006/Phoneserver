package com.yadaventerprise.phoneserver.data.hosting;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Redacts credentials and environment values before logging or returning deployment data. */
public final class SecretRedactor {

    private static final Pattern BEARER = Pattern.compile("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]{8,}");
    private static final Pattern GH_TOKEN = Pattern.compile(
            "\\b(?:ghp|gho|ghu|ghs|ghr|github_pat)_[A-Za-z0-9_]{8,}\\b");
    private static final Pattern KV_SECRET = Pattern.compile(
            "(?i)\\b(token|secret|password|passwd|api[_-]?key|authorization|credential)"
                    + "\\s*[:=]\\s*\"?[^\"\\s,;]{4,}\"?");

    private SecretRedactor() {
    }

    public static String redact(String text, Collection<String> secrets) {
        if (text == null || text.isEmpty()) return "";
        String out = text;
        if (secrets != null) {
            List<String> sorted = new ArrayList<>();
            for (String s : secrets) {
                if (s != null && s.length() >= 4) sorted.add(s);
            }
            sorted.sort((a, b) -> Integer.compare(b.length(), a.length()));
            for (String s : sorted) {
                out = out.replace(s, "[REDACTED]");
            }
        }
        out = BEARER.matcher(out).replaceAll("Bearer [REDACTED]");
        out = GH_TOKEN.matcher(out).replaceAll("[REDACTED]");
        out = KV_SECRET.matcher(out).replaceAll("$1=[REDACTED]");
        return out;
    }

    public static String redact(String text, String... secrets) {
        List<String> list = new ArrayList<>();
        if (secrets != null) {
            for (String s : secrets) list.add(s);
        }
        return redact(text, list);
    }

    /** Redacts header maps so authorization values never reach logs. */
    public static String redactHeaders(java.util.Map<String, String> headers) {
        if (headers == null) return "{}";
        StringBuilder sb = new StringBuilder("{");
        for (java.util.Map.Entry<String, String> e : headers.entrySet()) {
            String key = e.getKey() == null ? "" : e.getKey().toLowerCase(Locale.US);
            if (sb.length() > 1) sb.append(", ");
            boolean sensitive = key.contains("auth") || key.contains("token")
                    || key.contains("secret") || key.contains("cookie");
            sb.append(key).append('=')
                    .append(sensitive ? "[REDACTED]"
                            : redact(String.valueOf(e.getValue())));
        }
        return sb.append('}').toString();
    }
}
