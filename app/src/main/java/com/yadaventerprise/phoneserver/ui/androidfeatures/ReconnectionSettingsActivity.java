package com.yadaventerprise.phoneserver.ui.androidfeatures;

import android.os.Bundle;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.system.NetworkMonitorState;
import com.yadaventerprise.phoneserver.data.system.NetworkMonitorStateStore;
import com.yadaventerprise.phoneserver.service.NetworkMonitor;

public class ReconnectionSettingsActivity extends AppCompatActivity {
    private Switch autoReconnect;
    private EditText attemptsInput;
    private EditText delayInput;
    private TextView statusText;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_reconnection_settings);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        autoReconnect = findViewById(R.id.switch_auto_reconnect);
        attemptsInput = findViewById(R.id.input_reconnect_attempts);
        delayInput = findViewById(R.id.input_reconnect_delay);
        statusText = findViewById(R.id.reconnect_status_text);

        AutomationSettings s = AutomationSettingsStore.get(this).get();
        autoReconnect.setChecked(s.autoReconnectEnabled);
        attemptsInput.setText(String.valueOf(s.reconnectMaxAttempts));
        delayInput.setText(String.valueOf(s.reconnectBaseDelaySeconds));

        findViewById(R.id.button_save_reconnect).setOnClickListener(v -> save());
        findViewById(R.id.button_reset_reconnect).setOnClickListener(v -> {
            NetworkMonitorState st = NetworkMonitorStateStore.get(this).get();
            st.reconnectPaused = false;
            st.reconnectAttemptCount = 0;
            st.reconnectFailureCount = 0;
            st.lastReconnectError = "";
            NetworkMonitorStateStore.get(this).save(st);
            Toast.makeText(this, "Reconnection state reset", Toast.LENGTH_SHORT).show();
            refresh();
        });
        refresh();
    }

    @Override protected void onResume() { super.onResume(); refresh(); }

    private void save() {
        AutomationSettings s = AutomationSettingsStore.get(this).get();
        s.autoReconnectEnabled = autoReconnect.isChecked();
        s.reconnectMaxAttempts = AutomationSettings.clampReconnectAttempts(parseInt(attemptsInput.getText().toString(), s.reconnectMaxAttempts));
        s.reconnectBaseDelaySeconds = AutomationSettings.clampReconnectDelay(parseInt(delayInput.getText().toString(), s.reconnectBaseDelaySeconds));
        AutomationSettingsStore.get(this).save(s);
        attemptsInput.setText(String.valueOf(s.reconnectMaxAttempts));
        delayInput.setText(String.valueOf(s.reconnectBaseDelaySeconds));
        Toast.makeText(this, "Reconnection settings saved", Toast.LENGTH_SHORT).show();
        refresh();
    }

    private void refresh() {
        NetworkMonitorState st = NetworkMonitorStateStore.get(this).get();
        StringBuilder sb = new StringBuilder();
        sb.append("Paused: ").append(st.reconnectPaused ? "yes" : "no").append('\n');
        sb.append("Attempts used: ").append(st.reconnectAttemptCount).append('\n');
        sb.append("Failures: ").append(st.reconnectFailureCount).append('\n');
        sb.append("Last error: ").append(st.lastReconnectError == null || st.lastReconnectError.isEmpty() ? "none" : st.lastReconnectError);
        sb.append("\n\nAutomatic reconnection is bounded and best-effort. It only requests a server start when the server was previously desired running; it never changes Wi-Fi/mobile system settings.");
        statusText.setText(sb.toString());
    }

    private static int parseInt(String v, int def) {
        try { return Integer.parseInt(v.trim()); } catch (Exception e) { return def; }
    }
}
