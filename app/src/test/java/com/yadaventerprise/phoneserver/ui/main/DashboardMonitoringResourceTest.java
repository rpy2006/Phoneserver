package com.yadaventerprise.phoneserver.ui.main;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.monitor.DashboardAnalytics;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/** Pure-JVM verification of the advanced Dashboard's real-data wiring and layout. */
public class DashboardMonitoringResourceTest {

    @Test
    public void dashboardSectionsFollowRequiredOrderWithMintIconsAndWorkingViewAll() throws Exception {
        String layout = read("res/layout/fragment_dashboard.xml");

        int toolbar = layout.indexOf("android:id=\"@+id/refresh_button\"");
        int quickMetrics = layout.indexOf("android:id=\"@+id/metric_cpu_value\"");
        int cpuGraph = layout.indexOf("android:id=\"@+id/cpu_history_chart\"");
        int traffic = layout.indexOf("android:id=\"@+id/traffic_chart\"");
        int api = layout.indexOf("android:id=\"@+id/api_total_value\"");
        int clients = layout.indexOf("android:id=\"@+id/clients_container\"");
        int health = layout.indexOf("android:id=\"@+id/health_storage_external_value\"");
        int activity = layout.indexOf("android:id=\"@+id/activity_container\"");
        int servers = layout.indexOf("android:id=\"@+id/servers_container\"");

        assertTrue("toolbar must come first", toolbar > 0);
        assertTrue(toolbar < quickMetrics);
        assertTrue("quick metrics must precede CPU graph", quickMetrics < cpuGraph);
        assertTrue("CPU graph must precede traffic", cpuGraph < traffic);
        assertTrue("traffic must precede API analytics", traffic < api);
        assertTrue("API analytics must precede clients", api < clients);
        assertTrue("clients must precede device health", clients < health);
        assertTrue("device health must precede recent activity", health < activity);
        assertTrue("server controls must be preserved", servers > activity);

        for (String id : new String[]{
                "@+id/menu_button", "@+id/refresh_button", "@+id/dashboard_subtitle",
                "@+id/metric_cpu_value", "@+id/metric_ram_value",
                "@+id/metric_storage_value", "@+id/metric_battery_value",
                "@+id/cpu_history_chart", "@+id/traffic_filter_1h",
                "@+id/traffic_filter_6h", "@+id/traffic_filter_24h",
                "@+id/traffic_up_value", "@+id/traffic_down_value",
                "@+id/traffic_device_total_value", "@+id/traffic_breakdown_api",
                "@+id/traffic_breakdown_files", "@+id/traffic_breakdown_other",
                "@+id/api_success_value", "@+id/api_failures_value",
                "@+id/api_4xx_value", "@+id/api_5xx_value",
                "@+id/api_avg_latency_value", "@+id/api_rpm_value",
                "@+id/clients_view_all", "@+id/activity_view_all",
                "@+id/health_battery_value", "@+id/health_temp_value"}) {
            assertTrue("missing dashboard view " + id, layout.contains(id));
        }
        assertTrue("toolbar refresh must keep 48dp touch target",
                layout.contains("@dimen/touch_target_standard"));
        assertTrue("toolbar refresh must keep mint icon",
                layout.contains("@drawable/ic_refresh"));
        assertTrue(layout.contains("app:tint=\"@color/icon_mint\""));
        assertTrue(layout.contains("android:tag=\"ui_icon\""));
        assertFalse("no placeholder buttons", layout.contains("placeholder"));
        assertFalse("no duplicated requests/errors in readiness summary",
                layout.contains("Requests: 0 · Errors: 0"));
        assertFalse("no duplicated network line in readiness summary",
                layout.contains("Network: unavailable\""));
        assertTrue("security events hidden to avoid duplicating activity feed",
                layout.contains("@+id/production_security_value") && layout.contains("android:visibility=\"gone\""));
        assertTrue("View All links expose 48dp touch targets",
                layout.indexOf("android:minHeight=\"@dimen/touch_target_standard\"") < layout.indexOf("@+id/activity_view_all"));
    }

    @Test
    public void dashboardFragmentUsesRealMonitoringStoresAndOffThreadCollection() throws Exception {
        String java = read("java/com/yadaventerprise/phoneserver/ui/dashboard/DashboardFragment.java");
        String analytics = read("java/com/yadaventerprise/phoneserver/data/monitor/DashboardAnalytics.java");
        String monitor = read("java/com/yadaventerprise/phoneserver/data/monitor/ResourceMonitor.java");
        String sample = read("java/com/yadaventerprise/phoneserver/data/monitor/ResourceSample.java");
        String store = read("java/com/yadaventerprise/phoneserver/data/monitor/ResourceHistoryStore.java");

        assertTrue(java.contains("refreshAdvancedAnalytics"));
        assertTrue(java.contains("analyticsExecutor.execute"));
        assertTrue(java.contains("DashboardAnalytics.collect(app, window)"));
        assertTrue(java.contains("HISTORY_SAMPLE_INTERVAL_MS = 30_000L"));
        assertTrue(java.contains("ConnectionMonitorActivity.class"));
        assertTrue(java.contains("SystemManagementActivity.class"));
        assertTrue(java.contains("WINDOW_1H"));
        assertTrue(java.contains("WINDOW_6H"));
        assertTrue(java.contains("WINDOW_24H"));
        assertTrue(java.contains("renderConnectedClients"));
        assertTrue(java.contains("renderRecentActivity"));
        assertTrue("window filter must reload real history for the selected range",
                java.contains("selectedWindowMillis = windowMillis;") && java.contains("refreshAdvancedAnalytics(true);"));
        assertTrue("active and recent clients must be deduplicated by IP",
                java.contains("shownIps.add(record.ip)") && java.contains("shownIps.add(c.ip)"));
        assertTrue("readiness summary reports measured uptime and backup integrity",
                java.contains("status.uptimeMillis") && java.contains("status.backupStatusAvailable"));

        assertTrue(analytics.contains("ResourceMonitor.sample(app)"));
        assertTrue(analytics.contains("store.append(sample, ResourceHistoryStore.MAX_ENTRIES)"));
        assertTrue(analytics.contains("ConnectionMonitor.active()"));
        assertTrue(analytics.contains("AccessLogStore.get(app).read(accessQuery)"));
        assertTrue(analytics.contains("SecurityEventStore.get(app).read(securityQuery)"));
        assertTrue(analytics.contains("SystemEventStore.get(app).read(systemQuery)"));
        assertTrue(analytics.contains("DiagnosticRedactor.sanitize"));
        assertTrue(analytics.contains("ConnectionMonitor.recent(20)"));
        assertFalse("no fabricated history points", analytics.contains("Random"));

        assertTrue(monitor.contains("readSystemCpuPercent()"));
        assertTrue(monitor.contains("Process.getElapsedCpuTime()"));
        assertTrue(read("java/com/yadaventerprise/phoneserver/data/stats/DeviceStats.java")
                .contains("TrafficStats.getTotalRxBytes()"));
        assertTrue(monitor.contains("PowerManager"));
        assertTrue(monitor.contains("BatteryManager.EXTRA_TEMPERATURE"));
        assertTrue(monitor.contains("readServerMetrics(s)"));
        assertTrue(sample.contains("serverBytesUpDelta"));
        assertTrue(sample.contains("serverRequestsPerMinute"));
        assertTrue(store.contains("MAX_RETENTION_MS = 24L * 60L * 60L * 1000L"));
        assertTrue(store.contains("listSince(long sinceMillis, int limit)"));
    }

    @Test
    public void trafficCategorizationAndApiCountersUseMeasuredValuesOnly() {
        assertEquals(1, ServerStats.classifyTraffic("/files/report.pdf"));
        assertEquals(1, ServerStats.classifyTraffic("/api/v1/files"));
        assertEquals(1, ServerStats.classifyTraffic("/dav/doc.txt"));
        assertEquals(2, ServerStats.classifyTraffic("/api/v1/databases"));
        assertEquals(2, ServerStats.classifyTraffic("/status"));
        assertEquals(0, ServerStats.classifyTraffic("/admin/index.html"));

        ServerStats stats = ServerStats.get();
        stats.reset();
        stats.recordRequest("192.168.1.20", "Mozilla/5.0 Android Chrome", "/api/v1/databases", 120, 380);
        stats.recordOutcome(200, false, 25);
        stats.recordRequest("192.168.1.20", "Mozilla/5.0 Android Chrome", "/api/upload", 900, 100);
        stats.recordOutcome(404, false, 10);
        stats.recordRequest("192.168.1.20", "Mozilla/5.0 Android Chrome", "/files/a.bin", 500, 40);
        stats.recordOutcome(500, false, 30);

        assertEquals(3, stats.getRequestCount());
        assertEquals(1, stats.getSuccessCount());
        assertEquals(2, stats.getErrorCount());
        assertEquals(1, stats.getClientErrorCount());
        assertEquals(1, stats.getServerErrorCount());
        assertEquals(1520, stats.getBytesUp());
        assertEquals(520, stats.getBytesDown());
        assertEquals(120, stats.getApiBytesUp());
        assertEquals(380, stats.getApiBytesDown());
        assertEquals(1400, stats.getFileBytesUp());
        assertEquals(140, stats.getFileBytesDown());
        assertEquals(0, stats.getOtherBytesUp() + stats.getOtherBytesDown());
        assertEquals(1520, stats.getApiBytesUp() + stats.getFileBytesUp() + stats.getOtherBytesUp());
        assertEquals(520, stats.getApiBytesDown() + stats.getFileBytesDown() + stats.getOtherBytesDown());
        assertEquals(21, stats.getAverageLatencyMillis());
        assertEquals(30, stats.getMaxLatencyMillis());
        stats.reset();
    }

    @Test
    public void activityRedactionAndDurationFormattingAvoidLeakingSecrets() {
        assertEquals("192.168.*.*", DashboardAnalytics.maskIp("192.168.1.44"));
        assertEquals("unknown", DashboardAnalytics.maskIp(""));
        assertEquals("5s", DashboardAnalytics.formatDuration(5_200));
        assertEquals("2m 3s", DashboardAnalytics.formatDuration(123_000));
        assertEquals("1h 2m", DashboardAnalytics.formatDuration(3_720_000));
    }

    private static String read(String relative) throws IOException {
        return new String(Files.readAllBytes(projectDir().resolve("app/src/main").resolve(relative)),
                StandardCharsets.UTF_8);
    }

    private static java.nio.file.Path projectDir() {
        java.nio.file.Path start = new File("").toPath().toAbsolutePath();
        for (java.nio.file.Path dir = start; dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("app/src/main/AndroidManifest.xml"))) return dir;
        }
        return start;
    }
}
