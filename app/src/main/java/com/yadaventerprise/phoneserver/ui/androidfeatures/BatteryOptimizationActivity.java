package com.yadaventerprise.phoneserver.ui.androidfeatures;

import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.service.BatteryOptimizationHelper;

/** Read-only battery-optimization status with manufacturer-aware manual guidance. */
public class BatteryOptimizationActivity extends AppCompatActivity {

    private TextView statusText;
    private TextView manufacturerText;
    private TextView guidanceText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_battery_optimization);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        statusText = findViewById(R.id.battery_opt_status_text);
        manufacturerText = findViewById(R.id.battery_opt_manufacturer_text);
        guidanceText = findViewById(R.id.battery_opt_guidance_text);

        findViewById(R.id.button_open_battery_settings).setOnClickListener(v -> {
            try {
                Intent intent = BatteryOptimizationHelper.batterySettingsIntent(this);
                if (intent != null) startActivity(intent);
            } catch (Exception e) {
                Toast.makeText(this, "Could not open system battery settings", Toast.LENGTH_SHORT).show();
            }
        });
        findViewById(R.id.button_recheck_battery).setOnClickListener(v -> refresh());
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        statusText.setText(BatteryOptimizationHelper.statusLabel(this));
        manufacturerText.setText("Device: " + BatteryOptimizationHelper.manufacturerLabel()
                + " • Start on boot preference: "
                + (ContentStore.getStartOnBoot(this) ? "on" : "off"));
        guidanceText.setText(BatteryOptimizationHelper.guidanceForDevice());
    }
}
