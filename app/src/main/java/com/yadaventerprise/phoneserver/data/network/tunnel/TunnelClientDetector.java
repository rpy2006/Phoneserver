package com.yadaventerprise.phoneserver.data.network.tunnel;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import java.util.Locale;

/**
 * Detects installed VPN clients. This app never starts, controls or replaces a
 * VPN; it only reports what the user installed and offers an explicit hand-off.
 */
public final class TunnelClientDetector {

    public static final String TAILSCALE_PACKAGE = "com.tailscale.ipn";
    public static final String WIREGUARD_PACKAGE = "com.wireguard.android";

    private TunnelClientDetector() {
    }

    public static ClientStatus detect(Context context, String packageName) {
        ClientStatus status = new ClientStatus(packageName);
        if (context == null || packageName == null) return status;
        try {
            PackageManager manager = context.getApplicationContext().getPackageManager();
            PackageInfo info = manager.getPackageInfo(packageName, 0);
            status.installed = true;
            status.version = info.versionName == null ? "" : info.versionName;
            status.launchable = manager.getLaunchIntentForPackage(packageName) != null;
        } catch (PackageManager.NameNotFoundException ignored) {
            status.installed = false;
        } catch (Exception ignored) {
            status.installed = false;
        }
        return status;
    }

    /** Returns null when the client is not installed or has no launcher activity. */
    public static Intent launchIntent(Context context, String packageName) {
        if (context == null || packageName == null) return null;
        try {
            return context.getApplicationContext().getPackageManager()
                    .getLaunchIntentForPackage(packageName);
        } catch (Exception ignored) {
            return null;
        }
    }

    public static String label(String packageName) {
        if (TAILSCALE_PACKAGE.equals(packageName)) return "Tailscale";
        if (WIREGUARD_PACKAGE.equals(packageName)) return "WireGuard";
        return packageName == null ? "" : packageName;
    }

    public static final class ClientStatus {
        public final String packageName;
        public boolean installed;
        public boolean launchable;
        public String version = "";

        ClientStatus(String packageName) {
            this.packageName = packageName == null ? "" : packageName;
        }

        public String describe() {
            String name = label(packageName);
            if (!installed) return name + ": not installed";
            String text = name + ": installed";
            if (!version.isEmpty()) text += " · version " + version;
            return text + (launchable ? " · can open" : " · no launcher");
        }

        @Override
        public String toString() {
            return describe().toLowerCase(Locale.US);
        }
    }
}
