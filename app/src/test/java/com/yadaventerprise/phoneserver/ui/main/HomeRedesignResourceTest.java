package com.yadaventerprise.phoneserver.ui.main;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;

/** Pure-JVM verification of the Home Local Server card, gauge cluster and real-data wiring. */
public class HomeRedesignResourceTest {

    @Test
    public void localServerCardAndMetricClusterComeFirstInRequiredOrder() throws Exception {
        String layout = read("res/layout/fragment_home.xml");
        int card = layout.indexOf("android:id=\"@+id/local_server_card\"");
        int cluster = layout.indexOf("android:id=\"@+id/home_metric_cluster\"");
        int traffic = layout.indexOf("android:id=\"@+id/home_traffic_chart\"");
        int api = layout.indexOf("android:id=\"@+id/home_api_total\"");
        int clients = layout.indexOf("android:id=\"@+id/home_clients_count\"");
        int activity = layout.indexOf("android:id=\"@+id/home_activity_container\"");
        int quick = layout.indexOf("android:id=\"@+id/quick_browse_files\"");

        assertTrue("Local Server card must exist", card > 0);
        assertTrue("metric cluster must follow Local Server card", card < cluster);
        assertTrue("traffic must follow metric cluster", cluster < traffic);
        assertTrue("API activity must follow traffic", traffic < api);
        assertTrue("connected clients must follow API activity", api < clients);
        assertTrue("recent activity must follow clients", clients < activity);
        assertTrue("quick actions must follow recent activity", activity < quick);
        assertTrue("illustrated server rack + glow",
                layout.contains("@drawable/home_server_rack") && layout.contains("@drawable/bg_home_server_glow"));
        assertTrue("live status indicator", layout.contains("@+id/local_status_dot")
                && layout.contains("@+id/local_status_text"));
        assertTrue("actual address + manage button", layout.contains("@+id/local_address_text")
                && layout.contains("@+id/local_manage_button"));
        assertFalse("no hardcoded IP addresses", layout.matches("(?s).*\\b\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\b.*"));
        assertFalse("no fake online status in XML", layout.contains("android:text=\"Online\""));
    }

    @Test
    public void fourEqualWidthGaugesUseAccentColoursAndCentredContent() throws Exception {
        String layout = read("res/layout/fragment_home.xml");
        String gauge = read("java/com/yadaventerprise/phoneserver/ui/main/CircularGaugeView.java");
        String colors = read("res/values/colors.xml");

        for (String id : new String[]{"gauge_cpu", "gauge_ram", "gauge_storage", "gauge_battery"}) {
            assertTrue("missing gauge " + id, layout.contains("@+id/" + id));
        }
        for (String percent : new String[]{"home_cpu_percent", "home_ram_percent",
                "home_storage_percent", "home_battery_percent"}) {
            assertTrue("missing percent " + percent, layout.contains("@+id/" + percent));
        }
        assertEquals("all four gauges share one weight", 4,
                count(layout, "android:layout_weight=\"1\"\n                        android:orientation=\"vertical\"\n                        android:gravity=\"center_horizontal\""));
        assertTrue("gauges are centred in a frame with overlay icon/value",
                layout.contains("android:layout_height=\"86dp\""));
        assertTrue("smooth progress animation", gauge.contains("ValueAnimator.ofFloat(start, target)")
                && gauge.contains("ANIMATION_DURATION_MS = 420L"));
        assertTrue("progress clamped to 0..100 and negative means unavailable",
                gauge.contains("Math.max(0f, Math.min(100f, percent))") && gauge.contains("UNAVAILABLE = -1f"));
        assertTrue("rounded arc drawn from -90 degrees", gauge.contains("canvas.drawArc(arcBounds, -90f, sweep, false, arcPaint)"));
        assertTrue("animator cancelled on detach", gauge.contains("onDetachedFromWindow")
                && gauge.contains("animator.cancel()"));

        assertTrue("emerald, blue, orange gauge accents",
                colors.contains("<color name=\"gauge_green\">#2ECC71</color>")
                        && colors.contains("<color name=\"gauge_blue\">#4DA3FF</color>")
                        && colors.contains("<color name=\"gauge_orange\">#F5A623</color>")
                        && colors.contains("<color name=\"gauge_teal\">#2DD4BF</color>"));
        assertTrue("per-metric accent drawables",
                Files.isRegularFile(projectDir().resolve("app/src/main/res/drawable/gauge_cpu.xml"))
                        && Files.isRegularFile(projectDir().resolve("app/src/main/res/drawable/gauge_ram.xml"))
                        && Files.isRegularFile(projectDir().resolve("app/src/main/res/drawable/gauge_storage.xml"))
                        && Files.isRegularFile(projectDir().resolve("app/src/main/res/drawable/gauge_battery.xml")));
    }

    @Test
    public void homeFragmentUsesRealMonitoringSourcesAndLifecycleAwareUpdates() throws Exception {
        String java = read("java/com/yadaventerprise/phoneserver/ui/main/HomeFragment.java");

        assertTrue("real resource sampling", java.contains("DashboardAnalytics.collect(app, TRAFFIC_WINDOW_MS)"));
        assertTrue("off-thread collection", java.contains("Executors.newSingleThreadExecutor()")
                && java.contains("analyticsExecutor.execute"));
        assertTrue("bounded sample persistence", java.contains("SAMPLE_INTERVAL_MS = 30000L"));
        assertTrue("lifecycle start/stop", java.contains("handler.removeCallbacks(refreshRunnable)")
                && java.contains("analyticsExecutor.shutdownNow()"));
        assertTrue("generation guard prevents stale callbacks", java.contains("generation != viewGeneration"));
        assertTrue("no fragment recreation on refresh", !java.contains("getParentFragmentManager().beginTransaction")
                && !java.contains("replace(R.id"));
        assertTrue("actual server state", java.contains("ServerService.isServerRunning()")
                && java.contains("NetworkUtils.getLocalIpAddress()")
                && java.contains("ServerService.PORT"));
        assertTrue("Manage Server opens existing management screen",
                java.contains("localManageButton.setOnClickListener") && java.contains("SystemManagementActivity.class"));
        assertTrue("real traffic/API/client/activity sources",
                java.contains("ServerStats stats = ServerStats.get()")
                        && java.contains("snapshot.activeConnections.size()")
                        && java.contains("renderRecentActivity(snapshot.activity)"));
        assertTrue("unavailable metrics shown honestly",
                java.contains("label.setText(\"--\")") && java.contains("\"unavailable\""));
        assertTrue("preserves existing navigation and quick actions",
                java.contains("GlobalSearchUi") && java.contains("toggleDrawer()")
                        && java.contains("quick_browse_files") && java.contains("goToQrTab()")
                        && java.contains("goToSettingsTab()") && java.contains("ServersListActivity.class"));
    }

    @Test
    public void localAddressIsClickableAndOpensRealLanUrlWithBrowserIntent() throws Exception {
        String layout = read("res/layout/fragment_home.xml");
        String java = read("java/com/yadaventerprise/phoneserver/ui/main/HomeFragment.java");
        String ripple = read("res/drawable/bg_home_address_ripple.xml");

        int address = layout.indexOf("android:id=\"@+id/local_address_text\"");
        assertTrue(address > 0);
        String addressTag = layout.substring(address, layout.indexOf("/>", address));
        assertTrue("address must have a ripple background",
                addressTag.contains("android:background=\"@drawable/bg_home_address_ripple\""));
        assertTrue("address must be clickable and focusable",
                addressTag.contains("android:clickable=\"true\"")
                        && addressTag.contains("android:focusable=\"true\""));
        assertTrue("address keeps monospace green typography",
                addressTag.contains("android:fontFamily=\"monospace\"")
                        && addressTag.contains("android:textColor=\"@color/home_accent\"")
                        && addressTag.contains("android:textSize=\"12sp\""));
        assertTrue("ripple uses emerald tint with a rounded mask",
                ripple.contains("<ripple") && ripple.contains("#332ECC71")
                        && ripple.contains("@android:id/mask"));

        assertTrue("uses existing browser intent helper",
                java.contains("WidgetBrowserIntent.open(context, localOpenUrl)"));
        assertTrue("uses real HTTPS config state and configured port",
                java.contains("HttpsConfigStore.get(context).get()")
                        && java.contains("ServerService.isHttpsRunning()")
                        && java.contains("HttpsConfig.clampPort(httpsPort)"));
        assertTrue("rejects invalid addresses with a user message",
                java.contains("No reachable LAN address available")
                        && java.contains("Server is stopped. Start it before opening in a browser."));
    }

    @Test
    public void newXmlResourcesAreWellFormed() throws Exception {
        for (String relative : new String[]{
                "res/layout/fragment_home.xml",
                "res/drawable/home_server_rack.xml",
                "res/drawable/bg_home_server_glow.xml",
                "res/drawable/bg_home_server_card.xml",
                "res/drawable/bg_home_metric_card.xml",
                "res/drawable/bg_home_status_dot.xml",
                "res/drawable/bg_home_address_ripple.xml",
                "res/drawable/gauge_cpu.xml",
                "res/drawable/gauge_ram.xml",
                "res/drawable/gauge_storage.xml",
                "res/drawable/gauge_battery.xml"}) {
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(
                    Files.newInputStream(projectDir().resolve("app/src/main").resolve(relative)));
        }
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        for (int at = haystack.indexOf(needle); at >= 0; at = haystack.indexOf(needle, at + needle.length())) n++;
        return n;
    }

    private static String read(String relative) throws IOException {
        return new String(Files.readAllBytes(projectDir().resolve("app/src/main").resolve(relative)),
                StandardCharsets.UTF_8);
    }

    private static Path projectDir() {
        Path start = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (Path dir = start; dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("app/src/main/AndroidManifest.xml"))) return dir;
        }
        return start;
    }
}
