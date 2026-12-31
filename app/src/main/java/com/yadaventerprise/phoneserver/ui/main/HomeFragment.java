package com.yadaventerprise.phoneserver.ui.main;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.monitor.DashboardAnalytics;
import com.yadaventerprise.phoneserver.data.monitor.ResourceHistoryStore;
import com.yadaventerprise.phoneserver.data.monitor.ResourceMonitor;
import com.yadaventerprise.phoneserver.data.monitor.ResourceSample;
import com.yadaventerprise.phoneserver.data.permissions.PermissionInventory;
import com.yadaventerprise.phoneserver.data.servers.ServerProfileStore;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.model.ServerProfile;
import com.yadaventerprise.phoneserver.network.remote.RemoteApiClient;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfig;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfigStore;
import com.yadaventerprise.phoneserver.service.ServerService;
import com.yadaventerprise.phoneserver.service.WidgetBrowserIntent;
import com.yadaventerprise.phoneserver.ui.dashboard.TrafficChartView;
import com.yadaventerprise.phoneserver.ui.files.FilesActivity;
import com.yadaventerprise.phoneserver.ui.files.RemoteBrowseActivity;
import com.yadaventerprise.phoneserver.ui.network.ConnectionMonitorActivity;
import com.yadaventerprise.phoneserver.ui.permissions.PermissionUi;
import com.yadaventerprise.phoneserver.ui.servers.AddServerActivity;
import com.yadaventerprise.phoneserver.ui.servers.ServersListActivity;
import com.yadaventerprise.phoneserver.ui.system.SystemManagementActivity;
import com.yadaventerprise.phoneserver.util.NetworkUtils;
import com.yadaventerprise.phoneserver.util.StartupTrace;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Home screen: prominent Local Server card, four-gauge digital metric cluster,
 * real traffic/API/client/activity sections and quick actions. All values are
 * read from the existing PhoneServer monitoring sources; no fragment recreation
 * or duplicate monitoring service is used.
 */
public class HomeFragment extends Fragment {

    private static final long POLL_INTERVAL_MS = 2000L;
    private static final long ANALYTICS_INTERVAL_MS = 4000L;
    private static final long SAMPLE_INTERVAL_MS = 30000L;
    private static final long TRAFFIC_WINDOW_MS = 60L * 60L * 1000L;

    private TextView statSerersCount, statServersStatus, statFilesCount;
    private TextView localAddressText, localStatusText, localUptimeText;
    private String localOpenUrl = "";
    private View localStatusDot, homeServerGlow;
    private Button localToggleButton, localManageButton;
    private android.widget.LinearLayout remoteServersContainer;
    private GlobalSearchUi globalSearchUi;

    private CircularGaugeView gaugeCpu, gaugeRam, gaugeStorage, gaugeBattery;
    private TextView homeCpuPercent, homeRamPercent, homeStoragePercent, homeBatteryPercent;
    private TextView homeTrafficDownSpeed, homeTrafficUpSpeed, homeTrafficTotal, homeTrafficEmpty;
    private TrafficChartView homeTrafficChart;
    private TextView homeApiTotal, homeApiSuccess, homeApiErrors;
    private TextView homeClientsCount;
    private android.widget.LinearLayout homeActivityContainer;
    private TextView homeActivityEmpty;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ExecutorService analyticsExecutor;
    private int viewGeneration = 0;
    private boolean analyticsBusy = false;
    private long lastAnalyticsAt = 0L;
    private long lastSampleAt = 0L;
    private long lastFileCountAt = 0L;
    private ResourceSample previousSample;

    private final Runnable refreshRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isAdded() || getView() == null) return;
            refreshLocalServerCard();
            long now = System.currentTimeMillis();
            if (now - lastAnalyticsAt >= ANALYTICS_INTERVAL_MS) {
                refreshMetrics(now - lastSampleAt >= SAMPLE_INTERVAL_MS);
            }
            handler.postDelayed(this, POLL_INTERVAL_MS);
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_home, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        StartupTrace.write(getContext(), "HomeFragment.onViewCreated:start");
        viewGeneration++;
        analyticsExecutor = Executors.newSingleThreadExecutor();
        previousSample = null;
        lastAnalyticsAt = 0L;
        lastSampleAt = 0L;
        lastFileCountAt = 0L;

        statSerersCount = view.findViewById(R.id.stat_servers_count);
        statServersStatus = view.findViewById(R.id.stat_servers_status);
        statFilesCount = view.findViewById(R.id.stat_files_count);

        localAddressText = view.findViewById(R.id.local_address_text);
        localStatusDot = view.findViewById(R.id.local_status_dot);
        localStatusText = view.findViewById(R.id.local_status_text);
        localUptimeText = view.findViewById(R.id.local_uptime_text);
        homeServerGlow = view.findViewById(R.id.home_server_glow);
        localToggleButton = view.findViewById(R.id.local_toggle_button);
        localManageButton = view.findViewById(R.id.local_manage_button);
        remoteServersContainer = view.findViewById(R.id.remote_servers_container);

        gaugeCpu = view.findViewById(R.id.gauge_cpu);
        gaugeRam = view.findViewById(R.id.gauge_ram);
        gaugeStorage = view.findViewById(R.id.gauge_storage);
        gaugeBattery = view.findViewById(R.id.gauge_battery);
        homeCpuPercent = view.findViewById(R.id.home_cpu_percent);
        homeRamPercent = view.findViewById(R.id.home_ram_percent);
        homeStoragePercent = view.findViewById(R.id.home_storage_percent);
        homeBatteryPercent = view.findViewById(R.id.home_battery_percent);
        configureGauges();

        homeTrafficDownSpeed = view.findViewById(R.id.home_traffic_down_speed);
        homeTrafficUpSpeed = view.findViewById(R.id.home_traffic_up_speed);
        homeTrafficTotal = view.findViewById(R.id.home_traffic_total);
        homeTrafficEmpty = view.findViewById(R.id.home_traffic_empty);
        homeTrafficChart = view.findViewById(R.id.home_traffic_chart);
        homeApiTotal = view.findViewById(R.id.home_api_total);
        homeApiSuccess = view.findViewById(R.id.home_api_success);
        homeApiErrors = view.findViewById(R.id.home_api_errors);
        homeClientsCount = view.findViewById(R.id.home_clients_count);
        homeActivityContainer = view.findViewById(R.id.home_activity_container);
        homeActivityEmpty = view.findViewById(R.id.home_activity_empty);

        localToggleButton.setOnClickListener(v -> onToggleClicked());
        localAddressText.setOnClickListener(v -> openLocalServerAddress());
        localManageButton.setOnClickListener(v ->
                startActivity(new Intent(getContext(), SystemManagementActivity.class)));

        view.findViewById(R.id.menu_button).setOnClickListener(v -> toggleDrawer());
        globalSearchUi = new GlobalSearchUi(view, requireActivity());

        view.findViewById(R.id.see_all_button).setOnClickListener(v ->
                startActivity(new Intent(getContext(), ServersListActivity.class)));
        view.findViewById(R.id.home_clients_view_all).setOnClickListener(v ->
                startActivity(new Intent(getContext(), ConnectionMonitorActivity.class)));
        view.findViewById(R.id.home_activity_view_all).setOnClickListener(v ->
                startActivity(new Intent(getContext(), SystemManagementActivity.class)));

        view.findViewById(R.id.quick_browse_files).setOnClickListener(v ->
                startActivity(new Intent(getContext(), FilesActivity.class)));
        view.findViewById(R.id.quick_toggle_server).setOnClickListener(v -> onToggleClicked());
        view.findViewById(R.id.quick_qr).setOnClickListener(v -> goToQrTab());
        view.findViewById(R.id.quick_settings).setOnClickListener(v -> goToSettingsTab());

        view.findViewById(R.id.fab_add).setOnClickListener(v -> showAddServerDialog());
        StartupTrace.write(getContext(), "HomeFragment.onViewCreated:done");
    }

    private void configureGauges() {
        Context context = getContext();
        if (context == null) return;
        int track = context.getColor(R.color.gauge_track);
        gaugeCpu.configure(context.getColor(R.color.gauge_green), context.getColor(R.color.gauge_green_glow), track);
        gaugeRam.configure(context.getColor(R.color.gauge_blue), context.getColor(R.color.gauge_blue_glow), track);
        gaugeStorage.configure(context.getColor(R.color.gauge_orange), context.getColor(R.color.gauge_orange_glow), track);
        gaugeBattery.configure(context.getColor(R.color.gauge_green), context.getColor(R.color.gauge_green_glow), track);
        gaugeCpu.setProgress(-1f, false);
        gaugeRam.setProgress(-1f, false);
        gaugeStorage.setProgress(-1f, false);
        gaugeBattery.setProgress(-1f, false);
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshRunnable.run();
        refreshOverviewStats();
        refreshRemoteServers();
    }

    @Override
    public void onPause() {
        super.onPause();
        handler.removeCallbacks(refreshRunnable);
        if (globalSearchUi != null) globalSearchUi.onPause();
    }

    /** True when the active Home search consumed the Back press. */
    public boolean handleBackPressed() {
        return globalSearchUi != null && globalSearchUi.handleBackPressed();
    }

    /** Closes the search panel when another Home action (such as the drawer) takes over. */
    public void hideSearch() {
        if (globalSearchUi != null) globalSearchUi.close();
    }

    @Override
    public void onDestroyView() {
        viewGeneration++;
        handler.removeCallbacksAndMessages(null);
        if (analyticsExecutor != null) {
            analyticsExecutor.shutdownNow();
            analyticsExecutor = null;
        }
        analyticsBusy = false;
        previousSample = null;
        statSerersCount = null;
        statServersStatus = null;
        statFilesCount = null;
        localAddressText = null;
        localOpenUrl = "";
        localStatusText = null;
        localUptimeText = null;
        localStatusDot = null;
        homeServerGlow = null;
        localToggleButton = null;
        localManageButton = null;
        remoteServersContainer = null;
        gaugeCpu = null;
        gaugeRam = null;
        gaugeStorage = null;
        gaugeBattery = null;
        homeCpuPercent = null;
        homeRamPercent = null;
        homeStoragePercent = null;
        homeBatteryPercent = null;
        homeTrafficDownSpeed = null;
        homeTrafficUpSpeed = null;
        homeTrafficTotal = null;
        homeTrafficEmpty = null;
        homeTrafficChart = null;
        homeApiTotal = null;
        homeApiSuccess = null;
        homeApiErrors = null;
        homeClientsCount = null;
        homeActivityContainer = null;
        homeActivityEmpty = null;
        globalSearchUi = null;
        super.onDestroyView();
    }

    private void toggleDrawer() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).toggleDrawer();
        }
    }

    private void goToSettingsTab() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).goToPage(MainPagerAdapter.PAGE_SETTINGS);
        }
    }

    private void goToQrTab() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).goToPage(MainPagerAdapter.PAGE_QR);
        }
    }

    private void onToggleClicked() {
        Context context = getContext();
        if (context == null) return;
        if (ServerService.isServerRunning()) {
            com.yadaventerprise.phoneserver.service.ForegroundStartHelper.stopServer(context);
        } else {
            com.yadaventerprise.phoneserver.service.ForegroundStartHelper.StartResult result =
                    com.yadaventerprise.phoneserver.service.ForegroundStartHelper.startServer(context, true);
            if (!result.accepted) {
                Toast.makeText(context, result.error, Toast.LENGTH_LONG).show();
            } else if (getActivity() != null) {
                PermissionUi.showFeatureWarning(getActivity(), PermissionInventory.ID_NOTIFICATIONS, null);
            }
        }
        handler.postDelayed(this::refreshLocalServerCard, 300);
        handler.postDelayed(this::refreshOverviewStats, 300);
        handler.postDelayed(() -> refreshMetrics(true), 500);
    }

    /**
     * Builds the real LAN browser URL from live server state, IP detection and
     * HTTPS configuration. Returns an empty string when no reachable address
     * exists or the server is not running.
     */
    static String localServerUrl(boolean serverRunning, String ip, boolean httpsActive, int httpsPort) {
        if (!serverRunning || !NetworkUtils.isReachableLanAddress(ip)) return "";
        String scheme = httpsActive ? "https" : "http";
        int port = httpsActive ? HttpsConfig.clampPort(httpsPort) : ServerService.PORT;
        String url = scheme + "://" + ip.trim() + ":" + port;
        return WidgetBrowserIntent.isValidHttpUrl(url) ? url : "";
    }

    /** Opens the live LAN URL in the device's browser, or explains why it cannot be opened. */
    private void openLocalServerAddress() {
        Context context = getContext();
        if (context == null) return;
        if (!ServerService.isServerRunning()) {
            Toast.makeText(context, "Server is stopped. Start it before opening in a browser.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (localOpenUrl.isEmpty() || !WidgetBrowserIntent.isValidHttpUrl(localOpenUrl)) {
            Toast.makeText(context, "No reachable LAN address available. Connect to Wi-Fi or check network settings.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (!WidgetBrowserIntent.open(context, localOpenUrl)) {
            Toast.makeText(context, "Could not open a browser for " + localOpenUrl,
                    Toast.LENGTH_LONG).show();
        }
    }

    private void refreshLocalServerCard() {
        Context context = getContext();
        if (context == null || localAddressText == null) return;
        boolean running = ServerService.isServerRunning();
        localOpenUrl = "";
        localAddressText.setClickable(false);
        localAddressText.setFocusable(false);
        localAddressText.setContentDescription("Server address");
        localAddressText.setAlpha(0.75f);
        if (running) {
            HttpsConfig https = HttpsConfigStore.get(context).get();
            boolean httpsActive = https.enabled && ServerService.isHttpsRunning();
            String candidate = localServerUrl(true, NetworkUtils.getLocalIpAddress(),
                    httpsActive, https.port);
            if (!candidate.isEmpty()) {
                localOpenUrl = candidate;
                localAddressText.setText(candidate.substring(candidate.indexOf("://") + 3));
                localAddressText.setClickable(true);
                localAddressText.setFocusable(true);
                localAddressText.setContentDescription("Open " + candidate + " in browser");
                localAddressText.setAlpha(1f);
            } else {
                localAddressText.setText("No reachable LAN address");
            }
            localStatusDot.setBackgroundTintList(context.getColorStateList(R.color.online_green));
            localStatusText.setText(httpsActive ? "Online · HTTPS" : "Online");
            localStatusText.setTextColor(context.getColor(R.color.home_accent));
            localUptimeText.setText(formatUptime(ServerService.getUptimeMillis()));
            localToggleButton.setText("Stop");
            if (homeServerGlow != null) homeServerGlow.setAlpha(1f);
        } else {
            localAddressText.setText("Not running");
            localStatusDot.setBackgroundTintList(context.getColorStateList(R.color.offline_red));
            localStatusText.setText("Offline");
            localStatusText.setTextColor(context.getColor(R.color.home_text_secondary));
            localUptimeText.setText("");
            localToggleButton.setText("Start");
            if (homeServerGlow != null) homeServerGlow.setAlpha(0.25f);
        }

        View root = getView();
        if (root != null) {
            TextView quickLabel = root.findViewById(R.id.quick_toggle_label);
            if (quickLabel != null) quickLabel.setText(running ? "Stop Server" : "Start Server");
        }
    }

    private String formatUptime(long millis) {
        if (millis <= 0) return "";
        long totalSeconds = millis / 1000;
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        return String.format(Locale.US, "Uptime: %02d:%02d:%02d", hours, minutes, seconds);
    }

    /**
     * Reads real resource samples and activity off the UI thread. Samples are
     * persisted at most once every 30s while Home is visible; no background
     * service or duplicate monitoring backend is started.
     */
    private void refreshMetrics(boolean forceSample) {
        Context uiContext = getContext();
        if (uiContext == null || analyticsExecutor == null || analyticsBusy) return;
        final Context app = uiContext.getApplicationContext();
        final long now = System.currentTimeMillis();
        final boolean recordSample = forceSample || now - lastSampleAt >= SAMPLE_INTERVAL_MS;
        final int generation = viewGeneration;

        analyticsBusy = true;
        lastAnalyticsAt = now;
        if (recordSample) lastSampleAt = now;
        analyticsExecutor.execute(() -> {
            try {
                DashboardAnalytics.Snapshot snapshot = recordSample
                        ? DashboardAnalytics.collect(app, TRAFFIC_WINDOW_MS)
                        : buildLiveSnapshot(app);
                handler.post(() -> {
                    if (generation != viewGeneration || !isAdded() || getView() == null) return;
                    analyticsBusy = false;
                    renderMetrics(snapshot);
                });
            } catch (Throwable ignored) {
                handler.post(() -> {
                    if (generation == viewGeneration) analyticsBusy = false;
                });
            }
        });
    }

    private static DashboardAnalytics.Snapshot buildLiveSnapshot(Context app) {
        DashboardAnalytics.Snapshot snapshot = new DashboardAnalytics.Snapshot();
        DashboardAnalytics.refreshLive(app, TRAFFIC_WINDOW_MS, snapshot);
        try {
            ResourceHistoryStore store = ResourceHistoryStore.get(app);
            snapshot.window = store.listSince(System.currentTimeMillis() - TRAFFIC_WINDOW_MS,
                    ResourceHistoryStore.MAX_ENTRIES);
            if (!snapshot.window.isEmpty()) snapshot.latest = snapshot.window.get(snapshot.window.size() - 1);
        } catch (Exception e) {
            snapshot.error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
        return snapshot;
    }

    private void renderMetrics(DashboardAnalytics.Snapshot snapshot) {
        Context context = getContext();
        if (context == null || snapshot == null || homeCpuPercent == null) return;
        ResourceSample sample = snapshot.latest;

        updateGauge(gaugeCpu, homeCpuPercent, sample == null ? -1 : sample.cpuPercent,
                sample != null);
        updateGauge(gaugeRam, homeRamPercent,
                sample == null || sample.ramTotalBytes <= 0 ? -1 : sample.ramPercent,
                sample != null && sample.ramTotalBytes > 0);
        updateGauge(gaugeStorage, homeStoragePercent,
                sample == null || sample.storageTotalBytes <= 0 ? -1 : sample.storagePercent,
                sample != null && sample.storageTotalBytes > 0);
        updateGauge(gaugeBattery, homeBatteryPercent,
                sample == null || sample.batteryPercent < 0 ? -1 : sample.batteryPercent,
                sample != null && sample.batteryPercent >= 0);

        ServerStats stats = ServerStats.get();
        long serverDown = Math.max(0, stats.getBytesDown());
        long serverUp = Math.max(0, stats.getBytesUp());
        long deviceDownBps = sample != null && sample.rxBytes >= 0 && sample.rxBps >= 0 ? sample.rxBps : -1;
        long deviceUpBps = sample != null && sample.txBytes >= 0 && sample.txBps >= 0 ? sample.txBps : -1;

        long downBps = -1;
        long upBps = -1;
        String speedScope = "unavailable";
        if (sample != null && previousSample != null && sample.serverRunning && previousSample.serverRunning
                && sample.time > previousSample.time
                && sample.serverBytesDown >= previousSample.serverBytesDown
                && sample.serverBytesUp >= previousSample.serverBytesUp) {
            long dt = sample.time - previousSample.time;
            downBps = ((sample.serverBytesDown - previousSample.serverBytesDown) * 1000L) / dt;
            upBps = ((sample.serverBytesUp - previousSample.serverBytesUp) * 1000L) / dt;
            speedScope = "PhoneServer";
        } else if (deviceDownBps >= 0 && deviceUpBps >= 0) {
            downBps = deviceDownBps;
            upBps = deviceUpBps;
            speedScope = "Device-wide";
        }

        homeTrafficDownSpeed.setText("↓ " + (downBps >= 0 ? ResourceMonitor.formatRate(downBps) : "--/s"));
        homeTrafficUpSpeed.setText("↑ " + (upBps >= 0 ? ResourceMonitor.formatRate(upBps) : "--/s"));
        homeTrafficTotal.setText(speedScope + " speed · PhoneServer total: "
                + ServerStats.formatBytes(serverDown + serverUp)
                + " · Device total: "
                + (deviceDownBps >= 0 && sample != null
                        ? ResourceMonitor.formatBytes(sample.rxBytes + sample.txBytes) : "unavailable"));

        List<Float> uploadMb = new ArrayList<>();
        List<Float> downloadMb = new ArrayList<>();
        for (ResourceSample s : snapshot.window) {
            if (s.serverBytesUpDelta < 0 || s.serverBytesDownDelta < 0) continue;
            uploadMb.add(s.serverBytesUpDelta / (1024f * 1024f));
            downloadMb.add(s.serverBytesDownDelta / (1024f * 1024f));
        }
        boolean hasHistory = uploadMb.size() >= 2;
        homeTrafficChart.setVisibility(hasHistory ? View.VISIBLE : View.GONE);
        homeTrafficEmpty.setVisibility(hasHistory ? View.GONE : View.VISIBLE);
        if (hasHistory) homeTrafficChart.setData(uploadMb, downloadMb);

        homeApiTotal.setText(String.valueOf(Math.max(0, stats.getRequestCount())));
        homeApiSuccess.setText(String.valueOf(Math.max(0, stats.getSuccessCount())));
        homeApiErrors.setText(String.valueOf(Math.max(0, stats.getErrorCount())));

        int activeClients = snapshot.activeConnections.size();
        homeClientsCount.setText(activeClients + " active"
                + (stats.getActiveClientCount() > activeClients
                        ? " · " + stats.getActiveClientCount() + " recent IPs" : ""));

        renderRecentActivity(snapshot.activity);
        previousSample = sample;
    }

    private static void updateGauge(CircularGaugeView gauge, TextView label, float percent, boolean available) {
        if (gauge == null || label == null) return;
        if (!available || percent < 0) {
            label.setText("--");
            gauge.setProgress(-1f, false);
        } else {
            float clamped = Math.max(0f, Math.min(100f, percent));
            label.setText(Math.round(clamped) + "%");
            gauge.setProgress(clamped, true);
        }
    }

    private void renderRecentActivity(List<DashboardAnalytics.ActivityRow> events) {
        if (homeActivityContainer == null || homeActivityEmpty == null) return;
        homeActivityContainer.removeAllViews();
        int shown = Math.min(events.size(), 4);
        homeActivityEmpty.setVisibility(shown == 0 ? View.VISIBLE : View.GONE);
        SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.US);
        for (int i = 0; i < shown; i++) {
            DashboardAnalytics.ActivityRow event = events.get(i);
            View row = LayoutInflater.from(getContext()).inflate(
                    R.layout.item_activity_log, homeActivityContainer, false);
            ((TextView) row.findViewById(R.id.activity_title)).setText(event.title);
            ((TextView) row.findViewById(R.id.activity_detail)).setText(
                    event.detail.isEmpty() ? event.type : event.detail);
            ((TextView) row.findViewById(R.id.activity_time)).setText(
                    timeFormat.format(new Date(event.time)));
            ((ImageView) row.findViewById(R.id.activity_icon)).setImageResource(iconForActivity(event.type));
            homeActivityContainer.addView(row);
        }
    }

    private static int iconForActivity(String type) {
        if (type == null) return R.drawable.ic_folder;
        if ("upload".equals(type)) return R.drawable.ic_upload;
        if ("client".equals(type) || "disconnect".equals(type)) return R.drawable.ic_globe;
        if ("start".equals(type) || type.startsWith("system:")) return R.drawable.ic_server_stack;
        if ("security".equals(type)) return R.drawable.ic_shield;
        if ("api_error".equals(type)) return R.drawable.ic_wifi;
        return R.drawable.ic_folder;
    }

    private void refreshOverviewStats() {
        Context context = getContext();
        if (context == null || statSerersCount == null) return;
        boolean running = ServerService.isServerRunning();
        List<ServerProfile> profiles = ServerProfileStore.getAll(context);
        int totalServers = 1 + profiles.size();
        statSerersCount.setText(String.valueOf(totalServers));
        statServersStatus.setText(running ? "● Running" : "● Stopped");
        statServersStatus.setTextColor(context.getColor(running ? R.color.home_accent : R.color.home_text_secondary));

        if (System.currentTimeMillis() - lastFileCountAt < 3000L && lastFileCountAt > 0) return;
        lastFileCountAt = System.currentTimeMillis();
        new Thread(() -> {
            try {
                int count = countFilesRecursive(ContentStore.getPublicFilesDir(context), 0);
                handler.post(() -> {
                    if (!isAdded() || getView() == null || statFilesCount == null) return;
                    statFilesCount.setText(String.valueOf(count));
                });
            } catch (Throwable ignored) {
            }
        }).start();
    }

    private int countFilesRecursive(File dir, int depth) {
        if (dir == null || depth > 4) return 0;
        File[] children = dir.listFiles();
        if (children == null) return 0;
        int count = 0;
        for (File f : children) {
            if (f.isDirectory()) {
                count += countFilesRecursive(f, depth + 1);
            } else {
                count++;
            }
        }
        return count;
    }

    private void refreshRemoteServers() {
        Context context = getContext();
        if (context == null || remoteServersContainer == null) return;
        remoteServersContainer.removeAllViews();
        List<ServerProfile> profiles = ServerProfileStore.getAll(context);
        int shown = 0;
        for (ServerProfile profile : profiles) {
            if (shown >= 3) break;
            addRemoteServerCard(profile);
            shown++;
        }
    }

    private void addRemoteServerCard(ServerProfile profile) {
        Context context = getContext();
        if (context == null) return;
        View card = LayoutInflater.from(context).inflate(R.layout.item_home_server, remoteServersContainer, false);

        ImageView icon = card.findViewById(R.id.server_icon);
        TextView name = card.findViewById(R.id.server_name);
        TextView address = card.findViewById(R.id.server_address);
        View statusDot = card.findViewById(R.id.server_status_dot);
        TextView statusText = card.findViewById(R.id.server_status_text);
        TextView menuButton = card.findViewById(R.id.server_menu);
        Button secondaryButton = card.findViewById(R.id.server_secondary_button);
        Button primaryButton = card.findViewById(R.id.server_primary_button);

        icon.setImageResource(R.drawable.ic_globe);
        name.setText(profile.name);
        address.setText(profile.ip + ":" + profile.port);
        statusDot.setBackgroundTintList(context.getColorStateList(R.color.home_text_secondary));
        statusText.setText("Checking...");
        statusText.setTextColor(context.getColor(R.color.home_text_secondary));

        secondaryButton.setText("Edit");
        secondaryButton.setOnClickListener(v -> startActivity(new Intent(context, ServersListActivity.class)));
        primaryButton.setText("Connect");
        primaryButton.setOnClickListener(v -> {
            Intent intent = new Intent(context, RemoteBrowseActivity.class);
            intent.putExtra("profile_id", profile.id);
            intent.putExtra("path", "");
            startActivity(intent);
        });
        menuButton.setOnClickListener(v -> startActivity(new Intent(context, ServersListActivity.class)));

        remoteServersContainer.addView(card);

        new Thread(() -> {
            try {
                boolean online = RemoteApiClient.isOnline(profile);
                handler.post(() -> {
                    Context current = getContext();
                    if (!isAdded() || getView() == null || current == null) return;
                    statusDot.setBackgroundTintList(current.getColorStateList(online ? R.color.online_green : R.color.offline_red));
                    statusText.setText(online ? "Online" : "Offline");
                    statusText.setTextColor(current.getColor(online ? R.color.home_accent : R.color.home_text_secondary));
                });
            } catch (Throwable ignored) {
            }
        }).start();
    }

    private void showAddServerDialog() {
        Context context = getContext();
        if (context == null) return;
        startActivity(new Intent(context, AddServerActivity.class));
    }
}
