package com.yadaventerprise.phoneserver.ui.androidfeatures;

import android.os.Bundle;
import android.os.Handler;
import android.widget.Switch;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.system.NetworkMonitorState;
import com.yadaventerprise.phoneserver.data.system.NetworkMonitorStateStore;
import com.yadaventerprise.phoneserver.service.NetworkMonitor;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class NetworkMonitoringActivity extends AppCompatActivity {
    private final Handler handler = new Handler();
    private final Runnable refreshRunnable = new Runnable() {
        @Override public void run() { refresh(); handler.postDelayed(this, 3000); }
    };
    private Switch enabledSwitch;
    private TextView statusText;
    private TextView detailsText;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_network_monitoring);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        enabledSwitch = findViewById(R.id.switch_network_monitoring);
        statusText = findViewById(R.id.network_status_text);
        detailsText = findViewById(R.id.network_details_text);
        AutomationSettings settings = AutomationSettingsStore.get(this).get();
        enabledSwitch.setChecked(settings.networkMonitoringEnabled);
        enabledSwitch.setOnCheckedChangeListener((b, checked) -> {
            AutomationSettings s = AutomationSettingsStore.get(this).get();
            s.networkMonitoringEnabled = checked;
            AutomationSettingsStore.get(this).save(s);
            if (checked) NetworkMonitor.start(this); else NetworkMonitor.stop(this);
            refresh();
        });
    }

    @Override protected void onResume() { super.onResume(); refreshRunnable.run(); }
    @Override protected void onPause() { handler.removeCallbacks(refreshRunnable); super.onPause(); }

    private void refresh() {
        NetworkMonitorState state = NetworkMonitorStateStore.get(this).get();
        boolean registered = NetworkMonitor.isRegistered();
        statusText.setText((registered ? "Monitoring active" : "Monitoring inactive")
                + " · " + state.lastNetworkStatus + " (" + state.lastNetworkType + ")");
        StringBuilder sb = new StringBuilder();
        sb.append("Current network: ").append(NetworkMonitor.describeCurrentNetwork(this)).append('\n');
        sb.append("Callback registered: ").append(registered ? "yes" : "no").append('\n');
        sb.append("Last change: ").append(fmt(state.lastChangeMillis)).append('\n');
        sb.append("Last reconnect attempt: ").append(fmt(state.lastReconnectAttemptMillis)).append('\n');
        sb.append("Last reconnect success: ").append(fmt(state.lastReconnectSuccessMillis)).append('\n');
        sb.append("Reconnect attempts: ").append(state.reconnectAttemptCount).append('\n');
        sb.append("Reconnect failures: ").append(state.reconnectFailureCount).append('\n');
        sb.append("Paused: ").append(state.reconnectPaused ? "yes" : "no").append('\n');
        sb.append("Last error: ").append(state.lastReconnectError == null || state.lastReconnectError.isEmpty() ? "none" : state.lastReconnectError);
        sb.append("\n\nNetwork monitoring is best-effort. Android may delay or block background work in Doze, battery optimization, or OEM-restricted modes.");
        detailsText.setText(sb.toString());
    }

    private static String fmt(long ms) {
        if (ms <= 0) return "never";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(ms));
    }
}
