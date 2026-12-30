package com.yadaventerprise.phoneserver.ui.main;

import android.content.Context;
import android.graphics.drawable.Drawable;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.ads.AdNetworkActivity;
import com.yadaventerprise.phoneserver.ui.androidfeatures.BatteryOptimizationActivity;
import com.yadaventerprise.phoneserver.ui.androidfeatures.BiometricAppLockActivity;
import com.yadaventerprise.phoneserver.ui.androidfeatures.HomeScreenWidgetsActivity;
import com.yadaventerprise.phoneserver.ui.androidfeatures.QuickSettingsTileActivity;
import com.yadaventerprise.phoneserver.ui.androidfeatures.ServerServiceActivity;
import com.yadaventerprise.phoneserver.ui.androidfeatures.StartupRebootActivity;
import com.yadaventerprise.phoneserver.ui.androidfeatures.StorageDiagnosticsActivity;
import com.yadaventerprise.phoneserver.ui.androidfeatures.TransferNotificationsActivity;
import com.yadaventerprise.phoneserver.ui.androidfeatures.WakeLockManagementActivity;
import com.yadaventerprise.phoneserver.ui.api.ApiTokensActivity;
import com.yadaventerprise.phoneserver.ui.hosting.ImportRepositoryActivity;
import com.yadaventerprise.phoneserver.ui.hosting.MyDeploymentsActivity;
import com.yadaventerprise.phoneserver.ui.hosting.RuntimeManagementActivity;
import com.yadaventerprise.phoneserver.ui.modules.AutomationHubActivity;
import com.yadaventerprise.phoneserver.ui.modules.ClipboardSyncActivity;
import com.yadaventerprise.phoneserver.ui.modules.DbBrowserActivity;
import com.yadaventerprise.phoneserver.ui.modules.MediaServerActivity;
import com.yadaventerprise.phoneserver.ui.modules.NotesServerActivity;
import com.yadaventerprise.phoneserver.ui.modules.NotificationHubActivity;
import com.yadaventerprise.phoneserver.ui.modules.PasswordVaultActivity;
import com.yadaventerprise.phoneserver.ui.modules.PhotoBackupActivity;
import com.yadaventerprise.phoneserver.ui.modules.QrManagerActivity;
import com.yadaventerprise.phoneserver.ui.modules.StatusPageActivity;
import com.yadaventerprise.phoneserver.ui.modules.WebsiteHostingActivity;
import com.yadaventerprise.phoneserver.ui.network.ConnectionMonitorActivity;
import com.yadaventerprise.phoneserver.ui.network.NetworkDiagnosticsActivity;
import com.yadaventerprise.phoneserver.ui.permissions.PermissionRequiredActivity;
import com.yadaventerprise.phoneserver.ui.remote.RegisteredDevicesActivity;
import com.yadaventerprise.phoneserver.ui.remote.RemoteAccessSettingsActivity;
import com.yadaventerprise.phoneserver.ui.remote.TrustedDevicesActivity;
import com.yadaventerprise.phoneserver.ui.servers.AdvancedSettingsActivity;
import com.yadaventerprise.phoneserver.ui.sharing.SharingSettingsActivity;
import com.yadaventerprise.phoneserver.ui.sync.SyncConfigActivity;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Index of real PhoneServer destinations reachable from the Home search bar.
 *
 * <p>Combines the canonical navigation drawer menu with curated subpages that
 * require no extra intent arguments. Matching reuses {@link DrawerSearch} so
 * drawer search and global search stay consistent.</p>
 */
final class GlobalSearch {

    static final int MAX_RESULTS = 40;

    private GlobalSearch() {
    }

    static final class Entry {
        final String title;
        final String aliases;
        final String section;
        final int drawerItemId;
        final Class<?> activityClass;
        final int iconRes;
        final Drawable icon;

        Entry(String title, String aliases, String section, int drawerItemId,
                Class<?> activityClass, int iconRes, Drawable icon) {
            this.title = title;
            this.aliases = aliases;
            this.section = section;
            this.drawerItemId = drawerItemId;
            this.activityClass = activityClass;
            this.iconRes = iconRes;
            this.icon = icon;
        }

        boolean isDrawerDestination() {
            return drawerItemId >= 0;
        }
    }

    private static final class Extra {
        final String title;
        final String aliases;
        final int iconRes;
        final Class<?> activityClass;

        Extra(String title, String aliases, int iconRes, Class<?> activityClass) {
            this.title = title;
            this.aliases = aliases;
            this.iconRes = iconRes;
            this.activityClass = activityClass;
        }
    }

    /** Only real, registered activities that launch safely without required extras. */
    private static final Extra[] EXTRAS = {
            new Extra("Photo Backup", "module photo backup gallery media pictures videos",
                    R.drawable.ic_eye, PhotoBackupActivity.class),
            new Extra("Notification Hub", "module notifications alerts transfer status",
                    R.drawable.ic_bell, NotificationHubActivity.class),
            new Extra("Status Page", "module status uptime health",
                    R.drawable.ic_dashboard_grid, StatusPageActivity.class),
            new Extra("Automation Hub", "module automation rules schedule tasks triggers",
                    R.drawable.ic_power, AutomationHubActivity.class),
            new Extra("Website Hosting", "module website hosting deploy pages",
                    R.drawable.ic_globe, WebsiteHostingActivity.class),
            new Extra("Media Server", "module media server playlists streaming music video",
                    R.drawable.ic_server_stack, MediaServerActivity.class),
            new Extra("Notes Server", "module notes server history markdown",
                    R.drawable.ic_description, NotesServerActivity.class),
            new Extra("Password Vault", "module password vault secrets credentials",
                    R.drawable.ic_lock, PasswordVaultActivity.class),
            new Extra("Clipboard Sync", "module clipboard sync copy paste",
                    R.drawable.ic_share, ClipboardSyncActivity.class),
            new Extra("QR Manager", "module qr manager code pairing scanner",
                    R.drawable.ic_qr, QrManagerActivity.class),
            new Extra("Database Browser", "module database browser schema query sql",
                    R.drawable.ic_nav_database, DbBrowserActivity.class),
            new Extra("Sync Configuration", "module sync configuration backup schedule",
                    R.drawable.ic_history, SyncConfigActivity.class),

            new Extra("My Deployments", "hosting github projects deployments builds activity",
                    R.drawable.ic_nav_hosting, MyDeploymentsActivity.class),
            new Extra("Import Repository", "hosting import github repository deploy new project",
                    R.drawable.ic_download, ImportRepositoryActivity.class),
            new Extra("Runtime Management", "hosting runtime management node php python",
                    R.drawable.ic_nav_server, RuntimeManagementActivity.class),

            new Extra("Permission Required", "settings permissions manager notifications camera storage",
                    R.drawable.ic_shield, PermissionRequiredActivity.class),
            new Extra("Server Service", "settings server service foreground start stop status",
                    R.drawable.ic_server_stack, ServerServiceActivity.class),
            new Extra("Battery Optimization", "settings battery optimization doze background",
                    R.drawable.ic_power, BatteryOptimizationActivity.class),
            new Extra("Wake Lock Management", "settings wake lock cpu sleep",
                    R.drawable.ic_power, WakeLockManagementActivity.class),
            new Extra("Start on Boot", "settings startup reboot boot autostart",
                    R.drawable.ic_history, StartupRebootActivity.class),
            new Extra("Storage Diagnostics", "settings storage diagnostics disk space",
                    R.drawable.ic_folder, StorageDiagnosticsActivity.class),
            new Extra("Transfer Notifications", "settings transfer notifications alerts",
                    R.drawable.ic_bell, TransferNotificationsActivity.class),
            new Extra("Biometric App Lock", "settings biometric app lock fingerprint",
                    R.drawable.ic_lock, BiometricAppLockActivity.class),
            new Extra("Quick Settings Tile", "settings quick settings tile",
                    R.drawable.ic_settings_gear, QuickSettingsTileActivity.class),
            new Extra("Home Screen Widgets", "settings home screen widgets",
                    R.drawable.ic_dashboard_grid, HomeScreenWidgetsActivity.class),
            new Extra("Advanced Settings", "settings advanced preferences",
                    R.drawable.ic_settings_gear, AdvancedSettingsActivity.class),
            new Extra("Network Diagnostics", "settings network diagnostics ping dns",
                    R.drawable.ic_wifi, NetworkDiagnosticsActivity.class),
            new Extra("Connection Monitor", "settings connection monitor traffic clients",
                    R.drawable.ic_globe, ConnectionMonitorActivity.class),
            new Extra("Remote Access Settings", "settings remote access tailscale",
                    R.drawable.ic_link, RemoteAccessSettingsActivity.class),
            new Extra("Trusted Devices", "settings trusted devices pairing",
                    R.drawable.ic_nav_devices, TrustedDevicesActivity.class),
            new Extra("Registered Devices", "settings registered devices clients",
                    R.drawable.ic_nav_devices, RegisteredDevicesActivity.class),
            new Extra("API Tokens", "settings api tokens authentication keys",
                    R.drawable.ic_nav_api, ApiTokensActivity.class),
            new Extra("Sharing Settings", "settings file sharing default permissions",
                    R.drawable.ic_nav_share, SharingSettingsActivity.class),
            new Extra("Ad Network", "settings ad network monetization",
                    R.drawable.ic_ads, AdNetworkActivity.class)
    };

    static List<Entry> entries(Context context) {
        return build(DrawerMenuView.readMenu(context));
    }

    /** Pure builder so index size and order can be verified without launching the UI. */
    static List<Entry> build(List<DrawerMenuView.RowSpec> drawerRows) {
        List<Entry> out = new ArrayList<>();
        for (DrawerMenuView.RowSpec row : drawerRows) {
            out.add(new Entry(row.title, DrawerSearch.aliasesFor(row.id), "Navigation",
                    row.id, null, 0, row.icon));
        }
        for (Extra extra : EXTRAS) {
            out.add(new Entry(extra.title, extra.aliases, "Features",
                    -1, extra.activityClass, extra.iconRes, null));
        }
        return Collections.unmodifiableList(out);
    }

    /** Returns ranked, relevant matches for a non-empty query; empty query yields no results. */
    static List<Entry> filter(List<Entry> entries, String query) {
        String needle = DrawerSearch.normalize(query);
        if (needle.isEmpty()) return Collections.emptyList();
        List<Entry> matches = new ArrayList<>();
        for (Entry entry : entries) {
            if (DrawerSearch.matches(needle, entry.title, entry.aliases)) {
                matches.add(entry);
            }
        }
        Collections.sort(matches, Comparator.comparingInt(entry -> rank(entry, needle)));
        return matches.size() > MAX_RESULTS
                ? Collections.unmodifiableList(matches.subList(0, MAX_RESULTS))
                : Collections.unmodifiableList(matches);
    }

    private static int rank(Entry entry, String needle) {
        String title = DrawerSearch.normalize(entry.title);
        if (title.startsWith(needle)) return 0;
        if (title.contains(needle)) return 1;
        return 2;
    }
}
