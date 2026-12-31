package com.yadaventerprise.phoneserver.ui.network;

import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.network.http.NetworkOverviewApi;
import com.yadaventerprise.phoneserver.ui.remote.RemoteAccessSettingsActivity;
import com.yadaventerprise.phoneserver.ui.remote.RemoteManagementActivity;
import com.yadaventerprise.phoneserver.ui.security.HttpsSetupActivity;
import org.json.JSONArray;
import org.json.JSONObject;

/** Stage 1 of Advanced Networking: real listener, address and remote-access state. */
public class AdvancedNetworkingActivity extends AppCompatActivity {

    private TextView overviewText;
    private TextView addressText;
    private TextView remoteAccessText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_advanced_networking);

        overviewText = findViewById(R.id.network_overview_text);
        addressText = findViewById(R.id.address_text);
        remoteAccessText = findViewById(R.id.remote_access_text);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.refresh_button).setOnClickListener(v -> refresh());
        findViewById(R.id.row_remote_access).setOnClickListener(
                v -> open(RemoteAccessSettingsActivity.class));
        findViewById(R.id.row_https_setup).setOnClickListener(v -> open(HttpsSetupActivity.class));
        findViewById(R.id.row_remote_management).setOnClickListener(
                v -> open(RemoteManagementActivity.class));
        findViewById(R.id.row_network_diagnostics).setOnClickListener(
                v -> open(NetworkDiagnosticsActivity.class));
        findViewById(R.id.row_connection_monitor).setOnClickListener(
                v -> open(ConnectionMonitorActivity.class));
        findViewById(R.id.row_ip_rules).setOnClickListener(
                v -> open(com.yadaventerprise.phoneserver.ui.security.BlockedIpsActivity.class));
        findViewById(R.id.row_device_pairing).setOnClickListener(
                v -> open(com.yadaventerprise.phoneserver.ui.remote.DevicePairingActivity.class));
        findViewById(R.id.row_network_profiles).setOnClickListener(v -> open(NetworkProfilesActivity.class));
        findViewById(R.id.row_bandwidth_control).setOnClickListener(v -> open(BandwidthControlActivity.class));
        findViewById(R.id.row_ddns).setOnClickListener(v -> open(DdnsActivity.class));
        findViewById(R.id.row_reverse_proxy).setOnClickListener(v -> open(ReverseProxyActivity.class));
        findViewById(R.id.row_load_balancer).setOnClickListener(v -> open(LoadBalancerActivity.class));
        findViewById(R.id.row_tunnel_manager).setOnClickListener(v -> open(TunnelManagerActivity.class));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void open(Class<?> activity) {
        startActivity(new Intent(this, activity));
    }

    private void refresh() {
        new Thread(() -> {
            String overview;
            String addresses;
            String remote;
            try {
                JSONObject json = NetworkOverviewApi.overviewJson(getApplicationContext());
                overview = formatOverview(json);
                addresses = formatAddresses(json);
                remote = formatRemoteAccess(json);
            } catch (Exception e) {
                String detail = e.getMessage() == null ? "unknown error" : e.getMessage();
                overview = "Listener state unavailable: " + detail;
                addresses = "Addresses unavailable: " + detail;
                remote = "Remote access state unavailable: " + detail;
            }
            final String finalOverview = overview;
            final String finalAddresses = addresses;
            final String finalRemote = remote;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                overviewText.setText(finalOverview);
                addressText.setText(finalAddresses);
                remoteAccessText.setText(finalRemote);
            });
        }, "AdvancedNetworking-Refresh").start();
    }

    static String formatOverview(JSONObject json) {
        JSONObject listeners = json.optJSONObject("listeners");
        JSONObject http = listeners == null ? new JSONObject() : listeners.optJSONObject("http");
        JSONObject https = listeners == null ? new JSONObject() : listeners.optJSONObject("https");
        StringBuilder text = new StringBuilder();
        text.append("HTTP listener: ").append(yesNo(http.optBoolean("running")))
                .append(" · port ").append(http.optInt("port")).append('\n');
        text.append("HTTP address: ").append(value(http, "localUrl")).append('\n');
        text.append("LAN file access: ")
                .append(yesNo(http.optBoolean("remoteFileAccessEnabled"))).append('\n');
        text.append("HTTPS listener: ")
                .append(https.optBoolean("running") ? "active"
                        : (https.optBoolean("enabledInConfig") ? "configured, not active" : "disabled"))
                .append(" · port ").append(https.optInt("port")).append('\n');
        text.append("HTTPS address: ").append(value(https, "localUrl")).append('\n');
        text.append("Configured public URL: ");
        String publicUrl = value(https, "publicUrl");
        text.append(publicUrl.isEmpty() ? "none (not verified reachable)" : publicUrl).append('\n');
        text.append("Certificate: ")
                .append(https.optBoolean("certificateAvailable") ? "available" : "not generated");
        String fingerprint = value(https, "certificateFingerprint");
        if (!fingerprint.isEmpty()) {
            text.append(" · ").append(shortFingerprint(fingerprint));
        }
        text.append('\n');
        text.append("Uptime: ").append(formatDuration(json.optLong("uptimeMillis")));
        return text.toString();
    }

    static String formatAddresses(JSONObject json) {
        StringBuilder text = new StringBuilder();
        String local = value(json, "localAddress");
        text.append("Local IPv4: ").append(local.isEmpty() ? "none" : local).append('\n');
        String publicUrl = value(json, "publicAddress");
        text.append("Public address: ").append(publicUrl.isEmpty()
                ? "none configured (this app does not discover a public IP)" : publicUrl).append('\n');

        JSONArray addresses = json.optJSONArray("addresses");
        if (addresses == null || addresses.length() == 0) {
            text.append("No active non-loopback network interfaces.");
            return text.toString();
        }
        text.append("Interfaces:");
        for (int i = 0; i < addresses.length(); i++) {
            JSONObject address = addresses.optJSONObject(i);
            if (address == null) continue;
            text.append("\n  ").append(value(address, "interface"))
                    .append(" · ").append(value(address, "family"))
                    .append(" · ").append(value(address, "kind"))
                    .append(" · ").append(value(address, "address"));
        }
        return text.toString();
    }

    static String formatRemoteAccess(JSONObject json) {
        JSONObject remote = json.optJSONObject("remoteAccess");
        if (remote == null) return "Remote access state unavailable.";
        StringBuilder text = new StringBuilder();
        text.append("Remote management: ")
                .append(yesNo(remote.optBoolean("enabled"))).append('\n');
        text.append("HTTPS required: ").append(yesNo(remote.optBoolean("requireHttps"))).append('\n');
        text.append("Pairing allowed: ").append(yesNo(remote.optBoolean("allowPairing"))).append('\n');
        text.append("Remote files: ").append(yesNo(remote.optBoolean("allowRemoteFiles"))).append('\n');
        text.append("Server control: ").append(yesNo(remote.optBoolean("allowServerControl"))).append('\n');
        text.append("Session lifetime: ")
                .append(remote.optInt("sessionTtlMinutes")).append(" minutes\n");
        if (remote.optBoolean("enabled") && !remote.optBoolean("safeForPublicUse")) {
            text.append("WARNING: remote management is enabled without both HTTPS and requireHttps. "
                    + "Use HTTPS before connecting from outside this device.");
        } else {
            text.append("Remote management requires HTTPS and explicit approval for each paired device.");
        }
        return text.toString();
    }

    private static String value(JSONObject json, String key) {
        if (json == null) return "";
        Object value = json.opt(key);
        if (value == null || JSONObject.NULL.equals(value)) return "";
        return String.valueOf(value);
    }

    private static String yesNo(boolean value) {
        return value ? "yes" : "no";
    }

    private static String shortFingerprint(String fingerprint) {
        if (fingerprint.length() <= 23) return fingerprint;
        return fingerprint.substring(0, 23) + "…";
    }

    private static String formatDuration(long millis) {
        if (millis <= 0) return "not running";
        long seconds = millis / 1000;
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        long secs = seconds % 60;
        return hours + "h " + minutes + "m " + secs + "s";
    }
}
