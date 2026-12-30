package com.yadaventerprise.phoneserver.ui.permissions;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.biometric.BiometricManager;
import androidx.core.content.ContextCompat;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.permissions.PermissionChecker;
import com.yadaventerprise.phoneserver.data.permissions.PermissionInventory;
import com.yadaventerprise.phoneserver.data.permissions.PermissionItem;
import com.yadaventerprise.phoneserver.data.permissions.PermissionSettingsIntents;
import com.yadaventerprise.phoneserver.data.permissions.PermissionState;
import com.yadaventerprise.phoneserver.data.permissions.PermissionStore;
import com.yadaventerprise.phoneserver.util.UiIcons;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Simplified "Permission Required" subpage opened from Server Settings → Permission Manager.
 *
 * <p>Every row shows only an icon, a name and its real Android state: an ON/OFF
 * switch for permissions/special settings the user can change, or a non-interactive
 * status label for install-time permissions and device capabilities. Switches never
 * store fake local values; they are always re-read from the OS and refreshed on resume
 * and after every runtime or Android Settings handoff.</p>
 */
public class PermissionRequiredActivity extends AppCompatActivity {

    private LinearLayout rowsContainer;
    private String pendingPermissionId;

    private final ActivityResultLauncher<String[]> runtimeLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
                    (Map<String, Boolean> result) -> onSystemReturn());
    private final ActivityResultLauncher<Intent> settingsLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),
                    result -> onSystemReturn());

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_permission_required);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        rowsContainer = findViewById(R.id.permission_rows);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void onSystemReturn() {
        if (pendingPermissionId != null) {
            PermissionStore.markRequested(this, pendingPermissionId);
            pendingPermissionId = null;
        }
        refresh();
    }

    private void refresh() {
        PermissionChecker.recheck(this);
        renderRows();
    }

    /** Only permissions/capabilities this app actually uses on this Android version. */
    private List<PermissionItem> displayItems() {
        List<PermissionItem> out = new ArrayList<>();
        for (PermissionItem item : PermissionInventory.itemsForSdk(Build.VERSION.SDK_INT)) {
            if (!item.appliesToSdk(Build.VERSION.SDK_INT)) continue;
            // "Start on boot" is an app configuration already toggled in General settings.
            if ("boot".equals(item.id())) continue;
            out.add(item);
        }
        return out;
    }

    private void renderRows() {
        rowsContainer.removeAllViews();
        List<PermissionItem> items = displayItems();
        for (int i = 0; i < items.size(); i++) {
            rowsContainer.addView(bindRow(items.get(i)));
            if (i < items.size() - 1) {
                rowsContainer.addView(divider());
            }
        }
    }

    private View bindRow(PermissionItem item) {
        View row = LayoutInflater.from(this).inflate(R.layout.item_permission_toggle_row, rowsContainer, false);
        ImageView icon = row.findViewById(R.id.permission_icon);
        icon.setImageResource(item.iconRes());
        UiIcons.tint(icon);

        String name = displayName(item);
        ((TextView) row.findViewById(R.id.permission_name)).setText(name);

        SwitchCompat toggle = row.findViewById(R.id.permission_switch);
        TextView status = row.findViewById(R.id.permission_status);
        boolean granted = PermissionChecker.isGranted(this, item);

        if (isSwitchable(item)) {
            status.setVisibility(View.GONE);
            toggle.setVisibility(View.VISIBLE);
            toggle.setOnCheckedChangeListener(null);
            toggle.setChecked(granted);
            toggle.setContentDescription(name + (granted ? ", on" : ", off"));
            toggle.setOnCheckedChangeListener((buttonView, isChecked) ->
                    onToggleRequested(item, buttonView, isChecked));
            row.setOnClickListener(v -> toggle.toggle());
        } else {
            toggle.setVisibility(View.GONE);
            toggle.setOnCheckedChangeListener(null);
            String label = statusLabel(item, granted);
            status.setVisibility(View.VISIBLE);
            status.setText(label);
            status.setTextColor(ContextCompat.getColor(this, R.color.app_text_secondary));
            status.setContentDescription(name + ", " + label);
            row.setOnClickListener(null);
            row.setClickable(false);
        }
        return row;
    }

    private boolean isSwitchable(PermissionItem item) {
        return item.isConfigurable() && item.appliesToSdk(Build.VERSION.SDK_INT);
    }

    private String statusLabel(PermissionItem item, boolean granted) {
        if ("biometric".equals(item.id())) {
            int available = BiometricManager.from(this)
                    .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG);
            return available == BiometricManager.BIOMETRIC_SUCCESS ? "Available" : "Unavailable";
        }
        if (granted) return "Allowed";
        PermissionState state = PermissionChecker.evaluate(this, item).state;
        if (state == PermissionState.RESTRICTED_BY_ANDROID) return "Restricted";
        if (state == PermissionState.NOT_APPLICABLE) return "N/A";
        return "Off";
    }

    private String displayName(PermissionItem item) {
        switch (item.id()) {
            case "core_network": return "Internet & network";
            case "foreground_service": return "Foreground service";
            case "wake_lock": return "Wake lock";
            case PermissionInventory.ID_ALL_FILES:
            case PermissionInventory.ID_LEGACY_STORAGE: return "File access";
            case PermissionInventory.ID_PHOTO_BACKUP: return "Photos & videos";
            case PermissionInventory.ID_BATTERY: return "Battery optimization";
            case "biometric": return "Biometric";
            default: return item.title();
        }
    }

    private void onToggleRequested(PermissionItem item, CompoundButton source, boolean requestedOn) {
        // Snap the control back to the live OS state until the system action completes.
        boolean currentlyGranted = PermissionChecker.isGranted(this, item);
        source.setOnCheckedChangeListener(null);
        source.setChecked(currentlyGranted);
        source.setOnCheckedChangeListener((buttonView, isChecked) ->
                onToggleRequested(item, buttonView, isChecked));
        if (requestedOn == currentlyGranted) return;

        if (requestedOn) {
            handleTurnOn(item);
        } else {
            handleTurnOff(item);
        }
    }

    private void handleTurnOn(PermissionItem item) {
        if (PermissionChecker.isGranted(this, item)) {
            refresh();
            return;
        }
        if (item.kind() == PermissionItem.Kind.SPECIAL_SETTINGS) {
            showSettingsDialog(item,
                    "Turn on " + displayName(item),
                    turnOnMessage(item),
                    "Open Settings");
            return;
        }
        if (item.kind() == PermissionItem.Kind.RUNTIME) {
            if (PermissionStore.wasRequested(this, item.id())
                    && !PermissionChecker.showRationale(this, item)) {
                showSettingsDialog(item,
                        displayName(item) + " requires Settings",
                        turnOnMessage(item) + "\n\nAndroid won't show another permission popup.",
                        "Open Settings");
                return;
            }
            requestRuntime(item);
        }
    }

    private void handleTurnOff(PermissionItem item) {
        if (!PermissionChecker.isGranted(this, item)) {
            refresh();
            return;
        }
        showSettingsDialog(item,
                "Change in Settings",
                turnOffMessage(item),
                "Open Settings");
    }

    private void requestRuntime(PermissionItem item) {
        List<String> missing = new ArrayList<>();
        for (String permission : item.runtimePermissions()) {
            if (ContextCompat.checkSelfPermission(this, permission)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                missing.add(permission);
            }
        }
        if (missing.isEmpty()) {
            refresh();
            return;
        }
        pendingPermissionId = item.id();
        PermissionStore.markRequested(this, item.id());
        try {
            runtimeLauncher.launch(missing.toArray(new String[0]));
        } catch (RuntimeException e) {
            pendingPermissionId = null;
            Toast.makeText(this, "Could not open permission request", Toast.LENGTH_SHORT).show();
            refresh();
        }
    }

    private void showSettingsDialog(PermissionItem item, String title, String message, String positive) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(positive, (dialog, which) -> openSettings(item))
                .setNegativeButton("Cancel", (dialog, which) -> refresh())
                .setOnCancelListener(dialog -> refresh())
                .show();
    }

    private void openSettings(PermissionItem item) {
        if (!PermissionSettingsIntents.canOpen(this, item.id())) {
            Toast.makeText(this, "Settings unavailable on this device", Toast.LENGTH_SHORT).show();
            refresh();
            return;
        }
        pendingPermissionId = item.id();
        PermissionStore.markRequested(this, item.id());
        try {
            settingsLauncher.launch(PermissionSettingsIntents.forItem(this, item.id()));
        } catch (RuntimeException e) {
            pendingPermissionId = null;
            Toast.makeText(this, "Could not open Android Settings", Toast.LENGTH_SHORT).show();
            refresh();
        }
    }

    private String turnOnMessage(PermissionItem item) {
        switch (item.id()) {
            case PermissionInventory.ID_NOTIFICATIONS:
                return "Allow notifications so PhoneServer can show server status and alerts.";
            case PermissionInventory.ID_BATTERY:
                return "Exempt PhoneServer from battery optimization in Android Settings.";
            case PermissionInventory.ID_ALL_FILES:
            case PermissionInventory.ID_LEGACY_STORAGE:
                return "Allow file access so PhoneServer can browse and manage files on this device.";
            case PermissionInventory.ID_PHOTO_BACKUP:
                return "Allow photo and video access for Photo Backup.";
            case PermissionInventory.ID_CAMERA:
                return "Allow camera access to scan QR codes.";
            default:
                return "Open Android Settings to enable this permission.";
        }
    }

    private String turnOffMessage(PermissionItem item) {
        if (PermissionInventory.ID_BATTERY.equals(item.id())) {
            return "PhoneServer can't change battery optimization by itself. "
                    + "Open Android Settings to turn it off.";
        }
        return "Android doesn't allow apps to revoke their own permissions. "
                + "Open Android Settings to turn it off.";
    }

    private View divider() {
        View view = new View(this);
        float density = getResources().getDisplayMetrics().density;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, (int) density));
        int margin = (int) (16 * density);
        lp.setMarginStart(margin);
        lp.setMarginEnd(margin);
        view.setLayoutParams(lp);
        view.setBackgroundColor(ContextCompat.getColor(this, R.color.app_divider));
        return view;
    }
}
