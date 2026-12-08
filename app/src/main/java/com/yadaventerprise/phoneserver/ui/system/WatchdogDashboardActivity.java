package com.yadaventerprise.phoneserver.ui.system;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.system.ServerRestartState;
import com.yadaventerprise.phoneserver.data.system.ServerRestartStore;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogHistoryEntry;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogHistoryStore;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogSettings;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogSettingsStore;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogState;
import com.yadaventerprise.phoneserver.data.watchdog.WatchdogStateStore;
import com.yadaventerprise.phoneserver.service.ServerRestartManager;
import com.yadaventerprise.phoneserver.service.ServerService;
import com.yadaventerprise.phoneserver.service.ServerWatchdog;
import com.yadaventerprise.phoneserver.service.WatchdogController;
import com.yadaventerprise.phoneserver.service.WatchdogRecovery;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;

public class WatchdogDashboardActivity extends AppCompatActivity {

    private TextView statusValue;
    private TextView statusDetail;
    private TextView uptimeStat;
    private TextView recoveriesStat;
    private TextView historyText;
    private Switch monitoringSwitch;
    private Switch autoRecoverySwitch;
    private Switch notifySwitch;
    private EditText intervalInput;
    private EditText maxRetriesInput;
    private boolean loading;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_watchdog_dashboard);

        statusValue = findViewById(R.id.watchdog_status_value);
        statusDetail = findViewById(R.id.watchdog_status_detail);
        uptimeStat = findViewById(R.id.stat_uptime);
        recoveriesStat = findViewById(R.id.stat_recoveries);
        historyText = findViewById(R.id.history_text);
        monitoringSwitch = findViewById(R.id.switch_monitoring);
        autoRecoverySwitch = findViewById(R.id.switch_auto_recovery);
        notifySwitch = findViewById(R.id.switch_notify_failures);
        intervalInput = findViewById(R.id.input_interval);
        maxRetriesInput = findViewById(R.id.input_max_retries);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.refresh_button).setOnClickListener(v -> refresh());
        findViewById(R.id.check_button).setOnClickListener(v -> runManualCheck());
        findViewById(R.id.restart_button).setOnClickListener(v -> restartServer());
        findViewById(R.id.save_button).setOnClickListener(v -> save());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        new Thread(() -> {
            WatchdogSettings settings = WatchdogSettingsStore.get(getApplicationContext()).get();
            WatchdogState state = WatchdogStateStore.get(getApplicationContext()).get();
            ServerRestartState restartState = ServerRestartStore.get(getApplicationContext()).get();
            List<WatchdogHistoryEntry> history = WatchdogHistoryStore.get(getApplicationContext()).list(20);
            boolean running = ServerService.isServerRunning();
            long uptime = ServerService.getUptimeMillis();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                loading = true;
                monitoringSwitch.setChecked(settings.monitoringEnabled);
                autoRecoverySwitch.setChecked(settings.autoRecoveryEnabled);
                notifySwitch.setChecked(settings.notifyFailures);
                intervalInput.setText(String.valueOf(settings.monitoringIntervalMinutes));
                maxRetriesInput.setText(String.valueOf(settings.maxRetries));
                loading = false;

                statusValue.setText(labelFor(state.status, running));
                StringBuilder detail = new StringBuilder();
                detail.append("Server: ").append(running ? "Running" : "Stopped");
                detail.append("\nWatchdog: ").append(state.status == null ? "idle" : state.status);
                if (state.lastCheckMillis > 0) detail.append("\nLast check: ").append(formatTime(state.lastCheckMillis));
                if (state.lastHealthyMillis > 0) detail.append("\nLast healthy: ").append(formatTime(state.lastHealthyMillis));
                if (state.lastLatencyMillis > 0) detail.append("\nHeartbeat latency: ").append(state.lastLatencyMillis).append(" ms");
                if (state.lastFailureMillis > 0) detail.append("\nLast failure: ").append(formatTime(state.lastFailureMillis));
                if (state.nextRetryMillis > 0) detail.append("\nNext retry: ").append(formatTime(state.nextRetryMillis));
                if (restartState.inProgress) {
                    detail.append("\nRestart status: ").append(restartState.progressMessage);
                } else if (restartState.lastRestartCompletedMillis > 0) {
                    detail.append("\nLast restart: ").append(formatTime(restartState.lastRestartCompletedMillis))
                            .append(restartState.lastRestartSuccess ? " (success)" : " (failed)");
                }
                if (state.lastMessage != null && !state.lastMessage.isEmpty()) detail.append("\n\n").append(state.lastMessage);
                if (state.lastError != null && !state.lastError.isEmpty() && !state.lastError.equals(state.lastMessage)) {
                    detail.append("\nError: ").append(state.lastError);
                }
                statusDetail.setText(detail.toString());
                uptimeStat.setText(running ? formatDuration(uptime) : "Stopped");
                recoveriesStat.setText(state.successfulRecoveries + " / " + state.failedRecoveries);
                historyText.setText(formatHistory(history));
            });
        }).start();
    }

    private void runManualCheck() {
        statusDetail.setText("Running health check…");
        new Thread(() -> {
            WatchdogController.runCheck(getApplicationContext());
            runOnUiThread(() -> {
                if (!isFinishing()) refresh();
            });
        }).start();
    }

    private void restartServer() {
        if (ServerRestartManager.isRestartInProgress(this)) {
            Toast.makeText(this, "A server restart is already in progress", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Restart PhoneServer?")
                .setMessage("PhoneServer will stop accepting new requests, finish active operations, release ports, and restart safely.")
                .setPositiveButton("Restart Server", (d, w) -> {
                    ServerRestartManager.RequestResult result = ServerRestartManager.requestRestart(
                            getApplicationContext(), "local:watchdog", "watchdog");
                    if (!result.accepted) {
                        Toast.makeText(this, result.message, Toast.LENGTH_LONG).show();
                        return;
                    }
                    ServerRestartManager.dispatchServiceRestart(getApplicationContext(), result.state);
                    Toast.makeText(this, "Safe restart initiated", Toast.LENGTH_SHORT).show();
                    statusDetail.setText("Safe restart in progress…");
                    statusDetail.postDelayed(this::refresh, 2000);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void save() {
        if (loading) return;
        int interval = parseInt(intervalInput, WatchdogSettings.MIN_INTERVAL_MINUTES,
                WatchdogSettings.MAX_INTERVAL_MINUTES, "Monitoring interval");
        if (interval < 0) return;
        int maxRetries = parseInt(maxRetriesInput, WatchdogSettings.MIN_RETRIES,
                WatchdogSettings.MAX_RETRIES, "Max recovery attempts");
        if (maxRetries < 0) return;

        WatchdogSettings settings = WatchdogSettingsStore.get(getApplicationContext()).get();
        settings.monitoringEnabled = monitoringSwitch.isChecked();
        settings.autoRecoveryEnabled = autoRecoverySwitch.isChecked();
        settings.notifyFailures = notifySwitch.isChecked();
        settings.monitoringIntervalMinutes = interval;
        settings.maxRetries = maxRetries;
        WatchdogSettingsStore.get(getApplicationContext()).save(settings);

        AutomationSettings automation = AutomationSettingsStore.get(getApplicationContext()).get();
        automation.autoRestartEnabled = settings.monitoringEnabled && settings.autoRecoveryEnabled;
        automation.watchdogIntervalMinutes = settings.monitoringIntervalMinutes;
        automation.notifyServerFailures = settings.notifyFailures;
        automation.notifyServerRecovery = settings.notifyFailures;
        AutomationSettingsStore.get(getApplicationContext()).save(automation);

        if (settings.monitoringEnabled) ServerWatchdog.scheduleNext(getApplicationContext());
        else {
            ServerWatchdog.cancel(getApplicationContext());
            WatchdogRecovery.cancel(getApplicationContext());
        }
        Toast.makeText(this, "Watchdog settings saved", Toast.LENGTH_SHORT).show();
        refresh();
    }

    private int parseInt(EditText input, int min, int max, String label) {
        try {
            int value = Integer.parseInt(input.getText().toString().trim());
            if (value >= min && value <= max) return value;
        } catch (Exception ignored) {
        }
        input.setError(label + " must be " + min + "–" + max);
        return -1;
    }

    private static String labelFor(String status, boolean running) {
        if (!running) return "Stopped";
        if (WatchdogState.STATUS_HEALTHY.equals(status)) return "Healthy";
        if (WatchdogState.STATUS_RECOVERING.equals(status)) return "Recovering";
        if (WatchdogState.STATUS_WAITING_RETRY.equals(status)) return "Waiting retry";
        if (WatchdogState.STATUS_RECOVERY_FAILED.equals(status)) return "Recovery failed";
        if (WatchdogState.STATUS_UNHEALTHY.equals(status)) return "Unhealthy";
        if (WatchdogState.STATUS_DISABLED.equals(status)) return "Monitoring off";
        return "Idle";
    }

    private static String formatTime(long millis) {
        if (millis <= 0) return "never";
        return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(new Date(millis));
    }

    private static String formatDuration(long millis) {
        long total = Math.max(0, millis) / 1000L;
        long hours = total / 3600L;
        long minutes = (total % 3600L) / 60L;
        long seconds = total % 60L;
        if (hours > 0) return hours + "h " + minutes + "m";
        if (minutes > 0) return minutes + "m " + seconds + "s";
        return seconds + "s";
    }

    private static String formatHistory(List<WatchdogHistoryEntry> entries) {
        if (entries == null || entries.isEmpty()) return "No watchdog events yet.";
        StringBuilder builder = new StringBuilder();
        for (WatchdogHistoryEntry entry : entries) {
            builder.append(formatTime(entry.time))
                    .append(" · ")
                    .append(entry.event == null ? "event" : entry.event)
                    .append(entry.success ? " ✓" : " !");
            if (entry.message != null && !entry.message.isEmpty()) {
                builder.append("\n").append(entry.message);
            }
            if (entry.error != null && !entry.error.isEmpty() && !entry.error.equals(entry.message)) {
                builder.append("\n").append(entry.error);
            }
            builder.append("\n\n");
        }
        return builder.toString().trim();
    }
}
