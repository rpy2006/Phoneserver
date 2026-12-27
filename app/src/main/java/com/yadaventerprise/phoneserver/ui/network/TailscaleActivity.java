package com.yadaventerprise.phoneserver.ui.network;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.network.tunnel.MagicDns;
import com.yadaventerprise.phoneserver.data.network.tunnel.TailscaleLinkBuilder;
import com.yadaventerprise.phoneserver.data.network.tunnel.TailscaleStatus;
import com.yadaventerprise.phoneserver.data.network.tunnel.TunnelClientDetector;
import com.yadaventerprise.phoneserver.data.network.tunnel.TunnelSettingsStore;
import com.yadaventerprise.phoneserver.network.diagnostics.NetworkDiagnostic;
import com.yadaventerprise.phoneserver.network.diagnostics.NetworkDiagnostics;
import org.json.JSONObject;

/**
 * Detects the installed Tailscale client, reports locally visible state, and builds
 * verified HTTP links to PhoneServer over the tailnet.
 */
public class TailscaleActivity extends AppCompatActivity {

    private TextView statusText;
    private TextView magicResult;
    private EditText suffixInput;
    private EditText nameInput;
    private TextView linkStatus;
    private TextView baseUrlText;
    private EditText hostInput;
    private EditText pathInput;
    private TextView createdLinkText;
    private volatile String currentBaseUrl = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_tailscale);

        statusText = findViewById(R.id.tailscale_status_text);
        magicResult = findViewById(R.id.magic_result_text);
        suffixInput = findViewById(R.id.magic_suffix_input);
        nameInput = findViewById(R.id.magic_name_input);
        linkStatus = findViewById(R.id.tailscale_link_status);
        baseUrlText = findViewById(R.id.tailscale_base_url);
        hostInput = findViewById(R.id.tailscale_host_input);
        pathInput = findViewById(R.id.tailscale_path_input);
        createdLinkText = findViewById(R.id.tailscale_created_link);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.refresh_button).setOnClickListener(v -> refreshStatus());
        findViewById(R.id.open_tailscale_button).setOnClickListener(v -> openClient());
        findViewById(R.id.resolve_magic_button).setOnClickListener(v -> resolve());
        findViewById(R.id.tailscale_save_host).setOnClickListener(v -> saveHost());
        findViewById(R.id.tailscale_test_link).setOnClickListener(v -> testLink());
        findViewById(R.id.tailscale_copy_url).setOnClickListener(v -> copyServerUrl());
        findViewById(R.id.tailscale_open_url).setOnClickListener(v -> openServerUrl());
        findViewById(R.id.tailscale_create_link).setOnClickListener(v -> createLink());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        suffixInput.setText(TunnelSettingsStore.get(getApplicationContext()).getMagicDnsSuffix());
        hostInput.setText(TunnelSettingsStore.get(getApplicationContext()).getTailscaleHost());
    }

    private void refreshStatus() {
        StringBuilder text = new StringBuilder();
        TunnelClientDetector.ClientStatus client = TunnelClientDetector.detect(
                getApplicationContext(), TunnelClientDetector.TAILSCALE_PACKAGE);
        text.append(client.describe()).append("\n\n");
        java.util.List<TailscaleStatus.Address> addresses = TailscaleStatus.localAddresses();
        if (addresses.isEmpty()) {
            text.append("Local tunnel address: none visible to this app.\n");
        } else {
            text.append("Local tunnel address(es):\n");
            for (TailscaleStatus.Address address : addresses) {
                text.append("  ").append(address.interfaceName).append(" · ").append(address.address);
                text.append(address.tailscaleRange ? " (100.64/10)" : " (non-standard range)").append('\n');
            }
        }
        text.append("\nLocation information is interface-only; peer status and login state live inside the Tailscale app.");
        statusText.setText(text.toString());
        updateLinkStatus(false);
    }

    private void updateLinkStatus(boolean testReachability) {
        linkStatus.setText(testReachability
                ? "Testing PhoneServer on Tailscale…"
                : "Checking Tailscale address…");
        new Thread(() -> {
            final JSONObject result = TailscaleLinkBuilder.resolve(getApplicationContext(), testReachability);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                String base = result.optString("baseUrl", "");
                currentBaseUrl = base;
                if (!base.isEmpty()) {
                    baseUrlText.setText(base);
                    baseUrlText.setVisibility(android.view.View.VISIBLE);
                } else {
                    baseUrlText.setVisibility(android.view.View.GONE);
                }
                StringBuilder msg = new StringBuilder();
                msg.append(result.optBoolean("installed", false)
                        ? "Tailscale app: installed\n" : "Tailscale app: not installed\n");
                msg.append("Tailnet address candidates: ").append(result.optInt("candidateCount", 0)).append('\n');
                if (result.optBoolean("reachable", false)) {
                    msg.append("PhoneServer verified reachable over Tailscale on port ")
                            .append(result.optInt("port", 8080)).append('.');
                } else {
                    msg.append(result.optString("error", "Reachability not verified."));
                }
                linkStatus.setText(msg.toString());
            });
        }, "Tailscale-Link-Check").start();
    }

    private void saveHost() {
        String host = TailscaleLinkBuilder.normalizeHost(text(hostInput));
        if (host.isEmpty()) {
            Toast.makeText(this, "Enter a 100.x.y.z address or a valid hostname", Toast.LENGTH_SHORT).show();
            return;
        }
        TunnelSettingsStore.get(getApplicationContext()).setTailscaleHost(host);
        hostInput.setText(host);
        Toast.makeText(this, "Saved " + host, Toast.LENGTH_SHORT).show();
        updateLinkStatus(true);
    }

    private void testLink() {
        String typed = TailscaleLinkBuilder.normalizeHost(text(hostInput));
        if (!typed.isEmpty() && !typed.equals(TunnelSettingsStore.get(getApplicationContext()).getTailscaleHost())) {
            TunnelSettingsStore.get(getApplicationContext()).setTailscaleHost(typed);
        }
        updateLinkStatus(true);
    }

    private void copyServerUrl() {
        if (currentBaseUrl.isEmpty()) {
            Toast.makeText(this, "No verified Tailscale URL yet; run Test Connection first", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("PhoneServer URL", currentBaseUrl));
        Toast.makeText(this, "Copied " + currentBaseUrl, Toast.LENGTH_SHORT).show();
    }

    private void openServerUrl() {
        if (currentBaseUrl.isEmpty()) {
            Toast.makeText(this, "No verified Tailscale URL yet; run Test Connection first", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(currentBaseUrl)));
        } catch (Exception e) {
            Toast.makeText(this, "Could not open browser", Toast.LENGTH_SHORT).show();
        }
    }

    private void createLink() {
        String rawPath = text(pathInput);
        String path = TailscaleLinkBuilder.normalizePath(rawPath);
        if (path == null) {
            Toast.makeText(this, "Enter a non-admin path like sites/landing/ or s/TOKEN", Toast.LENGTH_SHORT).show();
            return;
        }
        linkStatus.setText("Checking Tailscale reachability…");
        new Thread(() -> {
            final JSONObject result = TailscaleLinkBuilder.resolve(getApplicationContext(), true);
            final String url = result.optBoolean("reachable", false)
                    ? TailscaleLinkBuilder.link(result.optString("baseUrl", ""), path) : "";
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                String base = result.optString("baseUrl", "");
                currentBaseUrl = base;
                if (!base.isEmpty()) {
                    baseUrlText.setText(base);
                    baseUrlText.setVisibility(android.view.View.VISIBLE);
                }
                if (url.isEmpty()) {
                    linkStatus.setText(result.optString("error",
                            "Tailscale address is not reachable. Connect Tailscale and start the server."));
                    createdLinkText.setVisibility(android.view.View.GONE);
                    return;
                }
                linkStatus.setText("PhoneServer verified reachable over Tailscale.");
                createdLinkText.setText(url);
                createdLinkText.setVisibility(android.view.View.VISIBLE);
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("PhoneServer link", url));
                Toast.makeText(this, "Tailscale link created and copied", Toast.LENGTH_SHORT).show();
            });
        }, "Tailscale-Create-Link").start();
    }

    private void openClient() {
        TunnelClientDetector.ClientStatus client = TunnelClientDetector.detect(
                getApplicationContext(), TunnelClientDetector.TAILSCALE_PACKAGE);
        Intent intent = TunnelClientDetector.launchIntent(
                getApplicationContext(), TunnelClientDetector.TAILSCALE_PACKAGE);
        if (intent != null) {
            try {
                startActivity(intent);
                return;
            } catch (Exception ignored) {
            }
        }
        if (!client.installed) {
            openInstallPage();
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("tailscale://")));
            return;
        } catch (Exception ignored) {
        }
        Toast.makeText(this,
                "Tailscale is installed but cannot be opened. Open it manually from your app drawer.",
                Toast.LENGTH_LONG).show();
    }

    private void openInstallPage() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("market://details?id=" + TunnelClientDetector.TAILSCALE_PACKAGE)));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://play.google.com/store/apps/details?id="
                                + TunnelClientDetector.TAILSCALE_PACKAGE)));
            } catch (Exception e2) {
                Toast.makeText(this,
                        "Tailscale is not installed. Install it from Play Store, then sign in and connect.",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void resolve() {
        final String name = text(nameInput);
        final String suffix = MagicDns.normalizeSuffix(text(suffixInput));
        if (!MagicDns.isAllowedName(name, suffix)) {
            magicResult.setText("Enter a hostname inside ." + suffix);
            return;
        }
        TunnelSettingsStore.get(getApplicationContext()).setMagicDnsSuffix(suffix);
        magicResult.setText("Resolving " + name + "…");
        new Thread(() -> {
            final NetworkDiagnostic result = NetworkDiagnostics.dns(name);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                StringBuilder text = new StringBuilder();
                text.append("Status: ").append(result.status).append('\n');
                if (!result.detail.isEmpty()) text.append(result.detail).append('\n');
                if (!result.error.isEmpty()) text.append("Error: ").append(result.error).append('\n');
                text.append("\nDNS resolution only; it does not prove PhoneServer is reachable at this name.");
                magicResult.setText(text.toString());
            });
        }, "MagicDns-Resolve").start();
    }

    private static String text(EditText field) {
        return field.getText() == null ? "" : field.getText().toString().trim();
    }
}
