package com.yadaventerprise.phoneserver.data.permissions;

import android.Manifest;
import android.os.Build;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.permissions.PermissionItem.Kind;
import com.yadaventerprise.phoneserver.data.permissions.PermissionItem.Requirement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Audited inventory of every Android permission in PhoneServer.
 *
 * <p>Only capabilities used by implemented code appear here. Permissions that no
 * feature uses (Contacts, Bluetooth, Location, Microphone, Wi-Fi multicast, SMS)
 * are deliberately absent and never requested. Broad storage access and optional
 * feature permissions are marked {@link Requirement#OPTIONAL}.</p>
 */
public final class PermissionInventory {

    public static final String ID_NOTIFICATIONS = "notifications";
    public static final String ID_BATTERY = "battery";
    public static final String ID_ALL_FILES = "all_files";
    public static final String ID_LEGACY_STORAGE = "legacy_storage";
    public static final String ID_PHOTO_BACKUP = "photo_backup";
    public static final String ID_CAMERA = "camera";

    /** Permissions evaluated and deliberately not requested in this build. */
    public static final String NOT_REQUESTED_NOTE =
            "Not requested: Contacts, Bluetooth, Location, Microphone, Wi-Fi multicast and SMS "
                    + "— no implemented PhoneServer feature uses them. File picking and folder "
                    + "access use the Android Storage Access Framework where possible.";

    private PermissionInventory() {
    }

    public static List<PermissionItem> items() {
        return itemsForSdk(Build.VERSION.SDK_INT);
    }

    /** Pure-JVM builder so version-specific entries can be verified in tests. */
    public static List<PermissionItem> itemsForSdk(int sdk) {
        List<PermissionItem> items = new ArrayList<>();
        items.add(PermissionItem.builder("core_network")
                .title("Internet & network state")
                .purpose("Run the local HTTP/HTTPS server, discover the LAN address and monitor connectivity.")
                .feature("Local server, network monitor and diagnostics")
                .consequence("The local server and network features cannot run.")
                .requirement(Requirement.SYSTEM)
                .kind(Kind.INSTALL_TIME)
                .runtimePermissions(Manifest.permission.INTERNET, Manifest.permission.ACCESS_NETWORK_STATE)
                .iconRes(R.drawable.ic_wifi)
                .build());

        items.add(PermissionItem.builder("foreground_service")
                .title("Foreground service")
                .purpose("Keep the local server running in the background with a visible status notification.")
                .feature("ServerService (dataSync type on Android 14+)")
                .consequence("Android may stop the background server shortly after leaving the app.")
                .requirement(Requirement.SYSTEM)
                .kind(Kind.INSTALL_TIME)
                .runtimePermissions(Manifest.permission.FOREGROUND_SERVICE,
                        Manifest.permission.FOREGROUND_SERVICE_DATA_SYNC)
                .iconRes(R.drawable.ic_server_stack)
                .build());

        items.add(PermissionItem.builder("wake_lock")
                .title("Wake lock")
                .purpose("Keep the CPU awake for active server work and transfers when enabled.")
                .feature("WakeLockManager and ServerService")
                .consequence("Active transfers and server work may pause while the screen is off.")
                .requirement(Requirement.SYSTEM)
                .kind(Kind.INSTALL_TIME)
                .runtimePermissions(Manifest.permission.WAKE_LOCK)
                .iconRes(R.drawable.ic_power)
                .build());

        items.add(PermissionItem.builder(ID_NOTIFICATIONS)
                .title("Notifications")
                .purpose("Show the ongoing server status notification and transfer alerts.")
                .feature("Foreground server status and notifications")
                .consequence("The server still runs, but its status notification appears only in Task Manager "
                        + "and transfer alerts are suppressed.")
                .requirement(Requirement.REQUIRED)
                .kind(Kind.RUNTIME)
                .runtimePermissions(Manifest.permission.POST_NOTIFICATIONS)
                .iconRes(R.drawable.ic_bell)
                .minSdk(Build.VERSION_CODES.TIRAMISU)
                .build());

        items.add(PermissionItem.builder(ID_BATTERY)
                .title("Battery optimization")
                .purpose("Exempt PhoneServer from Doze so Android does not stop the background server.")
                .feature("Background server reliability")
                .consequence("Android may pause the server while the screen is off; you can still use "
                        + "the server whenever the app is open.")
                .requirement(Requirement.OPTIONAL)
                .kind(Kind.SPECIAL_SETTINGS)
                .iconRes(R.drawable.ic_power)
                .build());

        items.add(PermissionItem.builder(ID_ALL_FILES)
                .title("All files access")
                .purpose("Browse the whole device and save uploads to public Pictures, Movies, Music and "
                        + "Download folders.")
                .feature("Whole-device file browser and public-folder uploads (optional)")
                .consequence("Use the Android file picker (SAF) and the app's own storage instead; "
                        + "broad storage access is not needed for basic server operation.")
                .requirement(Requirement.OPTIONAL)
                .kind(Kind.SPECIAL_SETTINGS)
                .runtimePermissions("android.permission.MANAGE_EXTERNAL_STORAGE")
                .iconRes(R.drawable.ic_folder)
                .minSdk(Build.VERSION_CODES.R)
                .build());

        items.add(PermissionItem.builder(ID_LEGACY_STORAGE)
                .title("Storage access")
                .purpose("Read and write files in shared device storage for browsing and uploads.")
                .feature("Whole-device file browser and public-folder uploads (optional)")
                .consequence("Use the Android file picker (SAF) and the app's own storage instead.")
                .requirement(Requirement.OPTIONAL)
                .kind(Kind.RUNTIME)
                .runtimePermissions(sdk <= Build.VERSION_CODES.P
                        ? new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE,
                                Manifest.permission.READ_EXTERNAL_STORAGE}
                        : new String[]{Manifest.permission.READ_EXTERNAL_STORAGE})
                .iconRes(R.drawable.ic_folder)
                .maxSdk(Build.VERSION_CODES.Q)
                .build());

        items.add(mediaBackupItem(sdk));

        items.add(PermissionItem.builder(ID_CAMERA)
                .title("Camera")
                .purpose("Scan a QR code to pair with another PhoneServer device.")
                .feature("QR scanner (optional)")
                .consequence("Manual pairing still works; only camera QR scanning is unavailable.")
                .requirement(Requirement.OPTIONAL)
                .kind(Kind.RUNTIME)
                .runtimePermissions(Manifest.permission.CAMERA)
                .iconRes(R.drawable.ic_qr)
                .build());

        items.add(PermissionItem.builder("biometric")
                .title("Biometric authentication")
                .purpose("Local reauthentication for app lock and sensitive Security Center actions.")
                .feature("Biometric app lock (device-dependent)")
                .consequence("Use the password/PIN lock instead; no runtime permission to grant.")
                .requirement(Requirement.OPTIONAL)
                .kind(Kind.INSTALL_TIME)
                .runtimePermissions(Manifest.permission.USE_BIOMETRIC)
                .iconRes(R.drawable.ic_shield)
                .build());

        items.add(PermissionItem.builder("boot")
                .title("Start on boot")
                .purpose("Restore scheduled tasks and the server after a device reboot when enabled.")
                .feature("Start on Boot setting")
                .consequence("Start the server manually after a reboot.")
                .requirement(Requirement.OPTIONAL)
                .kind(Kind.INSTALL_TIME)
                .runtimePermissions(Manifest.permission.RECEIVE_BOOT_COMPLETED)
                .iconRes(R.drawable.ic_history)
                .build());

        return Collections.unmodifiableList(items);
    }

    /** Configurable steps for the sequential onboarding workflow on this Android version. */
    public static List<PermissionItem> configurableItems(int sdk) {
        List<PermissionItem> steps = new ArrayList<>();
        for (PermissionItem item : itemsForSdk(sdk)) {
            if (item.isConfigurable() && item.appliesToSdk(sdk)) steps.add(item);
        }
        return Collections.unmodifiableList(steps);
    }

    public static PermissionItem find(String id) {
        return findForSdk(id, Build.VERSION.SDK_INT);
    }

    public static PermissionItem findForSdk(String id, int sdk) {
        if (id == null) return null;
        for (PermissionItem item : itemsForSdk(sdk)) {
            if (id.equals(item.id())) return item;
        }
        return null;
    }

    /** Storage access entry appropriate for the current Android version. */
    public static PermissionItem storageItem() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? find(ID_ALL_FILES) : find(ID_LEGACY_STORAGE);
    }

    private static PermissionItem mediaBackupItem(int sdk) {
        PermissionItem.Builder builder = PermissionItem.builder(ID_PHOTO_BACKUP)
                .title("Photos & videos")
                .purpose("Enumerate device photos and videos through MediaStore for the Photo Backup module.")
                .feature("Photo Backup (optional)")
                .consequence("Photo Backup cannot see device media; all other features keep working.")
                .requirement(Requirement.OPTIONAL)
                .kind(Kind.RUNTIME)
                .iconRes(R.drawable.ic_eye);
        if (sdk >= Build.VERSION_CODES.TIRAMISU) {
            return builder.runtimePermissions(Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO).build();
        }
        return builder.runtimePermissions(Manifest.permission.READ_EXTERNAL_STORAGE).build();
    }
}
