package com.yadaventerprise.phoneserver.service;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import java.util.Locale;

/**
 * Read-only battery-optimization status plus manufacturer-aware, user-performed
 * guidance. Never changes system settings on the user's behalf; the returned
 * intent only opens the system screen where the user can decide.
 */
public final class BatteryOptimizationHelper {

    private BatteryOptimizationHelper() {
    }

    /** True when this app is exempt from Android's standard Doze battery optimization. */
    public static boolean isIgnoringBatteryOptimizations(Context context) {
        try {
            PowerManager pm = (PowerManager) context.getApplicationContext().getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(context.getApplicationContext().getPackageName());
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static String statusLabel(Context context) {
        return isIgnoringBatteryOptimizations(context)
                ? "Not optimized (exemption granted)"
                : "Battery optimization active";
    }

    /** Sanitized manufacturer label for the guidance screen and diagnostics. */
    public static String manufacturerLabel() {
        return sanitizeLabel(Build.MANUFACTURER);
    }

    private static String sanitizeLabel(String raw) {
        if (raw == null) return "Unknown";
        String cleaned = raw.replaceAll("[^A-Za-z0-9 _.-]", "").trim();
        if (cleaned.isEmpty()) return "Unknown";
        if (cleaned.length() > 40) cleaned = cleaned.substring(0, 40);
        return SystemLogSanitizer.sanitize(cleaned);
    }

    /** Manufacturer-specific manual steps; generic Android guidance as fallback. */
    public static String guidanceFor(String manufacturer, String model) {
        String key = ((manufacturer == null ? "" : manufacturer) + " " + (model == null ? "" : model))
                .toLowerCase(Locale.US);
        if (key.contains("xiaomi") || key.contains("redmi") || key.contains("poco") || key.contains("miui")) {
            return "Xiaomi / MIUI: Security → Battery → App battery saver → choose 'No restrictions' for "
                    + "PhoneServer, then Security → Permissions → Autostart → enable PhoneServer. "
                    + "MIUI can stop background services even when Android's own optimization is off.";
        }
        if (key.contains("huawei") || key.contains("honor") || key.contains("emui") || key.contains("harmony")) {
            return "Huawei / EMUI / HarmonyOS: Settings → Apps → PhoneServer → Battery → 'Manual' and "
                    + "enable 'Allow background activity' and 'Allow background startup'. Check Startup "
                    + "manager / Optimizer for PhoneServer as well.";
        }
        if (key.contains("oppo") || key.contains("realme") || key.contains("coloros")) {
            return "OPPO / ColorOS: Settings → Apps → PhoneServer → Battery usage → allow background "
                    + "activity and background run; also allow Auto Launch in app permissions / "
                    + "Privacy → Auto Launch management.";
        }
        if (key.contains("vivo") || key.contains("iqoo") || key.contains("funtouch") || key.contains("originos")) {
            return "vivo / Funtouch / OriginOS: Settings → Battery → Background power consumption, "
                    + "allow PhoneServer to run in the background, and enable Auto Launch in "
                    + "Settings → Apps → PhoneServer → Permissions.";
        }
        if (key.contains("samsung")) {
            return "Samsung / One UI: Settings → Battery → App power management, remove PhoneServer "
                    + "from 'Sleeping apps' and 'Deep sleeping apps', and consider turning off "
                    + "'Put unused apps to sleep' while the server is needed.";
        }
        if (key.contains("oneplus") || key.contains("oxygenos")) {
            return "OnePlus / OxygenOS: Settings → Battery → Battery optimization → PhoneServer → "
                    + "'Don't optimize', and disable Advanced battery optimisation for PhoneServer.";
        }
        if (key.contains("sony")) {
            return "Sony / Xperia: Settings → Battery → STAMINA mode, add PhoneServer as an exception "
                    + "and allow background activity for the app.";
        }
        return "Android Doze / App Standby: Settings → Battery → Battery optimization → PhoneServer "
                + "→ 'Don't optimize'. Avoid aggressive battery savers while the server is needed. "
                + "Exact menu names vary by device and Android version.";
    }

    public static String guidanceForDevice() {
        return guidanceFor(Build.MANUFACTURER, Build.MODEL);
    }

    /**
     * Opens the system battery-optimization list so the user can make the change
     * themselves. Falls back to app details on devices that lack the settings action.
     */
    public static Intent batterySettingsIntent(Context context) {
        Context app = context.getApplicationContext();
        try {
            return new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        } catch (Exception ignored) {
            return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + app.getPackageName()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
    }
}
