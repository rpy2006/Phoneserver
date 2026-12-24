package com.yadaventerprise.phoneserver.service;

import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import com.yadaventerprise.phoneserver.data.monitor.ResourceMonitor;
import com.yadaventerprise.phoneserver.data.monitor.ResourceSample;
import com.yadaventerprise.phoneserver.data.system.AutomationSettings;
import com.yadaventerprise.phoneserver.data.system.AutomationSettingsStore;
import com.yadaventerprise.phoneserver.data.system.PowerDiagnosticsStateStore;
import com.yadaventerprise.phoneserver.data.system.PowerSnapshot;
import java.util.Locale;

/** Collects real battery, thermal, CPU and memory readings plus power-policy state. */
public final class PowerDiagnostics {

    private PowerDiagnostics() {
    }

    public static PowerSnapshot snapshot(Context context) {
        Context app = context.getApplicationContext();
        ResourceSample sample = ResourceMonitor.sample(app);
        AutomationSettings settings = AutomationSettingsStore.get(app).get();
        PowerSnapshot s = new PowerSnapshot();
        s.timestampMillis = sample.time > 0 ? sample.time : System.currentTimeMillis();
        s.batteryPercent = sample.batteryPercent;
        s.batteryStatusKnown = sample.batteryPercent >= 0;
        s.charging = sample.charging;
        s.batteryTempC = sample.batteryTempC;
        int thermal = -1;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
                if (pm != null) thermal = pm.getCurrentThermalStatus();
            } catch (RuntimeException ignored) {
                thermal = -1;
            }
        }
        s.thermalStatus = thermal;
        s.thermalLabel = thermalLabel(thermal);
        s.cpuPercent = sample.cpuPercent;
        s.cpuLoad1m = sample.cpuLoad1m;
        s.ramTotalBytes = sample.ramTotalBytes;
        s.ramUsedBytes = sample.ramUsedBytes;
        s.ramAvailableBytes = sample.ramAvailableBytes;
        s.appMemoryBytes = sample.appMemoryBytes;
        s.ramPercent = sample.ramPercent;
        s.ignoringBatteryOptimizations = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(app);
        s.wakeLockHeld = WakeLockManager.isHeld();
        s.wakeLockEnabled = settings.wakeLockEnabled;
        s.wakeLockTimeoutMinutes = AutomationSettings.clampWakeLockTimeoutMinutes(settings.wakeLockTimeoutMinutes);
        s.manufacturer = BatteryOptimizationHelper.manufacturerLabel();
        return s;
    }

    public static PowerSnapshot captureAndSave(Context context) {
        PowerSnapshot snapshot = snapshot(context);
        PowerDiagnosticsStateStore.get(context).save(snapshot);
        return snapshot;
    }

    public static String thermalLabel(int status) {
        if (status < 0) return "Unavailable";
        return ResourceMonitor.thermalLabel(status);
    }

    public static String formatTemperature(float tempC) {
        if (Float.isNaN(tempC) || Float.isInfinite(tempC)) return "Unavailable";
        return String.format(Locale.US, "%.1f °C", tempC);
    }

    public static String formatBatteryPercent(int percent) {
        if (percent < 0) return "Unavailable";
        return percent + "%";
    }

    public static String formatLoad1m(float load) {
        if (load < 0 || Float.isNaN(load) || Float.isInfinite(load)) return "Unavailable";
        return String.format(Locale.US, "%.2f", load);
    }
}
