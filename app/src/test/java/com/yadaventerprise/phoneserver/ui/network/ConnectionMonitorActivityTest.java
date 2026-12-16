package com.yadaventerprise.phoneserver.ui.network;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ConnectionMonitorActivityTest {

    @Test
    public void formatsOnlyMeasuredPhoneServerState() throws Exception {
        JSONObject summary = new JSONObject();
        summary.put("serverRunning", true);
        summary.put("activeHandlerCount", 3);
        summary.put("recentClientIps", 4);
        summary.put("requestCount", 10);
        summary.put("errorCount", 1);
        summary.put("blockedCount", 2);
        summary.put("averageLatencyMillis", 25);
        summary.put("maxLatencyMillis", 80);
        summary.put("bytesUp", 1024);
        summary.put("bytesDown", 2048);
        summary.put("uptimeMillis", 3661000L);
        JSONObject snapshot = new JSONObject();
        snapshot.put("summary", summary);
        snapshot.put("activeCount", 2);

        String text = ConnectionMonitorActivity.formatSummary(snapshot);
        assertTrue(text.contains("Server: running"));
        assertTrue(text.contains("Active handler slots: 3"));
        assertTrue(text.contains("Tracked open connections: 2"));
        assertTrue(text.contains("Recent unique client IPs: 4"));
        assertTrue(text.contains("Requests: 10"));
        assertTrue(text.contains("Average latency: 25 ms"));
        assertTrue(text.contains("Measured traffic: up"));
        assertTrue(text.contains("Uptime: 1h 1m 1s"));
    }

    @Test
    public void formatsConnectionRecordsWithoutInventingTraffic() throws Exception {
        JSONObject record = new JSONObject();
        record.put("id", "c7");
        record.put("ip", "192.168.1.20");
        record.put("method", "GET");
        record.put("path", "/api/files/list");
        record.put("durationMillis", 42);
        record.put("bytesIn", 100);
        record.put("bytesOut", 200);
        record.put("status", 200);
        record.put("state", "closed");
        record.put("blocked", false);

        assertEquals("192.168.1.20 · c7", ConnectionMonitorActivity.connectionTitle(record));
        assertEquals("CLOSED", ConnectionMonitorActivity.connectionStatus(record, false));
        String detail = ConnectionMonitorActivity.connectionDetail(record, false);
        assertTrue(detail.contains("GET /api/files/list"));
        assertTrue(detail.contains("read "));
        assertTrue(detail.contains("wrote "));
        assertTrue(detail.contains("HTTP 200"));
    }

    @Test
    public void formatsBoundedHistoryEntries() throws Exception {
        JSONObject entry = new JSONObject();
        entry.put("generatedAt", 1000L);
        entry.put("activeCount", 2);
        entry.put("requestCount", 10);
        entry.put("errorCount", 1);
        entry.put("bytesUp", 1024);
        entry.put("bytesDown", 2048);
        String text = ConnectionMonitorActivity.formatHistoryDetail(entry);
        assertTrue(text.contains("active 2"));
        assertTrue(text.contains("requests 10"));
        assertTrue(text.contains("errors 1"));
        assertTrue(text.contains("up "));
        assertTrue(text.contains("down "));
    }
}
