package com.yadaventerprise.phoneserver.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.ActivityManager;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.TrafficStats;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.monitor.WidgetMetricSample;
import com.yadaventerprise.phoneserver.data.monitor.WidgetMonitorStore;
import com.yadaventerprise.phoneserver.data.modules.website.HostedSite;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteAccessEntry;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingStore;
import com.yadaventerprise.phoneserver.data.network.ddns.DdnsStore;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.system.ControlSurfaceStateStore;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceStateStore;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfig;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfigStore;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowAppWidgetManager;
import org.robolectric.shadows.ShadowTrafficStats;

/** Real-data home-screen widget monitoring, addresses, graphs and hosted-site links. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class WidgetLiveMonitoringTest {

    private Context context;
    private ShadowAppWidgetManager shadowManager;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        WidgetMonitorStore.reset();
        WebsiteHostingStore.reset();
        HttpsConfigStore.reset();
        DdnsStore.reset();
        ControlSurfaceStateStore.reset();
        ForegroundServiceStateStore.reset();
        ForegroundServiceStateStore.get(context).save(
                new com.yadaventerprise.phoneserver.data.system.ForegroundServiceState());
        ServerStats.get().reset();
        ShadowAppWidgetManager.reset();
        shadowManager = Shadows.shadowOf(AppWidgetManager.getInstance(context));
        ShadowTrafficStats.setTotalRxBytes(0);
        ShadowTrafficStats.setTotalTxBytes(0);
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        info.totalMem = 4_000_000_000L;
        info.availMem = 1_000_000_000L;
        Shadows.shadowOf((ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE))
                .setMemoryInfo(info);
    }

    @Test
    public void ramReadingUsesRealMemoryInfoAndIsThrottled() {
        WidgetMetricSample first = WidgetMetricsCollector.collect(context);
        assertTrue(first.ramAvailable);
        assertEquals(75, first.ramPercent);
        assertEquals(3_000_000_000L, first.ramUsedBytes);
        assertEquals(4_000_000_000L, first.ramTotalBytes);
        assertEquals(1, WidgetMetricsCollector.history(context, 48).size());

        // Repeated renders within the throttle window reuse the last real sample.
        WidgetMetricSample throttled = WidgetMetricsCollector.collect(context);
        assertEquals(first.time, throttled.time);
        assertEquals(1, WidgetMetricsCollector.history(context, 48).size());

        android.os.SystemClock.sleep(WidgetMonitorStore.MIN_SAMPLE_INTERVAL_MS + 1000L);
        WidgetMetricSample second = WidgetMetricsCollector.collect(context);
        assertTrue(second.time > first.time);
        assertEquals(2, WidgetMetricsCollector.history(context, 48).size());
    }

    @Test
    public void deviceTrafficRatesAreComputedFromRealCounters() {
        WidgetMetricsCollector.collect(context); // baseline
        android.os.SystemClock.sleep(10_000L);
        ShadowTrafficStats.setTotalRxBytes(5 * 1024 * 1024);
        ShadowTrafficStats.setTotalTxBytes(2 * 1024 * 1024);
        WidgetMetricSample sample = WidgetMetricsCollector.collect(context);

        assertTrue(sample.deviceRateSupported);
        assertEquals(5 * 1024 * 1024 / 10L, sample.deviceRxBps);
        assertEquals(2 * 1024 * 1024 / 10L, sample.deviceTxBps);
        assertEquals("512.0 KB/s", WidgetMetricsCollector.formatRate(sample.deviceRxBps, true));
        assertEquals("204.8 KB/s", WidgetMetricsCollector.formatRate(sample.deviceTxBps, true));
        assertEquals("3.00 MB/s", WidgetMetricsCollector.formatRate(3 * 1024 * 1024L, true));
        assertEquals("Unavailable", WidgetMetricsCollector.formatRate(0, false));

        // Server is stopped, so PhoneServer-specific rates must not be fabricated.
        assertFalse(sample.serverRateSupported);
        assertEquals(0, sample.activeClients);
        assertEquals(0L, sample.uptimeMillis);
        assertEquals(TrafficStats.getTotalRxBytes(), 5 * 1024 * 1024L);
    }

    @Test
    public void rateMathHandlesRealDeltasAndCounterResets() {
        assertEquals(10_000L, WidgetMetricsCollector.computeRate(1000, 11000, 1000));
        assertEquals(0L, WidgetMetricsCollector.computeRate(5000, 1000, 1000));
        assertEquals(0L, WidgetMetricsCollector.computeRate(0, 100, 0));
    }

    @Test
    public void widgetSizingSelectsCompactMediumAndLargeLayouts() {
        assertEquals(ServerStatusWidgetProvider.SIZE_COMPACT,
                ServerStatusWidgetProvider.sizeFromOptions(options(150, 110)));
        assertEquals(ServerStatusWidgetProvider.SIZE_MEDIUM,
                ServerStatusWidgetProvider.sizeFromOptions(options(300, 180)));
        assertEquals(ServerStatusWidgetProvider.SIZE_LARGE,
                ServerStatusWidgetProvider.sizeFromOptions(options(400, 400)));
        assertEquals(R.layout.widget_server_status,
                ServerStatusWidgetProvider.layoutForSize(ServerStatusWidgetProvider.SIZE_COMPACT));
        assertEquals(R.layout.widget_server_status_medium,
                ServerStatusWidgetProvider.layoutForSize(ServerStatusWidgetProvider.SIZE_MEDIUM));
        assertEquals(R.layout.widget_server_status_large,
                ServerStatusWidgetProvider.layoutForSize(ServerStatusWidgetProvider.SIZE_LARGE));

        int compact = shadowManager.createWidget(
                ServerStatusWidgetProvider.class, R.layout.widget_server_status);
        AppWidgetManager.getInstance(context).updateAppWidgetOptions(compact, options(150, 110));
        int medium = shadowManager.createWidget(
                ServerStatusWidgetProvider.class, R.layout.widget_server_status_medium);
        AppWidgetManager.getInstance(context).updateAppWidgetOptions(medium, options(300, 180));
        int large = shadowManager.createWidget(
                ServerStatusWidgetProvider.class, R.layout.widget_server_status_large);
        AppWidgetManager.getInstance(context).updateAppWidgetOptions(large, options(400, 400));

        ServerStatusWidgetProvider.updateAll(context);
        assertEquals("RAM 75%", text(compact, R.id.widget_ram_percent).getText().toString());
        assertTrue(text(medium, R.id.widget_ram_usage).getText().toString().contains("75%"));
        assertTrue(text(medium, R.id.widget_network_device).getText().toString().contains("Unavailable"));
        assertNotNull(shadowManager.getViewFor(large).findViewById(R.id.widget_traffic_graph));
        assertTrue(text(large, R.id.widget_sites_header).getText().toString()
                .contains("Hosted websites"));
    }

    @Test
    public void hostedSitesAreIndependentlyTappableWithRealUrlsAndAvailability() throws Exception {
        HostedSite blog = HostedSite.create("site-1", 1L, "blog", "My Blog", "public");
        HostedSite shop = HostedSite.create("site-2", 2L, "shop", "My Shop", "public");
        HostedSite hidden = HostedSite.create("site-3", 3L, "draft", "Draft", "public");
        hidden.enabled = false;
        WebsiteHostingStore store = WebsiteHostingStore.get(context);
        store.saveSite(blog, true);
        store.saveSite(shop, true);
        store.saveSite(hidden, true);
        WebsiteAccessEntry access = WebsiteAccessEntry.create(
                System.currentTimeMillis(), blog, "/sites/blog/", 200, "OK");
        store.append(access, 100);

        assertEquals("https://demo.example.org/sites/blog/",
                WidgetAddressProvider.siteUrl("https://demo.example.org", blog));
        assertEquals("", WidgetAddressProvider.siteUrl("", blog));
        assertEquals("HTTP 200", WidgetAddressProvider.siteAvailability(context, blog));
        assertEquals("", WidgetAddressProvider.siteAvailability(context, shop));
        assertFalse(WidgetAddressProvider.siteLabel(context, blog).isEmpty());

        int large = shadowManager.createWidget(
                ServerStatusWidgetProvider.class, R.layout.widget_server_status_large);
        AppWidgetManager.getInstance(context).updateAppWidgetOptions(large, options(400, 400));
        ServerStatusWidgetProvider.updateAll(context);

        View view = shadowManager.getViewFor(large);
        TextView row0 = view.findViewById(R.id.widget_site_0);
        TextView row1 = view.findViewById(R.id.widget_site_1);
        assertNotNull(row0);
        assertNotNull(row1);
        assertTrue(row0.getText().toString().contains("/sites/blog/"));
        assertTrue(row0.getText().toString().contains("HTTP 200"));
        assertTrue(row1.getText().toString().contains("/sites/shop/"));
        assertFalse(row1.getText().toString().contains("HTTP"));
    }

    @Test
    public void configuredRemoteHostAndHttpsStatusAreShownWithoutInventingAddresses() {
        HttpsConfig https = new HttpsConfig();
        https.enabled = true;
        https.publicUrl = "https://phoneserver.example.org";
        HttpsConfigStore.get(context).save(https);

        WidgetAddressProvider.Info info = WidgetAddressProvider.get(context);
        assertTrue(info.httpsLabel.startsWith("HTTPS"));
        assertEquals("phoneserver.example.org", info.remoteHost);
        if (!info.localAddress.isEmpty()) {
            assertTrue(info.localAddress.endsWith(":" + ServerService.PORT));
        }
    }

    @Test
    public void browserIntentsAreSafeAndExplicit() {
        assertTrue(WidgetBrowserIntent.isValidHttpUrl("https://demo.example.org/sites/blog/"));
        assertTrue(WidgetBrowserIntent.isValidHttpUrl("http://192.168.1.10:8080/"));
        assertFalse(WidgetBrowserIntent.isValidHttpUrl("javascript:alert(1)"));
        assertFalse(WidgetBrowserIntent.isValidHttpUrl("file:///etc/passwd"));
        assertFalse(WidgetBrowserIntent.isValidHttpUrl("http://user:pass@example.org/"));
        assertFalse(WidgetBrowserIntent.isValidHttpUrl(""));

        Intent intent = WidgetBrowserIntent.build(context, "https://demo.example.org/sites/blog/");
        assertNotNull(intent);
        assertEquals(Intent.ACTION_VIEW, intent.getAction());
        assertTrue(intent.hasCategory(Intent.CATEGORY_BROWSABLE));
        assertEquals("https://demo.example.org/sites/blog/", intent.getData().toString());
        assertTrue((intent.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
        assertEquals(null, WidgetBrowserIntent.build(context, "javascript:alert(1)"));
    }

    @Test
    public void graphsRenderBitmapsFromRealSamplesAndPlaceholders() {
        Bitmap emptyRam = WidgetGraphRenderer.renderRamGraph(
                java.util.Collections.emptyList());
        Bitmap emptyTraffic = WidgetGraphRenderer.renderTrafficGraph(
                java.util.Collections.emptyList());
        assertNotNull(emptyRam);
        assertNotNull(emptyTraffic);
        assertEquals(WidgetGraphRenderer.WIDTH, emptyRam.getWidth());
        assertEquals(WidgetGraphRenderer.HEIGHT, emptyTraffic.getHeight());

        WidgetMetricsCollector.collect(context);
        android.os.SystemClock.sleep(6000L);
        ShadowTrafficStats.setTotalRxBytes(1024 * 1024);
        ShadowTrafficStats.setTotalTxBytes(512 * 1024);
        WidgetMetricsCollector.collect(context);
        assertEquals(2, WidgetMetricsCollector.history(context, 48).size());
        assertNotNull(WidgetGraphRenderer.renderRamGraph(
                WidgetMetricsCollector.history(context, 24)));
        assertNotNull(WidgetGraphRenderer.renderTrafficGraph(
                WidgetMetricsCollector.history(context, 24)));
    }

    @Test
    public void copyAndDashboardActionsRecordDiagnosticsWithoutFabricatingUrls() {
        int id = shadowManager.createWidget(
                ServerStatusWidgetProvider.class, R.layout.widget_server_status);
        Intent copy = new Intent(context, ServerStatusWidgetProvider.class);
        copy.setAction(ServerStatusWidgetProvider.ACTION_WIDGET_COPY);
        copy.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        new ServerStatusWidgetProvider().onReceive(context, copy);
        assertEquals(1, ControlSurfaceStateStore.get(context).get().widgetClickCount);
        assertEquals("copy", ControlSurfaceStateStore.get(context).get().lastWidgetAction);

        Intent open = new Intent(context, ServerStatusWidgetProvider.class);
        open.setAction(ServerStatusWidgetProvider.ACTION_WIDGET_OPEN_DASHBOARD);
        open.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        new ServerStatusWidgetProvider().onReceive(context, open);
        assertEquals(2, ControlSurfaceStateStore.get(context).get().widgetClickCount);
        assertEquals("open_dashboard", ControlSurfaceStateStore.get(context).get().lastWidgetAction);
    }

    private static Bundle options(int width, int height) {
        Bundle bundle = new Bundle();
        bundle.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width);
        bundle.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height);
        return bundle;
    }

    private TextView text(int widgetId, int viewId) {
        return shadowManager.getViewFor(widgetId).findViewById(viewId);
    }
}
