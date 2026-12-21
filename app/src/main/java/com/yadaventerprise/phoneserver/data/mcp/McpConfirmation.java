package com.yadaventerprise.phoneserver.data.mcp;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONObject;

/** One-use confirmation helpers for separately permissioned destructive MCP tools. */
public final class McpConfirmation {
    private McpConfirmation() {}

    public static final int TTL_MS = 5 * 60 * 1000;

    /** Hash the operation arguments, excluding the confirmation fields themselves. */
    public static String hash(JSONObject arguments) {
        JSONObject copy = new JSONObject();
        if (arguments != null) {
            java.util.Iterator<String> keys = arguments.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if ("confirm".equals(key) || "challenge".equals(key)) continue;
                try {
                    copy.put(key, arguments.get(key));
                } catch (Exception ignored) {
                }
            }
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(canonicalize(copy).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String canonicalize(Object value) {
        if (value == null || value == JSONObject.NULL) return "null";
        if (value instanceof JSONObject) {
            JSONObject object = (JSONObject) value;
            TreeMap<String, String> sorted = new TreeMap<>();
            java.util.Iterator<String> keys = object.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                sorted.put(key, canonicalize(object.opt(key)));
            }
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<String, String> entry : sorted.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append('"').append(escape(entry.getKey())).append("\":").append(entry.getValue());
            }
            return sb.append('}').toString();
        }
        if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < array.length(); i++) {
                if (i > 0) sb.append(',');
                sb.append(canonicalize(array.opt(i)));
            }
            return sb.append(']').toString();
        }
        if (value instanceof Number || value instanceof Boolean) return String.valueOf(value);
        return '"' + escape(String.valueOf(value)) + '"';
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }
}
