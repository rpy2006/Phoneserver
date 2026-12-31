package com.yadaventerprise.phoneserver.network.http;

import org.json.JSONObject;

/**
 * A bounded, non-sensitive view of one PhoneServer client connection. Bodies,
 * headers, credentials and raw sockets are never retained.
 */
public final class ConnectionRecord {

    public static final String STATE_ACTIVE = "active";
    public static final String STATE_CLOSED = "closed";

    public final String id;
    public final String ip;
    public final long startedAtMillis;

    public volatile String method = "";
    public volatile String path = "";
    public volatile long bytesIn;
    public volatile long bytesOut;
    public volatile long endedAtMillis;
    public volatile int status;
    public volatile boolean blocked;
    public volatile boolean secure;
    public volatile String state = STATE_ACTIVE;
    public volatile String closeReason = "";

    ConnectionRecord(String id, String ip, long startedAtMillis) {
        this.id = id;
        this.ip = ip == null ? "" : ip;
        this.startedAtMillis = startedAtMillis;
    }

    public long durationMillis() {
        long end = endedAtMillis == 0 ? System.currentTimeMillis() : endedAtMillis;
        return Math.max(0, end - startedAtMillis);
    }

    JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("id", id);
            json.put("ip", ip);
            json.put("method", method);
            json.put("path", path);
            json.put("startedAt", startedAtMillis);
            json.put("endedAt", endedAtMillis == 0 ? JSONObject.NULL : endedAtMillis);
            json.put("durationMillis", durationMillis());
            json.put("bytesIn", bytesIn);
            json.put("bytesOut", bytesOut);
            json.put("status", status);
            json.put("blocked", blocked);
            json.put("secure", secure);
            json.put("state", state);
            json.put("closeReason", closeReason);
        } catch (Exception ignored) {
            // JSONObject.put on a plain object cannot realistically fail here.
        }
        return json;
    }

    /** Keeps only a safe, bounded route label: no query string or raw user input is retained. */
    static String safePath(String path) {
        if (path == null || path.isEmpty()) return "";
        String value = path;
        int query = value.indexOf('?');
        if (query >= 0) value = value.substring(0, query);
        value = value.replaceAll("[^A-Za-z0-9/._-]", "_");
        if (value.length() > 160) value = value.substring(0, 160);
        return value;
    }
}
