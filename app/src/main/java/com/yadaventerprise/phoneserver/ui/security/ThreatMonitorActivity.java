package com.yadaventerprise.phoneserver.ui.security;

import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.security.AbuseCounterStore;
import com.yadaventerprise.phoneserver.data.security.IpBlockStore;
import com.yadaventerprise.phoneserver.data.security.SecurityEvent;
import com.yadaventerprise.phoneserver.data.security.SecurityEventStore;
import com.yadaventerprise.phoneserver.data.security.SecuritySettings;
import com.yadaventerprise.phoneserver.data.security.SecuritySettingsStore;

/**
 * Security Center view of persistent abuse controls and notification policy.
 * It only reports real recorded state; it does not weaken or replace any
 * server-side limit.
 */
public class ThreatMonitorActivity extends AppCompatActivity {

    private TextView abuseSummary;
    private TextView eventSummary;
    private TextView notificationSummary;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_threat_monitor);

        abuseSummary = findViewById(R.id.threat_abuse_summary);
        eventSummary = findViewById(R.id.threat_event_summary);
        notificationSummary = findViewById(R.id.threat_notification_summary);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.threat_edit_notifications).setOnClickListener(v ->
                startActivity(new Intent(this, SecurityCenterActivity.class)));
        findViewById(R.id.threat_open_events).setOnClickListener(v ->
                startActivity(new Intent(this, SecurityEventsActivity.class)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        SecuritySettings settings = SecuritySettingsStore.get(getApplicationContext()).get();
        long windowMs = settings.failedLoginWindowMinutes * 60_000L;
        int streaks = AbuseCounterStore.get(getApplicationContext()).activeKeys(windowMs);
        int blocked = IpBlockStore.get(getApplicationContext()).countActive();
        abuseSummary.setText("Active failure streaks: " + streaks
                + " · blocked IP rules: " + blocked
                + " · auto-block threshold: " + settings.failedLoginThreshold
                + " failures in " + settings.failedLoginWindowMinutes + " min");

        new Thread(() -> {
            long since = System.currentTimeMillis() - 7L * 24L * 60L * 60L * 1000L;
            SecurityEventStore.Query query = new SecurityEventStore.Query();
            query.limit = 500;
            int total = 0;
            int high = 0;
            int alerts = 0;
            for (SecurityEvent event : SecurityEventStore.get(getApplicationContext()).read(query)) {
                if (event.time < since) continue;
                total++;
                if (SecurityEvent.SEVERITY_HIGH.equals(event.severity)) high++;
                if (event.alerted) alerts++;
            }
            final int eventTotal = total;
            final int highEvents = high;
            final int alertedEvents = alerts;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                eventSummary.setText("Security events (7 days): " + eventTotal
                        + " · high severity: " + highEvents
                        + " · alerts sent: " + alertedEvents);
            });
        }).start();

        notificationSummary.setText("Auth failure alerts: " + onOff(settings.authFailureAlerts)
                + " · suspicious alerts: " + onOff(settings.suspiciousActivityAlerts)
                + " · minimum severity: " + settings.alertMinimumSeverity
                + " · max alerts/hour: " + settings.maxAlertsPerHour);
    }

    private static String onOff(boolean value) {
        return value ? "on" : "off";
    }
}
