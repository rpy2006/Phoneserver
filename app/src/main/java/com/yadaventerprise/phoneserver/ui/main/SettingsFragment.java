package com.yadaventerprise.phoneserver.ui.main;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.ads.AdNetworkActivity;
import com.yadaventerprise.phoneserver.data.permissions.PermissionChecker;
import com.yadaventerprise.phoneserver.data.permissions.PermissionInventory;
import com.yadaventerprise.phoneserver.data.permissions.PermissionStore;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.service.ServerService;
import com.yadaventerprise.phoneserver.ui.androidfeatures.BiometricAppLockActivity;
import com.yadaventerprise.phoneserver.ui.androidfeatures.HomeScreenWidgetsActivity;
import com.yadaventerprise.phoneserver.ui.androidfeatures.QuickSettingsTileActivity;
import com.yadaventerprise.phoneserver.ui.androidfeatures.ServerServiceActivity;
import com.yadaventerprise.phoneserver.ui.androidfeatures.StartupRebootActivity;
import com.yadaventerprise.phoneserver.ui.network.AdvancedNetworkingActivity;
import com.yadaventerprise.phoneserver.ui.security.SecurityCenterActivity;
import com.yadaventerprise.phoneserver.ui.servers.AccountSettingsActivity;
import com.yadaventerprise.phoneserver.ui.servers.AdvancedSettingsActivity;
import com.yadaventerprise.phoneserver.ui.system.WatchdogDashboardActivity;
import com.yadaventerprise.phoneserver.ui.system.ProcessManagerActivity;
import com.yadaventerprise.phoneserver.ui.permissions.PermissionUi;

/** Server Settings: General info, live-toggle server controls, security, permission status, and advanced actions. */
public class SettingsFragment extends Fragment {

    private View rootView;
    private TextView authSubtitle;
    private TextView permissionLastCheckedText;
    private LinearLayout permissionManagerRows;
    private ImageView storageStatusIcon, bootStatusIcon, notificationStatusIcon;
    private Switch switchStartOnBoot, switchRemoteAccess, switchHiddenFiles;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        rootView = inflater.inflate(R.layout.fragment_settings, container, false);
        return rootView;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        Context context = requireContext();

        TextView portValue = view.findViewById(R.id.port_value);
        portValue.setText(String.valueOf(ServerService.PORT));

        view.findViewById(R.id.menu_button).setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) ((MainActivity) getActivity()).toggleDrawer();
        });

        authSubtitle = view.findViewById(R.id.auth_subtitle);
        permissionLastCheckedText = view.findViewById(R.id.permission_last_checked);
        permissionManagerRows = view.findViewById(R.id.permission_manager_rows);
        storageStatusIcon = view.findViewById(R.id.storage_status_icon);
        bootStatusIcon = view.findViewById(R.id.boot_status_icon);
        notificationStatusIcon = view.findViewById(R.id.notification_status_icon);

        switchStartOnBoot = view.findViewById(R.id.switch_start_on_boot);
        switchRemoteAccess = view.findViewById(R.id.switch_remote_access);
        switchHiddenFiles = view.findViewById(R.id.switch_hidden_files);

        switchStartOnBoot.setChecked(ContentStore.getStartOnBoot(context));
        switchRemoteAccess.setChecked(ContentStore.getAllowRemoteAccess(context));
        switchHiddenFiles.setChecked(ContentStore.getShowHiddenFiles(context));

        switchStartOnBoot.setOnCheckedChangeListener((buttonView, isChecked) -> {
            ContentStore.setStartOnBoot(getContext(), isChecked);
            refreshPermissionStatuses();
        });
        switchRemoteAccess.setOnCheckedChangeListener((buttonView, isChecked) ->
                ContentStore.setAllowRemoteAccess(getContext(), isChecked));
        switchHiddenFiles.setOnCheckedChangeListener((buttonView, isChecked) ->
                ContentStore.setShowHiddenFiles(getContext(), isChecked));

        view.findViewById(R.id.row_authentication).setOnClickListener(v ->
                startActivity(new Intent(getContext(), AccountSettingsActivity.class)));
        view.findViewById(R.id.row_edit_accounts).setOnClickListener(v ->
                startActivity(new Intent(getContext(), AccountSettingsActivity.class)));

        view.findViewById(R.id.row_storage_permission).setOnClickListener(v ->
                PermissionUi.start(requireContext(), PermissionInventory.storageItem().id()));

        view.findViewById(R.id.row_notification_permission).setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                PermissionUi.start(requireContext(), PermissionInventory.ID_NOTIFICATIONS);
            } else {
                Toast.makeText(getContext(),
                        "Notifications don't need a separate permission on this Android version",
                        Toast.LENGTH_SHORT).show();
            }
        });

        view.findViewById(R.id.button_check_permissions_again).setOnClickListener(v -> {
            PermissionChecker.recheck(requireContext());
            refreshPermissionStatuses();
            Toast.makeText(getContext(), "Permission status refreshed", Toast.LENGTH_SHORT).show();
        });
        view.findViewById(R.id.button_open_permission_setup).setOnClickListener(v ->
                PermissionUi.startWithOptions(requireContext(), null, true));

        view.findViewById(R.id.row_device_admin).setOnClickListener(v ->
                Toast.makeText(getContext(),
                        "PhoneServer doesn't use Device Admin - there's nothing to enable here",
                        Toast.LENGTH_LONG).show());

        view.findViewById(R.id.row_security_center).setOnClickListener(v ->
                startActivity(new Intent(getContext(), SecurityCenterActivity.class)));
        view.findViewById(R.id.row_advanced_networking).setOnClickListener(v ->
                startActivity(new Intent(getContext(), AdvancedNetworkingActivity.class)));
        view.findViewById(R.id.row_tailscale_public_access).setOnClickListener(v ->
                startActivity(new Intent(getContext(), com.yadaventerprise.phoneserver.ui.network.TailscaleActivity.class)));
        view.findViewById(R.id.row_watchdog).setOnClickListener(v ->
                startActivity(new Intent(getContext(), WatchdogDashboardActivity.class)));

        view.findViewById(R.id.row_process_manager).setOnClickListener(v ->
                startActivity(new Intent(getContext(), ProcessManagerActivity.class)));

        view.findViewById(R.id.row_resource_monitor).setOnClickListener(v ->
                startActivity(new Intent(getContext(), com.yadaventerprise.phoneserver.ui.system.ResourceMonitorActivity.class)));

        view.findViewById(R.id.row_advanced_settings).setOnClickListener(v ->
                startActivity(new Intent(getContext(), AdvancedSettingsActivity.class)));

        view.findViewById(R.id.row_ad_network).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), AdNetworkActivity.class)));

        view.findViewById(R.id.row_server_service).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), ServerServiceActivity.class)));
        view.findViewById(R.id.row_startup_reboot).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), StartupRebootActivity.class)));
        view.findViewById(R.id.row_network_monitoring).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), com.yadaventerprise.phoneserver.ui.androidfeatures.NetworkMonitoringActivity.class)));
        view.findViewById(R.id.row_reconnection_settings).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), com.yadaventerprise.phoneserver.ui.androidfeatures.ReconnectionSettingsActivity.class)));
        view.findViewById(R.id.row_transfer_notifications).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), com.yadaventerprise.phoneserver.ui.androidfeatures.TransferNotificationsActivity.class)));
        view.findViewById(R.id.row_battery_optimization).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), com.yadaventerprise.phoneserver.ui.androidfeatures.BatteryOptimizationActivity.class)));
        view.findViewById(R.id.row_wake_lock_management).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), com.yadaventerprise.phoneserver.ui.androidfeatures.WakeLockManagementActivity.class)));
        view.findViewById(R.id.row_battery_thermal).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), com.yadaventerprise.phoneserver.ui.androidfeatures.BatteryThermalActivity.class)));
        view.findViewById(R.id.row_storage_diagnostics).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), com.yadaventerprise.phoneserver.ui.androidfeatures.StorageDiagnosticsActivity.class)));
        view.findViewById(R.id.row_biometric_app_lock).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), BiometricAppLockActivity.class)));
        view.findViewById(R.id.row_quick_settings_tile).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), QuickSettingsTileActivity.class)));
        view.findViewById(R.id.row_home_screen_widgets).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), HomeScreenWidgetsActivity.class)));
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshAuthSubtitle();
        refreshPermissionStatuses();
    }

    private void refreshAuthSubtitle() {
        Context context = getContext();
        if (context == null || authSubtitle == null) return;
        String username = ContentStore.getUsername(context);
        String password = ContentStore.getPassword(context);
        if (password.isEmpty()) {
            authSubtitle.setText("No password set - open access on your Wi-Fi");
        } else if (!username.isEmpty()) {
            authSubtitle.setText("Username & password set");
        } else {
            authSubtitle.setText("Password set");
        }
    }

    private void refreshPermissionStatuses() {
        Context context = getContext();
        if (context == null) return;

        PermissionChecker.recheck(context);
        setStatusIcon(storageStatusIcon, PermissionChecker.isGranted(context,
                PermissionInventory.storageItem().id()));
        setStatusIcon(bootStatusIcon, ContentStore.getStartOnBoot(context));
        setStatusIcon(notificationStatusIcon, PermissionChecker.isGranted(context,
                PermissionInventory.ID_NOTIFICATIONS));

        if (permissionLastCheckedText != null) {
            permissionLastCheckedText.setText(PermissionUi.formatLastChecked(
                    context, PermissionStore.lastCheckedMillis(context)));
        }
        if (permissionManagerRows != null) {
            permissionManagerRows.removeAllViews();
            for (PermissionChecker.Evaluation evaluation : PermissionChecker.evaluateAll(context)) {
                permissionManagerRows.addView(PermissionUi.managerRow(context, evaluation, v ->
                        startConfigurableStep(evaluation.item)));
            }
        }
    }

    private void startConfigurableStep(com.yadaventerprise.phoneserver.data.permissions.PermissionItem item) {
        if (!item.isConfigurable()) return;
        PermissionUi.start(requireContext(), item.id());
    }

    private void setStatusIcon(ImageView icon, boolean granted) {
        if (icon == null) return;
        icon.setImageResource(granted ? R.drawable.ic_check_circle : R.drawable.ic_minus_circle);
    }
}
