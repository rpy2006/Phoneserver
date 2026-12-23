package com.yadaventerprise.phoneserver.ui.androidfeatures;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;

public class TransferNotificationsActivity extends AppCompatActivity {
    private Switch enabled;
    private Switch completed;
    private Switch failed;
    private TextView permissionText;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_transfer_notifications);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        enabled = findViewById(R.id.switch_transfer_notifications);
        completed = findViewById(R.id.switch_transfer_completed);
        failed = findViewById(R.id.switch_transfer_failed);
        permissionText = findViewById(R.id.transfer_notification_permission_text);

        AutomationSettings s = AutomationSettingsStore.get(this).get();
        enabled.setChecked(s.notifyTransfers);
        completed.setChecked(s.notifyTransferCompletion);
        failed.setChecked(s.notifyTransferFailure);

        Runnable save = () -> {
            AutomationSettings cur = AutomationSettingsStore.get(this).get();
            cur.notifyTransfers = enabled.isChecked();
            cur.notifyTransferCompletion = completed.isChecked();
            cur.notifyTransferFailure = failed.isChecked();
            AutomationSettingsStore.get(this).save(cur);
        };
        enabled.setOnCheckedChangeListener((b, c) -> save.run());
        completed.setOnCheckedChangeListener((b, c) -> save.run());
        failed.setOnCheckedChangeListener((b, c) -> save.run());

        findViewById(R.id.button_open_transfer_settings).setOnClickListener(v -> openNotificationSettings());
        refreshPermission();
    }

    @Override protected void onResume() { super.onResume(); refreshPermission(); }

    private void refreshPermission() {
        boolean granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        permissionText.setText("Notification permission: " + (granted ? "granted" : "not granted")
                + "\nAndroid may still hide notifications based on system settings. Transfer actions are best-effort and never run hidden network operations without the existing transfer manager.");
    }

    private void openNotificationSettings() {
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            } else {
                intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()));
            }
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            Toast.makeText(this, "Could not open system settings", Toast.LENGTH_SHORT).show();
        }
    }
}
