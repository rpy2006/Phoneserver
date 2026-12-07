package com.yadaventerprise.phoneserver.ui.system;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.monitor.ResourceHistoryStore;
import com.yadaventerprise.phoneserver.data.monitor.ResourceMonitor;
import com.yadaventerprise.phoneserver.data.monitor.ResourceMonitorSettings;
import com.yadaventerprise.phoneserver.data.monitor.ResourceMonitorSettingsStore;
import com.yadaventerprise.phoneserver.data.monitor.ResourceSample;
import com.yadaventerprise.phoneserver.data.stats.ServerStats;
import com.yadaventerprise.phoneserver.service.SystemNotifier;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class ResourceMonitorActivity extends AppCompatActivity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView cpuValue, cpuDetail, ramValue, ramDetail, storageValue, storageDetail;
    private TextView batteryValue, batteryDetail, networkValue, networkDetail, historyText, statusDetail;
    private SparklineView cpuChart, ramChart, storageChart, networkChart;
    private EditText intervalInput, cpuWarnInput, ramWarnInput, storageWarnInput, tempWarnInput;
    private Switch notifySwitch;
    private boolean running;
    private volatile boolean sampling;
    private ResourceMonitorSettings settings;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            refreshSample();
            handler.postDelayed(this, Math.max(ResourceMonitorSettings.MIN_INTERVAL_SECONDS, settings.intervalSeconds) * 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_resource_monitor);

        cpuValue = findViewById(R.id.cpu_value);
        cpuDetail = findViewById(R.id.cpu_detail);
        ramValue = findViewById(R.id.ram_value);
        ramDetail = findViewById(R.id.ram_detail);
        storageValue = findViewById(R.id.storage_value);
        storageDetail = findViewById(R.id.storage_detail);
        batteryValue = findViewById(R.id.battery_value);
        batteryDetail = findViewById(R.id.battery_detail);
        networkValue = findViewById(R.id.network_value);
        networkDetail = findViewById(R.id.network_detail);
        historyText = findViewById(R.id.history_text);
        statusDetail = findViewById(R.id.status_detail);
        cpuChart = findViewById(R.id.cpu_chart);
        ramChart = findViewById(R.id.ram_chart);
        storageChart = findViewById(R.id.storage_chart);
        networkChart = findViewById(R.id.network_chart);
        intervalInput = findViewById(R.id.input_interval);
        cpuWarnInput = findViewById(R.id.input_cpu_warn);
        ramWarnInput = findViewById(R.id.input_ram_warn);
        storageWarnInput = findViewById(R.id.input_storage_warn);
        tempWarnInput = findViewById(R.id.input_temp_warn);
        notifySwitch = findViewById(R.id.switch_notify_thresholds);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.refresh_button).setOnClickListener(v -> refreshSample());
        findViewById(R.id.save_button).setOnClickListener(v -> saveSettings());
        findViewById(R.id.clear_history_button).setOnClickListener(v -> clearHistory());
    }

    @Override
    protected void onResume() {
        super.onResume();
        running = true;
        loadSettings();
        loadHistory();
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        running = false;
        handler.removeCallbacks(tick);
        super.onPause();
    }

    private void loadSettings() {
        new Thread(() -> {
            ResourceMonitorSettings loaded = ResourceMonitorSettingsStore.get(getApplicationContext()).get();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                settings = loaded;
                intervalInput.setText(String.valueOf(settings.intervalSeconds));
                cpuWarnInput.setText(String.valueOf(settings.cpuWarnPercent));
                ramWarnInput.setText(String.valueOf(settings.ramWarnPercent));
                storageWarnInput.setText(String.valueOf(settings.storageWarnPercent));
                tempWarnInput.setText(String.format(Locale.US, "%.0f", settings.batteryTempWarnC));
                notifySwitch.setChecked(settings.notifyOnThreshold);
            });
        }).start();
    }

    private void saveSettings() {
        int interval = parseInt(intervalInput, ResourceMonitorSettings.MIN_INTERVAL_SECONDS, ResourceMonitorSettings.MAX_INTERVAL_SECONDS, "Interval");
        int cpuWarn = parseInt(cpuWarnInput, 50, 100, "CPU warning");
        int ramWarn = parseInt(ramWarnInput, 50, 100, "RAM warning");
        int storageWarn = parseInt(storageWarnInput, 50, 100, "Storage warning");
        float tempWarn = parseFloat(tempWarnInput, 35f, 70f, "Temperature warning");
        if (interval < 0 || cpuWarn < 0 || ramWarn < 0 || storageWarn < 0 || Float.isNaN(tempWarn)) return;
        ResourceMonitorSettings next = ResourceMonitorSettingsStore.get(getApplicationContext()).get();
        next.intervalSeconds = interval;
        next.cpuWarnPercent = cpuWarn;
        next.ramWarnPercent = ramWarn;
        next.storageWarnPercent = storageWarn;
        next.batteryTempWarnC = tempWarn;
        next.notifyOnThreshold = notifySwitch.isChecked();
        settings = next;
        new Thread(() -> {
            ResourceMonitorSettingsStore.get(getApplicationContext()).save(next);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                Toast.makeText(this, "Resource monitor settings saved", Toast.LENGTH_SHORT).show();
                handler.removeCallbacks(tick);
                handler.post(tick);
            });
        }).start();
    }

    private void clearHistory() {
        new Thread(() -> {
            ResourceHistoryStore.get(getApplicationContext()).clear();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                historyText.setText("No history yet.");
                cpuChart.setData(new ArrayList<Float>(), 100f, 0xFF2E7D32);
                ramChart.setData(new ArrayList<Float>(), 100f, 0xFF2E7D32);
                storageChart.setData(new ArrayList<Float>(), 100f, 0xFF2E7D32);
                networkChart.setData(new ArrayList<Float>(), 1f, 0xFF2E7D32);
                Toast.makeText(this, "History cleared", Toast.LENGTH_SHORT).show();
            });
        }).start();
    }

    private void loadHistory() {
        new Thread(() -> {
            final List<ResourceSample> history = ResourceHistoryStore.get(getApplicationContext()).list(60);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                bindHistory(history);
            });
        }).start();
    }

    private void refreshSample() {
        if (sampling) return;
        sampling = true;
        if (settings == null) settings = ResourceMonitorSettingsStore.get(getApplicationContext()).get();
        final ResourceMonitorSettings s = settings;
        new Thread(() -> {
            try {
                final ResourceSample sample = ResourceMonitor.sample(getApplicationContext());
                ResourceHistoryStore.get(getApplicationContext()).append(sample, ResourceMonitorSettings.MAX_HISTORY);
                final List<ResourceSample> history = ResourceHistoryStore.get(getApplicationContext()).list(60);
                maybeWarn(sample, s);
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    bindSample(sample);
                    bindHistory(history);
                });
            } finally {
                sampling = false;
            }
        }).start();
    }

    private void bindSample(ResourceSample s) {
        cpuValue.setText(s.cpuPercent + "%");
        String load = s.cpuLoad1m >= 0 ? String.format(Locale.US, "%.2f", s.cpuLoad1m) : "n/a";
        cpuDetail.setText("Load (1m): " + load + "\nApp/process sampling: " + (s.cpuPercent >= 0 ? "available" : "unavailable"));

        ramValue.setText(s.ramPercent + "%");
        ramDetail.setText("Used: " + ResourceMonitor.formatBytes(s.ramUsedBytes)
                + " / " + ResourceMonitor.formatBytes(s.ramTotalBytes)
                + "\nAvailable: " + ResourceMonitor.formatBytes(s.ramAvailableBytes)
                + " · App memory: " + ResourceMonitor.formatBytes(s.appMemoryBytes));

        storageValue.setText(s.storagePercent + "%");
        storageDetail.setText("Available: " + ResourceMonitor.formatBytes(s.storageAvailableBytes)
                + " / " + ResourceMonitor.formatBytes(s.storageTotalBytes)
                + "\nPhoneServer data: " + ResourceMonitor.formatBytes(s.phoneServerBytes)
                + "\nUsed: " + ResourceMonitor.formatBytes(s.storageUsedBytes));

        String batteryPct = s.batteryPercent >= 0 ? s.batteryPercent + "%" : "Unavailable";
        batteryValue.setText(batteryPct);
        String temp = Float.isNaN(s.batteryTempC) ? "Unavailable" : String.format(Locale.US, "%.1f°C", s.batteryTempC);
        batteryDetail.setText("Charging: " + (s.charging ? "Yes" : "No")
                + "\nTemperature: " + temp
                + "\nThermal status: " + (s.thermalStatus == null ? "Unavailable" : s.thermalStatus));

        networkValue.setText(s.connected ? s.networkType : "Offline");
        networkDetail.setText("Down: " + ResourceMonitor.formatRate(s.rxBps)
                + " · Up: " + ResourceMonitor.formatRate(s.txBps)
                + "\nTotal: " + ResourceMonitor.formatBytes(s.rxBytes) + " down / " + ResourceMonitor.formatBytes(s.txBytes) + " up"
                + "\nActive server clients: " + (s.activeConnections < 0 ? "Unavailable" : String.valueOf(s.activeConnections))
                + "\nConnectivity: " + (s.connected ? "Connected" : "Disconnected"));

        statusDetail.setText("Last updated " + formatTime(s.time) + " · auto-refresh " + settings.intervalSeconds + "s");
    }

    private void bindHistory(List<ResourceSample> history) {
        ArrayList<Float> cpu = new ArrayList<Float>();
        ArrayList<Float> ram = new ArrayList<Float>();
        ArrayList<Float> storage = new ArrayList<Float>();
        ArrayList<Float> net = new ArrayList<Float>();
        float maxNet = 1f;
        for (ResourceSample s : history) {
            cpu.add((float) s.cpuPercent);
            ram.add((float) s.ramPercent);
            storage.add((float) s.storagePercent);
            float n = (float) ((Math.max(0, s.rxBps) + Math.max(0, s.txBps)) / 1024L); // KB/s
            net.add(n);
            if (n > maxNet) maxNet = n;
        }
        int accent = 0xFF2F6A45;
        cpuChart.setData(cpu, 100f, accent);
        ramChart.setData(ram, 100f, accent);
        storageChart.setData(storage, 100f, accent);
        networkChart.setData(net, maxNet, accent);

        if (history.isEmpty()) {
            historyText.setText("No history yet.");
            return;
        }
        StringBuilder b = new StringBuilder();
        int start = Math.max(0, history.size() - 10);
        for (int i = history.size() - 1; i >= start; i--) {
            ResourceSample s = history.get(i);
            b.append(formatTime(s.time))
                    .append(" · CPU ").append(s.cpuPercent).append("%")
                    .append(" · RAM ").append(s.ramPercent).append("%")
                    .append(" · Storage ").append(s.storagePercent).append("%")
                    .append(" · ↓").append(ServerStats.formatBytes(s.rxBps)).append("/s")
                    .append(" ↑").append(ServerStats.formatBytes(s.txBps)).append("/s");
            if (i != start) b.append("\n");
        }
        historyText.setText(b.toString());
    }

    private void maybeWarn(ResourceSample s, ResourceMonitorSettings cfg) {
        if (cfg == null || !cfg.notifyOnThreshold) return;
        if (s.cpuPercent >= cfg.cpuWarnPercent) {
            SystemNotifier.resourceThreshold(getApplicationContext(), "High CPU usage",
                    "CPU usage is " + s.cpuPercent + "% (threshold " + cfg.cpuWarnPercent + "%).");
        }
        if (s.ramPercent >= cfg.ramWarnPercent) {
            SystemNotifier.resourceThreshold(getApplicationContext(), "High RAM usage",
                    "RAM usage is " + s.ramPercent + "% (threshold " + cfg.ramWarnPercent + "%).");
        }
        if (s.storagePercent >= cfg.storageWarnPercent) {
            SystemNotifier.resourceThreshold(getApplicationContext(), "Storage almost full",
                    "Storage usage is " + s.storagePercent + "% (threshold " + cfg.storageWarnPercent + "%).");
        }
        if (!Float.isNaN(s.batteryTempC) && s.batteryTempC >= cfg.batteryTempWarnC) {
            SystemNotifier.resourceThreshold(getApplicationContext(), "High battery temperature",
                    "Battery temperature is " + String.format(Locale.US, "%.1f°C", s.batteryTempC)
                            + " (threshold " + String.format(Locale.US, "%.0f°C", cfg.batteryTempWarnC) + ").");
        }
    }

    private int parseInt(EditText input, int min, int max, String label) {
        try {
            int v = Integer.parseInt(input.getText().toString().trim());
            if (v >= min && v <= max) return v;
        } catch (Exception ignored) {
        }
        input.setError(label + " must be " + min + "–" + max);
        return -1;
    }

    private float parseFloat(EditText input, float min, float max, String label) {
        try {
            float v = Float.parseFloat(input.getText().toString().trim());
            if (v >= min && v <= max) return v;
        } catch (Exception ignored) {
        }
        input.setError(label + " must be " + min + "–" + max);
        return Float.NaN;
    }

    private static String formatTime(long millis) {
        if (millis <= 0) return "never";
        return DateFormat.getTimeInstance(DateFormat.MEDIUM).format(new Date(millis));
    }
}
