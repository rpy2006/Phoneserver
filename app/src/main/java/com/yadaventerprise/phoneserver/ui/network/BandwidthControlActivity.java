package com.yadaventerprise.phoneserver.ui.network;

import android.os.Bundle;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.network.BandwidthLimiter;
import com.yadaventerprise.phoneserver.data.network.BandwidthSettings;
import com.yadaventerprise.phoneserver.data.network.BandwidthSettingsStore;

/** Configures PhoneServer-only transfer throttling and shows measured usage. */
public class BandwidthControlActivity extends AppCompatActivity {

    private Switch enabledSwitch;
    private EditText downloadInput;
    private EditText uploadInput;
    private TextView statsText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_bandwidth_control);

        enabledSwitch = findViewById(R.id.bandwidth_enabled);
        downloadInput = findViewById(R.id.download_limit_input);
        uploadInput = findViewById(R.id.upload_limit_input);
        statsText = findViewById(R.id.bandwidth_stats_text);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.save_button).setOnClickListener(v -> save());
        findViewById(R.id.reset_stats_button).setOnClickListener(v -> {
            BandwidthLimiter.get().resetStats();
            refresh();
            Toast.makeText(this, "Bandwidth stats reset", Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.refresh_button).setOnClickListener(v -> refresh());
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
        refresh();
    }

    private void load() {
        BandwidthSettings s = BandwidthSettingsStore.get(getApplicationContext()).get();
        enabledSwitch.setChecked(s.enabled);
        downloadInput.setText(s.downloadKbps > 0 ? String.valueOf(s.downloadKbps) : "");
        uploadInput.setText(s.uploadKbps > 0 ? String.valueOf(s.uploadKbps) : "");
    }

    private void save() {
        BandwidthSettings s = new BandwidthSettings();
        s.enabled = enabledSwitch.isChecked();
        s.downloadKbps = parseKbps(downloadInput.getText().toString());
        s.uploadKbps = parseKbps(uploadInput.getText().toString());
        BandwidthSettingsStore.get(getApplicationContext()).save(s);
        BandwidthLimiter.get().configure(s);
        Toast.makeText(this, "Bandwidth settings saved", Toast.LENGTH_SHORT).show();
        refresh();
    }

    private void refresh() {
        BandwidthLimiter.get().refresh(getApplicationContext());
        BandwidthLimiter.Snapshot snap = BandwidthLimiter.get().snapshot();
        BandwidthSettings s = BandwidthSettingsStore.get(getApplicationContext()).get();
        StringBuilder sb = new StringBuilder();
        sb.append("Applies to PhoneServer transfers only (not system-wide).\n\n");
        sb.append("Enabled: ").append(s.enabled ? "yes" : "no").append('\n');
        sb.append("Download limit: ").append(s.downloadKbps > 0 ? s.downloadKbps + " kbps" : "unlimited").append('\n');
        sb.append("Upload limit: ").append(s.uploadKbps > 0 ? s.uploadKbps + " kbps" : "unlimited").append('\n');
        sb.append("\nMeasured (this app process):\n");
        sb.append("Current download: ").append(formatBps(snap.currentDownBps)).append('\n');
        sb.append("Current upload: ").append(formatBps(snap.currentUpBps)).append('\n');
        sb.append("Total sent to clients: ").append(formatBytes(snap.totalDownBytes)).append('\n');
        sb.append("Total received from clients: ").append(formatBytes(snap.totalUpBytes)).append('\n');
        sb.append("Sample window: ").append(Math.max(1, snap.windowMillis / 1000)).append("s");
        statsText.setText(sb.toString());
    }

    static int parseKbps(String value) {
        if (value == null) return 0;
        String v = value.trim();
        if (v.isEmpty()) return 0;
        try {
            return BandwidthSettings.clampKbps(Integer.parseInt(v));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(java.util.Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(java.util.Locale.US, "%.2f MB", mb);
        double gb = mb / 1024.0;
        return String.format(java.util.Locale.US, "%.2f GB", gb);
    }

    static String formatBps(long bytesPerSecond) {
        return formatBytes(bytesPerSecond) + "/s";
    }
}
