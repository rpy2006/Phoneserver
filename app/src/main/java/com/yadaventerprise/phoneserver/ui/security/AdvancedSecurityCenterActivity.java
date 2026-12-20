package com.yadaventerprise.phoneserver.ui.security;

import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.remote.RemoteDevice;
import com.yadaventerprise.phoneserver.data.remote.RemoteDeviceStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteSession;
import com.yadaventerprise.phoneserver.data.remote.RemoteSessionStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettings;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettingsStore;
import com.yadaventerprise.phoneserver.data.security.MfaState;
import com.yadaventerprise.phoneserver.data.security.MfaStore;
import com.yadaventerprise.phoneserver.data.security.SecurityEventStore;

/** Entry point for the Advanced Security Center. */
public class AdvancedSecurityCenterActivity extends AppCompatActivity {

    private TextView mfaSummary;
    private TextView biometricSummary;
    private TextView eventsSummary;
    private TextView sessionSummary;
    private TextView devicesSummary;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_advanced_security_center);

        mfaSummary = findViewById(R.id.overview_mfa);
        biometricSummary = findViewById(R.id.overview_biometric);
        eventsSummary = findViewById(R.id.overview_events);
        devicesSummary = findViewById(R.id.overview_devices);
        sessionSummary = findViewById(R.id.row_sessions_subtitle);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.row_two_factor).setOnClickListener(v ->
                startActivity(new Intent(this, TwoFactorAuthActivity.class)));
        findViewById(R.id.row_biometric).setOnClickListener(v ->
                BiometricReauth.require(this, "Biometric check",
                        () -> Toast.makeText(this, "Local reauthentication successful",
                                Toast.LENGTH_SHORT).show()));
        findViewById(R.id.row_sessions).setOnClickListener(v ->
                startActivity(new Intent(this, ActiveSessionsActivity.class)));
        findViewById(R.id.row_trusted_devices).setOnClickListener(v ->
                startActivity(new Intent(this,
                        com.yadaventerprise.phoneserver.ui.remote.TrustedDevicesActivity.class)));
        findViewById(R.id.row_pair_device).setOnClickListener(v ->
                startActivity(new Intent(this,
                        com.yadaventerprise.phoneserver.ui.remote.DevicePairingActivity.class)));
        findViewById(R.id.row_threat_monitor).setOnClickListener(v ->
                startActivity(new Intent(this, ThreatMonitorActivity.class)));
        findViewById(R.id.row_audit_reports).setOnClickListener(v ->
                startActivity(new Intent(this, AuditReportsActivity.class)));
        findViewById(R.id.row_events).setOnClickListener(v ->
                startActivity(new Intent(this, SecurityEventsActivity.class)));
        findViewById(R.id.row_ip_rules).setOnClickListener(v ->
                startActivity(new Intent(this, BlockedIpsActivity.class)));
        findViewById(R.id.row_security_center).setOnClickListener(v ->
                startActivity(new Intent(this, SecurityCenterActivity.class)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderLocalState();
        new Thread(() -> {
            long now = System.currentTimeMillis();
            int events = SecurityEventStore.get(getApplicationContext()).countSince(
                    now - 7L * 24L * 60L * 60L * 1000L);
            RemoteSettings settings = RemoteSettingsStore.get(getApplicationContext()).get();
            int active = 0;
            for (RemoteSession session : RemoteSessionStore.get(getApplicationContext()).all()) {
                if (session.isActive(now, settings.sessionIdleMinutes * 60_000L)) active++;
            }
            int activeSessions = active;
            int trusted = 0;
            int onlineDevices = 0;
            long offlineThreshold = settings.offlineThresholdSeconds * 1000L;
            for (RemoteDevice device : RemoteDeviceStore.get(getApplicationContext()).all()) {
                if (!device.revoked) trusted++;
                if (device.isOnline(now, offlineThreshold)) onlineDevices++;
            }
            final int trustedDevices = trusted;
            final int onlineDevicesCount = onlineDevices;
            int blockedRules = com.yadaventerprise.phoneserver.data.security.IpBlockStore.get(getApplicationContext()).countActive();
            final int blockedCount = blockedRules;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                eventsSummary.setText("Security events (7 days): " + events);
                sessionSummary.setText(activeSessions + " active remote session(s) · idle/absolute expiry enforced");
                devicesSummary.setText("Trusted devices: " + trustedDevices
                        + " · online: " + onlineDevicesCount);
                TextView ipSubtitle = findViewById(R.id.row_ip_rules_subtitle);
                if (ipSubtitle != null) {
                    ipSubtitle.setText(blockedCount + " active block rule(s) · tap to review");
                }
            });
        }).start();
    }

    private void renderLocalState() {
        MfaState state = MfaStore.get(getApplicationContext()).state();
        mfaSummary.setText(state.enabled
                ? "Two-factor authentication: on · " + state.recoveryRemaining() + " recovery codes left"
                : (state.enrolledAt > 0 && !state.encryptedSecret.isEmpty()
                        ? "Two-factor authentication: setup not confirmed"
                        : "Two-factor authentication: off"));
        int biometric = BiometricManager.from(this)
                .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG);
        String label = biometric == BiometricManager.BIOMETRIC_SUCCESS
                ? "available"
                : "unavailable (access password is used)";
        TextView subtitle = findViewById(R.id.row_biometric_subtitle);
        subtitle.setText("Local reauthentication · " + label);
        biometricSummary.setText("Biometric reauthentication: " + label);
    }
}
