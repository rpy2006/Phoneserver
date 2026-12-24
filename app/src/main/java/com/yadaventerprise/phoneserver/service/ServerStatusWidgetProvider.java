package com.yadaventerprise.phoneserver.service;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.Toast;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.monitor.WidgetMetricSample;
import com.yadaventerprise.phoneserver.data.modules.website.HostedSite;
import com.yadaventerprise.phoneserver.data.modules.website.WebsiteHostingStore;
import com.yadaventerprise.phoneserver.data.system.ControlSurfaceState;
import com.yadaventerprise.phoneserver.data.system.ControlSurfaceStateStore;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.ui.main.MainActivity;
import com.yadaventerprise.phoneserver.ui.modules.WebsiteHostingActivity;
import java.util.ArrayList;
import java.util.List;

/**
 * Home-screen widget with real server status, RAM/traffic monitoring, addresses,
 * hosted-website links and Start/Stop controls. Uses only RemoteViews-compatible
 * layouts and generated bitmap graphs; refresh is event-driven (no polling loop).
 */
public class ServerStatusWidgetProvider extends AppWidgetProvider {

    public static final String ACTION_WIDGET_START =
            "com.yadaventerprise.phoneserver.action.WIDGET_START";
    public static final String ACTION_WIDGET_STOP =
            "com.yadaventerprise.phoneserver.action.WIDGET_STOP";
    public static final String ACTION_WIDGET_REFRESH =
            "com.yadaventerprise.phoneserver.action.WIDGET_REFRESH";
    public static final String ACTION_WIDGET_COPY =
            "com.yadaventerprise.phoneserver.action.WIDGET_COPY";
    public static final String ACTION_WIDGET_OPEN_DASHBOARD =
            "com.yadaventerprise.phoneserver.action.WIDGET_OPEN_DASHBOARD";

    public static final int SIZE_COMPACT = 0;
    public static final int SIZE_MEDIUM = 1;
    public static final int SIZE_LARGE = 2;

    public static final int MAX_SITE_ROWS = 3;

    private static final int REQUEST_START = 0;
    private static final int REQUEST_STOP = 1;
    private static final int REQUEST_OPEN = 2;
    private static final int REQUEST_REFRESH = 3;
    private static final int REQUEST_COPY = 4;
    private static final int REQUEST_DASHBOARD = 5;
    private static final int REQUEST_SITES = 6;
    private static final int REQUEST_SITE_BASE = 10;
    private static final int REQUEST_STRIDE = 32;
    private static final int[] SITE_ROW_IDS = {
            R.id.widget_site_0, R.id.widget_site_1, R.id.widget_site_2
    };

    /** Updates every installed widget instance; a no-op when none are placed. */
    public static void updateAll(Context context) {
        if (context == null) return;
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            if (manager == null) return;
            int[] ids = manager.getAppWidgetIds(
                    new ComponentName(context.getApplicationContext(), ServerStatusWidgetProvider.class));
            if (ids == null || ids.length == 0) return;
            WidgetMetricSample sample = WidgetMetricsCollector.collect(context);
            WidgetAddressProvider.Info address = WidgetAddressProvider.get(context);
            for (int id : ids) {
                updateOne(context, manager, id, sample, address);
            }
            ControlSurfaceStateStore store = ControlSurfaceStateStore.get(context);
            ControlSurfaceState state = store.get();
            state.widgetUpdateCount++;
            state.lastWidgetUpdateMillis = System.currentTimeMillis();
            store.save(state);
        } catch (RuntimeException ignored) {
            // Widget updates are best-effort; never crash the caller (service/foreground).
        }
    }

    public static RemoteViews buildViews(Context context, AppWidgetManager manager, int appWidgetId) {
        return buildViews(context, manager, appWidgetId, WidgetMetricsCollector.collect(context));
    }

    static RemoteViews buildViews(Context context, AppWidgetManager manager, int appWidgetId,
                                  WidgetMetricSample sample) {
        ServerStatusProvider.Snapshot snapshot = ServerStatusProvider.snapshot(context);
        WidgetAddressProvider.Info address = WidgetAddressProvider.get(context);
        int size = sizeFor(manager, appWidgetId);
        RemoteViews views = new RemoteViews(context.getPackageName(), layoutForSize(size));

        views.setImageViewResource(R.id.widget_status_icon, snapshot.iconRes);
        views.setTextViewText(R.id.widget_title, snapshot.title);
        views.setTextViewText(R.id.widget_detail, snapshot.detail);
        views.setTextViewText(R.id.widget_ip_address, addressText(address));
        views.setOnClickPendingIntent(R.id.widget_start_button,
                actionPendingIntent(context, appWidgetId, REQUEST_START, ACTION_WIDGET_START));
        views.setOnClickPendingIntent(R.id.widget_stop_button,
                actionPendingIntent(context, appWidgetId, REQUEST_STOP, ACTION_WIDGET_STOP));
        views.setOnClickPendingIntent(R.id.widget_open_button, openPendingIntent(context));
        views.setOnClickPendingIntent(R.id.widget_root,
                actionPendingIntent(context, appWidgetId, REQUEST_REFRESH, ACTION_WIDGET_REFRESH));
        views.setOnClickPendingIntent(R.id.widget_ip_address,
                actionPendingIntent(context, appWidgetId, REQUEST_COPY, ACTION_WIDGET_COPY));

        if (size == SIZE_COMPACT) {
            views.setTextViewText(R.id.widget_ram_percent, compactRamText(sample));
            return views;
        }

        views.setTextViewText(R.id.widget_https_status, address.httpsLabel);
        views.setTextViewText(R.id.widget_remote_host,
                address.remoteHost.isEmpty() ? "" : "Remote: " + address.remoteHost + " (unverified)");
        views.setViewVisibility(R.id.widget_remote_host,
                address.remoteHost.isEmpty() ? View.GONE : View.VISIBLE);
        views.setTextViewText(R.id.widget_ram_usage, ramText(sample));
        views.setTextViewText(R.id.widget_network_device, deviceNetworkText(sample));
        views.setTextViewText(R.id.widget_network_server, serverNetworkText(sample));
        views.setTextViewText(R.id.widget_clients, clientsText(sample));
        views.setOnClickPendingIntent(R.id.widget_copy_button,
                actionPendingIntent(context, appWidgetId, REQUEST_COPY, ACTION_WIDGET_COPY));

        if (size == SIZE_LARGE) {
            views.setTextViewText(R.id.widget_transfers, transfersText(sample));
            List<WidgetMetricSample> history =
                    WidgetMetricsCollector.history(context, 24);
            views.setImageViewBitmap(R.id.widget_ram_graph,
                    WidgetGraphRenderer.renderRamGraph(history));
            views.setImageViewBitmap(R.id.widget_traffic_graph,
                    WidgetGraphRenderer.renderTrafficGraph(history));
            populateSites(context, views, appWidgetId);
        }
        return views;
    }

    public static int sizeFor(AppWidgetManager manager, int appWidgetId) {
        if (manager == null) return SIZE_COMPACT;
        try {
            return sizeFromOptions(manager.getAppWidgetOptions(appWidgetId));
        } catch (RuntimeException ignored) {
            return SIZE_COMPACT;
        }
    }

    public static int sizeFromOptions(Bundle options) {
        if (options == null) return SIZE_COMPACT;
        int minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
        int minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
        if (minWidth > 0 && minWidth < 200) return SIZE_COMPACT;
        if (minHeight > 0 && minHeight < 150) return SIZE_COMPACT;
        if (minHeight > 0 && minHeight < 220) return SIZE_MEDIUM;
        return SIZE_LARGE;
    }

    public static int layoutForSize(int size) {
        switch (size) {
            case SIZE_MEDIUM: return R.layout.widget_server_status_medium;
            case SIZE_LARGE: return R.layout.widget_server_status_large;
            default: return R.layout.widget_server_status;
        }
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        updateAll(context);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();
        if (ACTION_WIDGET_START.equals(action)
                || ACTION_WIDGET_STOP.equals(action)
                || ACTION_WIDGET_REFRESH.equals(action)
                || ACTION_WIDGET_COPY.equals(action)
                || ACTION_WIDGET_OPEN_DASHBOARD.equals(action)) {
            ControlSurfaceStateStore store = ControlSurfaceStateStore.get(context);
            ControlSurfaceState state = store.get();
            if (ACTION_WIDGET_START.equals(action)
                    || ACTION_WIDGET_STOP.equals(action)
                    || ACTION_WIDGET_COPY.equals(action)
                    || ACTION_WIDGET_OPEN_DASHBOARD.equals(action)) {
                state.widgetClickCount++;
                state.lastWidgetClickMillis = System.currentTimeMillis();
            }
            if (ACTION_WIDGET_START.equals(action) || ACTION_WIDGET_STOP.equals(action)) {
                state.lastWidgetAction = ACTION_WIDGET_START.equals(action) ? "start" : "stop";
                ForegroundStartHelper.StartResult result = ACTION_WIDGET_START.equals(action)
                        ? ForegroundStartHelper.startServer(context, true)
                        : ForegroundStartHelper.stopServer(context);
                state.lastBlockedReason = result.accepted
                        ? "" : SystemLogSanitizer.sanitize(result.error);
            } else if (ACTION_WIDGET_COPY.equals(action)) {
                state.lastWidgetAction = "copy";
                copyAddress(context);
            } else if (ACTION_WIDGET_OPEN_DASHBOARD.equals(action)) {
                state.lastWidgetAction = "open_dashboard";
                WidgetBrowserIntent.open(context, WidgetAddressProvider.get(context).dashboardUrl);
            }
            store.save(state);
            updateAll(context);
            ServerTileService.requestRefresh(context);
            return;
        }
        super.onReceive(context, intent);
    }

    private static void updateOne(Context context, AppWidgetManager manager, int appWidgetId,
                                  WidgetMetricSample sample, WidgetAddressProvider.Info address) {
        manager.updateAppWidget(appWidgetId, buildViews(context, manager, appWidgetId, sample));
    }

    private static void populateSites(Context context, RemoteViews views, int appWidgetId) {
        List<HostedSite> sites = enabledSites(context);
        if (sites.isEmpty()) {
            views.setTextViewText(R.id.widget_sites_header, "Hosted websites: none configured");
            for (int rowId : SITE_ROW_IDS) views.setViewVisibility(rowId, View.GONE);
            views.setViewVisibility(R.id.widget_sites_more, View.GONE);
            return;
        }
        views.setTextViewText(R.id.widget_sites_header, "Hosted websites");
        int shown = Math.min(MAX_SITE_ROWS, sites.size());
        for (int i = 0; i < MAX_SITE_ROWS; i++) {
            if (i >= shown) {
                views.setViewVisibility(SITE_ROW_IDS[i], View.GONE);
                continue;
            }
            HostedSite site = sites.get(i);
            String label = WidgetAddressProvider.siteLabel(context, site);
            String availability = WidgetAddressProvider.siteAvailability(context, site);
            if (!availability.isEmpty()) label = label + " · " + availability;
            views.setTextViewText(SITE_ROW_IDS[i], WidgetAddressProvider.truncate(label, 64));
            views.setViewVisibility(SITE_ROW_IDS[i], View.VISIBLE);

            String url = WidgetAddressProvider.siteUrl(context, site);
            if (!url.isEmpty()) {
                views.setOnClickPendingIntent(SITE_ROW_IDS[i],
                        browserPendingIntent(context, appWidgetId,
                                REQUEST_SITE_BASE + i, url));
            }
        }
        int remaining = sites.size() - shown;
        if (remaining > 0) {
            views.setTextViewText(R.id.widget_sites_more,
                    "+" + remaining + " more · tap for Website Hosting");
            views.setViewVisibility(R.id.widget_sites_more, View.VISIBLE);
            views.setOnClickPendingIntent(R.id.widget_sites_more,
                    activityPendingIntent(context, appWidgetId, REQUEST_SITES,
                            WebsiteHostingActivity.class));
        } else {
            views.setViewVisibility(R.id.widget_sites_more, View.GONE);
        }
    }

    private static List<HostedSite> enabledSites(Context context) {
        try {
            List<HostedSite> out = new ArrayList<>();
            for (HostedSite site : WebsiteHostingStore.get(context).sites()) {
                if (site != null && site.enabled) out.add(site);
            }
            return out;
        } catch (RuntimeException ignored) {
            return new ArrayList<>();
        }
    }

    private static void copyAddress(Context context) {
        WidgetAddressProvider.Info info = WidgetAddressProvider.get(context);
        String address = !info.dashboardUrl.isEmpty() ? info.dashboardUrl : info.localAddress;
        if (address.isEmpty()) {
            showToast(context, "No configured address to copy");
            return;
        }
        try {
            ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("PhoneServer address", address));
            }
        } catch (RuntimeException ignored) {
        }
        showToast(context, "Address copied");
    }

    private static void showToast(Context context, String message) {
        try {
            new Handler(Looper.getMainLooper()).post(() ->
                    Toast.makeText(context.getApplicationContext(), message, Toast.LENGTH_SHORT).show());
        } catch (RuntimeException ignored) {
        }
    }

    private static String addressText(WidgetAddressProvider.Info address) {
        if (!address.localAddress.isEmpty()) {
            return "LAN " + address.localAddress;
        }
        if (!address.remoteHost.isEmpty()) {
            return "Remote " + address.remoteHost + " (unverified)";
        }
        return "Address unavailable";
    }

    private static String compactRamText(WidgetMetricSample sample) {
        if (sample == null || !sample.ramAvailable) return "RAM unavailable";
        return "RAM " + sample.ramPercent + "%";
    }

    private static String ramText(WidgetMetricSample sample) {
        if (sample == null || !sample.ramAvailable) return "RAM unavailable";
        return "RAM " + sample.ramPercent + "% · "
                + WidgetMetricsCollector.formatMemory(sample.ramUsedBytes)
                + " / " + WidgetMetricsCollector.formatMemory(sample.ramTotalBytes);
    }

    private static String deviceNetworkText(WidgetMetricSample sample) {
        boolean supported = sample != null && sample.deviceRateSupported;
        return "Device ↓ " + WidgetMetricsCollector.formatRate(
                        supported ? sample.deviceRxBps : -1, supported)
                + " ↑ " + WidgetMetricsCollector.formatRate(
                        supported ? sample.deviceTxBps : -1, supported);
    }

    private static String serverNetworkText(WidgetMetricSample sample) {
        boolean supported = sample != null && sample.serverRateSupported;
        return "PhoneServer ↓ " + WidgetMetricsCollector.formatRate(
                        supported ? sample.serverDownBps : -1, supported)
                + " ↑ " + WidgetMetricsCollector.formatRate(
                        supported ? sample.serverUpBps : -1, supported);
    }

    private static String clientsText(WidgetMetricSample sample) {
        int clients = sample == null ? 0 : sample.activeClients;
        long uptime = sample == null ? 0 : sample.uptimeMillis;
        return "Clients: " + clients + " · Uptime " + WidgetMetricsCollector.formatUptime(uptime);
    }

    private static String transfersText(WidgetMetricSample sample) {
        int count = sample == null ? 0 : sample.activeTransfers;
        String summary = sample == null ? "" : sample.transferSummary;
        return "Active transfers: " + count + (summary.isEmpty() ? "" : " · " + summary);
    }

    private static PendingIntent actionPendingIntent(Context context, int appWidgetId,
                                                     int slot, String action) {
        Intent intent = new Intent(context, ServerStatusWidgetProvider.class);
        intent.setAction(action);
        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        return PendingIntent.getBroadcast(context.getApplicationContext(),
                requestCode(appWidgetId, slot), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent openPendingIntent(Context context) {
        Intent intent = new Intent(context.getApplicationContext(), MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(context.getApplicationContext(), REQUEST_OPEN, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent activityPendingIntent(Context context, int appWidgetId,
                                                       int slot, Class<?> activityClass) {
        Intent intent = new Intent(context.getApplicationContext(), activityClass);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(context.getApplicationContext(),
                requestCode(appWidgetId, slot), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent browserPendingIntent(Context context, int appWidgetId,
                                                      int slot, String url) {
        Intent intent = WidgetBrowserIntent.build(context, url);
        if (intent == null) return null;
        return PendingIntent.getActivity(context.getApplicationContext(),
                requestCode(appWidgetId, slot), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static int requestCode(int appWidgetId, int slot) {
        return 9400 + Math.abs(appWidgetId) * REQUEST_STRIDE + slot;
    }
}
