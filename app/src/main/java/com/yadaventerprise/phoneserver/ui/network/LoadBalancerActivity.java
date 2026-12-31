package com.yadaventerprise.phoneserver.ui.network;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerConfig;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerNode;
import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerStore;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import com.yadaventerprise.phoneserver.network.http.LoadBalancerGateway;
import com.yadaventerprise.phoneserver.ui.dashboard.LoadBalancerDistributionChart;
import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Operator UI for the in-process load-balancing gateway: policy, allowed
 * hosts, timeouts, health thresholds, registered nodes and failover state.
 * Every number shown is read from the real {@link LoadBalancerStore},
 * {@link LoadBalancerStats} and authenticated node probes.
 */
public class LoadBalancerActivity extends AppCompatActivity {

    private static final long REFRESH_INTERVAL_MS = 5000L;
    private static final String[] POLICIES = {
            "Round robin", "Least connections", "Weighted", "Load aware (CPU/RAM/connections)"
    };
    private static final String[] POLICY_KEYS = {
            LoadBalancerConfig.POLICY_ROUND_ROBIN,
            LoadBalancerConfig.POLICY_LEAST_CONNECTIONS,
            LoadBalancerConfig.POLICY_WEIGHTED,
            LoadBalancerConfig.POLICY_LOAD_AWARE
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "LoadBalancerUI");
        t.setDaemon(true);
        return t;
    });
    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, REFRESH_INTERVAL_MS);
        }
    };

    private LoadBalancerStore store;
    private TextView statusText;
    private TextView summaryText;
    private TextView allowedHint;
    private Button toggleButton;
    private LoadBalancerDistributionChart chart;
    private Spinner policySpinner;
    private EditText allowedHostsInput;
    private EditText healthIntervalInput;
    private EditText failureThresholdInput;
    private EditText connectTimeoutInput;
    private EditText readTimeoutInput;
    private EditText maxRetriesInput;
    private EditText maxConnectionsInput;
    private CheckBox secureCheck;
    private EditText fingerprintInput;
    private CheckBox localEnabledCheck;
    private LinearLayout nodesContainer;
    private TextView nodesEmptyText;
    private LinearLayout alertsContainer;
    private TextView alertsEmptyText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_load_balancer);
        store = LoadBalancerStore.get(getApplicationContext());

        statusText = findViewById(R.id.lb_gateway_status);
        summaryText = findViewById(R.id.lb_summary_text);
        allowedHint = findViewById(R.id.lb_allowed_hosts_hint);
        toggleButton = findViewById(R.id.lb_toggle_button);
        chart = findViewById(R.id.lb_distribution_chart);
        policySpinner = findViewById(R.id.lb_policy_spinner);
        allowedHostsInput = findViewById(R.id.lb_allowed_hosts_input);
        healthIntervalInput = findViewById(R.id.lb_health_interval_input);
        failureThresholdInput = findViewById(R.id.lb_failure_threshold_input);
        connectTimeoutInput = findViewById(R.id.lb_connect_timeout_input);
        readTimeoutInput = findViewById(R.id.lb_read_timeout_input);
        maxRetriesInput = findViewById(R.id.lb_max_retries_input);
        maxConnectionsInput = findViewById(R.id.lb_max_connections_input);
        secureCheck = findViewById(R.id.lb_node_secure_check);
        fingerprintInput = findViewById(R.id.lb_node_fingerprint_input);
        localEnabledCheck = findViewById(R.id.lb_local_enabled_check);
        nodesContainer = findViewById(R.id.lb_nodes_container);
        nodesEmptyText = findViewById(R.id.lb_nodes_empty_text);
        alertsContainer = findViewById(R.id.lb_alerts_container);
        alertsEmptyText = findViewById(R.id.lb_alerts_empty_text);

        policySpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, POLICIES));
        secureCheck.setOnCheckedChangeListener((button, checked) ->
                fingerprintInput.setVisibility(checked ? android.view.View.VISIBLE : android.view.View.GONE));

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.refresh_button).setOnClickListener(v -> triggerProbeAndRefresh());
        toggleButton.setOnClickListener(v -> toggleGateway());
        findViewById(R.id.lb_use_lan_button).setOnClickListener(v -> allowLocalLanHost());
        findViewById(R.id.lb_save_config_button).setOnClickListener(v -> saveConfig());
        findViewById(R.id.lb_generate_secret_button).setOnClickListener(v ->
                ((EditText) findViewById(R.id.lb_node_secret_input))
                        .setText(LoadBalancerStore.generateSecret()));
        findViewById(R.id.lb_add_node_button).setOnClickListener(v -> addNode());
        findViewById(R.id.lb_local_secret_button).setOnClickListener(v -> configureLocalSecret());
        localEnabledCheck.setOnCheckedChangeListener((button, checked) -> {
            LoadBalancerConfig config = store.config();
            config.localNodeEnabled = checked;
            if (checked && config.nodeId.isEmpty()) {
                config.nodeId = "phone-" + StorageLayout.generateId();
            }
            store.saveConfig(config);
            LoadBalancerGateway.get().syncConfig(store);
            toast(checked ? "This device can now accept authenticated probes"
                    : "Gateway probes to this device disabled");
            if (checked && !store.hasLocalNodeSecret()) configureLocalSecret();
        });

        populateConfigFields();
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(poll);
        poll.run();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(poll);
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void populateConfigFields() {
        LoadBalancerConfig config = store.config();
        policySpinner.setSelection(policyIndex(config.policy));
        allowedHostsInput.setText(TextUtils.join(", ", config.allowedHosts));
        healthIntervalInput.setText(String.valueOf(config.healthIntervalMs / 1000L));
        failureThresholdInput.setText(String.valueOf(config.failureThreshold));
        connectTimeoutInput.setText(String.valueOf(config.connectTimeoutMs));
        readTimeoutInput.setText(String.valueOf(config.readTimeoutMs));
        maxRetriesInput.setText(String.valueOf(config.maxRetries));
        maxConnectionsInput.setText(String.valueOf(config.maxActiveConnections));
        localEnabledCheck.setChecked(config.localNodeEnabled);
    }

    private static int policyIndex(String policy) {
        for (int i = 0; i < POLICY_KEYS.length; i++) {
            if (POLICY_KEYS[i].equals(policy)) return i;
        }
        return 0;
    }

    private void saveConfig() {
        LoadBalancerConfig config = store.config();
        config.policy = POLICY_KEYS[Math.max(0, policySpinner.getSelectedItemPosition())];
        List<String> hosts = new ArrayList<>();
        String raw = allowedHostsInput.getText().toString();
        int rejected = 0;
        for (String part : raw.split(",")) {
            String clean = LoadBalancerConfig.normalizeHost(part.trim());
            if (clean == null) {
                if (!part.trim().isEmpty()) rejected++;
            } else if (!hosts.contains(clean)) {
                hosts.add(clean);
            }
        }
        config.allowedHosts = hosts;
        try {
            config.healthIntervalMs = Math.max(LoadBalancerConfig.MIN_HEALTH_INTERVAL_MS,
                    Long.parseLong(healthIntervalInput.getText().toString().trim()) * 1000L);
            config.failureThreshold = Integer.parseInt(failureThresholdInput.getText().toString().trim());
            config.connectTimeoutMs = Integer.parseInt(connectTimeoutInput.getText().toString().trim());
            config.readTimeoutMs = Integer.parseInt(readTimeoutInput.getText().toString().trim());
            config.maxRetries = Integer.parseInt(maxRetriesInput.getText().toString().trim());
            config.maxActiveConnections = Integer.parseInt(maxConnectionsInput.getText().toString().trim());
        } catch (NumberFormatException e) {
            toast("Enter numeric values for timing and limit fields");
            return;
        }
        LoadBalancerConfig saved = LoadBalancerConfig.fromJson(config.toJson());
        store.saveConfig(saved);
        LoadBalancerGateway.get().syncConfig(store);
        populateConfigFields();
        toast(rejected == 0 ? "Routing settings saved"
                : "Routing settings saved; " + rejected + " invalid host(s) ignored");
        refresh();
    }

    private void toggleGateway() {
        LoadBalancerConfig config = store.config();
        config.gatewayEnabled = !config.gatewayEnabled;
        store.saveConfig(config);
        LoadBalancerGateway gateway = LoadBalancerGateway.get();
        gateway.syncConfig(store);
        if (config.gatewayEnabled && config.allowedHosts.isEmpty()) {
            toast("Gateway enabled, but no allowed hosts yet — traffic is not proxied");
        } else if (config.gatewayEnabled) {
            toast("Gateway enabled");
        } else {
            toast("Gateway stopped");
        }
        refresh();
    }

    private void allowLocalLanHost() {
        String ip = NetworkUtils.getLocalIpAddress();
        if (ip == null || ip.isEmpty()) {
            toast("No active LAN IPv4 address detected");
            return;
        }
        String host = LoadBalancerConfig.normalizeHost(ip);
        if (host == null) {
            toast("Local address is not a valid LAN host");
            return;
        }
        LoadBalancerConfig config = store.config();
        if (!config.allowedHosts.contains(host)) {
            config.allowedHosts.add(host);
            store.saveConfig(config);
            LoadBalancerGateway.get().syncConfig(store);
        }
        populateConfigFields();
        toast("Allowed Host: " + host);
        refresh();
    }

    private void addNode() {
        LoadBalancerNode node = new LoadBalancerNode();
        node.id = "node-" + StorageLayout.generateId();
        node.name = ((EditText) findViewById(R.id.lb_node_name_input)).getText().toString().trim();
        node.host = ((EditText) findViewById(R.id.lb_node_host_input)).getText().toString().trim();
        node.port = parseIntOrDefault(((EditText) findViewById(R.id.lb_node_port_input))
                .getText().toString(), 8080);
        node.weight = parseIntOrDefault(((EditText) findViewById(R.id.lb_node_weight_input))
                .getText().toString(), 1);
        node.secure = secureCheck.isChecked();
        node.certFingerprint = fingerprintInput.getText().toString().trim();
        String secret = ((EditText) findViewById(R.id.lb_node_secret_input)).getText().toString().trim();
        String error = store.addNode(node, secret);
        if (error != null) {
            toast(error);
            return;
        }
        ((EditText) findViewById(R.id.lb_node_name_input)).setText("");
        ((EditText) findViewById(R.id.lb_node_host_input)).setText("");
        ((EditText) findViewById(R.id.lb_node_secret_input)).setText("");
        LoadBalancerGateway.get().syncConfig(store);
        toast("Node registered; probing its health endpoint");
        triggerProbeAndRefresh();
    }

    private void configureLocalSecret() {
        EditText input = new EditText(this);
        input.setHint("Paste gateway node secret (16+ characters)");
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(28, 12, 28, 4);
        box.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("Local node secret")
                .setMessage("Enter the secret generated on the gateway, or create a new one here and paste it into the gateway's node form.")
                .setView(box)
                .setPositiveButton("Generate", (dialog, which) -> {
                    String secret = LoadBalancerStore.generateSecret();
                    String error = store.setLocalNodeSecret(secret);
                    if (error != null) {
                        toast(error);
                        return;
                    }
                    showOneTimeSecret("Local node secret", secret);
                    refresh();
                })
                .setNegativeButton("Use entered secret", (dialog, which) -> {
                    String error = store.setLocalNodeSecret(input.getText().toString());
                    if (error != null) {
                        toast(error);
                    } else {
                        toast("Local node secret saved as SHA-256 hash");
                        refresh();
                    }
                })
                .setNeutralButton("Cancel", null)
                .show();
    }

    private void showOneTimeSecret(String title, String secret) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(28, 8, 28, 4);
        TextView text = new TextView(this);
        text.setText(secret);
        text.setTextIsSelectable(true);
        text.setTextColor(ContextCompat.getColor(this, R.color.home_text_primary));
        text.setTextSize(15f);
        box.addView(text);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage("Shown once. Copy it to the other PhoneServer now; it is not readable from this device again.")
                .setView(box)
                .setPositiveButton("Copy", (dialog, which) -> {
                    ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(ClipData.newPlainText("PhoneServer cluster secret", secret));
                        toast("Secret copied");
                    }
                })
                .setNegativeButton("Done", null)
                .show();
    }

    private void triggerProbeAndRefresh() {
        worker.execute(() -> {
            LoadBalancerGateway.get().checkAllNodes();
            runOnUiThread(this::refresh);
        });
    }

    private void refresh() {
        LoadBalancerGateway gateway = LoadBalancerGateway.get();
        JSONObject snapshot = gateway.snapshot(store);
        boolean enabled = snapshot.optBoolean("gatewayEnabled", false);
        boolean running = snapshot.optBoolean("gatewayRunning", false);
        JSONArray hosts = snapshot.optJSONArray("allowedHosts");
        int hostCount = hosts == null ? 0 : hosts.length();
        statusText.setText(running ? "Gateway running · " + snapshot.optString("policy")
                : (enabled ? "Gateway enabled, server offline" : "Gateway stopped"));
        JSONArray stats = snapshot.optJSONArray("distribution");
        long requests = 0, bytesIn = 0, bytesOut = 0;
        JSONObject totals = snapshot.optJSONObject("stats");
        if (totals != null) {
            requests = totals.optLong("requestsTotal", 0);
            bytesIn = totals.optLong("bytesIn", 0);
            bytesOut = totals.optLong("bytesOut", 0);
        }
        summaryText.setText(String.format(Locale.US,
                "%d nodes (%d healthy, %d unhealthy) · %d requests · %d active · %.1f MB in / %.1f MB out",
                snapshot.optInt("totalNodes", 0), snapshot.optInt("healthyNodes", 0),
                snapshot.optInt("unhealthyNodes", 0), requests,
                totals == null ? 0 : totals.optInt("activeConnections", 0),
                bytesIn / (1024d * 1024d), bytesOut / (1024d * 1024d)));
        allowedHint.setText(hostCount == 0
                ? "Allowed hosts: none. Add this device's LAN address before enabling traffic."
                : "Allowed hosts (" + hostCount + "): " + allowedHostsText(hosts));
        toggleButton.setText(enabled ? "Stop gateway" : "Start gateway");

        List<LoadBalancerDistributionChart.Entry> entries = new ArrayList<>();
        if (stats != null) {
            for (int i = 0; i < stats.length(); i++) {
                JSONObject entry = stats.optJSONObject(i);
                if (entry == null) continue;
                boolean healthy = false;
                JSONArray nodes = snapshot.optJSONArray("nodes");
                for (int j = 0; j < nodes.length(); j++) {
                    JSONObject n = nodes.optJSONObject(j);
                    if (n != null && n.optString("id").equals(entry.optString("id"))) {
                        healthy = LoadBalancerNode.HEALTHY.equals(n.optString("healthStatus"));
                        break;
                    }
                }
                entries.add(new LoadBalancerDistributionChart.Entry(
                        entry.optString("name"), entry.optLong("requests", 0), healthy));
            }
        }
        chart.setEntries(entries);
        renderNodes(snapshot.optJSONArray("nodes"));
        renderAlerts(totals == null ? null : totals.optJSONArray("alerts"));
    }

    private static String allowedHostsText(JSONArray hosts) {
        List<String> values = new ArrayList<>();
        for (int i = 0; i < hosts.length(); i++) values.add(hosts.optString(i, ""));
        return TextUtils.join(", ", values);
    }

    private void renderNodes(JSONArray nodes) {
        nodesContainer.removeAllViews();
        if (nodes == null || nodes.length() == 0) {
            nodesEmptyText.setVisibility(android.view.View.VISIBLE);
            return;
        }
        nodesEmptyText.setVisibility(android.view.View.GONE);
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject j = nodes.optJSONObject(i);
            if (j == null) continue;
            String id = j.optString("id", "");
            String status = j.optString("healthStatus", LoadBalancerNode.CHECKING);
            String line = j.optString("name", "Node") + " · " + status
                    + '\n' + j.optString("host", "") + ':' + j.optInt("port", 8080)
                    + (j.optBoolean("secure", false) ? " (HTTPS)" : "")
                    + " · weight " + j.optInt("weight", 1);
            line += String.format(Locale.US,
                    "\nCPU %d%% · RAM %d%% · %d conn · %d ms · %d requests · %d failures",
                    j.optInt("cpuPercent", -1), j.optInt("ramPercent", -1),
                    j.optInt("activeConnections", -1), j.optInt("responseTimeMs", -1),
                    j.optLong("requestCount", -1), j.optInt("consecutiveFailures", 0));
            if (!j.optString("lastError", "").isEmpty()) {
                line += "\nLast error: " + j.optString("lastError", "");
            }
            TextView info = new TextView(this);
            info.setText(line);
            info.setTextColor(ContextCompat.getColor(this,
                    LoadBalancerNode.HEALTHY.equals(status)
                            ? R.color.home_text_primary : R.color.status_amber));
            info.setTextSize(13f);
            info.setPadding(0, 6, 0, 4);
            nodesContainer.addView(info);

            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setGravity(Gravity.START);
            actions.addView(actionButton(j.optBoolean("enabled", true) ? "Disable" : "Enable", id, "enable"));
            actions.addView(actionButton("Reconnect", id, "reconnect"));
            actions.addView(actionButton("Rotate key", id, "rotate_secret"));
            actions.addView(actionButton("Weight +1", id, "weight_up"));
            actions.addView(actionButton("Remove", id, "remove"));
            nodesContainer.addView(actions);
        }
    }

    private Button actionButton(String label, String id, String action) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(12f);
        button.setPadding(10, 4, 10, 4);
        button.setOnClickListener(v -> performNodeAction(id, action));
        return button;
    }

    private void performNodeAction(String id, String action) {
        if ("remove".equals(action)) {
            store.removeNode(id);
            LoadBalancerGateway.get().syncConfig(store);
            toast("Node removed");
            refresh();
            return;
        }
        if ("reconnect".equals(action)) {
            worker.execute(() -> {
                LoadBalancerGateway.get().reconnect(id);
                runOnUiThread(this::refresh);
            });
            toast("Probing node now");
            return;
        }
        if ("rotate_secret".equals(action)) {
            String secret = LoadBalancerStore.generateSecret();
            String error = store.setNodeSecret(id, secret);
            if (error != null) {
                toast(error);
                return;
            }
            showOneTimeSecret("Rotated node key", secret);
            worker.execute(() -> {
                LoadBalancerGateway.get().reconnect(id);
                runOnUiThread(this::refresh);
            });
            return;
        }
        LoadBalancerNode node = store.findNode(id);
        if (node == null) return;
        if ("enable".equals(action)) {
            node.enabled = !node.enabled;
            if (!node.enabled) node.healthStatus = LoadBalancerNode.DISABLED;
            String error = store.updateNode(node);
            if (error != null) {
                toast(error);
                return;
            }
            LoadBalancerGateway.get().syncConfig(store);
            toast(node.enabled ? "Node enabled" : "Node disabled");
            refresh();
        } else if ("weight_up".equals(action)) {
            node.weight = node.weight >= LoadBalancerNode.MAX_WEIGHT
                    ? LoadBalancerNode.MIN_WEIGHT : node.weight + 1;
            String error = store.updateNode(node);
            if (error != null) {
                toast(error);
                return;
            }
            toast("Weight set to " + node.weight);
            refresh();
        }
    }

    private void renderAlerts(JSONArray alerts) {
        alertsContainer.removeAllViews();
        if (alerts == null || alerts.length() == 0) {
            alertsEmptyText.setVisibility(android.view.View.VISIBLE);
            return;
        }
        alertsEmptyText.setVisibility(android.view.View.GONE);
        for (int i = 0; i < alerts.length(); i++) {
            JSONObject a = alerts.optJSONObject(i);
            if (a == null) continue;
            TextView row = new TextView(this);
            row.setText(a.optString("level", "info").toUpperCase(Locale.US)
                    + " · " + a.optString("message", ""));
            row.setTextColor(ContextCompat.getColor(this,
                    "error".equals(a.optString("level")) ? R.color.offline_red
                            : R.color.home_text_secondary));
            row.setTextSize(12f);
            row.setPadding(0, 4, 0, 4);
            alertsContainer.addView(row);
        }
    }

    private static int parseIntOrDefault(String raw, int fallback) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
