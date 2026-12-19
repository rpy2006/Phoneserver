package com.yadaventerprise.phoneserver.data.security;

import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Field-level redaction applied to every audit export.
 *
 * <p>Only known, non-secret fields are copied. A deny-by-default whitelist is
 * used so a new sensitive field added to a store cannot leak into a report by
 * accident. Values are still passed through {@link SystemLogSanitizer} because
 * a file path or detail can itself contain a credential.
 */
public final class AuditRedactionProfile {

    public static final String SOURCE_ACCESS = "access";
    public static final String SOURCE_EVENT = "event";
    public static final String SOURCE_REMOTE_AUDIT = "remote_audit";

    private static final Set<String> ACCESS_FIELDS = set(
            "time", "ip", "method", "path", "status", "actor", "userAgent",
            "bytesIn", "bytesOut", "durationMs", "blocked",
            "operation", "filePath", "result", "reason");
    private static final Set<String> EVENT_FIELDS = set(
            "time", "type", "severity", "ip", "method", "path", "detail",
            "autoBlocked", "alerted");
    private static final Set<String> REMOTE_FIELDS = set(
            "timestamp", "time", "event", "actor", "subject", "ip", "details", "allowed");

    private static final Set<String> ALWAYS_DROP = set(
            "tokenId", "secret", "secretEncrypted", "password", "authorization",
            "mfaChallengeId", "recoveryCode", "sessionToken", "accessToken",
            "key", "apiKey", "signature", "totp", "hash");

    private AuditRedactionProfile() {
    }

    private static Set<String> set(String... values) {
        return new HashSet<>(Arrays.asList(values));
    }

    /** Returns a new JSON object containing only allow-listed, sanitised fields. */
    public static JSONObject redact(String source, JSONObject value) {
        JSONObject result = new JSONObject();
        if (value == null) return result;
        Set<String> allowed = SOURCE_EVENT.equals(source) ? EVENT_FIELDS
                : SOURCE_REMOTE_AUDIT.equals(source) ? REMOTE_FIELDS : ACCESS_FIELDS;
        for (String field : allowed) {
            if (!value.has(field) || ALWAYS_DROP.contains(field)) continue;
            Object raw = value.opt(field);
            if (raw instanceof JSONObject) continue;
            if (raw instanceof JSONArray) continue;
            if (raw instanceof Number || raw instanceof Boolean) {
                try {
                    result.put(field, raw);
                } catch (Exception ignored) {
                }
            } else {
                String text = SystemLogSanitizer.sanitize(String.valueOf(raw));
                if ("path".equals(field)) text = stripQuery(text);
                if (isSecretLike(text)) continue;
                try {
                    result.put(field, text);
                } catch (Exception ignored) {
                }
            }
        }
        return result;
    }

    public static JSONArray redactArray(String source, Iterable<? extends JSONObject> values) {
        JSONArray array = new JSONArray();
        if (values == null) return array;
        for (JSONObject value : values) array.put(redact(source, value));
        return array;
    }

    /** Removes query strings so credentials passed as parameters are not exported. */
    public static String stripQuery(String value) {
        if (value == null) return "";
        int index = value.indexOf('?');
        return index >= 0 ? value.substring(0, index) : value;
    }

    private static boolean isSecretLike(String value) {
        if (value == null) return false;
        String lower = value.trim().toLowerCase();
        // Credential-shaped text is already handled by SystemLogSanitizer;
        // these markers mean a raw encrypted secret reached an allowed field
        // and must be dropped entirely rather than exported.
        return lower.startsWith("ks1:") || lower.startsWith("ks2:")
                || lower.startsWith("enc:");
    }
}
