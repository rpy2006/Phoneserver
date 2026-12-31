package com.yadaventerprise.phoneserver.data.stats;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Tracks real usage of this device's server: bytes transferred, requests per
 * endpoint, which clients have connected, and a short recent-activity log.
 * Everything here is genuinely measured from live requests - nothing is
 * simulated or randomly generated.
 */
public class ServerStats {

    private static final ServerStats INSTANCE = new ServerStats();
    public static ServerStats get() {
        return INSTANCE;
    }

    public static class ClientInfo {
        public String ip;
        public String os;
        public String browser;
        public long lastSeenMillis;
    }

    public static class ActivityEvent {
        public long timeMillis;
        public String type;    // "start", "client", "upload", "api", "delete"
        public String message;

        public ActivityEvent(String type, String message) {
            this.timeMillis = System.currentTimeMillis();
            this.type = type;
            this.message = message;
        }
    }

    private final AtomicLong bytesUp = new AtomicLong(0);   // received from clients (uploads, request bodies)
    private final AtomicLong bytesDown = new AtomicLong(0); // sent to clients (downloads, response bodies)
    private final AtomicLong apiBytesUp = new AtomicLong(0);
    private final AtomicLong apiBytesDown = new AtomicLong(0);
    private final AtomicLong fileBytesUp = new AtomicLong(0);
    private final AtomicLong fileBytesDown = new AtomicLong(0);
    private final AtomicLong otherBytesUp = new AtomicLong(0);
    private final AtomicLong otherBytesDown = new AtomicLong(0);
    private final AtomicLong requestCount = new AtomicLong(0);
    private final AtomicLong errorCount = new AtomicLong(0);
    private final AtomicLong clientErrorCount = new AtomicLong(0);
    private final AtomicLong serverErrorCount = new AtomicLong(0);
    private final AtomicLong blockedCount = new AtomicLong(0);
    private final AtomicLong totalLatencyMillis = new AtomicLong(0);
    private final AtomicLong maxLatencyMillis = new AtomicLong(0);

    private final Map<String, Integer> pathCounts = new ConcurrentHashMap<>();
    private final Map<String, ClientInfo> clients = new ConcurrentHashMap<>();
    private final Deque<ActivityEvent> recentActivity = new ArrayDeque<>();
    private static final int MAX_ACTIVITY = 30;
    private static final long CLIENT_ACTIVE_WINDOW_MILLIS = 5 * 60 * 1000; // 5 minutes

    private ServerStats() {
    }

    public void reset() {
        bytesUp.set(0);
        bytesDown.set(0);
        apiBytesUp.set(0);
        apiBytesDown.set(0);
        fileBytesUp.set(0);
        fileBytesDown.set(0);
        otherBytesUp.set(0);
        otherBytesDown.set(0);
        requestCount.set(0);
        errorCount.set(0);
        clientErrorCount.set(0);
        serverErrorCount.set(0);
        blockedCount.set(0);
        totalLatencyMillis.set(0);
        maxLatencyMillis.set(0);
        pathCounts.clear();
        clients.clear();
        synchronized (recentActivity) {
            recentActivity.clear();
        }
    }

    public void recordRequest(String ip, String userAgent, String path, int requestBodyBytes, int responseBodyBytes) {
        long up = Math.max(0, requestBodyBytes);
        long down = Math.max(0, responseBodyBytes);
        bytesUp.addAndGet(up);
        bytesDown.addAndGet(down);
        switch (classifyTraffic(path)) {
            case 1:
                fileBytesUp.addAndGet(up);
                fileBytesDown.addAndGet(down);
                break;
            case 2:
                apiBytesUp.addAndGet(up);
                apiBytesDown.addAndGet(down);
                break;
            default:
                otherBytesUp.addAndGet(up);
                otherBytesDown.addAndGet(down);
                break;
        }
        requestCount.incrementAndGet();

        String bucket = bucketPath(path);
        pathCounts.merge(bucket, 1, Integer::sum);

        boolean isNewClient = !clients.containsKey(ip);
        ClientInfo info = clients.computeIfAbsent(ip, k -> {
            ClientInfo c = new ClientInfo();
            c.ip = ip;
            String[] parsed = parseUserAgent(userAgent);
            c.os = parsed[0];
            c.browser = parsed[1];
            return c;
        });
        info.lastSeenMillis = System.currentTimeMillis();

        if (isNewClient) {
            logActivity("client", "New client connected: " + ip);
        }
    }

    public void recordOutcome(int responseStatus, boolean blocked, long latencyMillis) {
        long latency = Math.max(0, latencyMillis);
        if (responseStatus >= 400) errorCount.incrementAndGet();
        if (responseStatus >= 400 && responseStatus < 500) clientErrorCount.incrementAndGet();
        if (responseStatus >= 500) serverErrorCount.incrementAndGet();
        if (blocked) blockedCount.incrementAndGet();
        if (responseStatus > 0) {
            totalLatencyMillis.addAndGet(latency);
            long previous;
            do {
                previous = maxLatencyMillis.get();
                if (latency <= previous) break;
            } while (!maxLatencyMillis.compareAndSet(previous, latency));
        }
    }

    /** 1 = file uploads/downloads, 2 = API/data calls, 0 = other services. */
    public static int classifyTraffic(String path) {
        if (path == null || path.isEmpty()) return 0;
        String lower = path.toLowerCase(Locale.US);
        if (lower.startsWith("/files") || lower.startsWith("/dav") || lower.startsWith("/webdav")
                || lower.startsWith("/share/") || lower.startsWith("/media/stream")
                || lower.startsWith("/api/upload") || lower.contains("/files/")
                || lower.contains("/remote/files/upload") || lower.startsWith("/api/v1/files")
                || lower.equals("/api/v1/files")) {
            return 1;
        }
        if (lower.startsWith("/api/") || lower.startsWith("/admin/api/") || lower.equals("/status")) {
            return 2;
        }
        return 0;
    }

    public long getApiBytesUp() { return apiBytesUp.get(); }
    public long getApiBytesDown() { return apiBytesDown.get(); }
    public long getFileBytesUp() { return fileBytesUp.get(); }
    public long getFileBytesDown() { return fileBytesDown.get(); }
    public long getOtherBytesUp() { return otherBytesUp.get(); }
    public long getOtherBytesDown() { return otherBytesDown.get(); }

    public long getSuccessCount() {
        return Math.max(0, requestCount.get() - errorCount.get());
    }

    public long getErrorCount() {
        return errorCount.get();
    }

    public long getClientErrorCount() {
        return clientErrorCount.get();
    }

    public long getServerErrorCount() {
        return serverErrorCount.get();
    }

    public long getBlockedCount() {
        return blockedCount.get();
    }

    public long getAverageLatencyMillis() {
        return requestCount.get() == 0 ? 0 : totalLatencyMillis.get() / requestCount.get();
    }

    public long getMaxLatencyMillis() {
        return maxLatencyMillis.get();
    }

    public void logUpload(String filename, int sizeBytes) {
        logActivity("upload", "File uploaded: " + filename + " (" + formatBytes(sizeBytes) + ")");
    }

    public void logServerStarted() {
        logActivity("start", "Server started");
    }

    public void logActivity(String type, String message) {
        ActivityEvent event = new ActivityEvent(type, message);
        synchronized (recentActivity) {
            recentActivity.addFirst(event);
            while (recentActivity.size() > MAX_ACTIVITY) {
                recentActivity.removeLast();
            }
        }
    }

    private String bucketPath(String path) {
        if (path == null || path.isEmpty()) return "/";
        // group /files/<anything> together, otherwise use the path as-is
        if (path.startsWith("/files/")) return "/files/*";
        return path;
    }

    /** Very lightweight User-Agent parsing - just enough to show a friendly OS/browser guess. */
    private String[] parseUserAgent(String ua) {
        String os = "Unknown";
        String browser = "Unknown";
        if (ua != null) {
            String lower = ua.toLowerCase(Locale.US);
            if (lower.contains("android")) os = "Android";
            else if (lower.contains("windows")) os = "Windows";
            else if (lower.contains("iphone") || lower.contains("ipad") || lower.contains("ios")) os = "iOS";
            else if (lower.contains("mac os")) os = "macOS";
            else if (lower.contains("linux")) os = "Linux";
            else if (lower.contains("phoneserver")) os = "PhoneServer App";

            if (lower.contains("edg")) browser = "Edge";
            else if (lower.contains("chrome")) browser = "Chrome";
            else if (lower.contains("firefox")) browser = "Firefox";
            else if (lower.contains("safari")) browser = "Safari";
            else if (lower.contains("phoneserver")) browser = "App";
        }
        return new String[]{os, browser};
    }

    public long getBytesUp() {
        return bytesUp.get();
    }

    public long getBytesDown() {
        return bytesDown.get();
    }

    public long getRequestCount() {
        return requestCount.get();
    }

    public int getActiveClientCount() {
        long now = System.currentTimeMillis();
        int count = 0;
        for (ClientInfo c : clients.values()) {
            if (now - c.lastSeenMillis <= CLIENT_ACTIVE_WINDOW_MILLIS) count++;
        }
        return count;
    }

    public List<ClientInfo> getClients() {
        List<ClientInfo> list = new ArrayList<>(clients.values());
        list.sort((a, b) -> Long.compare(b.lastSeenMillis, a.lastSeenMillis));
        return list;
    }

    public List<Map.Entry<String, Integer>> getTopEndpoints(int limit) {
        List<Map.Entry<String, Integer>> entries = new ArrayList<>(pathCounts.entrySet());
        entries.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        if (entries.size() > limit) entries = entries.subList(0, limit);
        return entries;
    }

    public List<ActivityEvent> getRecentActivity() {
        synchronized (recentActivity) {
            return new ArrayList<>(recentActivity);
        }
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024));
        return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }
}
