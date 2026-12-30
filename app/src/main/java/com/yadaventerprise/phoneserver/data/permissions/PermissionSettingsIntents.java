package com.yadaventerprise.phoneserver.data.permissions;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import com.yadaventerprise.phoneserver.service.BatteryOptimizationHelper;

/**
 * Version-aware system Settings intents for permission handoffs.
 *
 * <p>These intents only open a system screen where the user can make a choice;
 * PhoneServer never silently changes Android settings.</p>
 */
public final class PermissionSettingsIntents {

    private PermissionSettingsIntents() {
    }

    public static Intent forItem(Context context, String id) {
        Context app = context.getApplicationContext();
        if (PermissionInventory.ID_BATTERY.equals(id)) {
            return BatteryOptimizationHelper.batterySettingsIntent(app);
        }
        if (PermissionInventory.ID_ALL_FILES.equals(id) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                return new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + app.getPackageName()))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            } catch (Exception ignored) {
                return new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
        }
        if (PermissionInventory.ID_NOTIFICATIONS.equals(id)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                return new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, app.getPackageName())
                        .putExtra(Settings.EXTRA_CHANNEL_ID, "server_status")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            return appDetails(app);
        }
        return appDetails(app);
    }

    public static Intent appDetails(Context context) {
        Context app = context.getApplicationContext();
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + app.getPackageName()))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** True when the OS can open a settings screen for this item. */
    public static boolean canOpen(Context context, String id) {
        try {
            Intent intent = forItem(context, id);
            return intent != null && intent.resolveActivity(context.getPackageManager()) != null;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
