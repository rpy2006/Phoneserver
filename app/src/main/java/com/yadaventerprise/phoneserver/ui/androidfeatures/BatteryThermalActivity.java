package com.yadaventerprise.phoneserver.ui.androidfeatures;

import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.monitor.ResourceMonitor;
import com.yadaventerprise.phoneserver.data.system.PowerSnapshot;
import com.yadaventerprise.phoneserver.service.BatteryOptimizationHelper;
import com.yadaventerprise.phoneserver.service.PowerDiagnostics;

/** Live battery, thermal, CPU and memory diagnostics from real Android APIs. */
public class BatteryThermalActivity extends AppCompatActivity {

    private TextView statusText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_battery_thermal);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        statusText = findViewById(R.id.power_status_text);
        findViewById(R.id.button_refresh_power).setOnClickListener(v -> refresh());
        findViewById(R.id.button_open_power_settings).setOnClickListener(v -> {
            try {
                Intent intent = BatteryOptimizationHelper.batterySettingsIntent(this);
                if (intent != null) startActivity(intent);
            } catch (Exception e) {
                Toast.makeText(this, "Could not open battery settings", Toast.LENGTH_SHORT).show();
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
        PowerSnapshot s = PowerDiagnostics.captureAndSave(this);
        StringBuilder sb = new StringBuilder();
        sb.append("Battery: ").append(PowerDiagnostics.formatBatteryPercent(s.batteryPercent))
                .append(s.batteryStatusKnown ? (s.charging ? " (charging)" : " (not charging)") : "").append('\n');
        sb.append("Battery temperature: ").append(PowerDiagnostics.formatTemperature(s.batteryTempC)).append('\n');
        sb.append("Thermal status: ").append(s.thermalLabel);
        if (s.thermalStatus >= 0) sb.append(" (level ").append(s.thermalStatus).append(')');
        sb.append('\n');
        sb.append("CPU usage: ").append(s.cpuPercent >= 0 ? s.cpuPercent + "%" : "Unavailable")
                .append(" • 1m load: ").append(PowerDiagnostics.formatLoad1m(s.cpuLoad1m)).append('\n');
        sb.append("RAM used: ").append(ResourceMonitor.formatBytes(s.ramUsedBytes))
                .append(" / ").append(ResourceMonitor.formatBytes(s.ramTotalBytes))
                .append(" (").append(s.ramPercent >= 0 ? s.ramPercent + "%" : "Unavailable").append(")\n");
        sb.append("RAM available: ").append(ResourceMonitor.formatBytes(s.ramAvailableBytes)).append('\n');
        sb.append("PhoneServer process memory: ").append(ResourceMonitor.formatBytes(s.appMemoryBytes)).append('\n');
        sb.append("Battery optimization: ").append(s.ignoringBatteryOptimizations
                ? "not optimized" : "active").append('\n');
        sb.append("Wake-lock policy: ").append(s.wakeLockEnabled
                ? ("on, " + s.wakeLockTimeoutMinutes + " min timeout") : "disabled")
                .append(" (").append(s.wakeLockHeld ? "held" : "not held").append(")\n");
        sb.append("Device manufacturer: ").append(s.manufacturer).append('\n');
        statusText.setText(sb.toString());
    }
}
