package com.yadaventerprise.phoneserver.ui.androidfeatures;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.system.StorageSnapshot;
import com.yadaventerprise.phoneserver.service.StorageDiagnostics;

/** Live storage capacity, PhoneServer footprint and low-storage warning state. */
public class StorageDiagnosticsActivity extends AppCompatActivity {

    private TextView statusText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_storage_diagnostics);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        statusText = findViewById(R.id.storage_diagnostics_text);
        findViewById(R.id.button_refresh_storage).setOnClickListener(v -> refresh());
        findViewById(R.id.button_open_storage_settings).setOnClickListener(v -> {
            try {
                Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
            } catch (Exception e) {
                Toast.makeText(this, "Could not open app storage settings", Toast.LENGTH_SHORT).show();
            }
        });
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        StorageSnapshot s = StorageDiagnostics.captureAndSave(this);
        StringBuilder sb = new StringBuilder();
        sb.append("Data root: ").append(s.dataRootPath.isEmpty() ? "Unavailable" : s.dataRootPath).append('\n');
        sb.append("Data root capacity: ").append(StorageDiagnostics.formatBytes(s.dataRootTotalBytes)).append('\n');
        sb.append("Data root used: ").append(StorageDiagnostics.formatBytes(s.dataRootUsedBytes))
                .append(" (").append(StorageDiagnostics.formatPercent(s.dataRootUsedPercent)).append(")\n");
        sb.append("Data root usable: ").append(StorageDiagnostics.formatBytes(s.dataRootFreeBytes)).append('\n');
        sb.append("PhoneServer data footprint (estimated): ")
                .append(StorageDiagnostics.formatBytes(s.phoneServerBytes)).append('\n');
        sb.append("App private files (estimated): ")
                .append(StorageDiagnostics.formatBytes(s.appPrivateBytes)).append('\n');
        sb.append("Shared storage usable: ").append(StorageDiagnostics.formatBytes(s.sharedFreeBytes))
                .append(" / ").append(StorageDiagnostics.formatBytes(s.sharedTotalBytes)).append('\n');
        sb.append("Full storage access: ").append(s.fullStorageAccess ? "granted" : "not granted").append('\n');
        sb.append("Low-storage warning threshold: ").append(s.warningThresholdMb).append(" MB (")
                .append(s.lowStorageWarning ? "currently at or below threshold" : "above threshold").append(')');
        statusText.setText(sb.toString());
    }
}
