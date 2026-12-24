package com.yadaventerprise.phoneserver.ui.androidfeatures;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;

/** Hosts the BiometricPrompt gate for MainActivity when the opt-in app lock is active. */
public class AppLockActivity extends AppCompatActivity {

    private TextView statusText;
    private boolean authenticated;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_app_lock);
        statusText = findViewById(R.id.app_lock_status_text);
        findViewById(R.id.button_app_lock_retry).setOnClickListener(v -> promptUnlock());
        findViewById(R.id.button_app_lock_settings).setOnClickListener(v -> {
            Intent intent = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R
                    ? new Intent(Settings.ACTION_BIOMETRIC_ENROLL)
                    : new Intent(Settings.ACTION_SECURITY_SETTINGS);
            try {
                startActivity(intent);
            } catch (Exception ignored) {
                statusText.setText(AppLockManager.describeAvailability(this));
            }
        });
        statusText.setText(AppLockManager.describeAvailability(this));
        promptUnlock();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!authenticated) promptUnlock();
    }

    @Override
    public void onBackPressed() {
        // Intentionally do not finish: returning to MainActivity would re-launch this gate.
    }

    private void promptUnlock() {
        if (authenticated) return;
        AppLockManager.authenticate(this, "Unlock PhoneServer",
                "Local app access only — server credentials are separate",
                new AppLockManager.AuthCallback() {
                    @Override
                    public void onAuthenticated() {
                        authenticated = true;
                        finish();
                    }

                    @Override
                    public void onFailed(String sanitizedError) {
                        statusText.setText(sanitizedError.isEmpty()
                                ? "Unlock failed. Try again or set a secure screen lock."
                                : sanitizedError);
                    }

                    @Override
                    public void onCancelled() {
                        statusText.setText("Unlock is required while the app lock is enabled.");
                    }
                });
    }
}
