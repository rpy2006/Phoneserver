package com.yadaventerprise.phoneserver.ui.dashboard;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.monitor.DashboardAnalytics;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerConfig;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerNode;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerStore;
import com.yadaventerprise.phoneserver.data.monitor.ResourceHistoryStore;
import com.yadaventerprise.phoneserver.data.monitor.ResourceMonitor;
import com.yadaventerprise.phoneserver.data.monitor.ResourceSample;
import com.yadaventerprise.phoneserver.data.reliability.DiagnosticRedactor;
import com.yadaventerprise.phoneserver.data.reliability.ReliabilityStatus;
import com.yadaventerprise.phoneserver.data.servers.ServerProfileStore;
import com.yadaventerprise.phoneserver.data.stats.DeviceStats;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.data.system.DiagnosticsCenter;
import com.yadaventerprise.phoneserver.data.system.ServerRestartState;
import com.yadaventerprise.phoneserver.data.system.ServerRestartStore;
import com.yadaventerprise.phoneserver.data.stats.StatsSnapshot;
import com.yadaventerprise.phoneserver.model.ServerProfile;
import com.yadaventerprise.phoneserver.network.http.LoadBalancerGateway;
import com.yadaventerprise.phoneserver.network.remote.RemoteApiClient;
import com.yadaventerprise.phoneserver.service.ServerRestartManager;
import com.yadaventerprise.phoneserver.service.ServerService;
import com.yadaventerprise.phoneserver.network.http.ConnectionRecord;
import com.yadaventerprise.phoneserver.ui.files.FilesActivity;
import com.yadaventerprise.phoneserver.ui.files.RemoteBrowseActivity;
import com.yadaventerprise.phoneserver.ui.main.MainActivity;
import com.yadaventerprise.phoneserver.ui.network.ConnectionMonitorActivity;
import com.yadaventerprise.phoneserver.ui.network.LoadBalancerActivity;
import com.yadaventerprise.phoneserver.ui.system.SystemManagementActivity;
import com.yadaventerprise.phoneserver.ui.servers.AddServerActivity;
import com.yadaventerprise.phoneserver.ui.servers.ServersListActivity;
import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Live monitoring view: real CPU/RAM/traffic per server, real API call counts
 * per endpoint, real connected-client list (from actual request IPs and
 * User-Agent headers), and a real recent-activity feed. Nothing here is
 * simulated - it all comes from ServerStats (local) or a server's own
 * /api/stats endpoint (remote), polled while this screen is open.
 */
public class DashboardFragment extends Fragment {

    private View rootView;

    private static final int POLL_INTERVAL_MS = 4000;
    private static final int MAX_HISTORY_POINTS = 20;
    private static final long REFRESH_ANIMATION_DURATION_MS = 900L;
    private static final long MIN_REFRESH_SPIN_MS = 400L;
    private static final long HISTORY_SAMPLE_INTERVAL_MS = 30_000L;
    private static final long WINDOW_1H = 60L * 60L * 1000L;
    private static final long WINDOW_6H = 6L * WINDOW_1H;
    private static final long WINDOW_24H = 24L * WINDOW_1H;

    private static class ServerCardHolder {
        View root;
        TextView name, address, statusPill, uptime;
        TextView cpuValue, ramValue, trafficValue, clientsValue, requestsValue, updownValue;
        TextView restartStatusText;
        SparklineView cpuSparkline, ramSparkline, trafficSparkline;
        Button secondaryButton, primaryButton, restartButton;

        boolean isLocal;
        ServerProfile profile;
        volatile boolean restarting;
        long lastRestartAtMillis;
        String lastRestartSummary = "";

        List<Float> cpuHistory = new ArrayList<>();
        List<Float> ramHistory = new ArrayList<>();
        List<Float> trafficHistory = new ArrayList<>();

        long lastBytesUp = -1;
        long lastBytesDown = -1;
        boolean online = false;

        long snapshotRequestCount, snapshotBytesUp, snapshotBytesDown, snapshotUptime;
        int snapshotActiveClients;
        List<StatsSnapshot.EndpointEntry> snapshotEndpoints = new ArrayList<>();
        List<StatsSnapshot.ClientEntry> snapshotClients = new ArrayList<>();
        List<StatsSnapshot.ActivityEntry> snapshotActivity = new ArrayList<>();
    }

    private final List<ServerCardHolder> cardHolders = new ArrayList<>();

    private LinearLayoutRefs refs;
    private ImageButton refreshButton;
    private ObjectAnimator refreshAnimator;
    private boolean manualRefreshActive;
    private int manualRefreshPending;
    private long manualRefreshStartedAt;
    private final List<String> manualRefreshErrors = new ArrayList<>();
    private int viewGeneration;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            pollAllServers();
            refreshAdvancedAnalytics(false);
            refreshLoadBalancer();
            handler.postDelayed(this, POLL_INTERVAL_MS);
        }
    };

    private final ExecutorService analyticsExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "DashboardAnalytics");
        t.setDaemon(true);
        return t;
    });
    private boolean analyticsBusy;
    private long lastHistorySampleAt;
    private DashboardAnalytics.Snapshot analyticsSnapshot;
    private long selectedWindowMillis = WINDOW_1H;

    // simple holder for the many top-level view refs, to keep onCreate readable
    private static class LinearLayoutRefs {
        android.widget.LinearLayout serversContainer, endpointsContainer, clientsContainer, activityContainer;
        TextView endpointsEmpty, clientsEmpty, activityEmpty;
        TextView trafficTotal, trafficUp, trafficDown, apiTotal;
        TrafficChartView trafficChart;
        TextView clientsTotalText, clientsActiveText;
        TextView dashboardSubtitle;
        TextView productionStatus, productionHealth, productionErrors, productionNetwork;
        TextView productionSecurity, productionBackup, productionWarnings;

        TextView metricCpu, metricCpuDetail, metricRam, metricRamDetail;
        TextView metricStorage, metricStorageDetail, metricBattery, metricBatteryDetail;
        TextView cpuGraphScope, cpuGraphValue, cpuGraphDetail, cpuHistoryEmpty;
        SparklineView cpuHistoryChart;
        TextView trafficScope, trafficSubtitle, trafficSpeed, trafficDeviceTotal;
        TextView trafficFilter1h, trafficFilter6h, trafficFilter24h, trafficFilterLabel, trafficChartEmpty;
        TextView trafficBreakdownApi, trafficBreakdownFiles, trafficBreakdownOther, trafficBreakdownNote;
        TextView apiSuccess, apiFailures, api4xx, api5xx, apiAvgLatency, apiRpm;
        TextView clientsViewAll, clientsScopeNote;
        TextView activityViewAll;
        TextView healthCpu, healthRam, healthStorage, healthStorageExternal;
        TextView healthBattery, healthTemp, healthNetwork, healthScopeNote;
        TextView lbStatus, lbSummary, lbHostsHint, lbEmpty;
        Button lbToggle;
        LoadBalancerDistributionChart lbChart;
        android.widget.LinearLayout lbNodesContainer, lbAlertsContainer;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        viewGeneration++;
        rootView = inflater.inflate(R.layout.fragment_dashboard, container, false);
        return rootView;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        refs = new LinearLayoutRefs();
        refs.serversContainer = view.findViewById(R.id.servers_container);
        refs.endpointsContainer = view.findViewById(R.id.endpoints_container);
        refs.clientsContainer = view.findViewById(R.id.clients_container);
        refs.activityContainer = view.findViewById(R.id.activity_container);
        refs.endpointsEmpty = view.findViewById(R.id.endpoints_empty_text);
        refs.clientsEmpty = view.findViewById(R.id.clients_empty_text);
        refs.activityEmpty = view.findViewById(R.id.activity_empty_text);
        refs.trafficTotal = view.findViewById(R.id.traffic_total_value);
        refs.trafficUp = view.findViewById(R.id.traffic_up_value);
        refs.trafficDown = view.findViewById(R.id.traffic_down_value);
        refs.apiTotal = view.findViewById(R.id.api_total_value);
        refs.trafficChart = view.findViewById(R.id.traffic_chart);
        refs.clientsTotalText = view.findViewById(R.id.clients_total_text);
        refs.clientsActiveText = view.findViewById(R.id.clients_active_text);
        refs.dashboardSubtitle = view.findViewById(R.id.dashboard_subtitle);
        refs.productionStatus = view.findViewById(R.id.production_status_pill);
        refs.productionHealth = view.findViewById(R.id.production_health_value);
        refs.productionErrors = view.findViewById(R.id.production_errors_value);
        refs.productionNetwork = view.findViewById(R.id.production_network_value);
        refs.productionSecurity = view.findViewById(R.id.production_security_value);
        refs.productionBackup = view.findViewById(R.id.production_backup_value);
        refs.productionWarnings = view.findViewById(R.id.production_warnings_text);

        refs.metricCpu = view.findViewById(R.id.metric_cpu_value);
        refs.metricCpuDetail = view.findViewById(R.id.metric_cpu_detail);
        refs.metricRam = view.findViewById(R.id.metric_ram_value);
        refs.metricRamDetail = view.findViewById(R.id.metric_ram_detail);
        refs.metricStorage = view.findViewById(R.id.metric_storage_value);
        refs.metricStorageDetail = view.findViewById(R.id.metric_storage_detail);
        refs.metricBattery = view.findViewById(R.id.metric_battery_value);
        refs.metricBatteryDetail = view.findViewById(R.id.metric_battery_detail);
        refs.cpuGraphScope = view.findViewById(R.id.cpu_graph_scope);
        refs.cpuGraphValue = view.findViewById(R.id.cpu_graph_value);
        refs.cpuGraphDetail = view.findViewById(R.id.cpu_graph_detail);
        refs.cpuHistoryChart = view.findViewById(R.id.cpu_history_chart);
        refs.cpuHistoryEmpty = view.findViewById(R.id.cpu_history_empty);
        refs.trafficScope = view.findViewById(R.id.traffic_scope_value);
        refs.trafficSubtitle = view.findViewById(R.id.traffic_subtitle);
        refs.trafficSpeed = view.findViewById(R.id.traffic_speed_value);
        refs.trafficDeviceTotal = view.findViewById(R.id.traffic_device_total_value);
        refs.trafficFilter1h = view.findViewById(R.id.traffic_filter_1h);
        refs.trafficFilter6h = view.findViewById(R.id.traffic_filter_6h);
        refs.trafficFilter24h = view.findViewById(R.id.traffic_filter_24h);
        refs.trafficFilterLabel = view.findViewById(R.id.traffic_filter_label);
        refs.trafficChartEmpty = view.findViewById(R.id.traffic_chart_empty);
        refs.trafficBreakdownApi = view.findViewById(R.id.traffic_breakdown_api);
        refs.trafficBreakdownFiles = view.findViewById(R.id.traffic_breakdown_files);
        refs.trafficBreakdownOther = view.findViewById(R.id.traffic_breakdown_other);
        refs.trafficBreakdownNote = view.findViewById(R.id.traffic_breakdown_note);
        refs.apiSuccess = view.findViewById(R.id.api_success_value);
        refs.apiFailures = view.findViewById(R.id.api_failures_value);
        refs.api4xx = view.findViewById(R.id.api_4xx_value);
        refs.api5xx = view.findViewById(R.id.api_5xx_value);
        refs.apiAvgLatency = view.findViewById(R.id.api_avg_latency_value);
        refs.apiRpm = view.findViewById(R.id.api_rpm_value);
        refs.clientsViewAll = view.findViewById(R.id.clients_view_all);
        refs.clientsScopeNote = view.findViewById(R.id.clients_scope_note);
        refs.activityViewAll = view.findViewById(R.id.activity_view_all);
        refs.healthCpu = view.findViewById(R.id.health_cpu_value);
        refs.healthRam = view.findViewById(R.id.health_ram_value);
        refs.healthStorage = view.findViewById(R.id.health_storage_value);
        refs.healthStorageExternal = view.findViewById(R.id.health_storage_external_value);
        refs.healthBattery = view.findViewById(R.id.health_battery_value);
        refs.healthTemp = view.findViewById(R.id.health_temp_value);
        refs.healthNetwork = view.findViewById(R.id.health_network_value);
        refs.healthScopeNote = view.findViewById(R.id.health_scope_note);
        refs.lbStatus = view.findViewById(R.id.lb_dashboard_status);
        refs.lbSummary = view.findViewById(R.id.lb_dashboard_summary);
        refs.lbHostsHint = view.findViewById(R.id.lb_dashboard_hosts_hint);
        refs.lbEmpty = view.findViewById(R.id.lb_dashboard_empty);
        refs.lbToggle = view.findViewById(R.id.lb_dashboard_toggle);
        refs.lbChart = view.findViewById(R.id.lb_dashboard_distribution_chart);
        refs.lbNodesContainer = view.findViewById(R.id.lb_dashboard_nodes_container);
        refs.lbAlertsContainer = view.findViewById(R.id.lb_dashboard_alerts_container);

        refreshButton = view.findViewById(R.id.refresh_button);
        view.findViewById(R.id.menu_button).setOnClickListener(v -> toggleDrawer());
        view.findViewById(R.id.manage_all_button).setOnClickListener(v ->
                startActivity(new Intent(getContext(), ServersListActivity.class)));
        refreshButton.setOnClickListener(v -> refreshManually());
        view.findViewById(R.id.fab_add).setOnClickListener(v -> showAddServerDialog());
        refs.clientsViewAll.setOnClickListener(v ->
                startActivity(new Intent(getContext(), ConnectionMonitorActivity.class)));
        refs.activityViewAll.setOnClickListener(v ->
                startActivity(new Intent(getContext(), SystemManagementActivity.class)));
        view.findViewById(R.id.lb_dashboard_manage).setOnClickListener(v ->
                startActivity(new Intent(getContext(), LoadBalancerActivity.class)));
        refs.lbToggle.setOnClickListener(v -> toggleLoadBalancerGateway());
        refs.trafficFilter1h.setOnClickListener(v -> selectWindow(WINDOW_1H));
        refs.trafficFilter6h.setOnClickListener(v -> selectWindow(WINDOW_6H));
        refs.trafficFilter24h.setOnClickListener(v -> selectWindow(WINDOW_24H));
        updateWindowFilters();

        buildServerCards();
    }

    private void toggleDrawer() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).toggleDrawer();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        buildServerCards(); // rebuild in case servers were added/removed elsewhere
        refreshAdvancedAnalytics(true);
        refreshLoadBalancer();
        handler.post(pollRunnable);
    }

    @Override
    public void onPause() {
        super.onPause();
        handler.removeCallbacks(pollRunnable);
        stopRefreshAnimation();
    }

    @Override
    public void onDestroyView() {
        viewGeneration++;
        handler.removeCallbacksAndMessages(null);
        stopRefreshAnimation();
        manualRefreshActive = false;
        manualRefreshPending = 0;
        manualRefreshErrors.clear();
        analyticsBusy = false;
        analyticsSnapshot = null;
        refreshButton = null;
        refs = null;
        cardHolders.clear();
        rootView = null;
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        analyticsExecutor.shutdownNow();
        super.onDestroy();
    }

    private void buildServerCards() {
        refs.serversContainer.removeAllViews();
        cardHolders.clear();

        // Local server card
        ServerCardHolder local = inflateCard(refs.serversContainer);
        local.isLocal = true;
        local.name.setText("Local Server");
        local.secondaryButton.setText("Stop");
        local.secondaryButton.setOnClickListener(v -> toggleLocalServer());
        local.primaryButton.setText("Manage");
        local.primaryButton.setOnClickListener(v -> startActivity(new Intent(getContext(), FilesActivity.class)));
        local.restartButton.setOnClickListener(v -> confirmRestart(local));
        cardHolders.add(local);
        refs.serversContainer.addView(local.root);

        // One card per saved remote server
        for (ServerProfile profile : ServerProfileStore.getAll(getContext())) {
            ServerCardHolder remote = inflateCard(refs.serversContainer);
            remote.isLocal = false;
            remote.profile = profile;
            remote.name.setText(profile.name);
            remote.address.setText(profile.ip + ":" + profile.port);
            ((ImageView) remote.root.findViewById(R.id.card_icon)).setImageResource(R.drawable.ic_globe);
            remote.secondaryButton.setText("Edit");
            remote.secondaryButton.setOnClickListener(v -> startActivity(new Intent(getContext(), ServersListActivity.class)));
            remote.primaryButton.setText("Connect");
            remote.primaryButton.setOnClickListener(v -> {
                Intent intent = new Intent(getContext(), RemoteBrowseActivity.class);
                intent.putExtra("profile_id", profile.id);
                intent.putExtra("path", "");
                startActivity(intent);
            });
            remote.restartButton.setOnClickListener(v -> confirmRestart(remote));
            cardHolders.add(remote);
            refs.serversContainer.addView(remote.root);
        }
    }

    private ServerCardHolder inflateCard(ViewGroup parent) {
        View root = LayoutInflater.from(getContext()).inflate(R.layout.item_dashboard_server, parent, false);
        ServerCardHolder holder = new ServerCardHolder();
        holder.root = root;
        holder.name = root.findViewById(R.id.card_name);
        holder.address = root.findViewById(R.id.card_address);
        holder.statusPill = root.findViewById(R.id.card_status_pill);
        holder.uptime = root.findViewById(R.id.card_uptime);
        holder.cpuValue = root.findViewById(R.id.card_cpu_value);
        holder.ramValue = root.findViewById(R.id.card_ram_value);
        holder.trafficValue = root.findViewById(R.id.card_traffic_value);
        holder.clientsValue = root.findViewById(R.id.card_clients_value);
        holder.requestsValue = root.findViewById(R.id.card_requests_value);
        holder.updownValue = root.findViewById(R.id.card_updown_value);
        holder.cpuSparkline = root.findViewById(R.id.card_cpu_sparkline);
        holder.ramSparkline = root.findViewById(R.id.card_ram_sparkline);
        holder.trafficSparkline = root.findViewById(R.id.card_traffic_sparkline);
        holder.secondaryButton = root.findViewById(R.id.card_secondary_button);
        holder.primaryButton = root.findViewById(R.id.card_primary_button);
        holder.restartButton = root.findViewById(R.id.card_restart_button);
        holder.restartStatusText = root.findViewById(R.id.card_restart_status);
        return holder;
    }

    private void toggleLocalServer() {
        if (ServerService.isServerRunning()) {
            com.yadaventerprise.phoneserver.service.ForegroundStartHelper.stopServer(requireContext());
        } else {
            com.yadaventerprise.phoneserver.service.ForegroundStartHelper.StartResult result =
                    com.yadaventerprise.phoneserver.service.ForegroundStartHelper.startServer(requireContext(), true);
            if (!result.accepted) {
                Toast.makeText(requireContext(), result.error, Toast.LENGTH_LONG).show();
            }
        }
        handler.postDelayed(this::pollAllServers, 400);
    }

    // ---- polling ----

    private void pollAllServers() {
        for (ServerCardHolder holder : cardHolders) {
            if (holder.isLocal) {
                pollLocal(holder);
            } else {
                pollRemote(holder, null);
            }
        }
    }

    /**
     * Manual toolbar refresh: re-reads live local and remote metrics through the
     * same sources as automatic polling, without restarting any server. A single
     * refresh runs at a time; any remote failures are surfaced to the user.
     */
    private void refreshManually() {
        Context context = getContext();
        if (context == null || refs == null || refreshButton == null) return;
        if (manualRefreshActive) {
            Toast.makeText(context, "Refresh already in progress", Toast.LENGTH_SHORT).show();
            return;
        }

        manualRefreshActive = true;
        manualRefreshStartedAt = System.currentTimeMillis();
        manualRefreshErrors.clear();
        startRefreshAnimation();
        lastHistorySampleAt = 0;
        refreshAdvancedAnalytics(true);
        refreshLoadBalancer();

        int pending = 0;
        for (ServerCardHolder holder : cardHolders) {
            if (holder.isLocal) {
                try {
                    pollLocal(holder);
                } catch (Throwable e) {
                    manualRefreshErrors.add("Local Server: " + describeRefreshError(e));
                }
            } else {
                pending++;
            }
        }
        manualRefreshPending = pending;
        if (pending == 0) {
            scheduleManualRefreshComplete();
            return;
        }
        final int generation = viewGeneration;
        for (ServerCardHolder holder : cardHolders) {
            if (holder.isLocal) continue;
            pollRemote(holder, error -> {
                if (generation != viewGeneration || !manualRefreshActive) return;
                if (error != null) manualRefreshErrors.add(error);
                manualRefreshPending--;
                if (manualRefreshPending <= 0) scheduleManualRefreshComplete();
            });
        }
    }

    private void startRefreshAnimation() {
        if (refreshButton == null) return;
        stopRefreshAnimation();
        refreshButton.setRotation(0f);
        refreshAnimator = ObjectAnimator.ofFloat(refreshButton, "rotation", 0f, 360f);
        refreshAnimator.setDuration(REFRESH_ANIMATION_DURATION_MS);
        refreshAnimator.setRepeatCount(ValueAnimator.INFINITE);
        refreshAnimator.setInterpolator(new LinearInterpolator());
        refreshAnimator.start();
    }

    private void stopRefreshAnimation() {
        if (refreshAnimator != null) {
            refreshAnimator.cancel();
            refreshAnimator = null;
        }
        if (refreshButton != null) {
            refreshButton.setRotation(0f);
        }
    }

    private void scheduleManualRefreshComplete() {
        if (!manualRefreshActive) return;
        long remaining = MIN_REFRESH_SPIN_MS - (System.currentTimeMillis() - manualRefreshStartedAt);
        if (remaining > 0 && isAdded() && getView() != null) {
            handler.postDelayed(this::completeManualRefresh, remaining);
        } else {
            completeManualRefresh();
        }
    }

    private void completeManualRefresh() {
        if (!manualRefreshActive) return;
        manualRefreshActive = false;
        manualRefreshPending = 0;
        stopRefreshAnimation();
        Context context = getContext();
        if (context == null || !isAdded() || !isResumed()) {
            manualRefreshErrors.clear();
            return;
        }
        if (manualRefreshErrors.isEmpty()) {
            Toast.makeText(context, "Dashboard refreshed", Toast.LENGTH_SHORT).show();
        } else {
            StringBuilder message = new StringBuilder("Could not refresh ")
                    .append(manualRefreshErrors.size())
                    .append(" server").append(manualRefreshErrors.size() == 1 ? "" : "s")
                    .append(": ").append(manualRefreshErrors.get(0));
            if (manualRefreshErrors.size() > 1) {
                message.append(" (+").append(manualRefreshErrors.size() - 1).append(" more)");
            }
            Toast.makeText(context, message.toString(), Toast.LENGTH_LONG).show();
        }
        manualRefreshErrors.clear();
    }

    private static String describeRefreshError(Throwable e) {
        String message = e == null ? null : e.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = e == null ? "unknown error" : e.getClass().getSimpleName();
        }
        message = message.replaceAll("[\\r\\n\\t]+", " ").trim();
        return message.length() > 160 ? message.substring(0, 160) : message;
    }

    /** Renders live gateway status, real per-node traffic and health alerts. */
    private void refreshLoadBalancer() {
        Context context = getContext();
        if (context == null || refs == null || refs.lbStatus == null) return;
        LoadBalancerStore store = LoadBalancerStore.get(context.getApplicationContext());
        LoadBalancerGateway gateway = LoadBalancerGateway.get();
        gateway.syncConfig(store);
        JSONObject snapshot = gateway.snapshot(store);
        boolean enabled = snapshot.optBoolean("gatewayEnabled", false);
        boolean running = snapshot.optBoolean("gatewayRunning", false);
        refs.lbStatus.setText(running
                ? "Gateway running · " + snapshot.optString("policy", "")
                : (enabled ? "Gateway enabled, server offline" : "Gateway stopped"));
        refs.lbToggle.setText(enabled ? "Stop gateway" : "Start gateway");

        JSONObject totals = snapshot.optJSONObject("stats");
        int hosts = snapshot.optJSONArray("allowedHosts") == null
                ? 0 : snapshot.optJSONArray("allowedHosts").length();
        long requests = totals == null ? 0 : totals.optLong("requestsTotal", 0);
        long bytesIn = totals == null ? 0 : totals.optLong("bytesIn", 0);
        long bytesOut = totals == null ? 0 : totals.optLong("bytesOut", 0);
        refs.lbSummary.setText(String.format(Locale.US,
                "%d nodes (%d healthy, %d unhealthy) · %d requests · %d active · %.1f MB in / %.1f MB out",
                snapshot.optInt("totalNodes", 0), snapshot.optInt("healthyNodes", 0),
                snapshot.optInt("unhealthyNodes", 0), requests,
                totals == null ? 0 : totals.optInt("activeConnections", 0),
                bytesIn / (1024d * 1024d), bytesOut / (1024d * 1024d)));
        refs.lbHostsHint.setText(hosts == 0
                ? "No allowed hosts configured — traffic is not proxied until a LAN/Tailscale host is added."
                : hosts + " allowed host(s) configured");

        JSONArray nodes = snapshot.optJSONArray("nodes");
        JSONArray distribution = totals == null ? null : totals.optJSONArray("distribution");
        List<LoadBalancerDistributionChart.Entry> entries = new ArrayList<>();
        refs.lbNodesContainer.removeAllViews();
        if (nodes != null) {
            for (int i = 0; i < nodes.length(); i++) {
                JSONObject node = nodes.optJSONObject(i);
                if (node == null) continue;
                String id = node.optString("id", "");
                long nodeRequests = 0;
                if (distribution != null) {
                    for (int j = 0; j < distribution.length(); j++) {
                        JSONObject d = distribution.optJSONObject(j);
                        if (d != null && id.equals(d.optString("id", ""))) {
                            nodeRequests = d.optLong("requests", 0);
                            break;
                        }
                    }
                }
                entries.add(LoadBalancerDistributionChart.fromNode(
                        LoadBalancerNode.fromJson(node), nodeRequests));
                TextView row = new TextView(context);
                row.setText(String.format(Locale.US, "%s · %s · %s:%d · CPU %d%% · RAM %d%% · %d ms · %d req",
                        node.optString("name", "Node"), node.optString("healthStatus", "checking"),
                        node.optString("host", ""), node.optInt("port", 8080),
                        node.optInt("cpuPercent", -1), node.optInt("ramPercent", -1),
                        node.optInt("responseTimeMs", -1), nodeRequests));
                row.setTextColor(androidx.core.content.ContextCompat.getColor(context,
                        LoadBalancerNode.HEALTHY.equals(node.optString("healthStatus"))
                                ? R.color.home_text_primary : R.color.status_amber));
                row.setTextSize(12f);
                row.setPadding(0, 4, 0, 4);
                refs.lbNodesContainer.addView(row);
            }
        }
        refs.lbEmpty.setVisibility(nodes != null && nodes.length() > 0
                ? View.GONE : View.VISIBLE);
        refs.lbChart.setEntries(entries);

        refs.lbAlertsContainer.removeAllViews();
        JSONArray alerts = totals == null ? null : totals.optJSONArray("alerts");
        int shownAlerts = 0;
        if (alerts != null) {
            for (int i = 0; i < alerts.length() && shownAlerts < 3; i++) {
                JSONObject alert = alerts.optJSONObject(i);
                if (alert == null) continue;
                TextView row = new TextView(context);
                row.setText(alert.optString("level", "info").toUpperCase(Locale.US)
                        + " · " + alert.optString("message", ""));
                row.setTextColor(androidx.core.content.ContextCompat.getColor(context,
                        "error".equals(alert.optString("level"))
                                ? R.color.offline_red : R.color.home_text_secondary));
                row.setTextSize(11f);
                row.setPadding(0, 3, 0, 3);
                refs.lbAlertsContainer.addView(row);
                shownAlerts++;
            }
        }
    }

    private void toggleLoadBalancerGateway() {
        Context context = getContext();
        if (context == null) return;
        LoadBalancerStore store = LoadBalancerStore.get(context.getApplicationContext());
        LoadBalancerConfig config = store.config();
        config.gatewayEnabled = !config.gatewayEnabled;
        store.saveConfig(config);
        LoadBalancerGateway.get().syncConfig(store);
        refreshLoadBalancer();
        Toast.makeText(context, config.gatewayEnabled
                        ? "Gateway enabled (add allowed hosts if none configured)"
                        : "Gateway stopped", Toast.LENGTH_SHORT).show();
    }

    /**
     * Reads real monitoring history and activity off the UI thread. A bounded
     * sample is persisted at most once every 30 seconds while Dashboard is open,
     * so there is no extra background polling or battery drain.
     */
    private void refreshAdvancedAnalytics(boolean forceSample) {
        Context uiContext = getContext();
        if (uiContext == null || refs == null || analyticsBusy) return;
        final Context app = uiContext.getApplicationContext();
        final long now = System.currentTimeMillis();
        final boolean recordSample = forceSample || now - lastHistorySampleAt >= HISTORY_SAMPLE_INTERVAL_MS;
        final long window = selectedWindowMillis;
        final int generation = viewGeneration;

        analyticsBusy = true;
        if (analyticsSnapshot == null) {
            refs.dashboardSubtitle.setText("Loading real metrics…");
        }
        analyticsExecutor.execute(() -> {
            DashboardAnalytics.Snapshot snapshot;
            if (recordSample) {
                snapshot = DashboardAnalytics.collect(app, window);
            } else {
                // Build a fresh snapshot off-thread; never mutate the one being rendered.
                snapshot = new DashboardAnalytics.Snapshot();
                DashboardAnalytics.refreshLive(app, window, snapshot);
                try {
                    ResourceHistoryStore store = ResourceHistoryStore.get(app);
                    snapshot.window = store.listSince(now - window, ResourceHistoryStore.MAX_ENTRIES);
                    if (!snapshot.window.isEmpty()) snapshot.latest = snapshot.window.get(snapshot.window.size() - 1);
                } catch (Exception e) {
                    snapshot.error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                }
            }
            try {
                Context context = app;
                snapshot.reliability = DiagnosticsCenter.collectStatus(context);
            } catch (Exception e) {
                if (snapshot.error.isEmpty()) snapshot.error = describeRefreshError(e);
            }
            final long sampledAt = now;
            handler.post(() -> {
                if (generation != viewGeneration || !isAdded() || getView() == null || refs == null) return;
                analyticsBusy = false;
                if (recordSample) lastHistorySampleAt = sampledAt;
                analyticsSnapshot = snapshot;
                renderAdvancedAnalytics(snapshot);
            });
        });
    }

    private void selectWindow(long windowMillis) {
        selectedWindowMillis = windowMillis;
        updateWindowFilters();
        refreshAdvancedAnalytics(true);
    }

    private void updateWindowFilters() {
        if (refs == null) return;
        Context context = getContext();
        if (context == null) return;
        int activeId = selectedWindowMillis == WINDOW_6H ? R.id.traffic_filter_6h
                : selectedWindowMillis == WINDOW_24H ? R.id.traffic_filter_24h : R.id.traffic_filter_1h;
        int[] filterIds = {R.id.traffic_filter_1h, R.id.traffic_filter_6h, R.id.traffic_filter_24h};
        for (int id : filterIds) {
            TextView view = rootView.findViewById(id);
            boolean active = id == activeId;
            view.setTextColor(context.getColor(active ? R.color.home_accent : R.color.home_text_secondary));
            view.setBackgroundResource(active ? R.drawable.bg_home_icon_circle : 0);
            view.setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
        refs.trafficFilterLabel.setText(selectedWindowMillis == WINDOW_6H ? "Last 6 hours"
                : selectedWindowMillis == WINDOW_24H ? "Last 24 hours" : "Last 1 hour");
    }

    private String serverLabel(ServerCardHolder holder) {
        if (holder == null) return "Server";
        if (holder.profile != null && holder.profile.name != null && !holder.profile.name.isEmpty()) {
            return holder.profile.name;
        }
        return holder.isLocal ? "Local Server" : "Remote Server";
    }

    private void pollLocal(ServerCardHolder holder) {
        boolean running = ServerService.isServerRunning();
        holder.online = running;
        Context ctx = getContext();
        if (ctx != null) {
            ServerRestartState restartState = ServerRestartStore.get(ctx).get();
            updateRestartStatusView(holder, restartState.inProgress,
                    restartState.progressMessage, restartState.lastRestartCompletedMillis,
                    restartState.lastRestartSuccess, restartState.lastRestartError);
        }

        if (holder.restarting) {
            holder.statusPill.setText("Restarting…");
            if (ctx != null) holder.statusPill.setTextColor(ctx.getColor(R.color.home_accent));
            return;
        }

        if (!running) {
            holder.address.setText("Not running");
            holder.statusPill.setText("Stopped");
            holder.statusPill.setTextColor(requireContext().getColor(R.color.home_text_secondary));
            holder.uptime.setText("");
            holder.secondaryButton.setText("Start");
            renderCardValues(holder);
            renderAggregates();
            return;
        }

        String ip = NetworkUtils.getLocalIpAddress();
        holder.address.setText(ip != null ? ip + ":" + ServerService.PORT : "Connecting...");
        holder.statusPill.setText("Running");
        holder.statusPill.setTextColor(requireContext().getColor(R.color.home_accent));
        holder.secondaryButton.setText("Stop");

        ServerStats stats = ServerStats.get();
        holder.snapshotRequestCount = stats.getRequestCount();
        holder.snapshotBytesUp = stats.getBytesUp();
        holder.snapshotBytesDown = stats.getBytesDown();
        holder.snapshotActiveClients = stats.getActiveClientCount();
        holder.snapshotUptime = ServerService.getUptimeMillis();

        holder.snapshotEndpoints.clear();
        for (Map.Entry<String, Integer> e : stats.getTopEndpoints(10)) {
            StatsSnapshot.EndpointEntry entry = new StatsSnapshot.EndpointEntry();
            entry.path = e.getKey();
            entry.count = e.getValue();
            holder.snapshotEndpoints.add(entry);
        }

        holder.snapshotClients.clear();
        for (ServerStats.ClientInfo c : stats.getClients()) {
            StatsSnapshot.ClientEntry entry = new StatsSnapshot.ClientEntry();
            entry.ip = c.ip;
            entry.os = c.os;
            entry.browser = c.browser;
            entry.lastSeen = c.lastSeenMillis;
            holder.snapshotClients.add(entry);
        }

        holder.snapshotActivity.clear();
        for (ServerStats.ActivityEvent e : stats.getRecentActivity()) {
            StatsSnapshot.ActivityEntry entry = new StatsSnapshot.ActivityEntry();
            entry.type = e.type;
            entry.message = e.message;
            entry.time = e.timeMillis;
            holder.snapshotActivity.add(entry);
        }

        int ram = DeviceStats.getRamUsedPercent(requireContext());
        int cpu = DeviceStats.getAppCpuPercent();
        appendHistory(holder, cpu, ram);
        renderCardValues(holder);
        renderAggregates();
    }

    private void pollRemote(ServerCardHolder holder, Consumer<String> onComplete) {
        ServerProfile profile = holder.profile;
        final int generation = viewGeneration;
        new Thread(() -> {
            try {
                StatsSnapshot snap = RemoteApiClient.getStats(profile);
                handler.post(() -> {
                    if (generation == viewGeneration && onComplete != null) onComplete.accept(null);
                    if (!isAdded() || getView() == null || refs == null) return;
                    Context context = getContext();
                    if (context == null) return;
                    holder.online = true;
                    if (!holder.restarting) {
                        holder.statusPill.setText("Running");
                        holder.statusPill.setTextColor(context.getColor(R.color.home_accent));
                    }
                    holder.secondaryButton.setText("Edit");

                    holder.snapshotRequestCount = snap.requestCount;
                    holder.snapshotBytesUp = snap.bytesUp;
                    holder.snapshotBytesDown = snap.bytesDown;
                    holder.snapshotActiveClients = snap.activeClients;
                    holder.snapshotUptime = snap.uptimeMillis;
                    holder.snapshotEndpoints = snap.topEndpoints;
                    holder.snapshotClients = snap.clients;
                    holder.snapshotActivity = snap.recentActivity;

                    appendHistory(holder, snap.appCpuPercent, snap.ramUsedPercent);
                    renderCardValues(holder);
                    renderAggregates();
                });
            } catch (RemoteApiClient.ApiException e) {
                String error = serverLabel(holder) + ": " + describeRefreshError(e);
                handler.post(() -> {
                    if (generation == viewGeneration && onComplete != null) onComplete.accept(error);
                    if (!isAdded() || getView() == null || refs == null) return;
                    Context context = getContext();
                    if (context == null) return;
                    holder.online = false;
                    if (!holder.restarting) {
                        holder.statusPill.setText("Offline");
                        holder.statusPill.setTextColor(context.getColor(R.color.offline_red));
                        holder.uptime.setText("");
                    }
                    renderAggregates();
                });
            } catch (Throwable e) {
                String error = serverLabel(holder) + ": " + describeRefreshError(e);
                handler.post(() -> {
                    if (generation == viewGeneration && onComplete != null) onComplete.accept(error);
                });
            }
        }).start();
    }

    private void appendHistory(ServerCardHolder holder, int cpu, int ram) {
        holder.cpuHistory.add((float) cpu);
        while (holder.cpuHistory.size() > MAX_HISTORY_POINTS) holder.cpuHistory.remove(0);
        holder.ramHistory.add((float) ram);
        while (holder.ramHistory.size() > MAX_HISTORY_POINTS) holder.ramHistory.remove(0);

        long deltaUp = holder.lastBytesUp < 0 ? 0 : Math.max(0, holder.snapshotBytesUp - holder.lastBytesUp);
        long deltaDown = holder.lastBytesDown < 0 ? 0 : Math.max(0, holder.snapshotBytesDown - holder.lastBytesDown);
        float deltaMb = (deltaUp + deltaDown) / (1024f * 1024f);
        holder.trafficHistory.add(deltaMb);
        while (holder.trafficHistory.size() > MAX_HISTORY_POINTS) holder.trafficHistory.remove(0);

        holder.lastBytesUp = holder.snapshotBytesUp;
        holder.lastBytesDown = holder.snapshotBytesDown;
    }

    private void renderCardValues(ServerCardHolder holder) {
        int cpu = holder.cpuHistory.isEmpty() ? 0 : holder.cpuHistory.get(holder.cpuHistory.size() - 1).intValue();
        int ram = holder.ramHistory.isEmpty() ? 0 : holder.ramHistory.get(holder.ramHistory.size() - 1).intValue();
        holder.cpuValue.setText(cpu + "%");
        holder.ramValue.setText(ram + "%");
        holder.trafficValue.setText(ServerStats.formatBytes(holder.snapshotBytesUp + holder.snapshotBytesDown));
        holder.clientsValue.setText(String.valueOf(holder.snapshotActiveClients));
        holder.requestsValue.setText(String.valueOf(holder.snapshotRequestCount));
        holder.updownValue.setText(ServerStats.formatBytes(holder.snapshotBytesUp) + " / " + ServerStats.formatBytes(holder.snapshotBytesDown));
        holder.uptime.setText(holder.online ? "Uptime: " + formatUptime(holder.snapshotUptime) : "");

        holder.cpuSparkline.setValues(holder.cpuHistory);
        holder.ramSparkline.setValues(holder.ramHistory);
        holder.trafficSparkline.setValues(holder.trafficHistory);
    }

    private String formatUptime(long millis) {
        long totalSeconds = millis / 1000;
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds);
    }

    // ---- aggregated overview + panels ----

    private void renderAggregates() {
        int onlineServers = 0;
        Map<String, Integer> mergedEndpoints = new HashMap<>();

        for (ServerCardHolder holder : cardHolders) {
            if (!holder.online) continue;
            onlineServers++;
            for (StatsSnapshot.EndpointEntry e : holder.snapshotEndpoints) {
                mergedEndpoints.merge(e.path, e.count, Integer::sum);
            }
        }

        refs.dashboardSubtitle.setText(onlineServers + " of " + cardHolders.size() + " servers online");

        // API Calls top endpoints; traffic and other analytics are rendered from
        // real measured device/PhoneServer samples by renderAdvancedAnalytics.
        renderEndpoints(mergedEndpoints);
    }

    private void renderAdvancedAnalytics(DashboardAnalytics.Snapshot snapshot) {
        Context context = getContext();
        if (context == null || refs == null || snapshot == null) return;
        ResourceSample latest = snapshot.latest;
        updateWindowFilters();
        if (!snapshot.error.isEmpty()) {
            refs.dashboardSubtitle.setText("Some monitoring data unavailable: " + snapshot.error);
        } else {
            int online = 0;
            for (ServerCardHolder holder : cardHolders) if (holder.online) online++;
            refs.dashboardSubtitle.setText(online + " of " + cardHolders.size()
                    + " servers online · live device metrics");
        }

        // Quick system metrics + CPU performance graph
        String cpuScope = latest == null || latest.cpuSource.isEmpty()
                ? "Real CPU measurement" : latest.cpuSource;
        refs.metricCpu.setText(latest == null ? "--" : latest.cpuPercent + "%");
        refs.metricCpuDetail.setText(cpuScope);
        refs.metricRam.setText(latest == null ? "--" : latest.ramPercent + "%");
        refs.metricRamDetail.setText(latest == null ? "Unavailable" : "Device RAM used");
        refs.metricStorage.setText(latest == null ? "--" : latest.storagePercent + "%");
        refs.metricStorageDetail.setText(latest == null ? "Unavailable"
                : ResourceMonitor.formatBytes(latest.storageAvailableBytes) + " free");
        refs.metricBattery.setText(latest == null || latest.batteryPercent < 0
                ? "--" : latest.batteryPercent + "%");
        refs.metricBatteryDetail.setText(latest == null || latest.batteryPercent < 0
                ? "Unavailable" : latest.charging ? "Charging" : "On battery");

        List<Float> cpuPoints = new ArrayList<>();
        for (ResourceSample s : snapshot.window) cpuPoints.add((float) Math.max(0, s.cpuPercent));
        refs.cpuHistoryChart.setValues(cpuPoints);
        refs.cpuGraphScope.setText(cpuScope);
        refs.cpuGraphValue.setText(latest == null ? "--" : latest.cpuPercent + "%");
        refs.cpuGraphDetail.setText(latest == null
                ? "Waiting for first real CPU sample"
                : "App process: " + latest.appCpuPercent + "%"
                + (Float.isNaN(latest.cpuLoad1m) || latest.cpuLoad1m < 0
                        ? "" : String.format(Locale.US, " · Load (1m): %.2f", latest.cpuLoad1m)));
        refs.cpuHistoryEmpty.setVisibility(cpuPoints.size() < 2 ? View.VISIBLE : View.GONE);

        // Traffic overview: PhoneServer totals + real device-wide TrafficStats
        ServerStats stats = ServerStats.get();
        long serverUp = Math.max(0, stats.getBytesUp());
        long serverDown = Math.max(0, stats.getBytesDown());
        long serverTotal = serverUp + serverDown;
        refs.trafficScope.setText("PhoneServer");
        refs.trafficTotal.setText(ServerStats.formatBytes(serverTotal));
        refs.trafficUp.setText("↑ " + ServerStats.formatBytes(serverUp) + " upload");
        refs.trafficDown.setText("↓ " + ServerStats.formatBytes(serverDown) + " download");

        long serverUpRate = 0, serverDownRate = 0;
        boolean serverRateSupported = false;
        if (latest != null && latest.serverRunning && snapshot.window.size() >= 2) {
            ResourceSample prev = snapshot.window.get(snapshot.window.size() - 2);
            long dt = Math.max(1, latest.time - prev.time);
            serverUpRate = (Math.max(0, latest.serverBytesUp - prev.serverBytesUp) * 1000L) / dt;
            serverDownRate = (Math.max(0, latest.serverBytesDown - prev.serverBytesDown) * 1000L) / dt;
            serverRateSupported = true;
        }
        refs.trafficSubtitle.setText("PhoneServer speed: "
                + (serverRateSupported
                        ? "↓ " + ResourceMonitor.formatRate(serverDownRate)
                        + " ↑ " + ResourceMonitor.formatRate(serverUpRate)
                        : "unavailable (needs running server samples)"));

        boolean deviceSupported = latest != null && latest.rxBytes >= 0 && latest.txBytes >= 0;
        refs.trafficSpeed.setText("Device speed: "
                + (deviceSupported
                        ? "↓ " + ResourceMonitor.formatRate(latest.rxBps)
                        + " ↑ " + ResourceMonitor.formatRate(latest.txBps)
                        : "unavailable"));
        refs.trafficDeviceTotal.setText("Device total: "
                + (deviceSupported
                        ? "↓ " + ResourceMonitor.formatBytes(latest.rxBytes)
                        + " ↑ " + ResourceMonitor.formatBytes(latest.txBytes)
                        : "unavailable"));

        List<Float> uploadMb = new ArrayList<>();
        List<Float> downloadMb = new ArrayList<>();
        for (ResourceSample s : snapshot.window) {
            uploadMb.add(Math.max(0, s.serverBytesUpDelta) / (1024f * 1024f));
            downloadMb.add(Math.max(0, s.serverBytesDownDelta) / (1024f * 1024f));
        }
        refs.trafficChart.setData(uploadMb, downloadMb);
        refs.trafficChartEmpty.setVisibility(uploadMb.size() < 2 ? View.VISIBLE : View.GONE);

        long apiBytes = Math.max(0, stats.getApiBytesUp() + stats.getApiBytesDown());
        long fileBytes = Math.max(0, stats.getFileBytesUp() + stats.getFileBytesDown());
        long otherBytes = Math.max(0, stats.getOtherBytesUp() + stats.getOtherBytesDown());
        refs.trafficBreakdownApi.setText("API requests: " + ServerStats.formatBytes(apiBytes));
        refs.trafficBreakdownFiles.setText("File uploads & downloads: " + ServerStats.formatBytes(fileBytes));
        refs.trafficBreakdownOther.setText("Other services: " + ServerStats.formatBytes(otherBytes));
        refs.trafficBreakdownNote.setText("PhoneServer breakdown is measured HTTP bytes since server start. "
                + "Device totals/speeds are whole-phone Android TrafficStats counters.");

        // API analytics (actual ServerStats counters from this device)
        long requests = Math.max(0, stats.getRequestCount());
        long failures = Math.max(0, stats.getErrorCount());
        long successes = Math.max(0, stats.getSuccessCount());
        refs.apiTotal.setText(String.valueOf(requests));
        refs.apiSuccess.setText("Success: " + successes);
        refs.apiFailures.setText("Failures: " + failures);
        refs.api4xx.setText("4xx: " + Math.max(0, stats.getClientErrorCount()));
        refs.api5xx.setText("5xx: " + Math.max(0, stats.getServerErrorCount()));
        refs.apiAvgLatency.setText("Avg response: " + Math.max(0, stats.getAverageLatencyMillis()) + " ms");
        refs.apiRpm.setText("Requests/min: " + (latest == null ? "0"
                : String.format(Locale.US, "%.1f", Math.max(0, latest.serverRequestsPerMinute)))
                + (stats.getBlockedCount() > 0 ? " · Blocked: " + stats.getBlockedCount() : ""));

        // Device health & storage details
        refs.healthCpu.setText("CPU: " + (latest == null ? "--" : latest.cpuPercent + "% ("
                + cpuScope + ") · PhoneServer process: " + latest.appCpuPercent + "%"));
        refs.healthRam.setText("RAM: " + (latest == null ? "--"
                : latest.ramPercent + "% used (" + ResourceMonitor.formatBytes(latest.ramUsedBytes)
                + " / " + ResourceMonitor.formatBytes(latest.ramTotalBytes) + ") · App PSS: "
                + ResourceMonitor.formatBytes(latest.appMemoryBytes)));
        refs.healthStorage.setText("Internal storage: " + (latest == null ? "--"
                : latest.storagePercent + "% used (" + ResourceMonitor.formatBytes(latest.storageUsedBytes)
                + " / " + ResourceMonitor.formatBytes(latest.storageTotalBytes) + ") · Free: "
                + ResourceMonitor.formatBytes(latest.storageAvailableBytes)
                + " · PhoneServer data: " + ResourceMonitor.formatBytes(latest.phoneServerBytes)));
        refs.healthStorageExternal.setText(DashboardAnalytics.externalStorageDetail(context));
        refs.healthBattery.setText("Battery: " + (latest == null || latest.batteryPercent < 0
                ? "unavailable" : latest.batteryPercent + "% · "
                + (latest.charging ? "charging" : "not charging")));
        String temp = latest == null || Float.isNaN(latest.batteryTempC)
                ? "unavailable" : String.format(Locale.US, "%.1f°C", latest.batteryTempC);
        String thermal = latest == null || latest.thermalStatus == null || latest.thermalStatus.isEmpty()
                ? "unavailable" : latest.thermalStatus;
        refs.healthTemp.setText("Temperature / thermal state: " + temp + " · " + thermal);
        refs.healthNetwork.setText("Network: " + (latest == null || latest.networkType == null
                || latest.networkType.isEmpty() ? "unavailable" : latest.networkType)
                + (latest != null && latest.connected ? " (connected)" : ""));
        refs.healthScopeNote.setText("CPU/RAM/battery/storage are device-level readings; "
                + "PhoneServer process CPU and request counters are labeled separately.");

        // Connected clients + recent activity from real events (replaces merged remote lists)
        renderConnectedClients(snapshot.recentClients, snapshot.activeConnections);
        renderRecentActivity(snapshot.activity);
        if (snapshot.reliability != null) renderProductionStatus(snapshot.reliability);
    }

    private void renderConnectedClients(List<ServerStats.ClientInfo> recent,
                                        List<ConnectionRecord> activeConnections) {
        Context context = getContext();
        if (context == null || refs == null) return;
        refs.clientsContainer.removeAllViews();
        long now = System.currentTimeMillis();
        refs.clientsScopeNote.setText("Local PhoneServer clients from real HTTP requests and active sockets. "
                + "Device labels are only shown when the client's User-Agent provides them.");

        int activeNow = activeConnections.size();
        refs.clientsTotalText.setText("Total recent IPs: " + recent.size());
        refs.clientsActiveText.setText(activeNow + " active connection" + (activeNow == 1 ? "" : "s"));

        SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss", Locale.US);
        java.util.Set<String> shownIps = new java.util.HashSet<>();
        int shown = 0;
        for (ConnectionRecord record : activeConnections) {
            if (shown >= 4) break;
            if (!shownIps.add(record.ip)) continue;
            shown++;
            View row = LayoutInflater.from(context).inflate(R.layout.item_dashboard_client,
                    refs.clientsContainer, false);
            ((TextView) row.findViewById(R.id.client_ip)).setText(record.ip);
            ((TextView) row.findViewById(R.id.client_device)).setText(
                    (record.secure ? "HTTPS" : "HTTP")
                    + (record.method.isEmpty() ? " · awaiting request"
                            : " · " + DiagnosticRedactor.sanitize(record.method + " " + record.path)));
            ((TextView) row.findViewById(R.id.client_time)).setText(
                    timeFormat.format(new Date(record.startedAtMillis)));
            ((TextView) row.findViewById(R.id.client_os_initial)).setText("L");
            TextView label = row.findViewById(R.id.client_active_label);
            label.setText("Active " + DashboardAnalytics.formatDuration(record.durationMillis()));
            label.setTextColor(context.getColor(R.color.home_accent));
            refs.clientsContainer.addView(row);
        }

        for (ServerStats.ClientInfo c : recent) {
            if (shown >= 6) break;
            if (!shownIps.add(c.ip)) continue;
            shown++;
            boolean active = now - c.lastSeenMillis <= 5 * 60 * 1000;
            String identity = DiagnosticRedactor.sanitize(
                    ((c.os == null || "Unknown".equals(c.os)) ? "" : c.os)
                    + (((c.browser == null || "Unknown".equals(c.browser)) ? "" :
                            (c.os == null || "Unknown".equals(c.os) ? "" : " - ") + c.browser)));
            View row = LayoutInflater.from(context).inflate(R.layout.item_dashboard_client,
                    refs.clientsContainer, false);
            ((TextView) row.findViewById(R.id.client_ip)).setText(c.ip);
            ((TextView) row.findViewById(R.id.client_device)).setText(
                    identity.isEmpty() ? "Identity unavailable" : identity);
            ((TextView) row.findViewById(R.id.client_time)).setText(
                    timeFormat.format(new Date(c.lastSeenMillis)));
            String initial = identity.isEmpty() ? "?" : identity.substring(0, 1);
            ((TextView) row.findViewById(R.id.client_os_initial)).setText(initial);
            TextView label = row.findViewById(R.id.client_active_label);
            label.setText(active ? "Active (5m)" : "Idle");
            label.setTextColor(context.getColor(active ? R.color.home_accent : R.color.home_text_secondary));
            refs.clientsContainer.addView(row);
        }
        refs.clientsEmpty.setVisibility(shown == 0 ? View.VISIBLE : View.GONE);
    }

    private void renderRecentActivity(List<DashboardAnalytics.ActivityRow> events) {
        if (refs == null) return;
        refs.activityContainer.removeAllViews();
        int shown = Math.min(events.size(), 8);
        refs.activityEmpty.setVisibility(events.isEmpty() ? View.VISIBLE : View.GONE);
        SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss", Locale.US);
        for (int i = 0; i < shown; i++) {
            DashboardAnalytics.ActivityRow event = events.get(i);
            View row = LayoutInflater.from(getContext()).inflate(
                    R.layout.item_activity_log, refs.activityContainer, false);
            ((TextView) row.findViewById(R.id.activity_title)).setText(event.title);
            ((TextView) row.findViewById(R.id.activity_detail)).setText(
                    event.detail.isEmpty() ? event.type : event.detail);
            ((TextView) row.findViewById(R.id.activity_time)).setText(
                    timeFormat.format(new Date(event.time)));
            ((ImageView) row.findViewById(R.id.activity_icon)).setImageResource(iconForActivity(event.type));
            refs.activityContainer.addView(row);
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

    private void renderProductionStatus(ReliabilityStatus status) {
        Context context = getContext();
        if (context == null || refs == null || status == null) return;
        refs.productionStatus.setText(status.status.toUpperCase(Locale.US));
        int statusColor = "healthy".equals(status.status) ? R.color.home_accent
                : "offline".equals(status.status) ? R.color.home_text_secondary : R.color.offline_red;
        refs.productionStatus.setTextColor(context.getColor(statusColor));
        refs.productionHealth.setText(status.healthScore + " / 100 · " + status.status);
        refs.productionErrors.setText(status.serverRunning
                ? "Server uptime: " + DashboardAnalytics.formatDuration(status.uptimeMillis)
                : "Server uptime: 0s (stopped)");
        refs.productionNetwork.setText("HTTPS transport: "
                + (status.httpsRunning ? "running" : "not running"));
        refs.productionSecurity.setVisibility(View.GONE);
        refs.productionBackup.setText(status.backupStatusAvailable
                ? "Backup integrity: " + status.validBackups + " valid · "
                        + status.invalidBackups + " invalid"
                : "Backup integrity: unavailable");
        StringBuilder warnings = new StringBuilder();
        for (String warning : status.warnings) {
            if (warnings.length() > 0) warnings.append(" · ");
            warnings.append(warning);
        }
        refs.productionWarnings.setText(warnings.length() == 0 ? "No warnings" : warnings.toString());
    }

    private void renderEndpoints(Map<String, Integer> merged) {
        refs.endpointsContainer.removeAllViews();
        List<Map.Entry<String, Integer>> entries = new ArrayList<>(merged.entrySet());
        entries.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        if (entries.size() > 6) entries = entries.subList(0, 6);

        int total = 0;
        for (Map.Entry<String, Integer> e : entries) total += e.getValue();

        refs.endpointsEmpty.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);

        for (Map.Entry<String, Integer> e : entries) {
            View row = LayoutInflater.from(getContext()).inflate(R.layout.item_endpoint_bar, refs.endpointsContainer, false);
            ((TextView) row.findViewById(R.id.endpoint_path)).setText(
                    DiagnosticRedactor.sanitize(e.getKey()));
            int percent = total > 0 ? (e.getValue() * 100 / total) : 0;
            ((TextView) row.findViewById(R.id.endpoint_count)).setText(e.getValue() + " (" + percent + "%)");

            View track = row.findViewById(R.id.endpoint_bar_track);
            View fill = row.findViewById(R.id.endpoint_bar_fill);
            track.post(() -> {
                ViewGroup.LayoutParams params = fill.getLayoutParams();
                params.width = Math.max(4, track.getWidth() * percent / 100);
                fill.setLayoutParams(params);
            });

            refs.endpointsContainer.addView(row);
        }
    }

    private void showAddServerDialog() {
        startActivity(new Intent(getContext(), AddServerActivity.class));
    }

    private void confirmRestart(ServerCardHolder holder) {
        Context context = getContext();
        if (context == null || holder == null) return;
        if (holder.restarting) {
            Toast.makeText(context, "A restart is already in progress", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!holder.isLocal && !RemoteApiClient.isHttpsRequiredForRemoteRestart(holder.profile)) {
            new AlertDialog.Builder(context)
                    .setTitle("HTTPS required")
                    .setMessage("Remote server restart requires HTTPS. Edit this server profile to use HTTPS before restarting remotely.")
                    .setPositiveButton("Edit Server", (d, w) ->
                            startActivity(new Intent(context, ServersListActivity.class)))
                    .setNegativeButton("Close", null)
                    .show();
            return;
        }
        String target = holder.isLocal ? "Local Server"
                : (holder.profile != null && holder.profile.name != null && !holder.profile.name.isEmpty()
                        ? holder.profile.name : "Remote Server");
        String message = holder.isLocal
                ? "PhoneServer will stop accepting new requests, finish active operations, release ports, and restart safely without rebooting your phone."
                : "Send a secure HTTPS restart command to " + target + "? Active connections will finish briefly and this dashboard will automatically reconnect.";
        new AlertDialog.Builder(context)
                .setTitle("Restart " + target + "?")
                .setMessage(message)
                .setPositiveButton("Restart Server", (d, w) -> {
                    if (holder.isLocal) performLocalRestart(holder);
                    else performRemoteRestart(holder);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void performLocalRestart(ServerCardHolder holder) {
        Context context = getContext();
        if (context == null) return;
        Context app = context.getApplicationContext();
        ServerRestartManager.RequestResult result =
                ServerRestartManager.requestRestart(app, "local:dashboard", "local");
        if (!result.accepted) {
            Toast.makeText(context, result.message, Toast.LENGTH_LONG).show();
            return;
        }
        holder.restarting = true;
        holder.restartButton.setEnabled(false);
        holder.restartButton.setText("Restarting…");
        holder.statusPill.setText("Restarting…");
        updateRestartStatusView(holder, true, "Stopping new requests and active operations…",
                holder.lastRestartAtMillis, true, "");
        ServerRestartManager.dispatchServiceRestart(app, result.state);
        pollLocalRestartProgress(holder, System.currentTimeMillis() + 15_000L);
    }

    private void pollLocalRestartProgress(ServerCardHolder holder, long deadline) {
        handler.postDelayed(() -> {
            if (!isAdded() || getContext() == null || refs == null) return;
            Context context = getContext();
            ServerRestartState state = ServerRestartStore.get(context).get();
            if (state.inProgress && System.currentTimeMillis() < deadline) {
                updateRestartStatusView(holder, true, state.progressMessage,
                        state.lastRestartCompletedMillis, state.lastRestartSuccess, state.lastRestartError);
                pollLocalRestartProgress(holder, deadline);
                return;
            }
            holder.restarting = false;
            holder.restartButton.setEnabled(true);
            holder.restartButton.setText("Restart Server");
            boolean ok = !state.inProgress && state.lastRestartSuccess && ServerService.isServerRunning();
            holder.lastRestartAtMillis = state.lastRestartCompletedMillis;
            updateRestartStatusView(holder, false, state.progressMessage,
                    state.lastRestartCompletedMillis, ok, state.lastRestartError);
            pollLocal(holder);
            if (ok) {
                Toast.makeText(context, "Local server restarted and verified healthy", Toast.LENGTH_SHORT).show();
            } else {
                String err = state.lastRestartError == null || state.lastRestartError.isEmpty()
                        ? "Server did not pass health verification after restart." : state.lastRestartError;
                Toast.makeText(context, "Restart failed: " + err, Toast.LENGTH_LONG).show();
                showRecoveryDialog("Local Server", err, null);
            }
        }, 400);
    }

    private void performRemoteRestart(ServerCardHolder holder) {
        Context context = getContext();
        if (context == null || holder.profile == null) return;
        holder.restarting = true;
        holder.restartButton.setEnabled(false);
        holder.restartButton.setText("Restarting…");
        holder.statusPill.setText("Restarting…");
        holder.statusPill.setTextColor(context.getColor(R.color.home_accent));
        updateRestartStatusView(holder, true, "Sending authenticated HTTPS restart request…",
                holder.lastRestartAtMillis, true, "");

        final ServerProfile profile = holder.profile;
        new Thread(() -> {
            try {
                RemoteApiClient.RemoteRestartStatus initial = RemoteApiClient.restartServer(profile);
                handler.post(() -> {
                    if (!isAdded() || refs == null) return;
                    updateRestartStatusView(holder, true,
                            initial.progressMessage.isEmpty()
                                    ? "Restarting remote server; waiting to reconnect…"
                                    : initial.progressMessage,
                            holder.lastRestartAtMillis, true, "");
                });

                RemoteApiClient.RemoteRestartStatus reconnected = RemoteApiClient.awaitReconnect(
                        profile, 25_000L, 1_000L, (phase, detail) -> handler.post(() -> {
                            if (!isAdded() || refs == null) return;
                            updateRestartStatusView(holder, true, detail,
                                    holder.lastRestartAtMillis, true, "");
                        }));

                handler.post(() -> {
                    if (!isAdded() || getContext() == null || refs == null) return;
                    holder.restarting = false;
                    holder.restartButton.setEnabled(true);
                    holder.restartButton.setText("Restart Server");
                    long completedAt = reconnected.lastRestartCompletedMillis > 0
                            ? reconnected.lastRestartCompletedMillis : System.currentTimeMillis();
                    holder.lastRestartAtMillis = completedAt;
                    updateRestartStatusView(holder, false, "Restarted and reconnected",
                            completedAt, true, "");
                    Toast.makeText(getContext(),
                            profile.name + " restarted and reconnected", Toast.LENGTH_SHORT).show();
                    pollRemote(holder, null);
                });
            } catch (RemoteApiClient.ApiException e) {
                String msg = e.getMessage() == null ? "Remote restart failed" : e.getMessage();
                handler.post(() -> {
                    if (!isAdded() || getContext() == null || refs == null) return;
                    holder.restarting = false;
                    holder.restartButton.setEnabled(true);
                    holder.restartButton.setText("Restart Server");
                    updateRestartStatusView(holder, false, "",
                            holder.lastRestartAtMillis, false, msg);
                    Toast.makeText(getContext(), "Restart failed: " + msg, Toast.LENGTH_LONG).show();
                    showRecoveryDialog(profile.name, msg, () -> retryReconnect(holder));
                });
            }
        }).start();
    }

    private void retryReconnect(ServerCardHolder holder) {
        Context context = getContext();
        if (context == null || holder.profile == null || holder.restarting) return;
        holder.restarting = true;
        holder.restartButton.setEnabled(false);
        holder.restartButton.setText("Reconnecting…");
        updateRestartStatusView(holder, true, "Retrying connection…",
                holder.lastRestartAtMillis, true, "");
        final ServerProfile profile = holder.profile;
        new Thread(() -> {
            try {
                RemoteApiClient.RemoteRestartStatus reconnected = RemoteApiClient.awaitReconnect(
                        profile, 20_000L, 1_000L, (phase, detail) -> handler.post(() -> {
                            if (!isAdded() || refs == null) return;
                            updateRestartStatusView(holder, true, detail,
                                    holder.lastRestartAtMillis, true, "");
                        }));
                handler.post(() -> {
                    if (!isAdded() || getContext() == null || refs == null) return;
                    holder.restarting = false;
                    holder.restartButton.setEnabled(true);
                    holder.restartButton.setText("Restart Server");
                    long completedAt = reconnected.lastRestartCompletedMillis > 0
                            ? reconnected.lastRestartCompletedMillis : System.currentTimeMillis();
                    holder.lastRestartAtMillis = completedAt;
                    updateRestartStatusView(holder, false, "Reconnected", completedAt, true, "");
                    Toast.makeText(getContext(), profile.name + " is back online", Toast.LENGTH_SHORT).show();
                    pollRemote(holder, null);
                });
            } catch (RemoteApiClient.ApiException e) {
                String msg = e.getMessage() == null ? "Could not reconnect" : e.getMessage();
                handler.post(() -> {
                    if (!isAdded() || getContext() == null || refs == null) return;
                    holder.restarting = false;
                    holder.restartButton.setEnabled(true);
                    holder.restartButton.setText("Restart Server");
                    updateRestartStatusView(holder, false, "", holder.lastRestartAtMillis, false, msg);
                    showRecoveryDialog(profile.name, msg, () -> retryReconnect(holder));
                });
            }
        }).start();
    }

    private void updateRestartStatusView(ServerCardHolder holder, boolean inProgress, String progress,
                                         long lastRestartAt, boolean lastSuccess, String lastError) {
        if (holder.restartStatusText == null) return;
        Context context = getContext();
        if (context == null) return;
        if (inProgress) {
            holder.restartStatusText.setVisibility(View.VISIBLE);
            holder.restartStatusText.setTextColor(context.getColor(R.color.home_accent));
            holder.restartStatusText.setText(progress == null || progress.isEmpty()
                    ? "Restart in progress…" : progress);
            return;
        }
        if (lastError != null && !lastError.isEmpty() && !lastSuccess) {
            holder.restartStatusText.setVisibility(View.VISIBLE);
            holder.restartStatusText.setTextColor(context.getColor(R.color.offline_red));
            StringBuilder sb = new StringBuilder("Last restart failed: ").append(lastError);
            if (lastRestartAt > 0) {
                sb.append(" (").append(DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(lastRestartAt))).append(")");
            }
            holder.restartStatusText.setText(sb.toString());
            return;
        }
        if (lastRestartAt > 0) {
            holder.restartStatusText.setVisibility(View.VISIBLE);
            holder.restartStatusText.setTextColor(context.getColor(R.color.home_text_secondary));
            holder.restartStatusText.setText("Last restart: "
                    + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(lastRestartAt)));
            return;
        }
        holder.restartStatusText.setVisibility(View.GONE);
    }

    private void showRecoveryDialog(String serverName, String error, Runnable retryAction) {
        Context context = getContext();
        if (context == null) return;
        String recovery = error + "\n\nRecovery steps:\n"
                + "• Check that both devices are on the same network/Wi-Fi.\n"
                + "• Verify the target device's IP, HTTPS port, and admin credentials.\n"
                + "• Open PhoneServer on the target device and check Watchdog Dashboard.";
        AlertDialog.Builder builder = new AlertDialog.Builder(context)
                .setTitle(serverName + " recovery needed")
                .setMessage(recovery)
                .setNegativeButton("Close", null);
        if (retryAction != null) {
            builder.setPositiveButton("Retry Reconnect", (d, w) -> retryAction.run());
        }
        builder.show();
    }
}
