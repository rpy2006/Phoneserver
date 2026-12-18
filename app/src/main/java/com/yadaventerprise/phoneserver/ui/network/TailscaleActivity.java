package com.yadaventerprise.phoneserver.ui.network;

import android.content.Intent;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.network.tunnel.MagicDns;
import com.yadaventerprise.phoneserver.data.network.tunnel.TailscaleStatus;
import com.yadaventerprise.phoneserver.data.network.tunnel.TunnelClientDetector;
import com.yadaventerprise.phoneserver.data.network.tunnel.TunnelSettingsStore;
import com.yadaventerprise.phoneserver.network.diagnostics.NetworkDiagnostic;
import com.yadaventerprise.phoneserver.network.diagnostics.NetworkDiagnostics;

/** Detects the installed Tailscale client and reports locally visible state. */
public class TailscaleActivity extends AppCompatActivity {

    private TextView statusText;
    private TextView magicResult;
    private EditText suffixInput;
    private EditText nameInput;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_tailscale);

        statusText = findViewById(R.id.tailscale_status_text);
        magicResult = findViewById(R.id.magic_result_text);
        suffixInput = findViewById(R.id.magic_suffix_input);
        nameInput = findViewById(R.id.magic_name_input);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.refresh_button).setOnClickListener(v -> refreshStatus());
        findViewById(R.id.open_tailscale_button).setOnClickListener(v -> openClient());
        findViewById(R.id.resolve_magic_button).setOnClickListener(v -> resolve());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        suffixInput.setText(TunnelSettingsStore.get(getApplicationContext()).getMagicDnsSuffix());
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
    }

    private void openClient() {
        Intent intent = TunnelClientDetector.launchIntent(
                getApplicationContext(), TunnelClientDetector.TAILSCALE_PACKAGE);
        if (intent == null) {
            Toast.makeText(this, "Tailscale is not installed or has no launcher", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open Tailscale", Toast.LENGTH_SHORT).show();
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
