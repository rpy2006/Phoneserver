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
import com.yadaventerprise.phoneserver.data.system.WakeLockState;
import com.yadaventerprise.phoneserver.data.system.WakeLockStateStore;
import com.yadaventerprise.phoneserver.service.WakeLockManager;
import java.text.DateFormat;
import java.util.Date;

/** User-controlled partial wake-lock policy with real acquisition/release diagnostics. */
public class WakeLockManagementActivity extends AppCompatActivity {

    private Switch enabled;
    private EditText timeoutInput;
    private TextView stateText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wake_lock_management);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        enabled = findViewById(R.id.switch_wake_lock_enabled);
        timeoutInput = findViewById(R.id.input_wake_lock_timeout);
        stateText = findViewById(R.id.wake_lock_state_text);

        AutomationSettings s = AutomationSettingsStore.get(this).get();
        enabled.setChecked(s.wakeLockEnabled);
        timeoutInput.setText(String.valueOf(s.wakeLockTimeoutMinutes));

        findViewById(R.id.button_save_wake_lock).setOnClickListener(v -> save());
        findViewById(R.id.button_release_wake_lock).setOnClickListener(v -> {
            WakeLockManager.release(this);
            Toast.makeText(this, "Wake lock released", Toast.LENGTH_SHORT).show();
            refresh();
        });
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void save() {
        AutomationSettings s = AutomationSettingsStore.get(this).get();
        s.wakeLockEnabled = enabled.isChecked();
        s.wakeLockTimeoutMinutes = AutomationSettings.clampWakeLockTimeoutMinutes(
                parseInt(timeoutInput.getText().toString(), s.wakeLockTimeoutMinutes));
        AutomationSettingsStore.get(this).save(s);
        timeoutInput.setText(String.valueOf(s.wakeLockTimeoutMinutes));
        WakeLockManager.applyPolicy(this);
        Toast.makeText(this, "Wake-lock policy saved", Toast.LENGTH_SHORT).show();
        refresh();
    }

    private void refresh() {
        WakeLockState state = WakeLockStateStore.get(this).get();
        DateFormat format = DateFormat.getDateTimeInstance();
        StringBuilder sb = new StringBuilder();
        sb.append("Held: ").append(WakeLockManager.isHeld() ? "yes" : "no").append('\n');
        sb.append("Renew interval: ").append(WakeLockManager.computeRenewIntervalMs(state.lastTimeoutMinutes) / 1000L).append("s\n");
        sb.append("Acquisitions: ").append(state.acquireCount).append(" • Failures: ").append(state.failureCount).append('\n');
        sb.append("Last acquire: ").append(timeLabel(format, state.lastAcquireMillis)).append('\n');
        sb.append("Last release: ").append(timeLabel(format, state.lastReleaseMillis)).append('\n');
        if (!state.lastError.isEmpty()) sb.append("Last error: ").append(state.lastError).append('\n');
        sb.append("Policy changes apply on the next server start or when you tap Save & apply.");
        stateText.setText(sb.toString());
    }

    private static String timeLabel(DateFormat format, long millis) {
        return millis > 0 ? format.format(new Date(millis)) : "none";
    }

    private static int parseInt(String value, int fallback) {
        try { return Integer.parseInt(value.trim()); } catch (Exception e) { return fallback; }
    }
}
