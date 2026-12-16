package com.yadaventerprise.phoneserver.network.http;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Process-local, bounded view of PhoneServer-owned connections. It covers both
 * the HTTP and HTTPS listeners and never exposes sockets, bodies or headers.
 */
public final class ConnectionMonitor {

    private static final int MAX_RECENT = 200;
    private static final Map<String, ConnectionRecord> ACTIVE = new ConcurrentHashMap<>();
    private static final Deque<ConnectionRecord> RECENT = new ArrayDeque<>();
    private static final AtomicLong SEQUENCE = new AtomicLong();

    private ConnectionMonitor() {
    }

    /** Registers an accepted client. Called before any request bytes are read. */
    public static ConnectionRecord begin(String ip) {
        String id = "c" + Long.toUnsignedString(SEQUENCE.incrementAndGet());
        ConnectionRecord record = new ConnectionRecord(id, ip, System.currentTimeMillis());
        ACTIVE.put(id, record);
        return record;
    }

    /** Adds the request label once the request line has been parsed. */
    public static void update(ConnectionRecord record, String method, String path, long bytesIn) {
        if (record == null) return;
        record.method = method == null ? "" : method;
        record.path = ConnectionRecord.safePath(path);
        record.bytesIn = Math.max(0, bytesIn);
    }

    /** Completes a connection and moves it into the bounded recent history. */
    public static void complete(ConnectionRecord record, int status, long bytesOut,
                                boolean blocked, String closeReason) {
        if (record == null || ConnectionRecord.STATE_CLOSED.equals(record.state)) return;
        record.endedAtMillis = System.currentTimeMillis();
        record.status = status;
        record.bytesOut = Math.max(0, bytesOut);
        record.blocked = blocked;
        record.closeReason = closeReason == null ? "" : closeReason;
        record.state = ConnectionRecord.STATE_CLOSED;
        ACTIVE.remove(record.id);
        synchronized (RECENT) {
            RECENT.addFirst(record);
            while (RECENT.size() > MAX_RECENT) RECENT.removeLast();
        }
    }

    public static int getActiveCount() {
        return ACTIVE.size();
    }

    public static List<ConnectionRecord> active() {
        List<ConnectionRecord> records = new ArrayList<>(ACTIVE.values());
        Collections.sort(records, (a, b) -> Long.compare(b.startedAtMillis, a.startedAtMillis));
        return records;
    }

    public static List<ConnectionRecord> recent(int limit) {
        int count = limit <= 0 ? MAX_RECENT : Math.min(limit, MAX_RECENT);
        synchronized (RECENT) {
            List<ConnectionRecord> result = new ArrayList<>(count);
            int index = 0;
            for (ConnectionRecord record : RECENT) {
                if (index++ >= count) break;
                result.add(record);
            }
            return result;
        }
    }

    /** JSON snapshot for the authenticated API and in-app monitor. */
    public static JSONObject snapshot(int limit) {
        JSONObject json = new JSONObject();
        try {
            json.put("generatedAt", System.currentTimeMillis());
            json.put("activeCount", getActiveCount());
            json.put("active", recordsToArray(active()));
            json.put("recent", recordsToArray(recent(limit)));
            json.put("historyLimit", MAX_RECENT);
        } catch (Exception ignored) {
        }
        return json;
    }

    /** Clears process-local state. Intended for tests and explicit server reset. */
    public static void reset() {
        ACTIVE.clear();
        synchronized (RECENT) {
            RECENT.clear();
        }
    }

    private static JSONArray recordsToArray(List<ConnectionRecord> records) {
        JSONArray array = new JSONArray();
        for (ConnectionRecord record : records) array.put(record.toJson());
        return array;
    }
}
