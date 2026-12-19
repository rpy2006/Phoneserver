package com.yadaventerprise.phoneserver.ui.remote;

import android.content.Intent;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.remote.RemoteDevice;
import com.yadaventerprise.phoneserver.data.remote.RemoteDeviceStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettings;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettingsStore;
import com.yadaventerprise.phoneserver.data.remote.TrustedDeviceService;
import com.yadaventerprise.phoneserver.security.PathGuard;
import com.yadaventerprise.phoneserver.ui.security.BiometricReauth;
import java.util.Collections;
import java.util.List;

/**
 * Security Center view of device trust. Pairing, rename, reauthorization and
 * revocation all reuse the same stores and service as the HTTP API.
 */
public class TrustedDevicesActivity extends AppCompatActivity {

    private TextView summaryText;
    private TextView emptyText;
    private LinearLayout devicesContainer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_trusted_devices);

        summaryText = findViewById(R.id.trusted_summary_text);
        emptyText = findViewById(R.id.trusted_devices_empty);
        devicesContainer = findViewById(R.id.trusted_devices_container);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.pair_button).setOnClickListener(v ->
                startActivity(new Intent(this, DevicePairingActivity.class)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private void load() {
        new Thread(() -> {
            final RemoteSettings settings = RemoteSettingsStore.get(getApplicationContext()).get();
            final List<RemoteDevice> devices = RemoteDeviceStore.get(getApplicationContext()).all();
            Collections.sort(devices, (a, b) -> Long.compare(b.lastSeenAt, a.lastSeenAt));
            runOnUiThread(() -> {
                if (isFinishing()) return;
                long now = System.currentTimeMillis();
                long threshold = settings.offlineThresholdSeconds * 1000L;
                int trusted = 0;
                int online = 0;
                int revoked = 0;
                for (RemoteDevice device : devices) {
                    if (device.revoked) revoked++;
                    else trusted++;
                    if (device.isOnline(now, threshold)) online++;
                }
                summaryText.setText("Trusted: " + trusted + " · Online: " + online
                        + " · Revoked: " + revoked);
                emptyText.setVisibility(devices.isEmpty()
                        ? android.view.View.VISIBLE : android.view.View.GONE);
                devicesContainer.removeAllViews();
                for (RemoteDevice device : devices) addDeviceCard(device, now, threshold);
            });
        }).start();
    }

    private void addDeviceCard(RemoteDevice device, long now, long threshold) {
        LinearLayout card = RemoteUi.card(this);
        String status;
        if (device.revoked) status = "revoked · access blocked";
        else if (device.disconnected) status = "disconnected · reauthorization required";
        else status = device.isOnline(now, threshold) ? "online" : "offline";
        String subtitle = "Status: " + status;
        if (!device.model.isEmpty() || !device.manufacturer.isEmpty()) {
            subtitle += " · " + (device.manufacturer + " " + device.model).trim();
        }
        card.addView(RemoteUi.row(this, R.drawable.ic_device_admin,
                device.name.isEmpty() ? "Unnamed device" : device.name, subtitle));
        card.addView(RemoteUi.detail(this, "Last seen: " + RemoteUi.time(device.lastSeenAt)));
        card.addView(RemoteUi.detail(this, "Registered: " + RemoteUi.time(device.registeredAt)));
        card.addView(RemoteUi.detail(this, device.sessionId.isEmpty()
                ? "No active device session" : "Device session is bound to this device"));

        LinearLayout actions = RemoteUi.actions(this);
        TextView rename = RemoteUi.action(this, "Rename");
        rename.setOnClickListener(v -> showRenameDialog(device));
        actions.addView(rename);

        if (device.disconnected && !device.revoked) {
            TextView reauthorize = RemoteUi.action(this, "Reauthorize");
            reauthorize.setLayoutParams(marginStart());
            reauthorize.setOnClickListener(v -> RemoteUi.confirm(this, "Reauthorize device?",
                    "This clears the disconnected state after local reauthentication. The device keeps its existing trust.",
                    "Reauthorize", () -> BiometricReauth.require(this, "Reauthorize device",
                            () -> {
                                RemoteDeviceStore.get(getApplicationContext()).touch(device.id);
                                Toast.makeText(this, "Device reauthorized", Toast.LENGTH_SHORT).show();
                                load();
                            })));
            actions.addView(reauthorize);
        }
        if (!device.revoked) {
            TextView revoke = RemoteUi.action(this, "Revoke");
            revoke.setLayoutParams(marginStart());
            revoke.setOnClickListener(v -> RemoteUi.confirm(this, "Revoke trusted device?",
                    "This immediately ends every session for " + device.name
                            + " and blocks it until it pairs again. This cannot be undone.",
                    "Revoke", () -> BiometricReauth.require(this, "Revoke trusted device",
                            () -> {
                                TrustedDeviceService.revokeDevice(getApplicationContext(),
                                        device.id, "Security Center");
                                Toast.makeText(this, "Device revoked · sessions ended",
                                        Toast.LENGTH_SHORT).show();
                                load();
                            })));
            actions.addView(revoke);
        }
        card.addView(actions);
        devicesContainer.addView(card);
    }

    private LinearLayout.LayoutParams marginStart() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMarginStart(RemoteUi.dp(this, 8));
        return params;
    }

    private void showRenameDialog(RemoteDevice device) {
        EditText input = RemoteUi.input(this, "New device name", device.name, false);
        new AlertDialog.Builder(this)
                .setTitle("Rename device")
                .setView(input)
                .setPositiveButton("Save", (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (!PathGuard.isValidSegment(name)) {
                        Toast.makeText(this, "Enter a valid device name", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    RemoteDeviceStore.get(getApplicationContext()).rename(device.id, name);
                    Toast.makeText(this, "Device renamed", Toast.LENGTH_SHORT).show();
                    load();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
