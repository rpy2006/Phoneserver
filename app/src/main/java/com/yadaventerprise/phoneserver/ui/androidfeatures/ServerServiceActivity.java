package com.yadaventerprise.phoneserver.ui.androidfeatures;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceState;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceStateStore;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfig;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfigStore;
import com.yadaventerprise.phoneserver.service.ForegroundStartHelper;
import com.yadaventerprise.phoneserver.service.ServerService;
import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Phase 1 control and diagnostics screen for the foreground server service. */
public class ServerServiceActivity extends AppCompatActivity {

    private static final long REFRESH_INTERVAL_MS = 3_000L;

    private final Handler handler = new Handler();
    private final Runnable refreshRunnable = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, REFRESH_INTERVAL_MS);
        }
    };

    private TextView statusText;
    private TextView detailsText;
    private TextView notificationText;
    private TextView diagnosticsText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_server_service);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        statusText = findViewById(R.id.service_status_text);
        detailsText = findViewById(R.id.service_details_text);
        notificationText = findViewById(R.id.notification_status_text);
        diagnosticsText = findViewById(R.id.diagnostics_text);

        findViewById(R.id.button_start_service).setOnClickListener(v -> {
            ForegroundStartHelper.StartResult result =
                    ForegroundStartHelper.startServer(this, true);
            if (!result.accepted) {
                Toast.makeText(this, result.error, Toast.LENGTH_LONG).show();
            }
            refresh();
        });
        findViewById(R.id.button_stop_service).setOnClickListener(v -> {
            ForegroundStartHelper.StartResult result = ForegroundStartHelper.stopServer(this);
            if (!result.accepted) {
                Toast.makeText(this, "Could not stop service: " + result.error, Toast.LENGTH_LONG).show();
            }
            refresh();
        });
        findViewById(R.id.button_restart_service).setOnClickListener(v -> {
            ForegroundStartHelper.StartResult result =
                    ForegroundStartHelper.start(this, ServerService.ACTION_RESTART, true);
            if (result.accepted) {
                Toast.makeText(this, "Restart requested", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, result.error, Toast.LENGTH_LONG).show();
            }
            refresh();
        });
        findViewById(R.id.button_notification_settings).setOnClickListener(v ->
                openNotificationSettings(this));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshRunnable.run();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refreshRunnable);
        super.onPause();
    }

    private void refresh() {
        ForegroundServiceState state = ForegroundServiceStateStore.get(this).get();
        boolean running = ServerService.isServerRunning();
        if (running) {
            statusText.setText("Running (foreground dataSync)");
        } else if (ForegroundServiceState.STATUS_FAILED.equals(state.status)) {
            statusText.setText("Needs attention");
        } else if (ForegroundServiceState.STATUS_STARTING.equals(state.status)) {
            statusText.setText("Starting…");
        } else {
            statusText.setText("Stopped");
        }

        String ip = NetworkUtils.getLocalIpAddress();
        StringBuilder details = new StringBuilder();
        details.append("Address: ").append(ip == null ? "no local Wi-Fi IP" : ip + ":" + ServerService.PORT);
        details.append('\n');
        HttpsConfig https = HttpsConfigStore.get(this).get();
        details.append("HTTPS: ").append(https.enabled
                ? (ServerService.isHttpsRunning() ? "on port " + https.port : "enabled, not running")
                : "off");
        details.append('\n');
        details.append("Active client slots: ").append(ServerService.getActiveHandlerCount());
        details.append('\n');
        details.append("Uptime: ").append(formatDuration(ServerService.getUptimeMillis()));
        detailsText.setText(details.toString());

        boolean notificationsGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
        notificationText.setText(notificationsGranted
                ? "Notifications allowed — the status notification can appear in the shade."
                : "Notifications blocked — startForeground still works, but the notification appears only in Task Manager until you allow notifications.");

        StringBuilder diag = new StringBuilder();
        diag.append("Last start attempt: ").append(formatTime(state.lastStartAttemptMillis));
        diag.append('\n');
        diag.append("Last successful start: ").append(formatTime(state.lastSuccessfulStartMillis));
        diag.append('\n');
        diag.append("Consecutive start failures: ").append(state.consecutiveStartFailures);
        diag.append('\n');
        diag.append("Background starts blocked: ").append(state.bootBlockedCount);
        if (!state.lastStartError.isEmpty()) {
            diag.append('\n').append("Last error: ").append(state.lastStartError);
        }
        diagnosticsText.setText(diag.toString());
    }

    private static String formatTime(long millis) {
        if (millis <= 0) return "never";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(millis));
    }

    private static String formatDuration(long millis) {
        if (millis <= 0) return "0m";
        long seconds = millis / 1000L;
        long hours = seconds / 3600L;
        long minutes = (seconds % 3600L) / 60L;
        return hours > 0 ? hours + "h " + minutes + "m" : Math.max(1L, minutes) + "m";
    }

    private static void openNotificationSettings(Context context) {
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName());
            } else {
                intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + context.getPackageName()));
            }
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            Toast.makeText(context, "Could not open system settings", Toast.LENGTH_SHORT).show();
        }
    }
}
