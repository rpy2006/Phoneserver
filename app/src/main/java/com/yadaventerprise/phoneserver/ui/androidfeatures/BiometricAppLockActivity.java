package com.yadaventerprise.phoneserver.ui.androidfeatures;

import android.os.Bundle;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.system.AppLockState;
import com.yadaventerprise.phoneserver.data.system.AppLockStateStore;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import java.text.DateFormat;
import java.util.Date;

/** Settings screen for the opt-in local biometric app lock. */
public class BiometricAppLockActivity extends AppCompatActivity {

    private Switch enabled;
    private EditText timeoutInput;
    private TextView availabilityText;
    private TextView stateText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_biometric_app_lock);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        enabled = findViewById(R.id.switch_app_lock_enabled);
        timeoutInput = findViewById(R.id.input_app_lock_timeout);
        availabilityText = findViewById(R.id.app_lock_availability_text);
        stateText = findViewById(R.id.app_lock_state_text);

        AutomationSettings settings = AutomationSettingsStore.get(this).get();
        enabled.setChecked(settings.appLockEnabled);
        timeoutInput.setText(String.valueOf(settings.appLockTimeoutMinutes));

        enabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            AutomationSettings current = AutomationSettingsStore.get(this).get();
            if (isChecked && !current.appLockEnabled) {
                // Require a successful unlock before locking the user out.
                buttonView.setChecked(false);
                requestUnlockForEnable(parseTimeout(current.appLockTimeoutMinutes));
            } else if (!isChecked && current.appLockEnabled) {
                AppLockManager.setEnabled(this, false, parseTimeout(current.appLockTimeoutMinutes));
                Toast.makeText(this, "App lock disabled", Toast.LENGTH_SHORT).show();
                refresh();
            }
        });

        findViewById(R.id.button_save_app_lock).setOnClickListener(v -> {
            AutomationSettings current = AutomationSettingsStore.get(this).get();
            int timeout = parseTimeout(current.appLockTimeoutMinutes);
            if (enabled.isChecked() && !current.appLockEnabled) {
                requestUnlockForEnable(timeout);
                return;
            }
            AppLockManager.setEnabled(this, enabled.isChecked(), timeout);
            timeoutInput.setText(String.valueOf(AutomationSettingsStore.get(this).get().appLockTimeoutMinutes));
            Toast.makeText(this, "App lock settings saved", Toast.LENGTH_SHORT).show();
            refresh();
        });

        findViewById(R.id.button_verify_app_lock).setOnClickListener(v ->
                AppLockManager.authenticate(this, "Verify app unlock",
                        "Confirm your biometrics or screen lock",
                        new AppLockManager.AuthCallback() {
                            @Override
                            public void onAuthenticated() {
                                Toast.makeText(BiometricAppLockActivity.this,
                                        "Unlock verified", Toast.LENGTH_SHORT).show();
                                refresh();
                            }

                            @Override
                            public void onFailed(String sanitizedError) {
                                Toast.makeText(BiometricAppLockActivity.this,
                                        sanitizedError.isEmpty() ? "Unlock failed" : sanitizedError,
                                        Toast.LENGTH_SHORT).show();
                                AppLockManager.recordFailedUnlock(BiometricAppLockActivity.this, sanitizedError);
                                refresh();
                            }

                            @Override
                            public void onCancelled() {
                                Toast.makeText(BiometricAppLockActivity.this,
                                        "Verification cancelled", Toast.LENGTH_SHORT).show();
                            }
                        }));

        findViewById(R.id.button_lock_now).setOnClickListener(v -> {
            AutomationSettings current = AutomationSettingsStore.get(this).get();
            if (!current.appLockEnabled) {
                Toast.makeText(this, "Enable the app lock first", Toast.LENGTH_SHORT).show();
                return;
            }
            AppLockManager.lockNow(this);
            Toast.makeText(this, "Locked. Return to PhoneServer to unlock.", Toast.LENGTH_SHORT).show();
            refresh();
        });
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void requestUnlockForEnable(int timeoutMinutes) {
        AppLockManager.authenticate(this, "Enable app lock",
                "Confirm you can unlock the app before enabling this gate",
                new AppLockManager.AuthCallback() {
                    @Override
                    public void onAuthenticated() {
                        AppLockManager.setEnabled(BiometricAppLockActivity.this, true, timeoutMinutes);
                        enabled.setChecked(true);
                        timeoutInput.setText(String.valueOf(
                                AutomationSettingsStore.get(BiometricAppLockActivity.this).get().appLockTimeoutMinutes));
                        Toast.makeText(BiometricAppLockActivity.this,
                                "App lock enabled", Toast.LENGTH_SHORT).show();
                        refresh();
                    }

                    @Override
                    public void onFailed(String sanitizedError) {
                        Toast.makeText(BiometricAppLockActivity.this,
                                sanitizedError.isEmpty() ? "Could not verify unlock" : sanitizedError,
                                Toast.LENGTH_LONG).show();
                        refresh();
                    }

                    @Override
                    public void onCancelled() {
                        refresh();
                    }
                });
    }

    private void refresh() {
        AutomationSettings settings = AutomationSettingsStore.get(this).get();
        availabilityText.setText(AppLockManager.describeAvailability(this));
        AppLockState state = AppLockStateStore.get(this).get();
        DateFormat format = DateFormat.getDateTimeInstance();
        StringBuilder sb = new StringBuilder();
        sb.append("Enabled: ").append(settings.appLockEnabled ? "yes" : "no").append('\n');
        sb.append("Timeout: ").append(settings.appLockTimeoutMinutes).append(" min\n");
        sb.append("Authenticators available: ").append(AppLockManager.canAuthenticate(this) ? "yes" : "no").append('\n');
        sb.append("Process currently unlocked: ").append(AppLockManager.isUnlockedInProcess() ? "yes" : "no").append('\n');
        sb.append("Locks: ").append(state.lockCount)
                .append(" • Unlocks: ").append(state.unlockCount)
                .append(" • Failed: ").append(state.failedUnlockCount).append('\n');
        sb.append("Last unlock: ").append(state.lastUnlockMillis > 0
                ? format.format(new Date(state.lastUnlockMillis)) : "none").append('\n');
        if (!state.lastError.isEmpty()) sb.append("Last error: ").append(state.lastError).append('\n');
        stateText.setText(sb.toString());
    }

    private int parseTimeout(int fallback) {
        try {
            return Integer.parseInt(timeoutInput.getText().toString().trim());
        } catch (Exception e) {
            return fallback;
        }
    }
}
