package com.yadaventerprise.phoneserver.ui.modules;

import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.modules.status.StatusSnapshot;
import com.yadaventerprise.phoneserver.data.modules.status.StatusPageCollector;
import com.yadaventerprise.phoneserver.ui.files.TransferManagerActivity;

/** Entry point for the Phase 1 module set. */
public class ModulesHubActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_modules_hub);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.open_photo_backup).setOnClickListener(
                v -> startActivity(new Intent(this, PhotoBackupActivity.class)));
        findViewById(R.id.open_downloads).setOnClickListener(
                v -> startActivity(new Intent(this, TransferManagerActivity.class)));
        findViewById(R.id.open_notifications).setOnClickListener(
                v -> startActivity(new Intent(this, NotificationHubActivity.class)));
        findViewById(R.id.open_status_page).setOnClickListener(
                v -> startActivity(new Intent(this, StatusPageActivity.class)));
        findViewById(R.id.open_automation).setOnClickListener(
                v -> startActivity(new Intent(this, AutomationHubActivity.class)));
        findViewById(R.id.open_website_hosting).setOnClickListener(
                v -> startActivity(new Intent(this, WebsiteHostingActivity.class)));
        findViewById(R.id.open_media_server).setOnClickListener(
                v -> startActivity(new Intent(this, MediaServerActivity.class)));
        findViewById(R.id.open_notes).setOnClickListener(
                v -> startActivity(new Intent(this, NotesServerActivity.class)));
        findViewById(R.id.open_password_vault).setOnClickListener(
                v -> startActivity(new Intent(this, PasswordVaultActivity.class)));
        findViewById(R.id.open_clipboard_sync).setOnClickListener(
                v -> startActivity(new Intent(this, ClipboardSyncActivity.class)));
        findViewById(R.id.open_qr_manager).setOnClickListener(
                v -> startActivity(new Intent(this, QrManagerActivity.class)));
        findViewById(R.id.open_db_browser).setOnClickListener(
                v -> startActivity(new Intent(this, DbBrowserActivity.class)));

        TextView summary = findViewById(R.id.modules_status_summary);
        new Thread(() -> {
            StatusSnapshot snapshot = StatusPageCollector.collect(getApplicationContext());
            String text = snapshot.status + " · health " + snapshot.healthScore + "/100 · "
                    + snapshot.openIncidents + " open incident(s)";
            runOnUiThread(() -> {
                if (!isFinishing()) summary.setText(text);
            });
        }).start();
    }
}
